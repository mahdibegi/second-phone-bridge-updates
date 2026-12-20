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
import android.util.Base64
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Relays live cellular call audio to the paired iPhone.
 *
 * Android only lets an app read another app's cellular call when the device permits it, so the
 * capability is probed once, on a worker thread, instead of being assumed:
 *  - a device that opens a call downlink capture is [Capability.DOWNLINK_ONLY]: the caller is
 *    heard on the iPhone and talking stays on this phone;
 *  - a build that also holds CAPTURE_AUDIO_OUTPUT (system-signed only) is [Capability.TWO_WAY]:
 *    the iPhone microphone is played back into the call;
 *  - everything else is [Capability.UNSUPPORTED], and the iPhone says so instead of pretending.
 *
 * Frames are 8 kHz mono G.711 µ-law, 160 bytes per 20 ms, the format the iPhone decodes.
 */
class CallAudioBridge(
    private val context: Context,
    private val emit: (JSONObject) -> Unit
) {
    enum class Capability(val wire: String) {
        UNKNOWN("unknown"),
        TWO_WAY("twoWay"),
        DOWNLINK_ONLY("downlinkOnly"),
        UNSUPPORTED("unsupported")
    }

    private val sampleRate = 8000
    private val frameSamples = 160

    /// Four 20 ms frames per packet keeps the packets small enough for one encrypted Bluetooth
    /// notification at the default 23-byte MTU while still being sent 20 times a second.
    private val framesPerPacket = 4

    private var record: AudioRecord? = null
    @Volatile private var captureSource = 0
    private val capturing = AtomicBoolean(false)
    private val probing = AtomicBoolean(false)

    private var uplinkTrack: AudioTrack? = null
    private var uplinkUnavailable = false
    @Volatile private var capability = Capability.UNKNOWN
    private val probeLock = Any()
    private val pendingProbeCallbacks = mutableListOf<(Capability) -> Unit>()

    fun currentCapability(): Capability = capability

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
            val result = when {
                source == 0 -> Capability.UNSUPPORTED
                hasSystemAudioAccess() -> Capability.TWO_WAY
                else -> Capability.DOWNLINK_ONLY
            }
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
            if (captureSource == 0) {
                captureSource = findCaptureSource()
                capability = when {
                    captureSource == 0 -> Capability.UNSUPPORTED
                    hasSystemAudioAccess() -> Capability.TWO_WAY
                    else -> Capability.DOWNLINK_ONLY
                }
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
        emit(JSONObject()
            .put("type", "call.audio_status")
            .put("audioCapability", capability.wire)
            .put("detail", "ended"))
    }

    /** Plays a microphone frame from the iPhone into the call, when the device allows it. */
    fun playUplink(encoded: String) {
        if (capability != Capability.TWO_WAY) {
            if (!uplinkUnavailable) {
                uplinkUnavailable = true
                emit(JSONObject()
                    .put("type", "call.audio_status")
                    .put("audioCapability", capability.wire)
                    .put("detail", "This Android phone cannot put your voice into the call; talk on the Android phone"))
            }
            return
        }
        val samples = BridgeProtocol.mulawDecode(Base64.decode(encoded, Base64.NO_WRAP))
        val track = uplinkTrack ?: openUplinkTrack() ?: return
        try {
            track.write(samples, 0, samples.size)
        } catch (_: Exception) {
            stopUplink()
        }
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
                    .put("audio", Base64.encodeToString(batch, Base64.NO_WRAP)))
                batch = ByteArray(0)
            }
        }
        capturing.set(false)
        emit(JSONObject()
            .put("type", "call.audio_status")
            .put("audioCapability", capability.wire)
            .put("detail", "ended"))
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
            uplinkTrack = track
            track
        } catch (_: Exception) {
            null
        }
    }

    private fun stopUplink() {
        val track = uplinkTrack
        uplinkTrack = null
        try {
            track?.stop()
        } catch (_: Exception) {
        } finally {
            track?.release()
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

    private fun hasSystemAudioAccess(): Boolean =
        context.checkSelfPermission("android.permission.CAPTURE_AUDIO_OUTPUT") == PackageManager.PERMISSION_GRANTED

    private fun diagnostic(): String = when (capability) {
        Capability.UNKNOWN -> "Checking how this phone can share call audio"
        Capability.TWO_WAY -> "Call audio is relayed both ways"
        Capability.DOWNLINK_ONLY -> "You hear the caller on the iPhone; talk on the Android phone"
        Capability.UNSUPPORTED -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "This Android phone does not share cellular call audio with apps, so calls stay on the Android phone"
        } else {
            "This Android version does not share cellular call audio with apps"
        }
    }
}