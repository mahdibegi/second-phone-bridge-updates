package com.secondphonebridge.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

class CallAudioWifiServerTest {
    private fun newKey(): ByteArray {
        val raw = ByteArray(32)
        java.security.SecureRandom().nextBytes(raw)
        return raw
    }

    /** Connects a fake iPhone to the running server and completes its authenticated handshake. */
    private fun connectAndAuthenticate(server: CallAudioWifiServer, key: ByteArray): Socket {
        val port = server.localPort()
        assertTrue(port > 0)
        val socket = Socket()
        socket.connect(InetSocketAddress("127.0.0.1", port), 2000)
        socket.soTimeout = 2000
        // The server opens with a sealed hello that only the pairing key can open.
        val hello = readFrame(socket)
        val decrypted = BridgeProtocol.decryptEnvelope(hello, key)
        assertEquals("audio.hello", decrypted.optString("type"))
        writeFrame(socket, BridgeProtocol.encryptPacket(JSONObject().put("type", "audio.hello_ack"), key))
        awaitTrue { server.hasClient() }
        return socket
    }

    private fun readFrame(socket: Socket): JSONObject {
        val input = socket.getInputStream()
        var length = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val byte = input.read()
            assertTrue(byte >= 0)
            length = length or (byte shl shift)
        }
        assertTrue(length > 0)
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(body, offset, length - offset)
            assertTrue(read > 0)
            offset += read
        }
        return JSONObject(String(body, Charsets.UTF_8))
    }

    private fun writeFrame(socket: Socket, packet: JSONObject) {
        val frame = BridgeProtocol.frame(packet)
        socket.getOutputStream().apply { write(frame); flush() }
    }

    private fun awaitTrue(timeoutMillis: Long = 2000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(20)
        }
        return condition()
    }

    @Test
    fun `audio travels sealed over the direct channel after the pairing-key handshake`() {
        val key = newKey()
        val received = ArrayList<JSONObject>()
        val server = CallAudioWifiServer(
            onPacket = { packet -> synchronized(received) { received.add(packet) } }
        )
        server.start(key)
        try {
            assertTrue(server.isRunning())
            val socket = connectAndAuthenticate(server, key)

            val packet = JSONObject()
                .put("type", "call.audio")
                .put("audioSequence", 1)
                .put("audio", "AAAA")
            assertTrue(server.sendAudio(packet))
            val frame = awaitNotNull { readFrameOrNull(socket) }
            val decrypted = BridgeProtocol.decryptEnvelope(frame, key)
            assertEquals("call.audio", decrypted.optString("type"))
            assertEquals("AAAA", decrypted.optString("audio"))

            // The iPhone can send microphone frames back over the same channel.
            writeFrame(socket, BridgeProtocol.encryptPacket(
                JSONObject().put("type", "call.audio.uplink").put("audio", "////"), key))
            assertTrue(awaitTrue { synchronized(received) { received.isNotEmpty() } })
            synchronized(received) {
                assertEquals("call.audio.uplink", received.first().optString("type"))
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a client without the pairing key never gets call audio`() {
        val key = newKey()
        val server = CallAudioWifiServer(
            onPacket = { }
        )
        server.start(key)
        try {
            val socket = connectAndAuthenticate(server, key)
            val wrongKey = newKey()
            writeFrame(socket, BridgeProtocol.encryptPacket(
                JSONObject().put("type", "call.audio.uplink").put("audio", "AAAA"), wrongKey))
            // The failed proof closes the channel; audio must not flow to the iPhone.
            assertTrue(awaitTrue { !server.hasClient() })
            assertFalse(server.sendAudio(JSONObject().put("type", "call.audio").put("audio", "AAAA")))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `sendAudio reports honestly when no iPhone is listening`() {
        val server = CallAudioWifiServer(
            onPacket = { }
        )
        server.start(newKey())
        try {
            assertTrue(server.isRunning())
            assertFalse(server.hasClient())
            assertFalse(server.sendAudio(JSONObject().put("type", "call.audio").put("audio", "AAAA")))
        } finally {
            server.stop()
        }
    }

    private fun readFrameOrNull(socket: Socket): JSONObject? = try {
        socket.getInputStream().let { input ->
            if (input.available() > 0) readFrame(socket) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun awaitNotNull(timeoutMillis: Long = 2000, supplier: () -> JSONObject?): JSONObject {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var result: JSONObject? = null
        while (System.currentTimeMillis() < deadline) {
            result = supplier()
            if (result != null) return result
            Thread.sleep(20)
        }
        return supplier() ?: throw AssertionError("no frame arrived")
    }
}
