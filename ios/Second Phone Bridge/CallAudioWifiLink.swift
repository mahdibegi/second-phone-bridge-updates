import Foundation
import Network
import CryptoKit

/// The iPhone's end of the direct Wi-Fi audio channel.
///
/// The Android phone announces a short-lived, local-only TCP endpoint over the already
/// authenticated Bluetooth link (`audio.channel`), and this link opens it only while a call is
/// live. Every packet is sealed with the same AES-GCM session key the QR pairing agreed on, so
/// an endpoint that cannot prove it holds the pairing key is dropped — there is no signaling
/// server and no relay involved: the socket runs directly between the two phones.
///
/// When this channel is not connected the relayed audio keeps flowing over the encrypted
/// Bluetooth link; the store shows which path is actually in use instead of guessing.
@MainActor
final class CallAudioWifiLink: ObservableObject {
    @Published private(set) var isConnected = false

    /// Packets decrypted on the authenticated channel, handled exactly like Bluetooth packets.
    var onPacket: ((BridgePacket) -> Void)?
    var onStatus: ((String) -> Void)?
    var onError: ((String) -> Void)?

    private var sessionKey: SymmetricKey?
    private var connection: NWConnection?
    private var wire: Wire?
    private var host: String?
    private var port: UInt16?
    // UDP carries the audio frames with far lower latency than the TCP channel; the TCP
    // connection stays up for the handshake and statuses, and the encrypted Bluetooth link
    // is the mid-call fallback when UDP stops.
    private var udpConnection: NWConnection?
    private var udpWire: Wire?
    private var udpActive = false
    private var pingTimer: DispatchSourceTimer?

    func configure(key: SymmetricKey?) {
        sessionKey = key
    }

    /// Remembers the Android phone's announced audio endpoint. Opening still waits for a call.
    func announce(host: String, port: Int) {
        self.host = host
        self.port = UInt16(clamping: port)
    }

    var hasChannel: Bool { host != nil && port != nil && sessionKey != nil }

    /// Opens the announced channel. Safe to call repeatedly; it does nothing while connected.
    func open() {
        guard !isConnected, connection == nil, hasChannel, let host, let port else { return }
        let endpoint = NWEndpoint.Host(host)
        guard let nwPort = NWEndpoint.Port(rawValue: port) else { return }
        let wire = Wire()
        wire.onFrame = { [weak self] body in
            guard let self else { return }
            Task { @MainActor in self.handleFrame(body) }
        }
        self.wire = wire
        let connection = NWConnection(
            host: endpoint,
            port: nwPort,
            using: .init(tls: nil, tcp: .init())
        )
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            Task { @MainActor in self.handleState(state) }
        }
        self.connection = connection
        connection.start(queue: wire.queue)

        // The UDP audio channel: same address, one sealed datagram per packet.
        let udpWire = Wire()
        udpWire.onFrame = { [weak self] body in
            guard let self else { return }
            Task { @MainActor in self.handleFrame(body) }
        }
        self.udpWire = udpWire
        let udpConnection = NWConnection(host: endpoint, port: nwPort, using: .udp)
        udpConnection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            Task { @MainActor in
                if case .ready = state { self.udpActive = true }
                if case .failed = state { self.udpActive = false }
                if case .cancelled = state { self.udpActive = false }
            }
        }
        self.udpConnection = udpConnection
        udpConnection.start(queue: udpWire.queue)
        rearmUdpReceive()
        startPings()
    }

    private func rearmUdpReceive() {
        guard let udpConnection, udpWire != nil else { return }
        udpConnection.receiveMessage { [weak self] data, _, _, error in
            guard let self else { return }
            if let data, !data.isEmpty {
                self.udpWire?.consumeDatagram(data)
            }
            if error == nil {
                self.rearmUdpReceive()
            } else {
                Task { @MainActor in self.udpActive = false }
            }
        }
    }

    /// A sealed ping a second keeps the phone's UDP route alive; it drops a stale peer itself.
    private func startPings() {
        guard let wire else { return }
        let timer = DispatchSource.makeTimerSource(queue: wire.queue)
        timer.schedule(deadline: .now() + 1, repeating: 1)
        timer.setEventHandler { [weak self] in
            guard let self else { return }
            Task { @MainActor in
                guard self.udpActive else { return }
                self.send(BridgePacket(type: "call.audio_ping"))
            }
        }
        timer.resume()
        pingTimer = timer
    }

    func close() {
        pingTimer?.cancel()
        pingTimer = nil
        udpConnection?.cancel()
        udpConnection = nil
        udpWire = nil
        udpActive = false
        connection?.cancel()
        connection = nil
        wire = nil
        isConnected = false
    }

    /// Seals and sends one packet: the low-latency UDP path first on Wi-Fi, then the TCP
    /// channel, and the encrypted Bluetooth link stays as the mid-call fallback upstream.
    func send(_ packet: BridgePacket) {
        guard let key = sessionKey else { return }
        do {
            let plain = try JSONEncoder().encode(packet)
            let sealed = try AES.GCM.seal(plain, using: key)
            let envelope = SecureEnvelope(type: "secure", combined: sealed.combined!.base64EncodedString())
            let body = try JSONEncoder().encode(envelope)
            if udpActive, let udpConnection {
                udpConnection.send(content: body, completion: .contentProcessed { _ in })
                return
            }
            guard let connection else { return }
            var length = UInt32(body.count).bigEndian
            var framed = Data(bytes: &length, count: MemoryLayout<UInt32>.size)
            framed.append(body)
            connection.send(content: framed, completion: .contentProcessed { _ in })
        } catch {
            onError?("Could not send audio to the Android phone over Wi-Fi.")
        }
    }

    private func handleState(_ state: NWConnection.State) {
        switch state {
        case .ready:
            isConnected = false
            startReceive()
        case .failed, .cancelled:
            isConnected = false
            connection = nil
        default:
            break
        }
    }

    private func startReceive() {
        guard let connection, let wire else { return }
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, isComplete, error in
            // Frame parsing stays on the wire's queue; only state changes hop to the main actor.
            if let data, !data.isEmpty {
                wire.consume(data)
            }
            if isComplete || error != nil {
                Task { @MainActor [weak self] in
                    self?.isConnected = false
                    self?.connection = nil
                }
                return
            }
            Task { @MainActor [weak self] in self?.startReceive() }
        }
    }

    /// Verifies the Android phone's handshake and then feeds packets to the store.
    private func handleFrame(_ body: Data) {
        guard let key = sessionKey,
              let envelope = try? JSONDecoder().decode(SecureEnvelope.self, from: body),
              envelope.type == "secure",
              let combined = Data(base64Encoded: envelope.combined),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let plain = try? AES.GCM.open(box, using: key),
              let packet = try? JSONDecoder().decode(BridgePacket.self, from: plain) else {
            onError?("The Android phone sent unauthenticated audio over Wi-Fi; it was dropped.")
            close()
            return
        }
        if packet.type == "audio.hello" {
            // A valid sealed packet proves the peer holds the pairing session key. The link is
            // marked connected first so the acknowledgement can go out on the same channel.
            isConnected = true
            send(BridgePacket(type: "audio.hello_ack"))
            onStatus?("Call audio now travels over the direct Wi-Fi channel")
            return
        }
        if packet.type == "audio.hello_ack" {
            // The UDP datagram path is confirmed by the phone itself; audio flows here first.
            udpActive = true
            return
        }
        if isConnected {
            onPacket?(packet)
        }
    }
}

private struct SecureEnvelope: Codable {
    var type: String
    var combined: String
}

/// Frame parsing for the TCP stream. Lives off the main actor so the audio path never
/// waits on the UI, and hands whole authenticated frames back to the main actor.
private final class Wire {
    let queue = DispatchQueue(label: "com.secondphonebridge.audio-wifi")
    var onFrame: ((Data) -> Void)?

    private var buffer = Data()
    private let maxFrameSize = 1_000_000

    func consume(_ data: Data) {
        buffer.append(data)
        while buffer.count >= 4 {
            let rawLength = buffer.prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
            let length = Int(rawLength)
            guard length > 0, length <= maxFrameSize else {
                buffer.removeAll()
                return
            }
            guard buffer.count >= length + 4 else { return }
            let body = buffer.subdata(in: 4..<(4 + length))
            buffer.removeSubrange(0..<(4 + length))
            onFrame?(body)
        }
    }

    /// UDP datagrams are single sealed envelopes with no length prefix.
    func consumeDatagram(_ data: Data) {
        onFrame?(data)
    }
}
