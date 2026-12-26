package com.secondphonebridge.companion

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.MediaConstraints
import org.webrtc.NetworkChangeDetectorFactory
import org.webrtc.NetworkMonitor
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.KeyPair
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object WifiPairingProtocol {
    const val VERSION = 1
    const val PAIRING_TTL_MS = 120_000L
    const val SIGNAL_TTL_MS = 90_000L
    private const val PROTOCOL = "PhoneBridge.WebRTC.v1"

    fun encode(bytes: ByteArray): String = WireBase64.encodeUrl(bytes)

    fun decode(value: String): ByteArray = WireBase64.decodeUrl(value)

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)

    fun pairingSignatureInput(pairingId: String, token: String, androidKey: String, expiresAt: Long, deviceName: String, signalUrl: String): ByteArray =
        "$PROTOCOL|pair|$pairingId|$token|$androidKey|$expiresAt|$deviceName|$signalUrl".toByteArray(Charsets.UTF_8)

    fun pairingQr(identity: BridgeProtocol.Identity, token: String, expiresAt: Long, signalUrl: String): String {
        val androidKey = encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))
        val signature = sign(identity.keyPair.private, pairingSignatureInput(identity.pairingId, token, androidKey, expiresAt, identity.displayName, signalUrl))
        return JSONObject()
            .put("v", VERSION)
            .put("kind", "spb-wifi-pair")
            .put("pairingId", identity.pairingId)
            .put("deviceName", identity.displayName)
            .put("androidKey", androidKey)
            .put("token", token)
            .put("expiresAt", expiresAt)
            .put("signalUrl", signalUrl)
            .put("signature", signature)
            .toString()
    }

    fun decodeSignal(value: String): JSONObject {
        val outer = JSONObject(value)
        if (outer.optString("kind") !in setOf("spb-wifi-offer-z", "spb-wifi-answer-z")) return outer
        val compressed = decode(outer.getString("data"))
        val output = ByteArrayOutputStream()
        InflaterInputStream(ByteArrayInputStream(compressed)).use { input ->
            val buffer = ByteArray(4096)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 96 * 1024) { "The scanned offer is too large" }
                output.write(buffer, 0, count)
            }
        }
        return JSONObject(String(output.toByteArray(), Charsets.UTF_8))
    }

    fun encodeAnswer(value: JSONObject): String {
        val raw = value.toString().toByteArray(Charsets.UTF_8)
        val compressed = ByteArrayOutputStream().also { output ->
            DeflaterOutputStream(output, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(raw) }
        }.toByteArray()
        val compact = JSONObject()
            .put("v", VERSION)
            .put("kind", "spb-wifi-answer-z")
            .put("data", encode(compressed))
            .toString()
        if (compact.length < raw.size && compact.length < 2900) return compact
        require(value.toString().length < 2900) { "The Android WebRTC answer is too large for a QR code" }
        return value.toString()
    }

    fun signatureInput(
        kind: String,
        pairingId: String,
        token: String,
        androidKey: String,
        clientKey: String,
        clientAgreeKey: String,
        expiresAt: Long,
        clientName: String,
        sdp: String
    ): ByteArray {
        val sdpHash = encode(MessageDigest.getInstance("SHA-256").digest(sdp.toByteArray(Charsets.UTF_8)))
        return "$PROTOCOL|$kind|$pairingId|$token|$androidKey|$clientKey|$clientAgreeKey|$expiresAt|$clientName|$sdpHash".toByteArray(Charsets.UTF_8)
    }

    fun sign(privateKey: PrivateKey, message: ByteArray): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(message)
        return encode(derToRaw(signer.sign()))
    }

    fun verify(publicKey: PublicKey, message: ByteArray, signature: String): Boolean = try {
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(message)
        verifier.verify(rawToDer(decode(signature)))
    } catch (_: Exception) {
        false
    }

    fun deriveRoot(identity: BridgeProtocol.Identity, remoteRawPublic: ByteArray, token: ByteArray, pairingId: String): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(identity.keyPair.private)
        agreement.doPhase(BridgeProtocol.publicKeyFromRaw(remoteRawPublic), true)
        val sharedSecret = agreement.generateSecret()
        // Java's ECDH may strip the leading zero byte of the shared X coordinate, but the
        // iPhone's WebCrypto deriveBits always returns the fixed 32-byte value. Left-pad so
        // both sides derive the same root key even when the coordinate starts with zero.
        require(sharedSecret.size <= 32) { "The ECDH shared secret has an unexpected length" }
        val fixedSecret = ByteArray(32)
        System.arraycopy(sharedSecret, 0, fixedSecret, fixedSecret.size - sharedSecret.size, sharedSecret.size)
        val prk = hmac(token, fixedSecret)
        return hmac(prk, "SecondPhoneBridge.WebRTC.v1|$pairingId".toByteArray(Charsets.UTF_8) + byteArrayOf(1)).copyOf(32)
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
    }

    fun hostCandidateAddresses(sdp: String): List<String> {
        val pattern = Regex("""^a=candidate:\S+ \d+ \S+ \d+ (\S+) \d+ typ host\b""")
        val addresses = mutableListOf<String>()
        sdp.lineSequence().forEach { line ->
            val address = pattern.find(line)?.groupValues?.getOrNull(1)
            if (address != null && address !in addresses) addresses.add(address)
        }
        return addresses
    }

    fun constantTimeEquals(first: ByteArray, second: ByteArray): Boolean = MessageDigest.isEqual(first, second)

    private fun derToRaw(der: ByteArray): ByteArray {
        require(der.size >= 8 && der[0] == 0x30.toByte())
        var index = 2
        require(der[index++] == 0x02.toByte())
        val rLength = der[index++].toInt() and 0xff
        val r = der.copyOfRange(index, index + rLength)
        index += rLength
        require(der[index++] == 0x02.toByte())
        val sLength = der[index++].toInt() and 0xff
        val s = der.copyOfRange(index, index + sLength)
        fun fixed(value: ByteArray): ByteArray {
            val unsigned = value.dropWhile { it == 0.toByte() }.toByteArray()
            require(unsigned.size <= 32)
            return ByteArray(32 - unsigned.size) + unsigned
        }
        return fixed(r) + fixed(s)
    }

    private fun rawToDer(raw: ByteArray): ByteArray {
        require(raw.size == 64)
        fun integer(value: ByteArray): ByteArray {
            val unsigned = value.dropWhile { it == 0.toByte() }.toByteArray().let { if (it.isEmpty()) byteArrayOf(0) else it }
            val positive = if ((unsigned[0].toInt() and 0x80) != 0) byteArrayOf(0) + unsigned else unsigned
            return byteArrayOf(0x02, positive.size.toByte()) + positive
        }
        val r = integer(raw.copyOfRange(0, 32))
        val s = integer(raw.copyOfRange(32, 64))
        val body = r + s
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}

/// A signaling request the signaling service answered with a deliberate HTTP error
/// (expired room, wrong token, revoked identity). This ends the pairing.
internal class SignalingHttpError(message: String) : IOException(message)

/// A signaling request that could not be completed at the network layer (Wi-Fi drop,
/// DNS failure, timeout). Polling may tolerate a few of these while the user is pairing.
internal class SignalingTransportError(cause: Exception) : Exception(cause)

internal class WifiPeerEndpoint(
    private val service: BridgeService,
    private val identity: BridgeProtocol.Identity
) {
    private companion object {
        /// PeerConnectionFactory.initialize() may only run once per process.
        @Volatile private var globalsReady = false
        /// NetworkMonitor accepts its detector factory once, before monitoring starts.
        @Volatile private var detectorFactoryInstalled = false
        const val APP_FRAGMENT_BYTES = 12_000
        const val MAX_APP_MESSAGE_BYTES = 4 * 1024 * 1024
        val APP_MESSAGE_TYPES = setOf(
            "sync.request", "sms.send", "call.request", "call.answer", "call.end",
            "file.start", "file.chunk", "file.cancel"
        )
    }

    private data class PairingToken(val value: String, val expiresAt: Long, val signalUrl: String)
    private data class OfferContext(
        val pairingId: String,
        val token: String,
        val expiresAt: Long,
        val signalUrl: String,
        val clientKey: String,
        val clientAgreeKey: String,
        val clientName: String,
        val rootKey: ByteArray
    )
    private data class DirectionKeys(val clientToAndroid: ByteArray, val androidToClient: ByteArray)
    private data class FragmentBuffer(val count: Int, val parts: Array<ByteArray?>, var received: Int = 0)

    private val context: Context = service.applicationContext
    private val preferences = context.getSharedPreferences("bridge.wifi", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val signalingExecutor = Executors.newSingleThreadExecutor()
    private val appExecutor = Executors.newSingleThreadExecutor()
    private val fragmentLock = Any()
    private val fragments = mutableMapOf<String, FragmentBuffer>()
    private val incomingFiles = mutableMapOf<String, IncomingFileTransfer>()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    @Volatile private var pendingPairing: PairingToken? = null
    @Volatile private var pollingToken: String? = null
    private var offerContext: OfferContext? = null
    private var directionKeys: DirectionKeys? = null
    @Volatile private var authenticated = false
    private var clientNonce: String? = null
    private var androidNonce: String? = null
    private var sentSequence = 0L
    private var receivedSequence = 0L
    private var lastAuthenticatedPacket = 0L
    private var heartbeatTask: Runnable? = null
    private var pendingPairingTimeout: Runnable? = null
    private var gatheringTimeout: Runnable? = null
    private var authenticationTimeout: Runnable? = null
    @Volatile private var pendingAnswer = false
    @Volatile private var localCandidateAddresses: List<String> = emptyList()

    @Synchronized
    fun startPairing(): String {
        activePairing()?.let(::deleteRoom)
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pollingToken = null
        pendingPairing = null
        closePeer(clearStatus = false)
        val baseUrl = BuildConfig.SIGNALING_BASE_URL.trim().trimEnd('/')
        val endpoint = try { URL(baseUrl) } catch (_: Exception) { throw IllegalStateException("Build the Android companion with SPB_SIGNALING_BASE_URL set to the HTTPS PWA /api/v1 URL") }
        require(endpoint.protocol == "https" && endpoint.host.isNotBlank() && endpoint.path.trimEnd('/') == "/api/v1" && endpoint.query == null && endpoint.ref == null && endpoint.userInfo == null) {
            "Set SPB_SIGNALING_BASE_URL to the HTTPS PWA address ending in /api/v1"
        }
        val token = WifiPairingProtocol.encode(WifiPairingProtocol.randomBytes(32))
        val expiresAt = System.currentTimeMillis() + WifiPairingProtocol.PAIRING_TTL_MS
        val pairing = PairingToken(token, expiresAt, baseUrl)
        pendingPairing = pairing
        val qr = WifiPairingProtocol.pairingQr(identity, token, expiresAt, baseUrl)
        pollingToken = token
        pendingPairingTimeout = Runnable {
            if (pendingPairing?.value == token) {
                pendingPairing = null
                pollingToken = null
                deleteRoom(pairing)
                service.updateWifiStatus("Wi-Fi pairing QR expired — create a new one", false)
            }
        }.also { handler.postDelayed(it, WifiPairingProtocol.PAIRING_TTL_MS) }
        service.updateWifiStatus("One-time signed Wi-Fi QR ready — waiting for the iPhone", false, qr)
        signalingExecutor.execute { pollForOffer(pairing) }
        return qr
    }

    private fun signalRequest(pairing: PairingToken, stage: String, method: String, body: JSONObject? = null): JSONObject? {
        val connection = (URL("${pairing.signalUrl}/rooms/${identity.pairingId}/$stage").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 5_000
            readTimeout = 5_000
            useCaches = false
            setRequestProperty("Authorization", "Bearer ${pairing.value}")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NO_CONTENT) return null
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = if (responseText.isBlank()) JSONObject() else JSONObject(responseText)
            if (status !in 200..299) throw SignalingHttpError(response.optString("error", "Signaling service returned HTTP $status"))
            response
        } catch (error: SignalingHttpError) {
            throw error
        } catch (error: IOException) {
            throw SignalingTransportError(error)
        } finally {
            connection.disconnect()
        }
    }

    private fun activePairing(): PairingToken? = pendingPairing ?: offerContext?.let {
        PairingToken(it.token, it.expiresAt, it.signalUrl)
    }

    private fun deleteRoom(pairing: PairingToken) {
        try {
            signalingExecutor.execute {
                try { signalRequest(pairing, "offer", "DELETE") } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }

    private fun pollForOffer(pairing: PairingToken) {
        // Brief Wi-Fi drops and cold server instances must not kill a pairing that the
        // user is in the middle of scanning; a handful of consecutive transport failures
        // are tolerated before the pairing is reported as failed.
        var transportFailures = 0
        try {
            while (pollingToken == pairing.value && pendingPairing?.value == pairing.value && System.currentTimeMillis() < pairing.expiresAt) {
                val response = try {
                    signalRequest(pairing, "offer", "GET")
                } catch (error: SignalingTransportError) {
                    transportFailures += 1
                    if (transportFailures > 5) {
                        throw IllegalStateException("Could not reach the signaling service for the iPhone offer", error)
                    }
                    null
                }
                if (response != null) transportFailures = 0
                val offer = response?.optJSONObject("offer")
                if (offer != null && pollingToken == pairing.value && pendingPairing?.value == pairing.value) {
                    acceptOffer(offer.toString())
                    return
                }
                Thread.sleep(1_400)
            }
        } catch (error: Exception) {
            if (pollingToken == pairing.value && pendingPairing?.value == pairing.value) {
                handler.post { fail(error.localizedMessage ?: "Could not receive the iPhone signaling offer") }
            }
        }
    }

    @Synchronized
    fun acceptOffer(signal: String) {
        val offer = WifiPairingProtocol.decodeSignal(signal)
        validateOffer(offer)
        val token = pendingPairing ?: throw IllegalStateException("The one-time Android QR expired; create a new one")
        val clientKey = offer.getString("clientKey")
        require(!revokedKeys().contains(clientKey)) { "This iPhone identity was revoked on Android" }
        val root = WifiPairingProtocol.deriveRoot(identity, WifiPairingProtocol.decode(offer.getString("clientAgreeKey")), WifiPairingProtocol.decode(token.value), identity.pairingId)
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        pollingToken = null
        closePeer(clearStatus = false)
        offerContext = OfferContext(
            identity.pairingId,
            token.value,
            token.expiresAt,
            token.signalUrl,
            clientKey,
            offer.getString("clientAgreeKey"),
            offer.optString("clientName", "iPhone"),
            root
        )
        pendingAnswer = true
        service.updateWifiStatus("iPhone approved the Android identity; preparing direct encrypted Wi-Fi", false)
        val connection = createPeerConnection()
        peerConnection = connection
        connection.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) = Unit
            override fun onSetSuccess() {
                connection.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription?) {
                        if (description == null) {
                            fail("Android could not create the WebRTC answer")
                            return
                        }
                        connection.setLocalDescription(object : SdpObserver {
                            override fun onCreateSuccess(description: SessionDescription?) = Unit
                            override fun onSetSuccess() {
                                gatheringTimeout?.let(handler::removeCallbacks)
                                gatheringTimeout = Runnable { fail("Wi-Fi ICE gathering timed out; retry on the same Wi-Fi") }
                                    .also { handler.postDelayed(it, 18_000) }
                            }
                            override fun onCreateFailure(error: String?) = fail(error ?: "Could not set the WebRTC answer")
                            override fun onSetFailure(error: String?) = fail(error ?: "Could not set the WebRTC answer")
                        }, description)
                    }
                    override fun onSetSuccess() = Unit
                    override fun onCreateFailure(error: String?) = fail(error ?: "Android could not create the WebRTC answer")
                    override fun onSetFailure(error: String?) = fail(error ?: "Android could not create the WebRTC answer")
                }, MediaConstraints())
            }
            override fun onCreateFailure(error: String?) = fail(error ?: "Could not read the iPhone offer")
            override fun onSetFailure(error: String?) = fail(error ?: "Could not read the iPhone offer")
        }, SessionDescription(SessionDescription.Type.OFFER, offer.getString("sdp")))
        authenticationTimeout?.let(handler::removeCallbacks)
        authenticationTimeout = Runnable { if (!authenticated) fail("Wi-Fi authentication timed out") }
            .also { handler.postDelayed(it, 90_000) }
    }

    private fun validateOffer(offer: JSONObject) {
        val token = pendingPairing ?: throw IllegalStateException("The one-time Android QR expired; create a new one")
        val now = System.currentTimeMillis()
        require(offer.optInt("v") == WifiPairingProtocol.VERSION && offer.optString("kind") == "spb-wifi-offer") { "This is not a PhoneBridge Wi-Fi offer" }
        require(offer.optString("pairingId") == identity.pairingId) { "The offer belongs to a different Android phone" }
        require(offer.optString("androidKey") == WifiPairingProtocol.encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))) { "Android identity does not match the scanned QR" }
        require(offer.optString("token") == token.value && token.expiresAt > now) { "The one-time Android pairing QR expired" }
        // The iPhone stamps expiresAt with its own clock, so it is signed but never compared with
        // this phone's clock: a few minutes of clock drift would otherwise reject a fresh offer.
        val sdp = offer.optString("sdp")
        require(sdp.isNotBlank() && sdp.length <= 48_000) { "The WebRTC offer is missing or too large" }
        val clientName = offer.optString("clientName", "iPhone").take(64)
        val clientKey = offer.getString("clientKey")
        val clientAgreeKey = offer.getString("clientAgreeKey")
        val publicKey = BridgeProtocol.publicKeyFromRaw(WifiPairingProtocol.decode(clientKey))
        val signed = WifiPairingProtocol.signatureInput(
            "offer", identity.pairingId, token.value, offer.getString("androidKey"), clientKey,
            clientAgreeKey, offer.getLong("expiresAt"), clientName, sdp
        )
        require(WifiPairingProtocol.verify(publicKey, signed, offer.getString("signature"))) { "The iPhone offer signature is invalid" }
    }

    @Synchronized
    fun cancelPairing() {
        activePairing()?.let(::deleteRoom)
        pollingToken = null
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        service.updateWifiStatus("Wi-Fi pairing cancelled", false)
    }

    @Synchronized
    fun disconnect() {
        activePairing()?.let(::deleteRoom)
        pollingToken = null
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        service.updateWifiStatus("Secure Wi-Fi link disconnected", false)
    }

    @Synchronized
    fun forgetClient() {
        val pairedKey = preferences.getString("clientKey", null)
        if (pairedKey != null) addRevokedKey(pairedKey)
        preferences.edit().remove("clientKey").remove("clientAgreeKey").remove("clientName").apply()
        disconnect()
        service.updateWifiStatus("iPhone pairing revoked on Android", false)
    }

    fun isClientPaired(): Boolean = preferences.getString("clientKey", null) != null

    @Synchronized
    fun hasPendingPairing(): Boolean = pendingPairing?.expiresAt?.let { it > System.currentTimeMillis() } == true

    fun isConnected(): Boolean = authenticated

    fun pairedClientName(): String = preferences.getString("clientName", null) ?: ""

    @Synchronized
    fun stop() {
        activePairing()?.let(::deleteRoom)
        pollingToken = null
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        signalingExecutor.shutdownNow()
        appExecutor.shutdownNow()
        factory?.dispose()
        factory = null
    }

    private fun createPeerConnection(): PeerConnection {
        val peerFactory = factory ?: run {
            // initialize() is process-wide and must run exactly once; the service can be restarted
            // after stop() disposed the previous factory, and a second call is not allowed.
            if (!globalsReady) {
                installHotspotNetworkDetector()
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
                )
                globalsReady = true
            }
            PeerConnectionFactory.builder().createPeerConnectionFactory().also { factory = it }
        }
        val configuration = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        return peerFactory.createPeerConnection(configuration, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                if (state == PeerConnection.IceConnectionState.FAILED || state == PeerConnection.IceConnectionState.CLOSED) {
                    handler.post { if (peerConnection != null) fail(directLinkFailure()) }
                }
                if (state == PeerConnection.IceConnectionState.DISCONNECTED) {
                    handler.postDelayed({
                        if (peerConnection?.iceConnectionState() == PeerConnection.IceConnectionState.DISCONNECTED) {
                            fail("Wi-Fi connection dropped; reconnect by scanning a fresh QR")
                        }
                    }, 8_000)
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE && pendingAnswer) handler.post { publishAnswer() }
            }
            override fun onIceCandidate(candidate: org.webrtc.IceCandidate) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out org.webrtc.IceCandidate>) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) { attachDataChannel(channel) }
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: org.webrtc.RtpReceiver, mediaStreams: Array<out org.webrtc.MediaStream>) = Unit
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver) = Unit
        }) ?: throw IllegalStateException("Could not start the Android WebRTC peer")
    }

    private fun installHotspotNetworkDetector() {
        if (detectorFactoryInstalled) return
        NetworkMonitor.getInstance().setNetworkChangeDetectorFactory(
            NetworkChangeDetectorFactory { detectorObserver, detectorContext ->
                HotspotNetworkDetector(detectorObserver, detectorContext)
            }
        )
        detectorFactoryInstalled = true
    }

    private fun directLinkFailure(): String {
        val offers = localCandidateAddresses.take(4).joinToString(", ")
        return if (offers.isBlank()) {
            "Direct Wi-Fi connection failed before Android offered a network address. Both phones must share the same Wi-Fi network."
        } else {
            "Direct Wi-Fi connection failed: the iPhone got no reply from Android at $offers. Both phones must share the same Wi-Fi network or the iPhone's Personal Hotspot."
        }
    }

    private fun publishAnswer() {
        if (!pendingAnswer) return
        val current = offerContext ?: return
        val sdp = peerConnection?.localDescription?.description ?: run {
            fail("Android did not produce a local WebRTC answer")
            return
        }
        if (sdp.length > 48_000 || Regex("\\btyp relay\\b", RegexOption.IGNORE_CASE).containsMatchIn(sdp)) {
            fail("The direct WebRTC answer is too large or contains a relay candidate")
            return
        }
        gatheringTimeout?.let(handler::removeCallbacks)
        gatheringTimeout = null
        localCandidateAddresses = WifiPairingProtocol.hostCandidateAddresses(sdp)
        val offers = localCandidateAddresses.take(4).joinToString(", ")
        val androidKey = WifiPairingProtocol.encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))
        val answerExpires = System.currentTimeMillis() + WifiPairingProtocol.SIGNAL_TTL_MS
        val answer = JSONObject()
            .put("v", WifiPairingProtocol.VERSION)
            .put("kind", "spb-wifi-answer")
            .put("pairingId", current.pairingId)
            .put("token", current.token)
            .put("androidKey", androidKey)
            .put("clientKey", current.clientKey)
            .put("clientAgreeKey", current.clientAgreeKey)
            .put("clientName", current.clientName)
            .put("expiresAt", answerExpires)
            .put("sdp", sdp)
        val signed = WifiPairingProtocol.signatureInput(
            "answer", current.pairingId, current.token, androidKey, current.clientKey,
            current.clientAgreeKey, answerExpires, current.clientName, sdp
        )
        answer.put("signature", WifiPairingProtocol.sign(identity.keyPair.private, signed))
        pendingAnswer = false
        service.updateWifiStatus("Sending the signed WebRTC answer through temporary HTTPS signaling…", false)
        val pairing = PairingToken(current.token, current.expiresAt, current.signalUrl)
        authenticationTimeout?.let(handler::removeCallbacks)
        authenticationTimeout = Runnable { if (!authenticated) fail("Wi-Fi authentication timed out") }
            .also { handler.postDelayed(it, 90_000) }
        signalingExecutor.execute {
            try {
                signalRequest(pairing, "answer", "POST", JSONObject().put("answer", answer))
                handler.post {
                    if (!authenticated && offerContext?.pairingId == current.pairingId) {
                        val offerNote = if (offers.isBlank()) "" else " (Android offers $offers)"
                        service.updateWifiStatus("Signed answer sent$offerNote; establishing the direct encrypted channel…", false)
                    }
                }
            } catch (error: Exception) {
                handler.post { if (!authenticated) fail(error.localizedMessage ?: "Could not send the signed WebRTC answer") }
            }
        }
    }

    private fun attachDataChannel(channel: DataChannel) {
        dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() {
                if (channel.state() == DataChannel.State.OPEN) {
                    handler.post { service.updateWifiStatus("WebRTC data channel open — authenticating peers", false) }
                } else if (channel.state() == DataChannel.State.CLOSED && authenticated) {
                    handler.post { fail("Secure Wi-Fi data channel closed") }
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) {
                    handler.post { fail("Unexpected binary data before the Wi-Fi protocol is enabled") }
                    return
                }
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                try {
                    handleIncoming(JSONObject(String(bytes, Charsets.UTF_8)))
                } catch (error: Exception) {
                    handler.post { fail("Could not authenticate the Wi-Fi peer: " + (error.message ?: error.toString())) }
                }
            }
        })
        if (channel.state() == DataChannel.State.OPEN) service.updateWifiStatus("WebRTC data channel open — authenticating peers", false)
    }

    private fun handleIncoming(packet: JSONObject) {
        if (packet.optInt("v") != WifiPairingProtocol.VERSION) throw IllegalArgumentException("Unsupported Wi-Fi protocol version")
        if (!authenticated) {
            when (packet.optString("type")) {
                "auth.init" -> handleAuthInit(packet)
                "auth.confirm" -> handleAuthConfirm(packet)
                else -> throw IllegalArgumentException("Authentication is required")
            }
            return
        }
        val current = offerContext ?: throw IllegalStateException("No authenticated Wi-Fi peer")
        val keys = directionKeys ?: throw IllegalStateException("Session keys are unavailable")
        val sequence = packet.getLong("seq")
        require(sequence == receivedSequence + 1) { "A replayed or out-of-order Wi-Fi packet was rejected" }
        val nonce = WifiPairingProtocol.decode(packet.getString("iv"))
        require(nonce.size == 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.clientToAndroid, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad(current.pairingId, "client-to-android", sequence))
        val plain = cipher.doFinal(WifiPairingProtocol.decode(packet.getString("data")))
        receivedSequence = sequence
        lastAuthenticatedPacket = System.currentTimeMillis()
        val message = JSONObject(String(plain, Charsets.UTF_8))
        require(message.optInt("v") == WifiPairingProtocol.VERSION)
        when (message.optString("type")) {
            "heartbeat" -> sendSecure(JSONObject().put("v", WifiPairingProtocol.VERSION).put("type", "heartbeat.ack").put("nonce", message.optString("nonce")))
            "heartbeat.ack" -> Unit
            "pair.revoke" -> {
                require(message.optString("clientKey") == current.clientKey) { "The revocation did not match the authenticated iPhone" }
                addRevokedKey(current.clientKey)
                preferences.edit().remove("clientKey").remove("clientAgreeKey").remove("clientName").apply()
                sendSecure(JSONObject().put("v", WifiPairingProtocol.VERSION).put("type", "pair.revoke.ack"))
                handler.postDelayed({
                    closePeer(clearStatus = true)
                    service.updateWifiStatus("iPhone pairing revoked", false)
                }, 300)
            }
            "bridge.fragment" -> handleAppFragment(message)
            else -> dispatchAppMessage(message)
        }
    }

    private fun handleAuthInit(packet: JSONObject) {
        val current = offerContext ?: throw IllegalStateException("The pairing token is no longer active")
        require(packet.optString("pairingId") == current.pairingId && packet.optString("token") == current.token)
        require(packet.optString("clientKey") == current.clientKey && packet.optString("clientAgreeKey") == current.clientAgreeKey)
        // The QR expiry gates acceptance of the initial offer. Once accepted, let this bounded
        // signaling and authentication exchange finish even if the QR's display window elapses.
        val keys = deriveDirections(current.rootKey)
        val clientNonceValue = packet.getString("clientNonce")
        val expected = WifiPairingProtocol.hmac(
            keys.clientToAndroid,
            "auth-init|1|${current.pairingId}|${current.token}|${current.clientKey}|${current.clientAgreeKey}|$clientNonceValue".toByteArray(Charsets.UTF_8)
        )
        require(WifiPairingProtocol.constantTimeEquals(expected, WifiPairingProtocol.decode(packet.getString("proof"))))
        val serverNonceValue = WifiPairingProtocol.encode(WifiPairingProtocol.randomBytes(24))
        clientNonce = clientNonceValue
        androidNonce = serverNonceValue
        directionKeys = keys
        val androidKey = WifiPairingProtocol.encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))
        val proof = WifiPairingProtocol.hmac(
            keys.androidToClient,
            "auth-ack|1|${current.pairingId}|${current.token}|${current.clientKey}|${current.clientAgreeKey}|$clientNonceValue|$serverNonceValue|$androidKey".toByteArray(Charsets.UTF_8)
        )
        sendJson(JSONObject()
            .put("v", WifiPairingProtocol.VERSION)
            .put("type", "auth.ack")
            .put("pairingId", current.pairingId)
            .put("token", current.token)
            .put("androidKey", androidKey)
            .put("clientNonce", clientNonceValue)
            .put("androidNonce", serverNonceValue)
            .put("proof", WifiPairingProtocol.encode(proof)))
    }

    private fun handleAuthConfirm(packet: JSONObject) {
        val current = offerContext ?: throw IllegalStateException("The pairing token is no longer active")
        val keys = directionKeys ?: throw IllegalStateException("The iPhone proof is missing")
        val clientNonceValue = clientNonce ?: throw IllegalStateException("The iPhone nonce is missing")
        val serverNonceValue = androidNonce ?: throw IllegalStateException("The Android nonce is missing")
        val expected = WifiPairingProtocol.hmac(
            keys.clientToAndroid,
            "auth-confirm|1|${current.pairingId}|${current.token}|$clientNonceValue|$serverNonceValue".toByteArray(Charsets.UTF_8)
        )
        require(WifiPairingProtocol.constantTimeEquals(expected, WifiPairingProtocol.decode(packet.getString("proof"))))
        val previousClientKey = preferences.getString("clientKey", null)
        if (!previousClientKey.isNullOrBlank() && previousClientKey != current.clientKey) addRevokedKey(previousClientKey)
        preferences.edit()
            .putString("clientKey", current.clientKey)
            .putString("clientAgreeKey", current.clientAgreeKey)
            .putString("clientName", current.clientName)
            .apply()
        val androidKey = WifiPairingProtocol.encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))
        val readyProof = WifiPairingProtocol.hmac(
            keys.androidToClient,
            "auth-ready|1|${current.pairingId}|${current.token}|$clientNonceValue|$serverNonceValue|$androidKey".toByteArray(Charsets.UTF_8)
        )
        sendJson(JSONObject()
            .put("v", WifiPairingProtocol.VERSION)
            .put("type", "auth.ready")
            .put("pairingId", current.pairingId)
            .put("token", current.token)
            .put("androidKey", androidKey)
            .put("proof", WifiPairingProtocol.encode(readyProof)))
        authenticationTimeout?.let(handler::removeCallbacks)
        authenticationTimeout = null
        authenticated = true
        lastAuthenticatedPacket = System.currentTimeMillis()
        sentSequence = 0
        receivedSequence = 0
        activePairing()?.let(::deleteRoom)
        service.updateWifiStatus("Secure Wi-Fi connection authenticated", true)
        startHeartbeat()
    }

    fun sendIncomingSms(phone: String, text: String, messageID: String? = null, dateMillis: Long = System.currentTimeMillis(), read: Boolean? = null) {
        if (!authenticated) return
        val packet = versioned(JSONObject()
            .put("type", "sms.received")
            .put("phone", phone)
            .put("text", text)
            .put("date", BridgeProtocol.dateSinceReference(dateMillis)))
        if (!messageID.isNullOrBlank()) packet.put("messageID", messageID)
        if (read != null) packet.put("read", read)
        try { appExecutor.execute { sendAppMessage(packet) } } catch (_: Exception) { }
    }

    fun completeSms(phone: String, text: String, success: Boolean, error: String?, messageID: String?, simID: String? = null) {
        val id = messageID?.takeIf { it.isNotBlank() }
        if (id != null) {
            SmsRequestStore.update(
                context,
                id,
                if (success) "sent" else "failed",
                simID,
                System.currentTimeMillis(),
                if (success) null else (error ?: "SMS sending failed")
            )
        }
        if (!authenticated) return
        val packet = versioned(JSONObject().put("type", "sms.result").put("status", if (success) "sent" else "failed"))
        if (id != null) packet.put("messageID", id)
        if (success) {
            packet.put("phone", phone)
                .put("text", text)
                .put("date", BridgeProtocol.dateSinceReference(System.currentTimeMillis()))
            if (!simID.isNullOrBlank()) packet.put("simID", simID)
        } else {
            packet.put("detail", error ?: "SMS sending failed")
        }
        try { appExecutor.execute { sendAppMessage(packet) } } catch (_: Exception) { }
    }

    fun sendCallIncoming(phone: String, contactName: String?, simID: String?) {
        if (!authenticated) return
        val packet = versioned(JSONObject()
            .put("type", "call.incoming")
            .put("phone", phone)
            .put("contactName", contactName?.takeIf { it.isNotBlank() } ?: phone)
            .put("date", BridgeProtocol.dateSinceReference(System.currentTimeMillis())))
        if (!simID.isNullOrBlank()) packet.put("simID", simID)
        try { appExecutor.execute { sendAppMessage(packet) } } catch (_: Exception) { }
    }

    fun sendCallState(detail: String) {
        if (!authenticated) return
        val packet = versioned(JSONObject().put("type", "call.state").put("detail", detail))
        try { appExecutor.execute { sendAppMessage(packet) } } catch (_: Exception) { }
    }

    fun sendCallLogged(call: JSONObject) {
        if (!authenticated) return
        val packet = versioned(JSONObject(call.toString()).put("type", "call.logged"))
        try { appExecutor.execute { sendAppMessage(packet) } } catch (_: Exception) { }
    }

    private fun versioned(packet: JSONObject): JSONObject = packet.put("v", WifiPairingProtocol.VERSION)

    private fun dispatchAppMessage(message: JSONObject) {
        if (message.optInt("v") != WifiPairingProtocol.VERSION) return
        if (message.optString("type") !in APP_MESSAGE_TYPES) return
        try {
            appExecutor.execute {
                try {
                    handleAppMessage(message)
                } catch (error: Exception) {
                    val response = versioned(JSONObject()
                        .put("type", "error")
                        .put("detail", error.localizedMessage ?: "The Android companion could not complete the Wi-Fi request"))
                    val messageID = message.optString("messageID")
                    if (messageID.isNotBlank()) response.put("messageID", messageID)
                    sendAppMessage(response)
                }
            }
        } catch (_: Exception) { }
    }

    private fun handleAppFragment(message: JSONObject) {
        val id = message.optString("id")
        require(id.matches(Regex("[A-Za-z0-9_-]{8,64}"))) { "Invalid Wi-Fi message fragment id" }
        val count = message.optInt("count", -1)
        val index = message.optInt("index", -1)
        require(count in 1..4096 && index in 0 until count) { "Invalid Wi-Fi message fragment range" }
        val part = WifiPairingProtocol.decode(message.getString("data"))
        require(part.size <= APP_FRAGMENT_BYTES) { "Wi-Fi message fragment is too large" }
        var complete: JSONObject? = null
        synchronized(fragmentLock) {
            require(fragments.size < 16 || fragments.containsKey(id)) { "Too many incomplete Wi-Fi messages" }
            val buffer = fragments[id] ?: FragmentBuffer(count, arrayOfNulls(count)).also { fragments[id] = it }
            require(buffer.count == count && buffer.parts[index] == null) { "Replayed or mismatched Wi-Fi message fragment" }
            buffer.parts[index] = part
            buffer.received += 1
            if (buffer.received == count) {
                fragments.remove(id)
                val total = buffer.parts.sumOf { it?.size ?: 0 }
                require(total <= MAX_APP_MESSAGE_BYTES) { "Wi-Fi message is too large" }
                val raw = ByteArray(total)
                var offset = 0
                for (chunk in buffer.parts) {
                    val bytes = chunk ?: throw IllegalArgumentException("Missing Wi-Fi message fragment")
                    bytes.copyInto(raw, offset)
                    offset += bytes.size
                }
                val decoded = JSONObject(String(raw, Charsets.UTF_8))
                require(decoded.optInt("v") == WifiPairingProtocol.VERSION) { "Unsupported Wi-Fi app message version" }
                complete = decoded
            }
        }
        complete?.let(::dispatchAppMessage)
    }

    private fun handleAppMessage(message: JSONObject) {
        when (message.optString("type")) {
            "sync.request" -> {
                val sinceMillis = if (message.has("sinceMillis")) message.optLong("sinceMillis", 0L).takeIf { it > 0 } else null
                sendAppMessage(versioned(BridgeProtocol.syncPacket(context, sinceMillis)))
                val statuses = SmsRequestStore.recent(context)
                if (statuses.length() > 0) {
                    sendAppMessage(versioned(JSONObject().put("type", "sms.statuses").put("statuses", statuses)))
                }
            }
            "sms.send" -> sendSmsFromPwa(message)
            "call.request" -> placeCallFromPwa(message)
            "call.answer" -> answerCallFromPwa(message)
            "call.end" -> endCallFromPwa(message)
            "file.start" -> startIncomingWifiFile(message)
            "file.chunk" -> handleIncomingWifiFileChunk(message)
            "file.cancel" -> incomingFiles.remove(message.optString("fileID"))
        }
    }

    private fun sendAppMessage(message: JSONObject) {
        if (!authenticated || dataChannel?.state() != DataChannel.State.OPEN) return
        val raw = message.toString().toByteArray(Charsets.UTF_8)
        if (raw.size <= APP_FRAGMENT_BYTES) {
            sendSecure(message)
            return
        }
        val count = (raw.size + APP_FRAGMENT_BYTES - 1) / APP_FRAGMENT_BYTES
        require(count <= 4096) { "Wi-Fi message is too large" }
        val id = WifiPairingProtocol.encode(WifiPairingProtocol.randomBytes(12))
        for (index in 0 until count) {
            val start = index * APP_FRAGMENT_BYTES
            val end = minOf(raw.size, start + APP_FRAGMENT_BYTES)
            sendSecure(versioned(JSONObject()
                .put("type", "bridge.fragment")
                .put("id", id)
                .put("index", index)
                .put("count", count)
                .put("data", WifiPairingProtocol.encode(raw.copyOfRange(start, end)))))
        }
    }

    private fun sendSmsResult(
        messageID: String,
        status: String,
        detail: String? = null,
        simID: String? = null,
        phone: String? = null,
        text: String? = null,
        dateMillis: Long? = null
    ) {
        val packet = versioned(JSONObject()
            .put("type", "sms.result")
            .put("messageID", messageID)
            .put("status", status))
        if (!detail.isNullOrBlank()) packet.put("detail", detail)
        if (!simID.isNullOrBlank()) packet.put("simID", simID)
        if (!phone.isNullOrBlank()) packet.put("phone", phone)
        if (text != null) packet.put("text", text)
        if (dateMillis != null) packet.put("date", BridgeProtocol.dateSinceReference(dateMillis))
        sendAppMessage(packet)
    }

    private fun activeSubscriptionIds(): List<Int>? {
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val manager = context.getSystemService(android.telephony.SubscriptionManager::class.java) ?: return null
        return try {
            manager.activeSubscriptionInfoList.orEmpty().map { it.subscriptionId }
        } catch (_: Exception) {
            null
        }
    }

    private fun createSmsManager(subscriptionId: Int?): SmsManager {
        if (Build.VERSION.SDK_INT >= 31) {
            val base = context.getSystemService(SmsManager::class.java)
            return if (subscriptionId != null) base.createForSubscriptionId(subscriptionId) else base
        }
        @Suppress("DEPRECATION")
        return if (subscriptionId != null) SmsManager.getSmsManagerForSubscriptionId(subscriptionId) else SmsManager.getDefault()
    }

    private fun storedRecordDateMillis(record: JSONObject): Long? {
        if (!record.has("date")) return null
        val reference = record.optDouble("date", Double.NaN)
        if (!reference.isFinite()) return null
        return ((reference + 978307200.0) * 1000).toLong()
    }

    private fun sendSmsFromPwa(packet: JSONObject) {
        val phone = packet.optString("phone").trim()
        val text = packet.optString("text")
        val messageID = packet.optString("messageID").trim().ifBlank { "android-" + System.nanoTime().toString(36) }
        fun reject(detail: String) {
            SmsRequestStore.update(context, messageID, "rejected", detail = detail)
            sendSmsResult(messageID, "rejected", detail, phone = phone, text = text)
        }
        if (phone.isBlank() || text.isBlank()) {
            reject("Message text or recipient is missing")
            return
        }
        // A retry with the same message id is answered from the persisted ledger instead of
        // being handed to the radio again, so a lost acknowledgement never duplicates an SMS.
        val previous = SmsRequestStore.find(context, messageID)
        if (previous != null) {
            val status = previous.optString("status")
            val storedDate = storedRecordDateMillis(previous)
            val freshQueued = status == "queued" && storedDate != null && System.currentTimeMillis() - storedDate < 5 * 60 * 1000
            if (status == "sent" || freshQueued) {
                sendSmsResult(
                    messageID,
                    status,
                    previous.optString("detail").takeIf { it.isNotBlank() },
                    previous.optString("simID").takeIf { it.isNotBlank() },
                    phone = phone,
                    text = text,
                    dateMillis = storedDate
                )
                return
            }
        }
        if (context.checkSelfPermission(android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            reject("SMS permission is not granted on Android")
            return
        }
        if (!context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)) {
            reject("This Android device does not support SMS")
            return
        }
        // The Settings tab's default SIM applies when the packet names none.
        val requestedSim = packet.optString("simID").trim().ifBlank { SyncSettings.defaultSim(context) }
        val activeSubscriptions = activeSubscriptionIds()
        var resolvedSubscriptionId: Int? = null
        if (requestedSim.isNotBlank()) {
            val parsed = requestedSim.toIntOrNull()
            if (parsed == null) {
                reject("The selected SIM is not valid")
                return
            }
            if (activeSubscriptions == null) {
                reject("SIM permission is not granted on Android")
                return
            }
            if (parsed !in activeSubscriptions) {
                reject("The selected SIM is not active on Android")
                return
            }
            resolvedSubscriptionId = parsed
        } else if (activeSubscriptions != null) {
            when {
                activeSubscriptions.isEmpty() -> {
                    reject("No SIM card is available for SMS on Android")
                    return
                }
                activeSubscriptions.size == 1 -> resolvedSubscriptionId = activeSubscriptions.first()
                else -> {
                    reject("Choose a SIM for this message; Android has more than one SIM")
                    return
                }
            }
        }
        try {
            val manager = createSmsManager(resolvedSubscriptionId)
            SmsRequestStore.update(context, messageID, "queued", resolvedSubscriptionId?.toString(), System.currentTimeMillis())
            sendSmsResult(
                messageID,
                "queued",
                simID = resolvedSubscriptionId?.toString(),
                phone = phone,
                text = text,
                dateMillis = System.currentTimeMillis()
            )
            val callbackIntent = Intent(context, SmsSentReceiver::class.java)
                .setAction(SmsSentReceiver.ACTION_SENT)
                .putExtra("phone", phone)
                .putExtra("text", text)
                .putExtra("messageID", messageID)
            if (resolvedSubscriptionId != null) callbackIntent.putExtra("simID", resolvedSubscriptionId.toString())
            val callback = PendingIntent.getBroadcast(
                context,
                (System.nanoTime() and 0x7fffffff).toInt(),
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.sendTextMessage(phone, null, text, callback, null)
        } catch (error: Exception) {
            val detail = error.localizedMessage ?: "Could not send SMS"
            SmsRequestStore.update(context, messageID, "failed", resolvedSubscriptionId?.toString(), System.currentTimeMillis(), detail)
            sendSmsResult(messageID, "failed", detail, simID = resolvedSubscriptionId?.toString(), phone = phone, text = text)
        }
    }

    private fun callErrorResponse(packet: JSONObject, detail: String) {
        val response = versioned(JSONObject()
            .put("type", "error")
            .put("detail", detail)
            .put("action", packet.optString("type")))
        val requestID = packet.optString("requestID")
        if (requestID.isNotBlank()) response.put("requestID", requestID)
        sendAppMessage(response)
    }

    private fun placeCallFromPwa(packet: JSONObject) {
        val phone = packet.optString("phone").trim()
        val simId = packet.optString("simID")
        fun fail(detail: String) = callErrorResponse(packet, detail)
        if (phone.isBlank()) {
            fail("Call recipient is missing")
            return
        }
        if (context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            fail("Call permission is not granted on Android")
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val extras = Bundle()
            if (simId.isNotBlank()) {
                val accounts = try {
                    telecom.callCapablePhoneAccounts.orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
                var handle = accounts.firstOrNull { candidate ->
                    try {
                        candidate.id == simId || telecom.getPhoneAccount(candidate)?.accountHandle?.id == simId
                    } catch (_: SecurityException) {
                        candidate.id == simId
                    }
                }
                if (handle == null && accounts.size == 1) {
                    // The sync reports SubscriptionManager subscription IDs, which not every ROM uses
                    // as the Telecom phone-account ID. With a single SIM there is only one possible
                    // account, so honor the request when the ID really is an active subscription.
                    val subscriptionIds = try {
                        (context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? android.telephony.SubscriptionManager)
                            ?.activeSubscriptionInfoList?.map { it.subscriptionId.toString() }.orEmpty()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (simId in subscriptionIds) handle = accounts.first()
                }
                if (handle == null) {
                    fail("Android could not select that SIM for the call. Choose the default SIM or dial from Android.")
                    return
                }
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            telecom.placeCall(android.net.Uri.parse("tel:${android.net.Uri.encode(phone)}"), extras)
            // Register the call with the Bluetooth bridge so its phone-state receiver starts
            // the audio relay the moment the call connects; a PWA-dialed call would otherwise
            // never carry audio to the native iPhone app.
            try { BridgeService.current?.bridge?.setActiveCall(phone) } catch (_: Exception) { }
            val response = versioned(JSONObject()
                .put("type", "call.started")
                .put("phone", phone)
                .put("contactName", packet.optString("contactName", phone))
                .put("simID", simId)
                .put("date", BridgeProtocol.dateSinceReference(System.currentTimeMillis()))
                .put("detail", "Android dialer accepted the call request; the call state follows when Android reports it"))
            val requestID = packet.optString("requestID")
            if (requestID.isNotBlank()) response.put("requestID", requestID)
            sendAppMessage(response)
        } catch (error: Exception) {
            fail(error.localizedMessage ?: "Could not place call")
        }
    }

    private fun telephonyCallState(): Int? {
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        return try {
            (context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager)?.callState
        } catch (_: Exception) {
            null
        }
    }

    private fun sendCallControlResult(packet: JSONObject, action: String, detail: String) {
        val response = versioned(JSONObject()
            .put("type", "call.result")
            .put("action", action)
            .put("ok", true)
            .put("detail", detail))
        val requestID = packet.optString("requestID")
        if (requestID.isNotBlank()) response.put("requestID", requestID)
        sendAppMessage(response)
    }

    private fun answerCallFromPwa(packet: JSONObject) {
        fun fail(detail: String) = callErrorResponse(packet, detail)
        if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            fail("Answering a call needs the phone-call permission on Android")
            return
        }
        val callState = telephonyCallState()
        if (callState == null) {
            fail("Android could not verify the ringing call: phone-state permission is not granted")
            return
        }
        if (callState != android.telephony.TelephonyManager.CALL_STATE_RINGING) {
            fail("Android is not ringing right now")
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            sendCallControlResult(packet, "answer", "Android is answering the ringing call")
        } catch (error: Exception) {
            fail(error.localizedMessage ?: "Could not answer the call")
        }
    }

    private fun endCallFromPwa(packet: JSONObject) {
        fun fail(detail: String) = callErrorResponse(packet, detail)
        if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            fail("Ending a call needs the phone-call permission on Android")
            return
        }
        val callState = telephonyCallState()
        if (callState == null) {
            fail("Android could not verify the active call: phone-state permission is not granted")
            return
        }
        if (callState == android.telephony.TelephonyManager.CALL_STATE_IDLE) {
            fail("There is no active call on Android")
            return
        }
        try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val ended = telecom.endCall()
            if (!ended) {
                fail("Android could not end the current call")
                return
            }
            sendCallControlResult(packet, "end", "Android is ending the call")
        } catch (error: Exception) {
            fail(error.localizedMessage ?: "Could not end the call")
        }
    }

    private fun startIncomingWifiFile(packet: JSONObject) {
        val id = packet.optString("fileID")
        if (!id.matches(Regex("[A-Za-z0-9-]{1,64}"))) {
            sendWifiFileError(id, "Invalid file transfer ID")
            return
        }
        if (incomingFiles.size >= 1 && id !in incomingFiles) {
            sendWifiFileError(id, "Another file transfer is already in progress")
            return
        }
        val receiver = try {
            IncomingFileTransfer.create(
                packet.optString("fileName"),
                packet.optString("fileMime"),
                packet.optInt("fileSize", 0),
                packet.optInt("fileChunkCount", 0),
                packet.optString("fileHash")
            )
        } catch (error: Exception) {
            incomingFiles.remove(id)
            sendWifiFileError(id, error.localizedMessage ?: "Invalid file transfer metadata")
            return
        }
        incomingFiles[id] = receiver
        service.updateStatus("Receiving ${receiver.name} over Wi-Fi…")
    }

    private fun handleIncomingWifiFileChunk(packet: JSONObject) {
        val id = packet.optString("fileID")
        val index = packet.optInt("fileIndex", -1)
        val chunkBase64 = packet.optString("fileChunk")
        if (id.isBlank() || index < 0 || chunkBase64.isBlank()) {
            if (id.isNotBlank()) {
                incomingFiles.remove(id)
                sendWifiFileError(id, "Invalid file chunk metadata")
            }
            return
        }
        val receiver = incomingFiles[id] ?: run {
            sendWifiFileError(id, "Transfer was not started")
            return
        }
        val bytes = try { WireBase64.decode(chunkBase64) } catch (_: Exception) { null }
        if (bytes == null || !receiver.append(index, bytes)) {
            incomingFiles.remove(id)
            sendWifiFileError(id, "Corrupted, duplicate, out-of-order, or incorrectly sized file chunk")
            return
        }
        sendAppMessage(versioned(JSONObject().put("type", "file.ack").put("fileID", id).put("fileIndex", index)))
        if (receiver.isComplete()) {
            try {
                val directory = context.getExternalFilesDir("Received") ?: context.filesDir
                val saved = receiver.save(directory)
                incomingFiles.remove(id)
                sendAppMessage(versioned(JSONObject().put("type", "file.received").put("fileID", id).put("fileName", saved)))
                service.updateStatus("File saved: $saved")
            } catch (error: Exception) {
                incomingFiles.remove(id)
                sendWifiFileError(id, error.localizedMessage ?: "Could not safely save the received file")
            }
        }
    }

    private fun sendWifiFileError(id: String, detail: String) {
        val packet = versioned(JSONObject().put("type", "file.error").put("detail", detail))
        if (id.isNotBlank()) packet.put("fileID", id)
        sendAppMessage(packet)
    }

    private fun deriveDirections(root: ByteArray): DirectionKeys = DirectionKeys(
        WifiPairingProtocol.hmac(root, "client-to-android".toByteArray(Charsets.UTF_8)),
        WifiPairingProtocol.hmac(root, "android-to-client".toByteArray(Charsets.UTF_8))
    )

    private fun startHeartbeat() {
        heartbeatTask?.let(handler::removeCallbacks)
        val task = object : Runnable {
            override fun run() {
                if (!authenticated) return
                if (System.currentTimeMillis() - lastAuthenticatedPacket > 30_000) {
                    fail("Wi-Fi heartbeat timed out")
                    return
                }
                sendSecure(JSONObject().put("v", WifiPairingProtocol.VERSION).put("type", "heartbeat").put("nonce", WifiPairingProtocol.encode(WifiPairingProtocol.randomBytes(12))))
                handler.postDelayed(this, 10_000)
            }
        }
        heartbeatTask = task
        handler.postDelayed(task, 10_000)
    }

    @Synchronized
    private fun sendSecure(message: JSONObject) {
        val current = offerContext ?: return
        val keys = directionKeys ?: return
        val channel = dataChannel ?: return
        if (!authenticated || channel.state() != DataChannel.State.OPEN) return
        try {
            val sequence = ++sentSequence
            val nonce = WifiPairingProtocol.randomBytes(12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.androidToClient, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad(current.pairingId, "android-to-client", sequence))
            val encrypted = cipher.doFinal(message.toString().toByteArray(Charsets.UTF_8))
            sendJson(JSONObject()
                .put("v", WifiPairingProtocol.VERSION)
                .put("type", "secure")
                .put("seq", sequence)
                .put("iv", WifiPairingProtocol.encode(nonce))
                .put("data", WifiPairingProtocol.encode(encrypted)))
        } catch (_: Exception) {
            fail("Could not encrypt the Wi-Fi packet")
        }
    }

    private fun aad(pairingId: String, direction: String, sequence: Long): ByteArray =
        // Must byte-for-byte match the iPhone PWA's AAD ("PhoneBridge.WebRTC.v1|…"), which also
        // matches the signed-signaling protocol string. A mismatch makes the first sealed packet
        // fail AES-GCM right after authentication and drops the fresh link.
        "PhoneBridge.WebRTC.v1|$pairingId|$direction|$sequence".toByteArray(Charsets.UTF_8)

    private fun sendJson(packet: JSONObject) {
        val channel = dataChannel ?: return
        if (channel.state() != DataChannel.State.OPEN) return
        val bytes = packet.toString().toByteArray(Charsets.UTF_8)
        channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
    }

    private fun revokedKeys(): Set<String> {
        val array = try { JSONArray(preferences.getString("revokedClientKeys", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
    }

    private fun addRevokedKey(key: String) {
        if (key.isBlank()) return
        val values = (revokedKeys() + key).distinct().takeLast(32)
        preferences.edit().putString("revokedClientKeys", JSONArray(values).toString()).apply()
    }

    @Synchronized
    private fun fail(message: String) {
        activePairing()?.let(::deleteRoom)
        pollingToken = null
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        service.updateWifiStatus(message, false)
    }

    @Synchronized
    private fun closePeer(clearStatus: Boolean) {
        heartbeatTask?.let(handler::removeCallbacks)
        heartbeatTask = null
        gatheringTimeout?.let(handler::removeCallbacks)
        gatheringTimeout = null
        authenticationTimeout?.let(handler::removeCallbacks)
        authenticationTimeout = null
        dataChannel?.unregisterObserver()
        dataChannel?.close()
        dataChannel?.dispose()
        dataChannel = null
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null
        offerContext = null
        directionKeys = null
        clientNonce = null
        androidNonce = null
        pendingAnswer = false
        authenticated = false
        sentSequence = 0
        receivedSequence = 0
        localCandidateAddresses = emptyList()
        synchronized(fragmentLock) { fragments.clear() }
        incomingFiles.clear()
        if (clearStatus) service.updateWifiStatus("Secure Wi-Fi link disconnected", false)
    }
}
