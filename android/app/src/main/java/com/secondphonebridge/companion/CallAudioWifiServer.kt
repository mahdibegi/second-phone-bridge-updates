package com.secondphonebridge.companion

import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * The direct Wi-Fi audio channel between the Android phone and the native iPhone app.
 *
 * Call audio needs far more bandwidth than the 23-byte Bluetooth notification MTU can carry
 * cleanly, so while the phones are paired the Android app also opens this short-lived,
 * local-only TCP server. Its address is announced over the already-authenticated Bluetooth
 * link (`audio.channel`), and every packet on this channel is sealed with the same AES-GCM
 * session key the QR pairing agreed on, so a connection that cannot prove it holds the
 * pairing key is dropped. Nothing here touches a signaling or relay server: the socket runs
 * directly between the two phones on the shared Wi-Fi.
 *
 * Only one iPhone is served at a time. Outgoing audio goes through a small bounded queue that
 * drops the oldest packets when the phone stops reading, so a stalled client is heard as a
 * brief gap instead of a growing delay. The channel lives only as long as the Bluetooth
 * session key is valid; a new pairing restarts it with the new key.
 */
internal class CallAudioWifiServer(
    /** Called with decrypted packets from the authenticated iPhone (uplink audio, feedback). */
    private val onPacket: (JSONObject) -> Unit,
    /** Called on the reader thread whenever an iPhone connects or disconnects. */
    private val onClientChange: (Boolean) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val client = AtomicReference<Socket?>(null)
    private val authenticated = AtomicBoolean(false)
    private var key: ByteArray? = null
    private var serverSocket: ServerSocket? = null
    private val outbound = ArrayDeque<ByteArray>()
    private val queueLock = Any()
    /** One permit per queued frame; the writer waits on this instead of blocking reads. */
    private val framesAvailable = java.util.concurrent.Semaphore(0)
    // UDP carries the audio frames on Wi-Fi: far lower latency than the TCP channel, with the
    // TCP connection kept for the handshake, statuses and mid-call failover.
    private var udpSocket: java.net.DatagramSocket? = null
    private val udpPeer = java.util.concurrent.atomic.AtomicReference<java.net.InetSocketAddress?>(null)
    @Volatile private var lastUdpPing = 0L

    /** Packets waiting to be written; one 4-frame packet is 20 ms of audio. */
    private val maxQueuedPackets = 50

    fun isRunning(): Boolean = running.get() && serverSocket != null && !serverSocket!!.isClosed

    fun localPort(): Int = try { serverSocket?.localPort ?: 0 } catch (_: Exception) { 0 }

    /** True only once the connected iPhone proved it holds the pairing key. */
    fun hasClient(): Boolean = authenticated.get() && client.get()?.isClosed == false

    /**
     * Starts (or restarts with a rotated key) the audio server. Safe to call on every
     * Bluetooth handshake: a restart closes the old server and its client first.
     */
    @Synchronized
    fun start(newKey: ByteArray) {
        stop()
        key = newKey.copyOf()
        running.set(true)
        try {
            // Binds the wildcard address; the announced endpoint uses the phone's Wi-Fi IP.
            serverSocket = ServerSocket(0, 1)
            val server = serverSocket ?: return
            try {
                // The UDP audio endpoint shares the TCP port number (separate protocol space).
                udpSocket = java.net.DatagramSocket(server.localPort)
                udpSocket?.soTimeout = 1000
                thread(name = "spb-call-audio-udp", isDaemon = true) { udpLoop() }
                thread(name = "spb-call-audio-udp-health", isDaemon = true) { udpHealthLoop() }
            } catch (_: Exception) {
                udpSocket = null
            }
            thread(name = "spb-call-audio-server", isDaemon = true) {
                while (running.get()) {
                    val socket = try { server.accept() } catch (_: Exception) { break }
                    acceptClient(socket)
                }
            }
        } catch (_: Exception) {
            running.set(false)
            serverSocket = null
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        dropClient()
        try { serverSocket?.close() } catch (_: Exception) { }
        serverSocket = null
        try { udpSocket?.close() } catch (_: Exception) { }
        udpSocket = null
        udpPeer.set(null)
        synchronized(queueLock) { outbound.clear() }
        framesAvailable.drainPermits()
    }

    private fun udpLoop() {
        val socket = udpSocket ?: return
        val buffer = ByteArray(65535)
        while (running.get()) {
            val datagram = java.net.DatagramPacket(buffer, buffer.size)
            try { socket.receive(datagram) } catch (_: Exception) { continue }
            val currentKey = key ?: continue
            val envelope = try {
                JSONObject(String(datagram.data, datagram.offset, datagram.length, Charsets.UTF_8))
            } catch (_: Exception) { continue }
            val decrypted = try { BridgeProtocol.decryptEnvelope(envelope, currentKey) } catch (_: Exception) { continue }
            // A valid sealed datagram proves the peer holds the pairing key and fixes its address.
            udpPeer.set(java.net.InetSocketAddress(datagram.address, datagram.port))
            lastUdpPing = System.currentTimeMillis()
            when (decrypted.optString("type")) {
                "call.audio_ping" -> {
                    lastUdpPing = System.currentTimeMillis()
                    // Answer the pings so the iPhone knows the UDP route is really live.
                    sendUdp(JSONObject().put("type", "audio.hello_ack"))
                }
                "audio.hello" -> sendUdp(JSONObject().put("type", "audio.hello_ack"))
                "audio.hello_ack", "call.audio_status" -> { }
                else -> onPacket(decrypted)
            }
        }
    }

    /** Marks the UDP peer dead when its pings stop, so audio fails over to Bluetooth mid-call. */
    private fun udpHealthLoop() {
        while (running.get()) {
            try { Thread.sleep(1000) } catch (_: InterruptedException) { return }
            if (!running.get()) return
            if (udpPeer.get() != null && System.currentTimeMillis() - lastUdpPing > 6000) {
                udpPeer.set(null)
            }
        }
    }

    private fun sendUdp(packet: JSONObject): Boolean {
        val peer = udpPeer.get() ?: return false
        val socket = udpSocket ?: return false
        val currentKey = key ?: return false
        val bytes = try {
            BridgeProtocol.encryptPacket(packet, currentKey).toString().toByteArray(Charsets.UTF_8)
        } catch (_: Exception) {
            return false
        }
        return try {
            socket.send(java.net.DatagramPacket(bytes, bytes.size, peer))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun acceptClient(socket: Socket) {
        val previous = client.getAndSet(socket)
        try { previous?.close() } catch (_: Exception) { }
        authenticated.set(false)
        try {
            socket.tcpNoDelay = true
        } catch (_: Exception) { }
        // A stale frame from the previous session must never reach the new client.
        synchronized(queueLock) { outbound.clear() }
        framesAvailable.drainPermits()
        // The server greets first: a sealed hello that only the pairing key can open, so the
        // iPhone verifies this endpoint before it sends anything. It is queued through the
        // same writer as the audio, so hello can never interleave with a frame.
        val currentKey = key
        if (currentKey != null) {
            val hello = try {
                BridgeProtocol.frame(BridgeProtocol.encryptPacket(JSONObject().put("type", "audio.hello"), currentKey))
            } catch (_: Exception) {
                null
            }
            if (hello != null) {
                synchronized(queueLock) { outbound.addLast(hello) }
                framesAvailable.release()
            }
        }
        thread(name = "spb-call-audio-reader", isDaemon = true) { readLoop(socket) }
        thread(name = "spb-call-audio-writer", isDaemon = true) { writeLoop(socket) }
    }

    /** Seals, frames and queues a call-audio packet. Returns false when no iPhone is listening. */
    fun sendAudio(packet: JSONObject): Boolean {
        val currentKey = key ?: return false
        // Prefer the low-latency UDP path while the iPhone keeps pinging over it; a stale peer
        // drops the route mid-call so the audio fails over to the encrypted Bluetooth link.
        if (udpPeer.get() != null && System.currentTimeMillis() - lastUdpPing < 5000 && sendUdp(packet)) {
            return true
        }
        udpPeer.set(null)
        if (!hasClient()) return false
        val frame = try {
            BridgeProtocol.frame(BridgeProtocol.encryptPacket(packet, currentKey))
        } catch (_: Exception) {
            return false
        }
        var delivered = false
        synchronized(queueLock) {
            if (outbound.size >= maxQueuedPackets) {
                // Stale speech is dropped, never delayed: the oldest packet leaves first.
                outbound.removeFirst()
            }
            outbound.addLast(frame)
            delivered = true
        }
        framesAvailable.release()
        return delivered
    }

    private fun writeLoop(socket: Socket) {
        val output: OutputStream = try { socket.getOutputStream() } catch (_: Exception) { return }
        while (running.get() && client.get() === socket && !socket.isClosed) {
            // A quiet half-second just re-checks the exit conditions; audio never waits on it.
            if (!framesAvailable.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS)) continue
            val frame: ByteArray = synchronized(queueLock) { outbound.removeFirstOrNull() } ?: continue
            try {
                output.write(frame)
                output.flush()
            } catch (_: Exception) {
                dropClient(socket)
                return
            }
        }
    }

    private fun readLoop(socket: Socket) {
        val input: InputStream = try { socket.getInputStream() } catch (_: Exception) { dropClient(socket); return }
        val buffer = ArrayDeque<Byte>()
        while (running.get() && client.get() === socket && !socket.isClosed) {
            val chunk = ByteArray(8192)
            val read = try { input.read(chunk) } catch (_: Exception) { break }
            if (read <= 0) break
            for (index in 0 until read) buffer.add(chunk[index])
            while (buffer.size >= 4) {
                val length = ((buffer[0].toInt() and 0xff) shl 24) or
                    ((buffer[1].toInt() and 0xff) shl 16) or
                    ((buffer[2].toInt() and 0xff) shl 8) or
                    (buffer[3].toInt() and 0xff)
                if (length <= 0 || length > 1_000_000) { dropClient(socket); return }
                if (buffer.size < length + 4) break
                // Strip the 4-byte length prefix first, then read exactly `length` body bytes.
                repeat(4) { buffer.removeFirst() }
                val body = ByteArray(length) { buffer.removeFirst() }
                if (!handleFrame(body, socket)) { dropClient(socket); return }
            }
        }
        dropClient(socket)
    }

    /** Decrypts one frame. Returns false when the iPhone fails to prove the pairing key. */
    private fun handleFrame(body: ByteArray, socket: Socket): Boolean {
        val currentKey = key ?: return false
        val packet = try {
            BridgeProtocol.decryptEnvelope(JSONObject(String(body, Charsets.UTF_8)), currentKey)
        } catch (_: Exception) {
            // Only a connection sealed with the pairing key may carry call audio.
            return false
        }
        if (!authenticated.get()) {
            if (packet.optString("type") != "audio.hello_ack") return false
            authenticated.set(true)
            onClientChange(true)
        }
        when (packet.optString("type")) {
            "audio.hello_ack", "call.audio_status" -> { /* handshake and status stay on this channel */ }
            else -> onPacket(packet)
        }
        return true
    }

    private fun dropClient(socket: Socket? = null) {
        val target = socket ?: client.get()
        if (target != null && client.compareAndSet(target, null)) {
            authenticated.set(false)
            try { target.close() } catch (_: Exception) { }
            onClientChange(false)
        } else if (socket != null) {
            try { socket.close() } catch (_: Exception) { }
        }
    }

    companion object {
        /** First site-local IPv4 address of this phone, the one the iPhone can reach over Wi-Fi. */
        fun wifiAddress(): InetAddress? = try {
            java.net.NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }
        } catch (_: Exception) {
            null
        }
    }
}
