package com.secondphonebridge.companion

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Relays live cellular call audio to the paired iPhone.
 *
 * The two directions are measured separately, because Android treats them differently:
 *  - **Downlink** (the caller's voice, Android → iPhone): Android only lets an app read another
 *    app's cellular call when the device permits it, so the capability is probed once, on a
 *    worker thread, instead of being assumed. A device that opens a call-downlink capture is
 *    [Capability.DOWNLINK_ONLY]; everything else is [Capability.UNSUPPORTED].
 *  - **Uplink** (the iPhone microphone, iPhone → Android call): an ordinary, unrooted build can
 *    play into the voice-communication stream during a call, but a generic AudioTrack playing
 *    locally is *not* proof that the ROM routes it into the cellular call. The uplink therefore
 *    counts as available only after a real device-level test — a tone played into an active
 *    call that the other side confirms hearing — succeeds. Until then the iPhone is told to
 *    keep the conversation on this phone.
 *
 * Frames are 8 kHz mono G.711 µ-law, 160 bytes per 20 ms, the format the iPhone decodes.
 */
class CallAudioBridge(
    private val context: Context,
    private val emit: (JSONObject) -> Unit
) {
    enum class Capability(val wire: String) {
        UNKNOWN("unknown"),
        DOWNLINK_ONLY("downlinkOnly"),
        UNSUPPORTED("unsupported")
    }

    /** Whether playing the iPhone microphone into a real call was actually verified here. */
    enum class UplinkCapability(val wire: String) {
        UNVERIFIED("unverified"),
        CONFIRMED("confirmed"),
        REJECTED("rejected")
    }

    /**
     * How call audio actually reaches the iPhone, decided by the in-call gateway probe:
     *  - [DIGITAL_TWO_WAY]: a privileged build captures the cellular downlink and the user
     *    confirmed the digital uplink works;
     *  - [LISTEN_ONLY]: only the downlink capture works; talking stays on this phone;
     *  - [ACOUSTIC]: the no-root two-way bridge — speakerphone goes on, the phone's own
     *    microphone hears the caller through the speaker (downlink) and the iPhone
     *    microphone is played out loud into the room (uplink). Proven by a closed loop:
     *    the probe plays a tone and only believes the mode when the microphone capture
     *    hears that same tone through the speaker;
     *  - [NONE]: no route works; the call stays on this phone.
     */
    enum class GatewayMode(val wire: String) {
        UNKNOWN("unknown"),
        DIGITAL_TWO_WAY("digitalTwoWay"),
        LISTEN_ONLY("listenOnly"),
        ACOUSTIC("acoustic"),
        NONE("none")
    }

    private val sampleRate = 8000
    private val frameSamples = 160
    private val uplinkPreferences = context.getSharedPreferences("bridge.audio", Context.MODE_PRIVATE)
    private val audioManager get() = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
    private var speakerWasOnBeforeAcoustic = false

    /// Four 20 ms frames per packet keeps the packets small enough for one encrypted Bluetooth
    /// notification at the default 23-byte MTU while still being sent 20 times a second.
    private val framesPerPacket = 4

    private var record: AudioRecord? = null
    @Volatile private var captureSource = 0
    private val capturing = AtomicBoolean(false)
    private val probing = AtomicBoolean(false)
    /** Monotonic frame-batch counter so the iPhone can drop stale or replayed audio. */
    private val sequence = java.util.concurrent.atomic.AtomicLong()

    private var uplinkTrack: AudioTrack? = null
    private var uplinkUnavailable = false
    @Volatile private var capability = Capability.UNKNOWN
    private val probeLock = Any()
    private val pendingProbeCallbacks = mutableListOf<(Capability) -> Unit>()

    fun currentCapability(): Capability = capability

    /** The device-tested gateway mode (acoustic bridge, listen-only, none, …). */
    fun currentGatewayMode(): GatewayMode {
        val stored = uplinkPreferences.getString("gatewayMode", GatewayMode.UNKNOWN.wire)
        return GatewayMode.values().firstOrNull { it.wire == stored } ?: GatewayMode.UNKNOWN
    }

    private fun storeGatewayMode(value: GatewayMode) {
        uplinkPreferences.edit().putString("gatewayMode", value.wire).apply()
    }

    /** Speakerphone carries the acoustic bridge; saved state is restored after the call. */
    private fun enableAcousticSpeaker() {
        val manager = audioManager ?: return
        speakerWasOnBeforeAcoustic = manager.isSpeakerphoneOn
        try { manager.isSpeakerphoneOn = true } catch (_: Exception) { }
    }

    private fun restoreAcousticSpeaker() {
        if (speakerWasOnBeforeAcoustic) {
            speakerWasOnBeforeAcoustic = false
            return
        }
        try { audioManager?.isSpeakerphoneOn = false } catch (_: Exception) { }
        speakerWasOnBeforeAcoustic = false
    }

    /** The stored, device-verified uplink result for this phone. */
    fun currentUplinkCapability(): UplinkCapability {
        val stored = uplinkPreferences.getString("uplinkCapability", UplinkCapability.UNVERIFIED.wire)
        return UplinkCapability.values().firstOrNull { it.wire == stored } ?: UplinkCapability.UNVERIFIED
    }

    private fun storeUplinkCapability(value: UplinkCapability) {
        uplinkPreferences.edit().putString("uplinkCapability", value.wire).apply()
    }

    /** Probes the device once, safely fan-outs the result, and can be requested from the UI thread. */
    fun probe(force: Boolean = false, onResult: ((Capability) -> Unit)? = null) {
        var shouldStartProbe = false
        var knownCapability: Capability? = null
        synchronized(probeLock) {
            if (force && !probing.get() && !capturing.get()) {
                capability = Capability.UNKNOWN
                captureSource = 0
            }
            if (capability != Capability.UNKNOWN) {
                knownCapability = capability
            } else {
                if (onResult != null) pendingProbeCallbacks.add(onResult)
                shouldStartProbe = probing.compareAndSet(false, true)
            }
        }
        if (knownCapability != null) {
            onResult?.invoke(knownCapability!!)
            return
        }
        if (!shouldStartProbe) return
        thread(name = "spb-call-audio-probe", isDaemon = true) {
            val source = findCaptureSource()
            // Only the downlink capture is probed here. Holding CAPTURE_AUDIO_OUTPUT says
            // nothing about whether playback reaches the cellular uplink, so it is never
            // treated as a capability on its own; the uplink needs the tone test.
            val result = if (source == 0) Capability.UNSUPPORTED else Capability.DOWNLINK_ONLY
            captureSource = source
            val callbacks = synchronized(probeLock) {
                capability = result
                probing.set(false)
                pendingProbeCallbacks.toList().also { pendingProbeCallbacks.clear() }
            }
            emit(statusPacket())
            callbacks.forEach { callback -> callback(result) }
        }
    }

    fun statusPacket(): JSONObject = JSONObject()
        .put("type", "call.audio_status")
        .put("audioCapability", capability.wire)
        // The closed acoustic loop is itself the uplink proof: a measured bridge overrides
        // any stale rejection from an older tone test.
        .put("uplinkCapability", if (currentGatewayMode() == GatewayMode.ACOUSTIC) UplinkCapability.CONFIRMED.wire else currentUplinkCapability().wire)
        .put("gatewayMode", currentGatewayMode().wire)
        .put("detail", diagnostic())

    /**
     * Starts streaming the call to the iPhone while the cellular call is up. Capturing runs on
     * its own thread, so call handling is never blocked.
     */
    fun start(callActive: () -> Boolean) {
        if (capturing.getAndSet(true)) return
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            capturing.set(false)
            capability = Capability.UNSUPPORTED
            emit(statusPacket())
            return
        }
        thread(name = "spb-call-audio", isDaemon = true) {
            val mode = currentGatewayMode()
            if (mode == GatewayMode.ACOUSTIC) {
                // The acoustic bridge streams through the speakerphone: the downlink comes
                // from the digital source when this phone proved one, otherwise from the
                // phone's own mic hearing the caller through the speaker. The uplink is the
                // iPhone microphone played out loud. No privileged permission is needed.
                enableAcousticSpeaker()
                if (captureSource == 0) captureSource = MediaRecorder.AudioSource.MIC
                capability = Capability.DOWNLINK_ONLY
            } else if (captureSource == 0) {
                captureSource = findCaptureSource()
                capability = if (captureSource == 0) Capability.UNSUPPORTED else Capability.DOWNLINK_ONLY
            }
            val recorder = openRecorder()
            if (recorder == null) {
                capturing.set(false)
                emit(statusPacket())
                return@thread
            }
            if (!capturing.get()) {
                // The call ended while the recorder was opening.
                releaseRecorder(recorder)
                return@thread
            }
            record = recorder
            emit(statusPacket())
            captureLoop(recorder, callActive)
            record = null
            releaseRecorder(recorder)
        }
    }

    fun stop() {
        if (!capturing.getAndSet(false)) return
        // The capture thread owns the recorder and releases it once its blocking read returns.
        try {
            record?.stop()
        } catch (_: Exception) {
        }
        stopUplink()
        restoreAcousticSpeaker()
        emit(statusPacket().put("detail", "ended"))
    }

    /**
     * Plays a microphone frame from the iPhone into the call — but only when a real device test
     * confirmed that this ROM actually routes voice-communication playback into the cellular
     * call. Until then, or after a failed test, the iPhone is told to keep talking on Android.
     */
    fun playUplink(encoded: String) {
        if (currentUplinkCapability() != UplinkCapability.CONFIRMED && currentGatewayMode() != GatewayMode.ACOUSTIC) {
            if (!uplinkUnavailable) {
                uplinkUnavailable = true
                emit(JSONObject()
                    .put("type", "call.audio_status")
                    .put("audioCapability", capability.wire)
                    .put("uplinkCapability", currentUplinkCapability().wire)
                    .put("detail", uplinkDiagnostic()))
            }
            return
        }
        val samples = BridgeProtocol.mulawDecode(WireBase64.decode(encoded))
        val track = uplinkTrack ?: openUplinkTrack()?.also { uplinkTrack = it } ?: return
        try {
            track.write(samples, 0, samples.size)
        } catch (_: Exception) {
            stopUplink()
        }
    }

    /**
     * The device-level uplink test. Plays a short tone into the voice-communication stream
     * during a real, active call; whether the other side actually heard it is decided by the
     * user in [recordUplinkResult]. No privileged permission and no root are involved.
     */
    fun runUplinkToneTest(callActive: () -> Boolean, onDone: (Boolean) -> Unit) {
        if (context.checkSelfPermission(android.Manifest.permission.MODIFY_AUDIO_SETTINGS) != PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onDone(false)
            return
        }
        thread(name = "spb-uplink-tone-test", isDaemon = true) {
            if (!callActive()) {
                onDone(false)
                return@thread
            }
            val track = openUplinkTrack()
            if (track == null) {
                onDone(false)
                return@thread
            }
            try {
                // Two seconds of 440 Hz at the relayed sample rate, loud enough to hear.
                val toneSamples = ShortArray(sampleRate * 2)
                for (index in toneSamples.indices) {
                    val angle = 2.0 * Math.PI * 440.0 * index / sampleRate
                    toneSamples[index] = (Math.sin(angle) * 9000).toInt().toShort()
                }
                track.write(toneSamples, 0, toneSamples.size)
                onDone(true)
            } catch (_: Exception) {
                onDone(false)
            } finally {
                stopUplinkTrack(track)
            }
        }
    }

    /** Stores what the device test proved and reports it to the paired iPhone immediately. */
    fun recordUplinkResult(confirmed: Boolean) {
        storeUplinkCapability(if (confirmed) UplinkCapability.CONFIRMED else UplinkCapability.REJECTED)
        uplinkUnavailable = false
        emit(statusPacket())
    }

    /**
     * The in-call gateway probe: runs only during a real, connected call, decides the gateway
     * mode from measurements instead of assumptions, caches it per device and reports it.
     *  1. digital downlink: does the cellular call feed a capture source on this build?
     *  2. acoustic loop: with the speakerphone on, play a tone out loud and only accept the
     *     acoustic bridge when the microphone capture hears that same tone through the air.
     */
    fun probeGateway(callActive: () -> Boolean, onResult: (GatewayMode) -> Unit) {
        thread(name = "spb-gateway-probe", isDaemon = true) {
            if (!callActive()) {
                onResult(currentGatewayMode())
                emit(statusPacket().put("detail", "The gateway probe needs a real, connected call"))
                return@thread
            }
            val digital = digitalDownlinkWorks()
            // The acoustic loop is always measured, even when the digital downlink works:
            // playing the iPhone microphone out loud through the speakerphone needs no
            // privileged permission and gives the two-way bridge on an unrooted phone.
            enableAcousticSpeaker()
            val loop = acousticLoopWorks()
            val uplink = currentUplinkCapability()
            val mode = when {
                loop -> GatewayMode.ACOUSTIC
                digital && uplink == UplinkCapability.CONFIRMED -> GatewayMode.DIGITAL_TWO_WAY
                digital -> GatewayMode.LISTEN_ONLY
                else -> GatewayMode.NONE
            }
            if (mode != GatewayMode.ACOUSTIC) restoreAcousticSpeaker()
            storeGatewayMode(mode)
            if (mode == GatewayMode.ACOUSTIC || mode == GatewayMode.DIGITAL_TWO_WAY) capability = Capability.DOWNLINK_ONLY
            if (mode == GatewayMode.NONE) capability = Capability.UNSUPPORTED
            emit(statusPacket())
            onResult(mode)
        }
    }

    /** Opens the call-downlink source during a live call and requires real, non-silent audio. */
    private fun digitalDownlinkWorks(): Boolean {
        val source = findCaptureSource()
        captureSource = source
        if (source == 0) return false
        val recorder = try { newRecorder(source, maxOf(AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), frameSamples * 8)) } catch (_: Exception) { return false }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) { recorder.release(); return false }
        return try {
            recorder.startRecording()
            val window = ShortArray(frameSamples * 5)
            var peak = 0
            var total = 0
            while (total < 10) {
                val read = try { recorder.read(window, 0, window.size) } catch (_: Exception) { -1 }
                if (read <= 0) break
                for (i in 0 until read) { val v = Math.abs(window[i].toInt()); if (v > peak) peak = v }
                total += 1
            }
            // An unprivileged build gets silence on the call source; a real downlink carries voice.
            peak > 600
        } catch (_: Exception) {
            false
        } finally {
            releaseRecorder(recorder)
        }
    }

    /**
     * The closed loop: speaker plays a tone, the microphone is captured at the same time, and
     * a Goertzel check decides whether the capture actually hears that tone through the air.
     * No privileged permission and no root are involved — this is the acoustic bridge proof.
     */
    private fun acousticLoopWorks(): Boolean {
        val minimum = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val recorder = try { newRecorder(MediaRecorder.AudioSource.MIC, maxOf(minimum, frameSamples * 8)) } catch (_: Exception) { return false }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) { recorder.release(); return false }
        val track = openUplinkTrack()
        if (track == null) { recorder.release(); return false }
        var detected = false
        try {
            recorder.startRecording()
            val tone = ShortArray(sampleRate)
            for (i in tone.indices) tone[i] = (Math.sin(2.0 * Math.PI * 880.0 * i / sampleRate) * 9000).toInt().toShort()
            val window = ShortArray(1600) // 200 ms of capture per Goertzel window
            val windowMillis = 1600_000L / sampleRate
            val deadline = System.currentTimeMillis() + 2500
            var wrote = 0
            while (System.currentTimeMillis() < deadline) {
                track.write(tone, 0, tone.size)
                val read = recorder.read(window, 0, window.size)
                if (read <= 0) continue
                if (goertzel(window, read, 880.0) > 8.0) { detected = true; break }
                // keep the capture thread fed while the tone keeps playing
                wrote += read
                if (wrote % 8000 == 0) window.size // pace to real time so the speaker keeps playing
                try { Thread.sleep(windowMillis) } catch (_: InterruptedException) { break }
            }
        } catch (_: Exception) {
        } finally {
            stopUplinkTrack(track)
            releaseRecorder(recorder)
        }
        return detected
    }

    /** Normalised power of one frequency in the window; air-carried tone scores far above room noise. */
    private fun goertzel(samples: ShortArray, count: Int, frequency: Double): Double {
        var coeff = 2.0 * Math.PI * frequency / sampleRate
        coeff = 2.0 * Math.cos(coeff)
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble() + coeff * s1 - s2
            s2 = s1
            s1 = s
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        val scale = count
        return Math.sqrt(Math.max(0.0, power)) / scale
    }

    private fun uplinkDiagnostic(): String = when {
        currentGatewayMode() == GatewayMode.ACOUSTIC -> "Your voice from the iPhone enters calls through the acoustic bridge"
        currentUplinkCapability() == UplinkCapability.CONFIRMED -> "Your voice from the iPhone can enter calls on this phone"
        currentUplinkCapability() == UplinkCapability.UNVERIFIED -> "Whether the iPhone microphone can enter calls is unknown here; talk on the Android phone"
        else -> "This phone does not put the iPhone microphone into the call; talk on the Android phone"
    }

    private fun captureLoop(recorder: AudioRecord, callActive: () -> Boolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val shorts = ShortArray(frameSamples)
        var batch = ByteArray(0)
        val batchSize = frameSamples * framesPerPacket
        while (capturing.get() && callActive()) {
            val read = try {
                recorder.read(shorts, 0, frameSamples)
            } catch (_: Exception) {
                -1
            }
            if (read < 0) break
            if (read == 0) continue
            batch += BridgeProtocol.mulawEncode(shorts, read)
            if (batch.size >= batchSize) {
                emit(JSONObject()
                    .put("type", "call.audio")
                    .put("audioSequence", sequence.incrementAndGet())
                    .put("audio", WireBase64.encode(batch)))
                batch = ByteArray(0)
            }
        }
        capturing.set(false)
        emit(statusPacket().put("detail", "ended"))
    }

    private fun openRecorder(): AudioRecord? {
        val minimum = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) {
            capability = Capability.UNSUPPORTED
            return null
        }
        val bufferSize = maxOf(minimum, frameSamples * 2 * framesPerPacket * 4)
        val recorder = try {
            newRecorder(captureSource, bufferSize)
        } catch (_: Exception) {
            capability = Capability.UNSUPPORTED
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            capability = Capability.UNSUPPORTED
            return null
        }
        return try {
            recorder.startRecording()
            recorder
        } catch (_: Exception) {
            recorder.release()
            capability = Capability.UNSUPPORTED
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(source: Int, bufferSize: Int): AudioRecord =
        AudioRecord(source, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize)

    private fun releaseRecorder(recorder: AudioRecord?) {
        if (recorder == null) return
        try {
            if (recorder.state == AudioRecord.STATE_INITIALIZED) recorder.stop()
        } catch (_: Exception) {
        } finally {
            recorder.release()
        }
    }

    private fun openUplinkTrack(): AudioTrack? {
        val minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return null
        return try {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minimum, frameSamples * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            track
        } catch (_: Exception) {
            null
        }
    }

    private fun stopUplink() {
        val track = uplinkTrack
        uplinkTrack = null
        stopUplinkTrack(track)
    }

    /** Flushes what is queued and releases the track immediately: nothing is played after this. */
    private fun stopUplinkTrack(track: AudioTrack?) {
        if (track == null) return
        try {
            track.flush()
        } catch (_: Exception) {
        } finally {
            try {
                track.stop()
            } catch (_: Exception) {
            } finally {
                track.release()
            }
        }
    }

    /** Opens a short capture on each call-audio source the platform offers and keeps the first that works. */
    private fun findCaptureSource(): Int {
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return 0
        val candidates = listOf(MediaRecorder.AudioSource.VOICE_DOWNLINK, MediaRecorder.AudioSource.VOICE_CALL)
        for (source in candidates) {
            val minimum = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return 0
            var recorder: AudioRecord? = null
            try {
                @Suppress("DEPRECATION")
                recorder = AudioRecord(source, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, frameSamples * 8))
                if (recorder.state != AudioRecord.STATE_INITIALIZED) continue
                recorder.startRecording()
                val probe = ShortArray(frameSamples)
                if (recorder.read(probe, 0, probe.size) > 0) return source
            } catch (_: Exception) {
            } finally {
                releaseRecorder(recorder)
            }
        }
        return 0
    }

    private fun diagnostic(): String {
        val gateway = when (currentGatewayMode()) {
            GatewayMode.ACOUSTIC -> "Two-way acoustic bridge (speakerphone)"
            GatewayMode.LISTEN_ONLY -> "Listen-only relay"
            GatewayMode.DIGITAL_TWO_WAY -> "Digital two-way relay"
            GatewayMode.NONE -> "No working route"
            GatewayMode.UNKNOWN -> "Gateway not measured yet"
        }
        return gateway + ". " + when (capability) {
            Capability.UNKNOWN -> "Checking how this phone can share call audio. " + uplinkDiagnostic()
            Capability.DOWNLINK_ONLY -> "You hear the caller on the iPhone. " + uplinkDiagnostic()
            Capability.UNSUPPORTED -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "This Android phone does not share cellular call audio with apps, so calls stay on the Android phone"
            } else {
                "This Android version does not share cellular call audio with apps"
            }
        }
    }
}