package com.secondphonebridge.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyPair
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class WifiPairingPreview(
    val deviceName: String,
    val fingerprint: String,
    val isTrusted: Boolean
)

internal object WifiPairingProtocol {
    const val VERSION = 1
    const val PAIRING_TTL_MS = 10 * 60 * 1000L
    const val SIGNAL_TTL_MS = 2 * 60 * 1000L
    private const val PROTOCOL = "PhoneBridge.WebRTC.v1"

    fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    fun decode(value: String): ByteArray = Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)

    fun pairingQr(identity: BridgeProtocol.Identity, token: String, expiresAt: Long): String = JSONObject()
        .put("v", VERSION)
        .put("kind", "spb-wifi-pair")
        .put("pairingId", identity.pairingId)
        .put("deviceName", identity.displayName)
        .put("androidKey", encode(BridgeProtocol.rawPublicKey(identity.keyPair.public)))
        .put("token", token)
        .put("expiresAt", expiresAt)
        .toString()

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
        val prk = hmac(token, sharedSecret)
        return hmac(prk, "SecondPhoneBridge.WebRTC.v1|$pairingId".toByteArray(Charsets.UTF_8) + byteArrayOf(1)).copyOf(32)
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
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

internal class WifiPeerEndpoint(
    private val service: BridgeService,
    private val identity: BridgeProtocol.Identity
) {
    private companion object {
        /// PeerConnectionFactory.initialize() may only run once per process.
        @Volatile private var globalsReady = false
    }

    private data class PairingToken(val value: String, val expiresAt: Long)
    private data class OfferContext(
        val pairingId: String,
        val token: String,
        val expiresAt: Long,
        val clientKey: String,
        val clientAgreeKey: String,
        val clientName: String,
        val rootKey: ByteArray,
        val revocations: List<String>
    )
    private data class DirectionKeys(val clientToAndroid: ByteArray, val androidToClient: ByteArray)

    private val context: Context = service.applicationContext
    private val preferences = context.getSharedPreferences("bridge.wifi", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var pendingPairing: PairingToken? = null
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
    private var pendingAnswer = false

    @Synchronized
    fun startPairing(): String {
        closePeer(clearStatus = false)
        val token = WifiPairingProtocol.encode(WifiPairingProtocol.randomBytes(32))
        val expiresAt = System.currentTimeMillis() + WifiPairingProtocol.PAIRING_TTL_MS
        pendingPairing = PairingToken(token, expiresAt)
        val qr = WifiPairingProtocol.pairingQr(identity, token, expiresAt)
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = Runnable {
            if (pendingPairing?.value == token) {
                pendingPairing = null
                service.updateWifiStatus("Wi-Fi pairing QR expired — create a new one", false)
            }
        }.also { handler.postDelayed(it, WifiPairingProtocol.PAIRING_TTL_MS) }
        service.updateWifiStatus("One-time Wi-Fi pairing QR ready", false, qr)
        return qr
    }

    @Synchronized
    fun inspectOffer(signal: String): WifiPairingPreview {
        val offer = WifiPairingProtocol.decodeSignal(signal)
        validateOffer(offer)
        val clientKey = offer.getString("clientKey")
        val clientAgreeKey = offer.getString("clientAgreeKey")
        val trusted = preferences.getString("clientKey", null) == clientKey &&
            preferences.getString("clientAgreeKey", null) == clientAgreeKey
        val revoked = revokedKeys()
        require(!revoked.contains(clientKey)) { "This iPhone identity was revoked on Android" }
        val fingerprint = WifiPairingProtocol.encode(MessageDigest.getInstance("SHA-256").digest(WifiPairingProtocol.decode(clientKey)).copyOf(6))
            .uppercase()
        return WifiPairingPreview(offer.optString("clientName", "iPhone"), fingerprint, trusted)
    }

    @Synchronized
    fun acceptOffer(signal: String, approvedByUser: Boolean) {
        val offer = WifiPairingProtocol.decodeSignal(signal)
        val preview = inspectOffer(signal)
        require(preview.isTrusted || approvedByUser) { "Approve this new iPhone on Android before pairing" }
        val token = pendingPairing ?: throw IllegalStateException("Create a new one-time Android QR first")
        val root = WifiPairingProtocol.deriveRoot(identity, WifiPairingProtocol.decode(offer.getString("clientAgreeKey")), WifiPairingProtocol.decode(token.value), identity.pairingId)
        val revocationsJson = offer.optJSONArray("revocations") ?: JSONArray()
        val revocations = (0 until revocationsJson.length()).mapNotNull { revocationsJson.optString(it).takeIf(String::isNotBlank) }
        offerContext = OfferContext(
            identity.pairingId,
            token.value,
            token.expiresAt,
            offer.getString("clientKey"),
            offer.getString("clientAgreeKey"),
            offer.optString("clientName", "iPhone"),
            root,
            revocations
        )
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        preferences.edit().putBoolean("approvalForCurrentOffer", preview.isTrusted || approvedByUser).apply()
        // closePeer clears transient authentication state; restore the offer accepted above.
        offerContext = OfferContext(
            identity.pairingId,
            token.value,
            token.expiresAt,
            offer.getString("clientKey"),
            offer.getString("clientAgreeKey"),
            offer.optString("clientName", "iPhone"),
            root,
            revocations
        )
        pendingAnswer = true
        service.updateWifiStatus("Preparing a signed Wi-Fi answer QR…", false)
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
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        service.updateWifiStatus("Wi-Fi pairing cancelled", false)
    }

    @Synchronized
    fun disconnect() {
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
        pendingPairingTimeout?.let(handler::removeCallbacks)
        pendingPairingTimeout = null
        pendingPairing = null
        closePeer(clearStatus = false)
        factory?.dispose()
        factory = null
    }

    private fun createPeerConnection(): PeerConnection {
        val peerFactory = factory ?: run {
            // initialize() is process-wide and must run exactly once; the service can be restarted
            // after stop() disposed the previous factory, and a second call is not allowed.
            if (!globalsReady) {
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
                    handler.post { if (peerConnection != null) fail("Direct Wi-Fi connection was lost") }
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
                if (state == PeerConnection.IceGatheringState.COMPLETE && pendingAnswer) handler.post { publishAnswerQr() }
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

    private fun publishAnswerQr() {
        if (!pendingAnswer) return
        val current = offerContext ?: return
        val sdp = peerConnection?.localDescription?.description ?: run {
            fail("Android did not produce a local WebRTC answer")
            return
        }
        gatheringTimeout?.let(handler::removeCallbacks)
        gatheringTimeout = null
        val androidKey = WifiPairingProtocol.encode(BridgeProtocol.rawPublicKey(identity.keyPair.public))
        val answerExpires = minOf(current.expiresAt, System.currentTimeMillis() + WifiPairingProtocol.SIGNAL_TTL_MS)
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
        val qr = WifiPairingProtocol.encodeAnswer(answer)
        pendingAnswer = false
        service.updateWifiStatus("Scan the Android answer QR with the iPhone", false, qr)
        authenticationTimeout?.let(handler::removeCallbacks)
        authenticationTimeout = Runnable { if (!authenticated) fail("Wi-Fi authentication timed out") }
            .also { handler.postDelayed(it, 90_000) }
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
                } catch (_: Exception) {
                    handler.post { fail("Could not authenticate the Wi-Fi peer") }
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
        }
    }

    private fun handleAuthInit(packet: JSONObject) {
        val current = offerContext ?: throw IllegalStateException("The pairing token is no longer active")
        require(packet.optString("pairingId") == current.pairingId && packet.optString("token") == current.token)
        require(packet.optString("clientKey") == current.clientKey && packet.optString("clientAgreeKey") == current.clientAgreeKey)
        require(current.expiresAt > System.currentTimeMillis()) { "The one-time pairing token expired" }
        val existingKey = preferences.getString("clientKey", null)
        val trusted = existingKey == current.clientKey && preferences.getString("clientAgreeKey", null) == current.clientAgreeKey
        require(trusted || preferences.getBoolean("approvalForCurrentOffer", false))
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
        current.revocations.forEach(::addRevokedKey)
        preferences.edit()
            .putString("clientKey", current.clientKey)
            .putString("clientAgreeKey", current.clientAgreeKey)
            .putString("clientName", current.clientName)
            .remove("approvalForCurrentOffer")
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
        service.updateWifiStatus("Secure Wi-Fi connection authenticated", true)
        startHeartbeat()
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
        "SecondPhoneBridge.WebRTC.v1|$pairingId|$direction|$sequence".toByteArray(Charsets.UTF_8)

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
        if (clearStatus) service.updateWifiStatus("Secure Wi-Fi link disconnected", false)
    }
}
