import Foundation
import AVFoundation

/// What the paired Android phone can do with live cellular call audio.
enum CallAudioCapability: String {
    /// Legacy value from older companions: both directions were reported at once.
    case twoWay
    /// The caller is heard on the iPhone; talking still happens on the Android phone.
    case downlinkOnly
    /// The Android phone cannot share its call audio.
    case unsupported
    case unknown

    init(raw: String?) {
        switch (raw ?? "").lowercased() {
        case "twoway", "two-way", "both", "supported": self = .twoWay
        case "downlinkonly", "downlink", "listenonly": self = .downlinkOnly
        case "unsupported", "none": self = .unsupported
        default: self = .unknown
        }
    }

    var canHearCaller: Bool { self == .twoWay || self == .downlinkOnly }
    var canCarryMicrophone: Bool { self == .twoWay }
}

/// Whether a real device-level test on the Android phone — a tone played into an active call
/// that the other side confirmed hearing — proved the iPhone microphone can enter the call.
/// A privileged build or a locally playing AudioTrack is never treated as this proof.
enum CallAudioUplinkCapability: String {
    /// The tone test succeeded: microphone frames may be played into the cellular call.
    case confirmed
    /// No test has run yet, or the companion cannot report one; the fallback applies.
    case unverified
    /// The other side heard nothing during the test; the microphone never enters calls here.
    case rejected
    case unknown

    init(raw: String?) {
        switch (raw ?? "").lowercased() {
        case "confirmed": self = .confirmed
        case "unverified", "untested": self = .unverified
        case "rejected": self = .rejected
        default: self = .unknown
        }
    }

    var verified: Bool { self == .confirmed }
}

/// G.711 µ-law, the narrowband codec both phones use for the relayed call audio:
/// 8 kHz, 8 bits per sample, one 20 ms frame in 160 bytes.
enum G711 {
    private static let bias = 0x84
    private static let clip = 32635

    static func encode(_ samples: [Int16]) -> Data {
        var data = Data(capacity: samples.count)
        for sample in samples {
            data.append(compress(sample))
        }
        return data
    }

    static func compress(_ sample: Int16) -> UInt8 {
        var value = Int(sample)
        let sign = value < 0 ? 0x80 : 0
        if value < 0 { value = -value }
        if value > clip { value = clip }
        value += bias
        var exponent = 7
        var mask = 0x4000
        while exponent > 0 && (value & mask) == 0 {
            exponent -= 1
            mask >>= 1
        }
        let mantissa = (value >> (exponent + 3)) & 0x0F
        return UInt8((~(sign | (exponent << 4) | mantissa)) & 0xFF)
    }

    static func decode(_ data: Data) -> [Int16] {
        var samples = [Int16]()
        samples.reserveCapacity(data.count)
        for byte in data {
            samples.append(expand(byte))
        }
        return samples
    }

    static func expand(_ byte: UInt8) -> Int16 {
        let value = Int(UInt16(byte) ^ 0xFF)
        var magnitude = ((value & 0x0F) << 3) + bias
        magnitude <<= (value & 0x70) >> 4
        let sample = magnitude - bias
        return Int16((value & 0x80) != 0 ? -sample : sample)
    }
}

/// Drops stale or duplicate audio frames so a reconnect on the audio link can never replay
/// already-heard speech, and a late frame never pushes fresh speech further back.
struct CallAudioSequenceGate {
    private var lastAccepted = -1

    /// Accepts a frame only when its sequence is new; older or repeated batches return false.
    mutating func accept(_ sequence: Int) -> Bool {
        guard sequence > lastAccepted else { return false }
        lastAccepted = sequence
        return true
    }

    /// Arms the gate for a fresh call; sequences restart from one on every capture session.
    mutating func reset() { lastAccepted = -1 }
}

/// Plays the Android phone's call audio on the iPhone and, when the bridge supports it,
/// captures the iPhone microphone to send back into the cellular call.
@MainActor
final class CallAudioEngine: ObservableObject {
    @Published private(set) var isActive = false
    @Published private(set) var isCapturing = false
    /// True while the relayed call audio is routed to the iPhone loudspeaker instead of the earpiece.
    @Published private(set) var isUsingSpeaker = false

    /// The iPhone microphone is captured only after the Android phone confirmed, with a real
    /// device test, that this ROM routes playback into the cellular call — and only while the
    /// CallKit audio session is active. The store sets this before the engine captures.
    var microphoneUplinkEnabled = false

    /// Mute keeps the capture running but drops its frames, so unmuting is instantaneous.
    @Published private(set) var isMuted = false

    func setMuted(_ muted: Bool) {
        isMuted = muted
    }

    /// Called with one encoded 20 ms frame of the iPhone microphone.
    var onUplinkFrame: ((Data) -> Void)?

    private static let frameFormat = AVAudioFormat(
        commonFormat: .pcmFormatFloat32,
        sampleRate: 8000,
        channels: 1,
        interleaved: false
    )!

    private let engine = AVAudioEngine()
    private var player: AVAudioPlayerNode?
    private var capture: CapturePipeline?
    private var tapInstalled = false
    private var scheduledFrames = 0
    private var sessionOwnedByCallKit = false
    // The bounded jitter buffer: at most 12 × 20 ms of audio may sit scheduled ahead of
    // playback. A burst beyond that is dropped as stale speech rather than queued as delay.
    private let maxScheduledFrames = 12

    static var hasMicrophoneAccess: Bool {
        AVCaptureDevice.authorizationStatus(for: .audio) == .authorized
    }

    static func requestMicrophoneAccess(completion: @escaping (Bool) -> Void) {
        AVCaptureDevice.requestAccess(for: .audio) { granted in
            DispatchQueue.main.async { completion(granted) }
        }
    }

    /// Joins the audio session CallKit has already activated for the call. The category is left
    /// to CallKit while it owns the session.
    func activateForCall() {
        sessionOwnedByCallKit = true
        guard !isActive else {
            if !isCapturing, microphoneUplinkEnabled, Self.hasMicrophoneAccess {
                installTap()
            }
            return
        }
        startEngine(captureMicrophone: microphoneUplinkEnabled && Self.hasMicrophoneAccess, configureSession: false)
    }

    func start(captureMicrophone: Bool) {
        guard !isActive else {
            isCapturing = captureMicrophone && tapInstalled
            if captureMicrophone && !tapInstalled { installTap() }
            return
        }
        if sessionOwnedByCallKit {
            // CallKit activated the session for the call; leave its category alone.
            startEngine(captureMicrophone: captureMicrophone, configureSession: false)
        } else if Self.hasMicrophoneAccess {
            // A live call may start before CallKit reports its session, so keep the session
            // ready for the relayed audio instead of failing to play it.
            startEngine(captureMicrophone: captureMicrophone, configureSession: true)
        } else {
            startEngine(captureMicrophone: false, configureSession: true)
        }
    }

    private func startEngine(captureMicrophone: Bool, configureSession: Bool) {
        if configureSession { activateSession() }

        let player = AVAudioPlayerNode()
        engine.attach(player)
        engine.connect(player, to: engine.mainMixerNode, format: Self.frameFormat)
        self.player = player

        if captureMicrophone {
            installTap()
        }

        engine.prepare()
        do {
            try engine.start()
        } catch {
            teardown()
            return
        }
        player.play()
        isActive = true
    }

    func play(_ payload: Data) {
        guard isActive, let player else { return }
        guard scheduledFrames < maxScheduledFrames else { return }
        let samples = G711.decode(payload)
        guard !samples.isEmpty,
              let buffer = AVAudioPCMBuffer(pcmFormat: Self.frameFormat, frameCapacity: AVAudioFrameCount(samples.count)) else { return }
        buffer.frameLength = AVAudioFrameCount(samples.count)
        if let channel = buffer.floatChannelData?[0] {
            for index in 0..<samples.count {
                channel[index] = Float(samples[index]) / 32768
            }
        }
        scheduledFrames += 1
        player.scheduleBuffer(buffer) { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.scheduledFrames = max(0, self.scheduledFrames - 1)
            }
        }
        if !player.isPlaying { player.play() }
    }

    func stop() {
        guard isActive || tapInstalled || player != nil else { return }
        isActive = false
        isCapturing = false
        teardown()
        if !sessionOwnedByCallKit {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    /// CallKit has ended the call and taken its audio session back.
    func endCallSession() {
        stop()
        sessionOwnedByCallKit = false
    }

    /// Stops capturing the microphone immediately when the uplink capability is withdrawn or
    /// the call ends; already encoded frames that were not sent are dropped, not queued.
    func stopMicrophone() {
        microphoneUplinkEnabled = false
        guard tapInstalled else { return }
        engine.inputNode.removeTap(onBus: 0)
        tapInstalled = false
        isCapturing = false
        capture = nil
    }

    private func activateSession() {
        let session = AVAudioSession.sharedInstance()
        if Self.hasMicrophoneAccess {
            try? session.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetooth])
            try? session.overrideOutputAudioPort(.none)
        } else {
            try? session.setCategory(.playback, mode: .spokenAudio)
            try? session.overrideOutputAudioPort(.none)
        }
        isUsingSpeaker = false
        try? session.setPreferredIOBufferDuration(0.02)
        try? session.setActive(true)
    }

    /// Switches the relayed call between the iPhone earpiece and loudspeaker.
    func toggleSpeaker() {
        guard isActive else { return }
        let session = AVAudioSession.sharedInstance()
        let toSpeaker = !isUsingSpeaker
        try? session.overrideOutputAudioPort(toSpeaker ? .speaker : .none)
        isUsingSpeaker = toSpeaker
    }

    func updateSpeakerState() {
        isUsingSpeaker = AVAudioSession.sharedInstance().currentRoute.outputs.contains { $0.portType == .builtInSpeaker }
    }

    /// Audio route changes and interruptions during a call should not end the relayed audio.
    func handleRouteChange() {
        guard isActive else { return }
        if engine.isRunning { return }
        let wantsMicrophone = isCapturing
        let wantsSpeaker = isUsingSpeaker
        teardown()
        isActive = false
        startEngine(captureMicrophone: wantsMicrophone, configureSession: !sessionOwnedByCallKit)
        if wantsSpeaker, isActive {
            try? AVAudioSession.sharedInstance().overrideOutputAudioPort(.speaker)
            isUsingSpeaker = true
        }
    }

    private func installTap() {
        guard microphoneUplinkEnabled, !tapInstalled else { return }
        let input = engine.inputNode
        let inputFormat = input.inputFormat(forBus: 0)
        guard inputFormat.sampleRate > 0,
              let pipeline = CapturePipeline(inputFormat: inputFormat, frameFormat: Self.frameFormat) else { return }
        capture = pipeline
        input.installTap(onBus: 0, bufferSize: 1024, format: inputFormat) { [weak self] buffer, _ in
            guard let payload = pipeline.encode(buffer) else { return }
            Task { @MainActor in self?.deliver(payload) }
        }
        tapInstalled = true
        isCapturing = true
    }

    private func deliver(_ payload: Data) {
        guard isActive, isCapturing, !isMuted else { return }
        onUplinkFrame?(payload)
    }

    private func teardown() {
        if tapInstalled {
            engine.inputNode.removeTap(onBus: 0)
            tapInstalled = false
        }
        if let player {
            player.stop()
            engine.detach(player)
            self.player = nil
        }
        if engine.isRunning { engine.stop() }
        capture = nil
        scheduledFrames = 0
    }
}

/// Converts the iPhone microphone to 8 kHz mono µ-law frames.
/// Lives outside the main actor so the audio thread never waits on the UI.
private final class CapturePipeline {
    private let converter: AVAudioConverter
    private let frameFormat: AVAudioFormat

    init?(inputFormat: AVAudioFormat, frameFormat: AVAudioFormat) {
        guard let converter = AVAudioConverter(from: inputFormat, to: frameFormat) else { return nil }
        converter.sampleRateConverterQuality = AVAudioQuality.medium.rawValue
        self.converter = converter
        self.frameFormat = frameFormat
    }

    func encode(_ buffer: AVAudioPCMBuffer) -> Data? {
        let ratio = frameFormat.sampleRate / buffer.format.sampleRate
        let capacity = AVAudioFrameCount(Double(buffer.frameLength) * ratio) + 64
        guard capacity > 0,
              let output = AVAudioPCMBuffer(pcmFormat: frameFormat, frameCapacity: capacity) else { return nil }

        var error: NSError?
        var supplied = false
        let status = converter.convert(to: output, error: &error) { _, outStatus in
            if supplied {
                outStatus.pointee = .noDataNow
                return nil
            }
            supplied = true
            outStatus.pointee = .haveData
            return buffer
        }
        guard status == .haveData, output.frameLength > 0, let channel = output.floatChannelData?[0] else { return nil }

        let count = Int(output.frameLength)
        var samples = [Int16](repeating: 0, count: count)
        for index in 0..<count {
            let value = max(-1, min(1, channel[index]))
            samples[index] = Int16(value * 32767)
        }
        return G711.encode(samples)
    }
}