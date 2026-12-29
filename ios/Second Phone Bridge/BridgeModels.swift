import Foundation
import CryptoKit
import SwiftUI
import Combine
import AudioToolbox
import UIKit
import UserNotifications

/// How incoming messages and calls from one contact behave on this iPhone.
enum NotificationRule: String, Codable, CaseIterable, Identifiable {
    case ring
    case silent
    case muted

    var id: String { rawValue }

    var titleKey: String {
        switch self {
        case .ring: return "notifyRing"
        case .silent: return "notifySilent"
        case .muted: return "notifyMuted"
        }
    }

    var icon: String {
        switch self {
        case .ring: return "bell.fill"
        case .silent: return "bell"
        case .muted: return "bell.slash.fill"
        }
    }
}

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

/// Delivery state of an outgoing message that has not been confirmed by the Android phone yet.
enum MessageDeliveryState: String, Codable {
    case waiting
    case failed
}

struct PhoneMessage: Codable, Identifiable, Hashable {
    var id: String
    var text: String
    var date: Date
    var isOutgoing: Bool
    var isDemo: Bool
    var deliveryState: MessageDeliveryState?
    var simID: String?

    init(id: String = UUID().uuidString, text: String, date: Date = .now, isOutgoing: Bool, isDemo: Bool = false, deliveryState: MessageDeliveryState? = nil, simID: String? = nil) {
        self.id = id
        self.text = text
        self.date = date
        self.isOutgoing = isOutgoing
        self.isDemo = isDemo
        self.deliveryState = deliveryState
        self.simID = simID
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
    var usedSpeaker: Bool?

    init(id: String = UUID().uuidString, contactName: String, phone: String, date: Date = .now, direction: String, duration: Int = 0, simID: String? = nil, isDemo: Bool = false, usedSpeaker: Bool? = nil) {
        self.id = id
        self.contactName = contactName
        self.phone = phone
        self.date = date
        self.direction = direction
        self.duration = duration
        self.simID = simID
        self.isDemo = isDemo
        self.usedSpeaker = usedSpeaker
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
        guard !isIDOnly(text) else { throw PairingError.invalidCode }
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
        guard payload.version == 2,
              !payload.pairingID.isEmpty,
              let publicKey = Data(base64Encoded: payload.publicKey),
              publicKey.count == 65,
              publicKey.first == 0x04 else {
            throw PairingError.invalidCode
        }
        do {
            _ = try P256.KeyAgreement.PublicKey(rawRepresentation: publicKey)
        } catch {
            throw PairingError.invalidCode
        }
        return payload
    }

    /// An ID alone cannot authenticate the Android identity; the native flow requires its full QR.
    static func isIDOnly(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return (8...32).contains(trimmed.count) && trimmed.allSatisfy(\.isHexDigit)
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

/// The Android phone's live device status, reported by the companion at each sync.
struct DeviceStatus: Codable {
    var batteryLevel: Int?
    var charging: Bool?
}

/// The real contact permission state on Android: false means denied or revoked.
struct ContactsAccess: Codable {
    var readContacts: Bool?
}

struct BridgePacket: Codable {
    var type: String
    var pairingID: String?
    var publicKey: String?
    var contacts: [PhoneContact]?
    var conversations: [PhoneConversation]?
    var calls: [PhoneCall]?
    var sims: [PhoneSIM]?
    var device: DeviceStatus?
    var contactsAccess: ContactsAccess?
    var contactName: String?
    var phone: String?
    var text: String?
    var messageID: String?
    var simID: String?
    var callID: String?
    var audioCapability: String?
    var uplinkCapability: String?
    var gatewayMode: String?
    var audio: String?
    var audioSequence: Int?
    var host: String?
    var port: Int?
    var detail: String?
    var contactID: String?
    var photo: String?
    var fileID: String?
    var fileName: String?
    var fileMime: String?
    var fileSize: Int?
    var fileChunkCount: Int?
    var fileIndex: Int?
    var fileChunk: String?
    var fileHash: String?
    var date: Date?

    init(type: String, pairingID: String? = nil, publicKey: String? = nil, contacts: [PhoneContact]? = nil, conversations: [PhoneConversation]? = nil, calls: [PhoneCall]? = nil, sims: [PhoneSIM]? = nil, device: DeviceStatus? = nil, contactsAccess: ContactsAccess? = nil, contactName: String? = nil, phone: String? = nil, text: String? = nil, messageID: String? = nil, simID: String? = nil, callID: String? = nil, audioCapability: String? = nil, uplinkCapability: String? = nil, gatewayMode: String? = nil, audio: String? = nil, audioSequence: Int? = nil, host: String? = nil, port: Int? = nil, detail: String? = nil, contactID: String? = nil, photo: String? = nil, fileID: String? = nil, fileName: String? = nil, fileMime: String? = nil, fileSize: Int? = nil, fileChunkCount: Int? = nil, fileIndex: Int? = nil, fileChunk: String? = nil, fileHash: String? = nil, date: Date? = nil) {
        self.type = type
        self.pairingID = pairingID
        self.publicKey = publicKey
        self.contacts = contacts
        self.conversations = conversations
        self.calls = calls
        self.sims = sims
        self.device = device
        self.contactsAccess = contactsAccess
        self.contactName = contactName
        self.phone = phone
        self.text = text
        self.messageID = messageID
        self.simID = simID
        self.callID = callID
        self.audioCapability = audioCapability
        self.uplinkCapability = uplinkCapability
        self.gatewayMode = gatewayMode
        self.audio = audio
        self.audioSequence = audioSequence
        self.host = host
        self.port = port
        self.detail = detail
        self.contactID = contactID
        self.photo = photo
        self.fileID = fileID
        self.fileName = fileName
        self.fileMime = fileMime
        self.fileSize = fileSize
        self.fileChunkCount = fileChunkCount
        self.fileIndex = fileIndex
        self.fileChunk = fileChunk
        self.fileHash = fileHash
        self.date = date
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
    @Published private(set) var notificationRules: [String: NotificationRule] = [:]
    @Published var statusMessage = ""
    @Published var lastError: String?
    @Published var pendingIncomingCall: String?
    @Published private(set) var pendingIncomingCallerPhone: String?
    @Published private(set) var callAudioCapability: CallAudioCapability = .unknown
    @Published private(set) var callAudioUplink: CallAudioUplinkCapability = .unknown
    @Published private(set) var callAudioGateway = ""
    @Published private(set) var callAudioDetail: String?
    @Published private(set) var androidBattery: Int?
    @Published private(set) var androidCharging = false
    @Published private(set) var androidLastSync: Date?
    @Published private(set) var contactsAccessDenied = false
    @Published private(set) var isRemoteCallActive = false
    @Published private(set) var isCallAudioLive = false
    @Published private(set) var isCallAudioSessionActive = false
    @Published private(set) var isCallAudioOverWiFi = false
    @Published private(set) var isCallSpeakerOn = false
    @Published var showingCallFeedback = false
    @Published private(set) var fileTransfers: [FileTransfer] = []

    let transport = BluetoothBridge()
    let callCoordinator = CallCoordinator()
    let callAudio = CallAudioEngine()
    let audioLink = CallAudioWifiLink()
    private var cancellables = Set<AnyCancellable>()
    private var uplinkSequence = 0
    private var uplinkBuffer = Data()
    private var audioFrameGate = CallAudioSequenceGate()
    private var activeCallRule: NotificationRule = .ring
    private var transferPayloads: [String: Data] = [:]
    private var activeTransferID: String?
    private var activeTransferChunk = 0
    private var currentRelayedCall: RelayedCallInfo?

    private struct RelayedCallInfo {
        let name: String
        let phone: String
        let simID: String?
        let direction: String
        let started: Date
    }

    init() {
        let savedLanguage = UserDefaults.standard.string(forKey: "bridge.language")
        language = AppLanguage(rawValue: savedLanguage ?? AppLanguage.preferred.rawValue) ?? .english
        transport.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &cancellables)
        loadStoredData()
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
        transport.onReconnect = { [weak self] in
            guard let self, self.activeCallRule != .muted, self.callCoordinator.hasActiveCall || self.isRemoteCallActive else { return }
            AudioServicesPlaySystemSound(1007)
        }
        transport.onPacket = { [weak self] packet in
            Task { @MainActor in self?.handle(packet, from: .bluetooth) }
        }
        transport.onStatus = { [weak self] message in
            Task { @MainActor in self?.statusMessage = message }
        }
        transport.onError = { [weak self] message in
            Task { @MainActor in self?.lastError = message }
        }
        audioLink.onPacket = { [weak self] packet in
            Task { @MainActor in self?.handle(packet, from: .wifi) }
        }
        audioLink.onStatus = { [weak self] message in
            Task { @MainActor in self?.statusMessage = message }
        }
        audioLink.onError = { [weak self] message in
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
                    // The microphone only ever joins while CallKit owns the audio session, and
                    // only after the Android phone's tone test confirmed the uplink works.
                    self.callAudio.microphoneUplinkEnabled = self.canSendMicrophone
                    self.callAudio.activateForCall()
                    self.isCallAudioLive = self.callAudio.isActive
                    self.isCallSpeakerOn = self.callAudio.isUsingSpeaker
                } else {
                    self.callAudio.endCallSession()
                    self.isCallAudioLive = false
                    self.isCallSpeakerOn = false
                }
            }
        }
        callAudio.onUplinkFrame = { [weak self] payload in
            Task { @MainActor in self?.sendUplink(payload) }
        }
        transport.$isConnected
            .receive(on: RunLoop.main)
            .sink { [weak self] connected in
                guard let self else { return }
                if connected {
                    self.pumpFileTransfers()
                } else {
                    self.pauseActiveFileTransfer()
                    // The pairing key is rotated on reconnect, so the announced audio
                    // endpoint is no longer authenticated; a fresh hello re-announces it.
                    self.audioLink.close()
                    self.isCallAudioOverWiFi = false
                    // No secure link means no authenticated path for the audio: stop and flush
                    // immediately instead of playing or capturing into a dead connection.
                    self.stopCallAudio()
                }
            }
            .store(in: &cancellables)
    }

    /// Photo of the caller currently ringing, or nil when the contact has none.
    func photo(for phone: String?) -> UIImage? {
        ContactPhotoStore.shared.image(for: phone)
    }

    var isConnected: Bool { transport.isConnected }
    var isNearby: Bool { transport.isNearby }
    var isSearching: Bool { transport.isSearching }

    func reconnectNow() { transport.reconnectNow() }

    // MARK: - File transfers to the Android phone

    /// Queues a picked photo or document and starts sending it over the encrypted link.
    func sendFile(name: String, mime: String? = nil, data: Data) {
        guard !data.isEmpty, data.count <= FileTransferSupport.maxFileSize else {
            lastError = L10n.text("fileTooLarge", language: language)
            return
        }
        let transfer = FileTransfer(
            id: UUID().uuidString,
            name: name,
            mime: mime ?? FileTransferSupport.mimeType(for: URL(fileURLWithPath: name)),
            size: data.count,
            date: .now,
            state: .waiting,
            progress: 0
        )
        transferPayloads[transfer.id] = data
        fileTransfers.insert(transfer, at: 0)
        pumpFileTransfers()
    }

    func retryFileTransfer(_ id: String) {
        guard let index = fileTransfers.firstIndex(where: { $0.id == id }), transferPayloads[id] != nil else { return }
        fileTransfers[index].state = .waiting
        fileTransfers[index].progress = 0
        fileTransfers[index].errorText = nil
        pumpFileTransfers()
    }

    func cancelFileTransfer(_ id: String) {
        guard let index = fileTransfers.firstIndex(where: { $0.id == id }) else { return }
        fileTransfers[index].state = .cancelled
        transferPayloads.removeValue(forKey: id)
        if activeTransferID == id {
            if isConnected { transport.send(BridgePacket(type: "file.cancel", fileID: id)) }
            activeTransferID = nil
            activeTransferChunk = 0
        }
        pumpFileTransfers()
    }

    /// Moves a long transfer to the back when someone calls the Android phone camera, so the
    /// audio path stays clear while the call is live.
    private func deferActiveFileTransferForCall() {
        guard let id = activeTransferID else { return }
        setTransferState(id, state: .waiting, progress: 0)
        activeTransferID = nil
        activeTransferChunk = 0
        transport.send(BridgePacket(type: "file.cancel", fileID: id))
    }

    private func pumpFileTransfers() {
        guard isConnected, !isDemoMode else { return }
        if activeTransferID != nil { return }
        guard let next = fileTransfers.last(where: { $0.state == .waiting }), let payload = transferPayloads[next.id] else { return }
        let chunkCount = max(1, Int(ceil(Double(payload.count) / Double(FileTransferSupport.chunkSize))))
        setTransferState(next.id, state: .sending, progress: 0)
        activeTransferID = next.id
        activeTransferChunk = 0
        transport.send(BridgePacket(
            type: "file.start",
            fileID: next.id,
            fileName: next.name,
            fileMime: next.mime,
            fileSize: payload.count,
            fileChunkCount: chunkCount,
            fileHash: FileTransferSupport.sha256Hex(payload)
        ))
        sendActiveChunk()
    }

    private func sendActiveChunk() {
        guard let id = activeTransferID, let payload = transferPayloads[id] else { return }
        let offset = activeTransferChunk * FileTransferSupport.chunkSize
        guard offset < payload.count else { return }
        let end = min(offset + FileTransferSupport.chunkSize, payload.count)
        let chunk = payload.subdata(in: offset..<end)
        transport.send(BridgePacket(
            type: "file.chunk",
            fileID: id,
            fileIndex: activeTransferChunk,
            fileChunk: chunk.base64EncodedString()
        ))
    }

    private func pauseActiveFileTransfer() {
        guard let id = activeTransferID else { return }
        setTransferState(id, state: .waiting, progress: 0)
        activeTransferID = nil
        activeTransferChunk = 0
        if isConnected { transport.send(BridgePacket(type: "file.cancel", fileID: id)) }
    }

    private func setTransferState(_ id: String, state: FileTransfer.State, progress: Double?, savedAs: String? = nil, errorText: String? = nil) {
        guard let index = fileTransfers.firstIndex(where: { $0.id == id }) else { return }
        fileTransfers[index].state = state
        if let progress { fileTransfers[index].progress = progress }
        if let savedAs { fileTransfers[index].savedAs = savedAs }
        fileTransfers[index].errorText = errorText
    }

    private func finishActiveTransfer() {
        activeTransferID = nil
        activeTransferChunk = 0
        pumpFileTransfers()
    }

    private func handleFileAck(id: String, index: Int) {
        guard activeTransferID == id, index == activeTransferChunk, let payload = transferPayloads[id] else { return }
        let chunkCount = max(1, Int(ceil(Double(payload.count) / Double(FileTransferSupport.chunkSize))))
        let sent = min(chunkCount, activeTransferChunk + 1)
        setTransferState(id, state: .sending, progress: Double(sent) / Double(chunkCount))
        activeTransferChunk += 1
        if activeTransferChunk < chunkCount {
            sendActiveChunk()
        }
    }

    private func handleFileReceived(id: String, savedAs: String?) {
        setTransferState(id, state: .sent, progress: 1, savedAs: savedAs)
        transferPayloads.removeValue(forKey: id)
        if activeTransferID == id { finishActiveTransfer() }
    }

    private func handleFileError(id: String, detail: String?) {
        // Keep the chosen bytes so the user can retry after fixing a transient issue
        // on the Android side. Only cancel/forget discards the payload.
        setTransferState(id, state: .failed, progress: nil, errorText: detail ?? L10n.text("transferFailed", language: language))
        if activeTransferID == id { finishActiveTransfer() }
    }

    /// The rule is keyed by phone number so a contact and a conversation share one setting.
    func notificationRule(for phone: String) -> NotificationRule {
        notificationRules[Self.normalizedPhone(phone)] ?? .ring
    }

    func setNotificationRule(_ rule: NotificationRule, for phone: String) {
        let key = Self.normalizedPhone(phone)
        guard !key.isEmpty else { return }
        if rule == .ring {
            notificationRules.removeValue(forKey: key)
        } else {
            notificationRules[key] = rule
        }
        persistNotificationRules()
    }

    private static func normalizedPhone(_ phone: String) -> String {
        phone.filter { $0.isNumber || $0 == "+" }
    }

    private func persistNotificationRules() {
        LocalVault.save(notificationRules, for: "notificationRules")
    }

    /// Plays or presents the alert for an incoming message according to the sender's rule.
    private func notifyIncomingMessage(from phone: String) {
        let rule = notificationRule(for: phone)
        guard rule != .muted else { return }
        if UIApplication.shared.applicationState == .active {
            switch rule {
            case .ring:
                AudioServicesPlaySystemSound(1007)
            case .silent:
                let feedback = UINotificationFeedbackGenerator()
                feedback.prepare()
                feedback.notificationOccurred(.success)
            case .muted:
                break
            }
            return
        }
        // The bluetooth-central background mode wakes the app for a synced message.
        // A local notification is the only way iOS lets it alert while backgrounded.
        let content = UNMutableNotificationContent()
        let normalized = Self.normalizedPhone(phone)
        content.title = L10n.text("messages", language: language)
        content.body = contacts.first(where: { Self.normalizedPhone($0.phone) == normalized })?.name ?? phone
        content.threadIdentifier = normalized
        if rule == .ring { content.sound = .default }
        let request = UNNotificationRequest(identifier: "sms-\(UUID().uuidString)", content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }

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
        ContactPhotoStore.shared.removeAll()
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
        let selectedSIM = simID ?? conversation.simID
        let message = PhoneMessage(text: body, isOutgoing: true, deliveryState: .waiting, simID: selectedSIM)
        // Show the reply immediately and keep it queued until Android acknowledges it.
        // This prevents losing a message when the link drops just after Send is tapped.
        conversations[index].messages.append(message)
        persistData()
        if isConnected {
            sendQueuedMessage(message, in: conversation)
        }
    }

    /// Tries to send a queued message again after the Android phone rejected it.
    func retryMessage(_ messageID: String) {
        for conversationIndex in conversations.indices {
            guard let messageIndex = conversations[conversationIndex].messages.firstIndex(where: { $0.id == messageID }),
                  conversations[conversationIndex].messages[messageIndex].deliveryState == .failed else { continue }
            conversations[conversationIndex].messages[messageIndex].deliveryState = .waiting
            persistData()
            if isConnected {
                let conversation = conversations[conversationIndex]
                sendQueuedMessage(conversations[conversationIndex].messages[messageIndex], in: conversation)
            }
            return
        }
    }

    private func sendQueuedMessage(_ message: PhoneMessage, in conversation: PhoneConversation) {
        transport.send(BridgePacket(
            type: "sms.send",
            phone: conversation.phone,
            text: message.text,
            messageID: message.id,
            simID: message.simID ?? conversation.simID
        ))
    }

    /// Sends every reply that was written while the Android phone was away.
    private func flushQueuedMessages() {
        guard isConnected, !isDemoMode else { return }
        for conversation in conversations {
            for message in conversation.messages where message.isOutgoing && message.deliveryState == .waiting {
                sendQueuedMessage(message, in: conversation)
            }
        }
    }

    private func restoreQueuedMessages(_ queued: [(phone: String, message: PhoneMessage)]) {
        for item in queued {
            if let index = conversations.firstIndex(where: { $0.phone == item.phone }) {
                if !conversations[index].messages.contains(where: { $0.id == item.message.id }) {
                    conversations[index].messages.append(item.message)
                }
            } else {
                let contact = contacts.first(where: { $0.phone == item.phone })
                conversations.insert(PhoneConversation(
                    contactID: contact?.id ?? item.phone,
                    contactName: contact?.name ?? item.phone,
                    phone: item.phone,
                    messages: [item.message],
                    simID: sims.first?.id
                ), at: 0)
            }
        }
    }

    /// Clears the waiting state of a queued message once the Android phone confirms it.
    private func confirmQueuedMessage(phone: String, body: String, messageID: String?) -> Bool {
        guard let index = conversations.firstIndex(where: { $0.phone == phone }) else { return false }
        if let messageID,
           let messageIndex = conversations[index].messages.firstIndex(where: { $0.id == messageID && $0.deliveryState != nil }) {
            conversations[index].messages[messageIndex].deliveryState = nil
            return true
        }
        if messageID == nil,
           let messageIndex = conversations[index].messages.firstIndex(where: { $0.isOutgoing && $0.deliveryState == .waiting && $0.text == body }) {
            conversations[index].messages[messageIndex].deliveryState = nil
            return true
        }
        return false
    }

    private func markQueuedMessageFailed(messageID: String) -> Bool {
        for conversationIndex in conversations.indices {
            if let messageIndex = conversations[conversationIndex].messages.firstIndex(where: { $0.id == messageID && $0.isOutgoing && $0.deliveryState != nil }) {
                conversations[conversationIndex].messages[messageIndex].deliveryState = .failed
                return true
            }
        }
        return false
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
        activeCallRule = .ring
        transport.send(BridgePacket(type: "call.request", contactName: contactName, phone: phone, simID: simID))
    }

    func toggleCallSpeaker() {
        callAudio.toggleSpeaker()
        isCallSpeakerOn = callAudio.isUsingSpeaker
    }

    /// Silences the relayed microphone instantly; capture keeps running so unmuting is immediate.
    func toggleCallMute() {
        callAudio.setMuted(!callAudio.isMuted)
    }

    /// The gateway mode the Android phone measured, for the label in the call audio UI.
    var callAudioGatewayLabel: String? {
        switch callAudioGateway {
        case "acoustic": return L10n.text("gatewayAcoustic", language: language)
        case "listenOnly": return L10n.text("gatewayListenOnly", language: language)
        case "digitalTwoWay": return L10n.text("gatewayDigitalTwoWay", language: language)
        case "none": return L10n.text("gatewayNone", language: language)
        default: return nil
        }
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

    /// The iPhone microphone may enter the call only when the Android phone's device test
    /// confirmed it (or a legacy companion reported true two-way support).
    var canSendMicrophone: Bool {
        callAudioCapability == .twoWay || callAudioUplink.verified
    }

    /// Starts relaying the Android phone's call audio to the iPhone ear piece/speaker.
    func startCallAudio() {
        guard activeCallRule != .muted else { return }
        let capability = callAudioCapability
        guard capability.canHearCaller else { return }
        // The direct Wi-Fi audio channel is preferred; while it is not connected the audio
        // stays on the encrypted Bluetooth link and the store reports which path is live.
        if audioLink.hasChannel { audioLink.open() }
        audioFrameGate.reset()
        guard !callAudio.isActive else { return }
        // While CallKit is showing the call it owns the audio session; join it rather than
        // configuring a second one.
        if isCallAudioSessionActive {
            callAudio.microphoneUplinkEnabled = canSendMicrophone
            callAudio.activateForCall()
            isCallAudioLive = callAudio.isActive
            isCallSpeakerOn = callAudio.isUsingSpeaker
            return
        }
        // Without the CallKit session the microphone is never captured: permission and session
        // gating mean the uplink waits until CallKit activates the call's audio session.
        callAudio.microphoneUplinkEnabled = false
        callAudio.start(captureMicrophone: false)
        isCallAudioLive = callAudio.isActive
        isCallSpeakerOn = callAudio.isUsingSpeaker
        if canSendMicrophone {
            CallAudioEngine.requestMicrophoneAccess { [weak self] granted in
                guard let self else { return }
                if !granted { self.lastError = L10n.text("microphoneNeeded", language: self.language) }
            }
        }
    }

    func stopCallAudio() {
        callAudio.stop()
        audioLink.close()
        isCallAudioLive = false
        isCallSpeakerOn = false
        isCallAudioOverWiFi = false
        uplinkSequence = 0
        uplinkBuffer.removeAll()
        audioFrameGate.reset()
    }

    private func sendUplink(_ payload: Data) {
        guard isConnected, callAudio.isCapturing, isRemoteCallActive else { return }
        uplinkBuffer.append(payload)
        guard uplinkBuffer.count >= 1280 else { return }
        uplinkSequence &+= 1
        let chunk = uplinkBuffer
        uplinkBuffer.removeAll(keepingCapacity: true)
        let packet = BridgePacket(
            type: "call.audio.uplink",
            audio: chunk.base64EncodedString(),
            audioSequence: uplinkSequence
        )
        // The microphone frames take the same direct Wi-Fi channel when it is up; the
        // prioritized Bluetooth path is the fallback, never a silent second stream.
        if audioLink.isConnected {
            audioLink.send(packet)
        } else {
            transport.send(packet)
        }
    }

    /// Which encrypted link a packet arrived on, so the audio status shows the real path.
    private enum PacketSource { case bluetooth, wifi }

    private func handle(_ packet: BridgePacket, from source: PacketSource = .bluetooth) {
        switch packet.type {
        case "secure.ready":
            statusMessage = L10n.text("connected", language: language)
            transport.send(BridgePacket(type: "sync.request"))
        case "sync.result":
            // Replies queued while the Android phone was away are not in its SMS database yet.
            let queued = conversations.flatMap { conversation in
                conversation.messages
                    .filter { $0.isOutgoing && $0.deliveryState != nil }
                    .map { (phone: conversation.phone, message: $0) }
            }
            if let incoming = packet.contacts { contacts = incoming }
            if let incoming = packet.conversations { conversations = incoming }
            if let incoming = packet.calls { calls = incoming }
            if let incoming = packet.sims { sims = incoming }
            // The Android phone reports its own device state and permission reality; nothing
            // here is invented — a missing field simply keeps the last known value.
            if let status = packet.device {
                if let level = status.batteryLevel { androidBattery = max(0, min(100, level)) }
                if let charging = status.charging { androidCharging = charging }
            }
            if let access = packet.contactsAccess, let read = access.readContacts {
                contactsAccessDenied = !read
            }
            androidLastSync = Date()
            restoreQueuedMessages(queued)
            // Contact photos follow in their own packets; start from a clean cache so photos
            // removed on the Android phone disappear here too.
            ContactPhotoStore.shared.removeAll()
            isPaired = true
            isDemoMode = false
            persistData()
            flushQueuedMessages()
        case "contact.photo":
            guard let phone = packet.phone,
                  let payload = packet.photo,
                  let data = Data(base64Encoded: payload) else { return }
            ContactPhotoStore.shared.store(data, for: phone)

        case "file.ack":
            if let id = packet.fileID, let index = packet.fileIndex {
                handleFileAck(id: id, index: index)
            }
        case "file.received":
            if let id = packet.fileID {
                handleFileReceived(id: id, savedAs: packet.fileName)
            }
        case "file.error":
            if let id = packet.fileID {
                handleFileError(id: id, detail: packet.detail)
            }
        case "sms.received", "sms.sent":
            guard let phone = packet.phone, let body = packet.text else { return }
            let contact = contacts.first(where: { $0.phone == phone })
            let name = packet.contactName ?? contact?.name ?? phone
            let outgoing = packet.type == "sms.sent"
            let date = packet.date ?? Date()
            if outgoing, confirmQueuedMessage(phone: phone, body: body, messageID: packet.messageID) {
                persistData()
                return
            }
            if let index = conversations.firstIndex(where: { $0.phone == phone }) {
                let duplicate = conversations[index].messages.contains { message in
                    message.text == body && message.isOutgoing == outgoing &&
                        abs(message.date.timeIntervalSince(date)) < 8
                }
                if duplicate { return }
                let message = PhoneMessage(
                    id: outgoing ? (packet.messageID ?? UUID().uuidString) : UUID().uuidString,
                    text: body,
                    date: date,
                    isOutgoing: outgoing
                )
                conversations[index].messages.append(message)
            } else {
                conversations.insert(PhoneConversation(
                    contactID: contact?.id ?? phone,
                    contactName: name,
                    phone: phone,
                    messages: [PhoneMessage(text: body, date: date, isOutgoing: outgoing)]
                ), at: 0)
            }
            persistData()
            if !outgoing { notifyIncomingMessage(from: phone) }
        case "call.incoming":
            let name = packet.contactName ?? packet.phone ?? L10n.text("unknownCaller", language: language)
            let rule = notificationRule(for: packet.phone ?? "")
            activeCallRule = rule
            pendingIncomingCallerPhone = packet.phone
            callAudioCapability = CallAudioCapability(raw: packet.audioCapability)
            callAudioUplink = CallAudioUplinkCapability(raw: packet.uplinkCapability)
            switch rule {
            case .ring:
                pendingIncomingCall = name
                currentRelayedCall = RelayedCallInfo(name: name, phone: packet.phone ?? "Unknown", simID: packet.simID, direction: "incoming", started: Date())
                guard callAudioCapability.canHearCaller else {
                    lastError = L10n.text("audioNotSupported", language: language)
                    return
                }
                callCoordinator.reportIncoming(name: name, phone: packet.phone ?? "Unknown")
            case .silent:
                // A silent contact may not ring, so CallKit is not presented; a single
                // haptic tells the user a call is waiting without any sound.
                pendingIncomingCall = name
                currentRelayedCall = RelayedCallInfo(name: name, phone: packet.phone ?? "Unknown", simID: packet.simID, direction: "incoming", started: Date())
                UINotificationFeedbackGenerator().notificationOccurred(.warning)
            case .muted:
                // Muted contacts never ring, buzz or appear in CallKit.
                pendingIncomingCall = nil
                stopCallAudio()
            }
        case "call.started":
            statusMessage = packet.detail ?? "Call started on Android"
            callAudioCapability = CallAudioCapability(raw: packet.audioCapability)
            callAudioUplink = CallAudioUplinkCapability(raw: packet.uplinkCapability)
            callAudioGateway = packet.gatewayMode ?? callAudioGateway
            if let phone = packet.phone {
                currentRelayedCall = RelayedCallInfo(name: packet.contactName ?? phone, phone: phone, simID: packet.simID, direction: "outgoing", started: Date())
                calls.insert(PhoneCall(contactName: packet.contactName ?? phone, phone: phone, direction: "outgoing", simID: packet.simID), at: 0)
                persistData()
            }
        case "call.state":
            let wasActive = isRemoteCallActive
            let isLive = packet.detail == "active"
            isRemoteCallActive = packet.detail == "ringing" || isLive
            if isLive {
                deferActiveFileTransferForCall()
                startCallAudio()
            } else {
                stopCallAudio()
            }
            if wasActive && !isRemoteCallActive && callAudioCapability.canHearCaller && activeCallRule != .muted { showingCallFeedback = true }
            if !isRemoteCallActive {
                if let info = currentRelayedCall {
                    let duration = max(0, Int(Date().timeIntervalSince(info.started)))
                    calls.insert(PhoneCall(
                        contactName: info.name,
                        phone: info.phone,
                        date: info.started,
                        direction: info.direction,
                        duration: duration,
                        simID: info.simID,
                        usedSpeaker: callAudio.isUsingSpeaker
                    ), at: 0)
                    persistData()
                }
                pendingIncomingCall = nil
                pendingIncomingCallerPhone = nil
                currentRelayedCall = nil
                if wasActive { callCoordinator.finishActiveCall() }
                activeCallRule = .ring
            }
            statusMessage = isRemoteCallActive ? L10n.text("incomingCall", language: language) : ""
        case "call.audio_status":
            callAudioCapability = CallAudioCapability(raw: packet.audioCapability)
            callAudioUplink = CallAudioUplinkCapability(raw: packet.uplinkCapability)
            callAudioGateway = packet.gatewayMode ?? callAudioGateway
            callAudioDetail = packet.detail
            isCallAudioOverWiFi = source == .wifi
            if callAudioCapability == .unsupported {
                stopCallAudio()
            } else if !canSendMicrophone {
                // The uplink was withdrawn (unverified or the tone test failed): stop capturing
                // immediately and drop everything encoded but not yet sent.
                callAudio.stopMicrophone()
            }
        case "audio.channel":
            // The Android phone announced its direct Wi-Fi audio endpoint over the
            // authenticated Bluetooth link. Opening still waits for a live call.
            guard let host = packet.host,
                  let port = packet.port, port > 0, port < 65536,
                  let key = transport.audioSessionKey() else { return }
            audioLink.configure(key: key)
            audioLink.announce(host: host, port: port)
            if isRemoteCallActive && callAudioCapability.canHearCaller {
                audioLink.open()
            }
        case "call.audio":
            // Frames only mean something once the call is answered and the iPhone is playing it:
            // audio captured while the Android phone is still ringing is not a conversation.
            guard callAudioCapability.canHearCaller,
                  callAudio.isActive,
                  let payload = packet.audio,
                  let data = Data(base64Encoded: payload) else { return }
            if let sequence = packet.audioSequence, !audioFrameGate.accept(sequence) { return }
            isCallAudioOverWiFi = source == .wifi
            callAudio.play(data)
            isCallAudioLive = callAudio.isActive
            if currentRelayedCall != nil {
                callAudio.updateSpeakerState()
            }
        case "call.record":
            guard let phone = packet.phone else { return }
            calls.insert(PhoneCall(contactName: packet.contactName ?? phone, phone: phone, direction: packet.detail ?? "outgoing", simID: packet.simID), at: 0)
            persistData()
        case "error":
            if let messageID = packet.messageID, markQueuedMessageFailed(messageID: messageID) {
                persistData()
            }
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
        notificationRules = LocalVault.load([String: NotificationRule].self, for: "notificationRules") ?? [:]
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
