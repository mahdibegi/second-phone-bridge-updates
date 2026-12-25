import Foundation
import AVFoundation
import CallKit

/// Presents the Android phone's calls through the iPhone call interface, so a call that is
/// really running on the Android SIM can be answered, spoken into and ended on the iPhone.
final class CallCoordinator: NSObject, CXProviderDelegate {
    var onAction: ((String, UUID) -> Void)?
    /// Called when the call audio session is handed to this app, and again when it is taken back.
    var onAudioSessionChange: ((Bool) -> Void)?
    private let provider: CXProvider
    private let controller = CXCallController()
    private var activeCallIDs = Set<UUID>()
    /// Calls whose end was requested by the app itself (because the Android phone already hung up),
    /// so the end action is not sent back to the Android phone a second time.
    private var internallyEndedIDs = Set<UUID>()
    var hasActiveCall: Bool { !activeCallIDs.isEmpty }

    override init() {
        let configuration = CXProviderConfiguration(localizedName: "Second Phone Bridge")
        configuration.supportsVideo = false
        configuration.maximumCallGroups = 1
        configuration.maximumCallsPerCallGroup = 1
        configuration.supportedHandleTypes = [.phoneNumber]
        provider = CXProvider(configuration: configuration)
        super.init()
        provider.setDelegate(self, queue: .main)
    }

    func reportIncoming(name: String, phone: String) {
        let uuid = UUID()
        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .phoneNumber, value: phone)
        update.localizedCallerName = name
        update.hasVideo = false
        provider.reportNewIncomingCall(with: uuid, update: update) { [weak self] error in
            if error == nil { self?.activeCallIDs.insert(uuid) }
        }
    }

    /// Shows the iPhone call screen for a call that the Android phone is about to dial.
    func startOutgoing(name: String, phone: String) {
        let uuid = UUID()
        let handle = CXHandle(type: .phoneNumber, value: phone)
        let action = CXStartCallAction(call: uuid, handle: handle)
        action.contactIdentifier = name
        controller.request(CXTransaction(actions: [action])) { [weak self] error in
            guard let self, error == nil else { return }
            self.activeCallIDs.insert(uuid)
            let update = CXCallUpdate()
            update.remoteHandle = handle
            update.localizedCallerName = name
            self.provider.reportCall(with: uuid, updated: update)
        }
    }

    /// Clears the iPhone call screen when the Android phone reports the call has ended.
    func finishActiveCall() {
        for id in activeCallIDs {
            internallyEndedIDs.insert(id)
            controller.request(CXTransaction(actions: [CXEndCallAction(call: id)])) { _ in }
        }
        activeCallIDs.removeAll()
    }

    func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        onAction?("call.answer", action.callUUID)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        if internallyEndedIDs.remove(action.callUUID) == nil {
            onAction?("call.end", action.callUUID)
        }
        activeCallIDs.remove(action.callUUID)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        onAction?("call.requesting", action.callUUID)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        onAudioSessionChange?(true)
    }

    func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {
        onAudioSessionChange?(false)
    }

    func providerDidReset(_ provider: CXProvider) {
        activeCallIDs.removeAll()
    }
}