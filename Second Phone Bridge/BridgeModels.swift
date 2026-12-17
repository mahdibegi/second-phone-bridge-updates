import Foundation
import SwiftUI
import Combine
import AudioToolbox

struct PhoneContact: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var phone: String
    var initials: String

    init(id: String = UUID().uuidString, name: String, phone: String, initials: String? = nil) {
        self.id = id
        self.name = name
        self.phone = phone
        self.initials = initials ?? String(name.split(separator: " ").prefix(2).compactMap(\.first))
    }
}

struct PhoneMessage: Codable, Identifiable, Hashable {
    var id: String
    var text: String
    var date: Date
    var isOutgoing: Bool
    var isDemo: Bool

    init(id: String = UUID().uuidString, text: String, date: Date = .now, isOutgoing: Bool, isDemo: Bool = false) {
        self.id = id
        self.text = text
        self.date = date
        self.isOutgoing = isOutgoing
        self.isDemo = isDemo
    }
}

struct PhoneConversation: Codable, Identifiable, Hashable {
    var id: String
    var contactID: String
    var contactName: String
    var phone: String
    var messages: [PhoneMessage]
    var simID: String?

    var latestMessage: PhoneMessage? { messages.max(by: { $0.date < $1.date }) }

    init(id: String = UUID().uuidString, contactID: String, contactName: String, phone: String, messages: [PhoneMessage], simID: String? = nil) {
        self.id = id
        self.contactID = contactID
        self.contactName = contactName
        self.phone = phone
        self.messages = messages
        self.simID = simID
    }
}

struct PhoneCall: Codable, Identifiable, Hashable {
    var id: String
    var contactName: String
    var phone: String
    var date: Date
    var direction: String
    var duration: Int
    var simID: String?
    var isDemo: Bool

    init(id: String = UUID().uuidString, contactName: String, phone: String, date: Date = .now, direction: String, duration: Int = 0, simID: String? = nil, isDemo: Bool = false) {
        self.id = id
        self.contactName = contactName
        self.phone = phone
        self.date = date
        self.direction = direction
        self.duration = duration
        self.simID = simID
        self.isDemo = isDemo
    }
}

struct PhoneSIM: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var number: String?
}

struct PairingPayload: Codable, Equatable {
    var version: Int
    var pairingID: String
    var displayName: String
    var publicKey: String

    static func parse(_ text: String) throws -> PairingPayload {
        let candidate: String
        if let components = URLComponents(string: text),
           let payload = components.queryItems?.first(where: { $0.name == "payload" })?.value {
            candidate = payload
        } else {
            candidate = text.trimmingCharacters(in: .whitespacesAndNewlines)
        }

        let data: Data
        if let direct = candidate.data(using: .utf8),
           (try? JSONDecoder().decode(PairingPayload.self, from: direct)) != nil {
            data = direct
        } else {
            let base64 = candidate.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
            let padded = base64 + String(repeating: "=", count: (4 - base64.count % 4) % 4)
            guard let decoded = Data(base64Encoded: padded) else { throw PairingError.invalidCode }
            data = decoded
        }

        let payload = try JSONDecoder().decode(PairingPayload.self, from: data)
        guard payload.version == 1,
              !payload.pairingID.isEmpty,
              Data(base64Encoded: payload.publicKey) != nil else {
            throw PairingError.invalidCode
        }
        return payload
    }
}

enum PairingError: LocalizedError {
    case invalidCode
    case cameraUnavailable

    var errorDescription: String? {
        switch self {
        case .invalidCode: return "This QR code is not a supported phone-bridge pairing code."
        case .cameraUnavailable: return "The camera is unavailable. Check camera access in Settings."
        }
    }
}

struct BridgePacket: Codable {
    var type: String
    var pairingID: String?
    var publicKey: String?
    var contacts: [PhoneContact]?
    var conversations: [PhoneConversation]?
    var calls: [PhoneCall]?
    var sims: [PhoneSIM]?
    var contactName: String?
    var phone: String?
    var text: String?
    var messageID: String?
    var simID: String?
    var callID: String?
    var audioCapability: String?
    var audio: String?
    var audioSequence: Int?
    var detail: String?

    init(type: String, pairingID: String? = nil, publicKey: String? = nil, contacts: [PhoneContact]? = nil, conversations: [PhoneConversation]? = nil, calls: [PhoneCall]? = nil, sims: [PhoneSIM]? = nil, contactName: String? = nil, phone: String? = nil, text: String? = nil, messageID: String? = nil, simID: String? = nil, callID: String? = nil, audioCapability: String? = nil, audio: String? = nil, audioSequence: Int? = nil, detail: String? = nil) {
        self.type = type
        self.pairingID = pairingID
        self.publicKey = publicKey
        self.contacts = contacts
        self.conversations = conversations
        self.calls = calls
        self.sims = sims
        self.contactName = contactName
        self.phone = phone
        self.text = text
        self.messageID = messageID
        self.simID = simID
        self.callID = callID
        self.audioCapability = audioCapability
        self.audio = audio
        self.audioSequence = audioSequence
        self.detail = detail
    }
}

@MainActor
final class BridgeStore: ObservableObject {
    @Published var language: AppLanguage {
        didSet { UserDefaults.standard.set(language.rawValue, forKey: "bridge.language") }
    }
    @Published private(set) var isDemoMode = false
    @Published private(set) var isPaired = false
    @Published private(set) var contacts: [PhoneContact] = []
    @Published private(set) var conversations: [PhoneConversation] = []
    @Published private(set) var calls: [PhoneCall] = []
    @Published private(set) var sims: [PhoneSIM] = []
    @Published var statusMessage = ""
    @Published var lastError: String?
    @Published var pendingIncomingCall: String?
    @Published private(set) var callAudioCapability: CallAudioCapability = .unknown
    @Published private(set) var callAudioDetail: String?
    @Published private(set) var isRemoteCallActive = false
    @Published private(set) var isCallAudioLive = false
    @Published private(set) var isCallAudioSessionActive = false
    @Published var showingCallFeedback = false

    let transport = BluetoothBridge()
    let callCoordinator = CallCoordinator()
    let callAudio = CallAudioEngine()
    private var cancellables = Set<AnyCancellable>()
    private var uplinkSequence = 0
    private var uplinkBuffer = Data()

    init() {
        let savedLanguage = UserDefaults.standard.string(forKey: "bridge.language")
        language = AppLanguage(rawValue: savedLanguage ?? AppLanguage.preferred.rawValue) ?? .english
        transport.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &cancellables)
        loadStoredData()
        transport.onReconnect = { [weak self] in
            guard let self, self.callCoordinator.hasActiveCall || self.isRemoteCallActive else { return }
            AudioServicesPlaySystemSound(1007)
        }
        transport.onPacket = { [weak self] packet in
            Task { @MainActor in self?.handle(packet) }
        }
        transport.onStatus = { [weak self] message in
            Task { @MainActor in self?.statusMessage = message }
        }
        transport.onError = { [weak self] message in
            Task { @MainActor in self?.lastError = message }
        }
        callCoordinator.onAction = { [weak self] type, callID in
            Task { @MainActor in
                guard let self else { return }
                switch type {
                case "call.requesting":
                    // Raised by our own startOutgoing request; the Android phone dials it below.
                    break
                default:
                    self.transport.send(BridgePacket(type: type, callID: callID.uuidString))
                    if type == "call.end" { self.stopCallAudio() }
                }
            }
        }
        callCoordinator.onAudioSessionChange = { [weak self] active in
            Task { @MainActor in
                guard let self else { return }
                self.isCallAudioSessionActive = active
                if active {
                    self.callAudio.activateForCall()
                    self.isCallAudioLive = self.callAudio.isActive
                } else {
                    self.callAudio.endCallSession()
                    self.isCallAudioLive = false
                }
            }
        }
        callAudio.onUplinkFrame = { [weak self] payload in
            Task { @MainActor in self?.sendUplink(payload) }
        }
    }

    var isConnected: Bool { transport.isConnected }

    func enterDemoMode() {
        isDemoMode = true
        isPaired = false
        contacts = DemoContent.contacts
        conversations = DemoContent.conversations
        calls = DemoContent.calls(language: language)
        sims = DemoContent.sims
    }

    func leaveDemoMode() {
        isDemoMode = false
        contacts = []
        conversations = []
        calls = []
        sims = []
    }

    func beginPairing(with text: String) throws {
        let payload = try PairingPayload.parse(text)
        transport.beginPairing(payload)
        statusMessage = "Searching for \(payload.displayName)…"
    }

    func forgetPhone() {
        transport.disconnect()
        isPaired = false
        isDemoMode = false
        statusMessage = ""
        clearLocalCopies()
        transport.forgetPairing()
    }

    func clearLocalCopies() {
        contacts = []
        conversations = []
        calls = []
        sims = []
        ["contacts", "conversations", "calls", "sims"].forEach { LocalVault.delete($0) }
        UserDefaults.standard.removeObject(forKey: "bridge.contacts")
        UserDefaults.standard.removeObject(forKey: "bridge.conversations")
        UserDefaults.standard.removeObject(forKey: "bridge.calls")
        UserDefaults.standard.removeObject(forKey: "bridge.sims")
    }

    func sendReply(to conversationID: String, text: String, simID: String?) {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty,
              let index = conversations.firstIndex(where: { $0.id == conversationID }) else { return }
        let conversation = conversations[index]
        if isDemoMode {
            conversations[index].messages.append(PhoneMessage(text: body, isOutgoing: true, isDemo: true))
            return
        }
        guard isConnected else {
            lastError = L10n.text("connectBeforeSending", language: language)
            return
        }
        let selectedSIM = simID ?? conversation.simID
        transport.send(BridgePacket(type: "sms.send", phone: conversation.phone, text: body, simID: selectedSIM))
    }

    func sendCall(to contactName: String, phone: String, simID: String?) {
        if isDemoMode {
            lastError = L10n.text("demoCallNotice", language: language)
            return
        }
        guard isConnected else {
            lastError = L10n.text("connectBeforeCalling", language: language)
            return
        }
        callCoordinator.startOutgoing(name: contactName, phone: phone)
        transport.send(BridgePacket(type: "call.request", contactName: contactName, phone: phone, simID: simID))
    }

    func openConversation(with contact: PhoneContact) -> PhoneConversation {
        if let existing = conversations.first(where: { $0.phone == contact.phone }) { return existing }
        let conversation = PhoneConversation(
            contactID: contact.id,
            contactName: contact.name,
            phone: contact.phone,
            messages: [],
            simID: sims.first?.id
        )
        conversations.insert(conversation, at: 0)
        persistData()
        return conversation
    }

    func setDefaultSIM(_ simID: String?, for conversationID: String) {
        guard let index = conversations.firstIndex(where: { $0.id == conversationID }) else { return }
        conversations[index].simID = simID
        persistData()
    }

    func reportAudioQuality(_ rating: String) {
        guard isConnected else { return }
        transport.send(BridgePacket(type: "call.audio_feedback", detail: rating))
    }

    /// Starts relaying the Android phone's call audio to the iPhone ear piece/speaker.
    func startCallAudio() {
        let capability = callAudioCapability
        guard capability.canHearCaller else { return }
        guard !callAudio.isActive else { return }
        // While CallKit is showing the call it owns the audio session; join it rather than
        // configuring a second one.
        if isCallAudioSessionActive {
            callAudio.activateForCall()
            isCallAudioLive = callAudio.isActive
            return
        }
        if capability.canCarryMicrophone {
            CallAudioEngine.requestMicrophoneAccess { [weak self] granted in
                guard let self else { return }
                if !granted { self.lastError = L10n.text("microphoneNeeded", language: self.language) }
                self.callAudio.start(captureMicrophone: granted)
                self.isCallAudioLive = self.callAudio.isActive
            }
        } else {
            callAudio.start(captureMicrophone: false)
            isCallAudioLive = callAudio.isActive
        }
    }

    func stopCallAudio() {
        callAudio.stop()
        isCallAudioLive = false
        uplinkSequence = 0
        uplinkBuffer.removeAll()
    }

    private func sendUplink(_ payload: Data) {
        guard isConnected, callAudio.isCapturing, isRemoteCallActive else { return }
        uplinkBuffer.append(payload)
        guard uplinkBuffer.count >= 1280 else { return }
        uplinkSequence &+= 1
        let chunk = uplinkBuffer
        uplinkBuffer.removeAll(keepingCapacity: true)
        transport.send(BridgePacket(
            type: "call.audio.uplink",
            audio: chunk.base64EncodedString(),
            audioSequence: uplinkSequence
        ))
    }

    private func handle(_ packet: BridgePacket) {
        switch packet.type {
        case "secure.ready":
            statusMessage = L10n.text("connected", language: language)
            transport.send(BridgePacket(type: "sync.request"))
        case "sync.result":
            if let incoming = packet.contacts { contacts = incoming }
            if let incoming = packet.conversations { conversations = incoming }
            if let incoming = packet.calls { calls = incoming }
            if let incoming = packet.sims { sims = incoming }
            isPaired = true
            isDemoMode = false
            persistData()
        case "sms.received", "sms.sent":
            guard let phone = packet.phone, let body = packet.text else { return }
            let contact = contacts.first(where: { $0.phone == phone })
            let name = packet.contactName ?? contact?.name ?? phone
            let outgoing = packet.type == "sms.sent"
            if let index = conversations.firstIndex(where: { $0.phone == phone }) {
                conversations[index].messages.append(PhoneMessage(text: body, isOutgoing: outgoing))
            } else {
                conversations.insert(PhoneConversation(contactID: contact?.id ?? phone, contactName: name, phone: phone, messages: [PhoneMessage(text: body, isOutgoing: outgoing)]), at: 0)
            }
            persistData()
        case "call.incoming":
            let name = packet.contactName ?? packet.phone ?? L10n.text("unknownCaller", language: language)
            pendingIncomingCall = name
            callAudioCapability = CallAudioCapability(raw: packet.audioCapability)
            guard callAudioCapability.canHearCaller else {
                lastError = L10n.text("audioNotSupported", language: language)
                return
            }
            callCoordinator.reportIncoming(name: name, phone: packet.phone ?? "Unknown")
        case "call.started":
            statusMessage = packet.detail ?? "Call started on Android"
            if let phone = packet.phone {
                calls.insert(PhoneCall(contactName: packet.contactName ?? phone, phone: phone, direction: "outgoing", simID: packet.simID), at: 0)
                persistData()
            }
        case "call.state":
            let wasActive = isRemoteCallActive
            let isLive = packet.detail == "active"
            isRemoteCallActive = packet.detail == "ringing" || isLive
            if isLive {
                startCallAudio()
            } else {
                stopCallAudio()
            }
            if wasActive && !isRemoteCallActive && callAudioCapability.canHearCaller { showingCallFeedback = true }
            if !isRemoteCallActive {
                pendingIncomingCall = nil
                if wasActive { callCoordinator.finishActiveCall() }
            }
            statusMessage = isRemoteCallActive ? L10n.text("incomingCall", language: language) : ""
        case "call.audio_status":
            callAudioCapability = CallAudioCapability(raw: packet.audioCapability)
            callAudioDetail = packet.detail
            if callAudioCapability == .unsupported { stopCallAudio() }
        case "call.audio":
            // Frames only mean something once the call is answered and the iPhone is playing it:
            // audio captured while the Android phone is still ringing is not a conversation.
            guard callAudioCapability.canHearCaller,
                  callAudio.isActive,
                  let payload = packet.audio,
                  let data = Data(base64Encoded: payload) else { return }
            callAudio.play(data)
            isCallAudioLive = callAudio.isActive
        case "call.record":
            guard let phone = packet.phone else { return }
            calls.insert(PhoneCall(contactName: packet.contactName ?? phone, phone: phone, direction: packet.detail ?? "outgoing", simID: packet.simID), at: 0)
            persistData()
        case "error":
            lastError = packet.detail ?? L10n.text("genericBridgeError", language: language)
        default:
            break
        }
    }

    private func persistData() {
        guard !isDemoMode else { return }
        LocalVault.save(contacts, for: "contacts")
        LocalVault.save(conversations, for: "conversations")
        LocalVault.save(calls, for: "calls")
        LocalVault.save(sims, for: "sims")
    }

    private func loadStoredData() {
        contacts = LocalVault.load([PhoneContact].self, for: "contacts") ?? []
        conversations = LocalVault.load([PhoneConversation].self, for: "conversations") ?? []
        calls = LocalVault.load([PhoneCall].self, for: "calls") ?? []
        sims = LocalVault.load([PhoneSIM].self, for: "sims") ?? []
        isPaired = UserDefaults.standard.data(forKey: "bridge.pairing") != nil
    }
}

private enum DemoContent {
    static let contacts = [
        PhoneContact(id: "c1", name: "Nika Farah", phone: "+1 415 555 0184", initials: "NF"),
        PhoneContact(id: "c2", name: "Maya Chen", phone: "+1 415 555 0126", initials: "MC"),
        PhoneContact(id: "c3", name: "Sam Wilson", phone: "+1 415 555 0199", initials: "SW"),
        PhoneContact(id: "c4", name: "Ari Patel", phone: "+1 415 555 0172", initials: "AP"),
        PhoneContact(id: "c5", name: "Leila Noor", phone: "+1 415 555 0140", initials: "LN")
    ]

    static let conversations = [
        PhoneConversation(id: "m1", contactID: "c1", contactName: "Nika Farah", phone: "+1 415 555 0184", messages: [
            PhoneMessage(id: "m1a", text: "Are we still on for coffee?", date: .now.addingTimeInterval(-5400), isOutgoing: false, isDemo: true),
            PhoneMessage(id: "m1b", text: "Absolutely — see you at 4.", date: .now.addingTimeInterval(-5100), isOutgoing: true, isDemo: true)
        ], simID: "sim1"),
        PhoneConversation(id: "m2", contactID: "c2", contactName: "Maya Chen", phone: "+1 415 555 0126", messages: [
            PhoneMessage(id: "m2a", text: "The photos came through, thank you!", date: .now.addingTimeInterval(-86400), isOutgoing: false, isDemo: true)
        ], simID: "sim2"),
        PhoneConversation(id: "m3", contactID: "c3", contactName: "Sam Wilson", phone: "+1 415 555 0199", messages: [
            PhoneMessage(id: "m3a", text: "Call me when you get a chance.", date: .now.addingTimeInterval(-172800), isOutgoing: false, isDemo: true)
        ], simID: "sim1")
    ]

    static func calls(language: AppLanguage) -> [PhoneCall] {
        [
            PhoneCall(id: "call1", contactName: "Nika Farah", phone: "+1 415 555 0184", date: .now.addingTimeInterval(-1800), direction: "incoming", duration: 246, simID: "sim1", isDemo: true),
            PhoneCall(id: "call2", contactName: "Maya Chen", phone: "+1 415 555 0126", date: .now.addingTimeInterval(-72000), direction: "outgoing", duration: 98, simID: "sim2", isDemo: true),
            PhoneCall(id: "call3", contactName: L10n.text("unknownCaller", language: language), phone: "+1 415 555 0108", date: .now.addingTimeInterval(-172800), direction: "missed", duration: 0, simID: "sim1", isDemo: true)
        ]
    }

    static let sims = [
        PhoneSIM(id: "sim1", name: "Personal", number: "••• 0184"),
        PhoneSIM(id: "sim2", name: "Travel", number: "••• 0126")
    ]
}
