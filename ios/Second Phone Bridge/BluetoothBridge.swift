import Foundation
@preconcurrency import CoreBluetooth
import CryptoKit
import Security

@MainActor
final class BluetoothBridge: NSObject, ObservableObject {
    static let serviceID = CBUUID(string: "A18D3C80-5F6B-4CC9-91CB-2D7B4A490001")
    static let phoneToAppID = CBUUID(string: "A18D3C80-5F6B-4CC9-91CB-2D7B4A490002")
    static let appToPhoneID = CBUUID(string: "A18D3C80-5F6B-4CC9-91CB-2D7B4A490003")

    @Published private(set) var isConnected = false
    @Published private(set) var isSearching = false
    @Published private(set) var isNearby = false
    @Published private(set) var connectionState = "Not connected"

    var onPacket: ((BridgePacket) -> Void)?
    var onStatus: ((String) -> Void)?
    var onError: ((String) -> Void)?
    var onReconnect: (() -> Void)?

    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    private var receiveCharacteristic: CBCharacteristic?
    private var sendCharacteristic: CBCharacteristic?
    private var pairing: PairingPayload?
    private var privateKey: P256.KeyAgreement.PrivateKey?
    private var sessionKey: SymmetricKey?
    private var incomingBuffer = Data()
    private var outgoingFrames: [[Data]] = []
    private var audioFrames: [[Data]] = []
    private var activeFrameChunks: [Data] = []
    private var activeChunkIndex = 0
    private var queuedAudioChunks = 0
    private var isWriting = false
    private var hasConnectedBefore = false
    private var nearbyTimeout: DispatchWorkItem?
    private let maxFrameSize = 1_000_000
    private let maxAudioChunks = 40

    override init() {
        super.init()
        central = CBCentralManager(delegate: self, queue: .main)
    }

    func beginPairing(_ payload: PairingPayload) {
        do {
            let localKey = P256.KeyAgreement.PrivateKey()
            let payloadData = try JSONEncoder().encode(payload)
            UserDefaults.standard.set(payloadData, forKey: "bridge.pairing")

            // Keychain persistence is best-effort: the ECDH key is ephemeral and can be
            // regenerated on the next launch. A keychain policy/device error must not prevent
            // a valid Bluetooth pairing from starting.
            do {
                try KeychainStore.save(localKey.rawRepresentation, account: "bridge.local.private")
            } catch {
                KeychainStore.remove(account: "bridge.local.private")
            }
            configureSession(payload: payload, privateKey: localKey)
            scanIfReady()
        } catch {
            onError?("Could not prepare a secure pairing key: \(error.localizedDescription)")
        }
    }

    func restorePairing() {
        guard let payloadData = UserDefaults.standard.data(forKey: "bridge.pairing"),
              let stored = try? JSONDecoder().decode(PairingPayload.self, from: payloadData),
              let encoded = try? JSONEncoder().encode(stored),
              let text = String(data: encoded, encoding: .utf8),
              let payload = try? PairingPayload.parse(text) else {
            // Older ID-only records cannot authenticate the Android identity. Clear the
            // unusable record so the app asks for a full QR instead of showing "paired".
            if UserDefaults.standard.data(forKey: "bridge.pairing") != nil {
                forgetPairing()
                connectionState = "Pair again with the full Android QR code"
                onStatus?(connectionState)
            }
            return
        }

        let localKey: P256.KeyAgreement.PrivateKey
        if let keyData = KeychainStore.load(account: "bridge.local.private"),
           let storedKey = try? P256.KeyAgreement.PrivateKey(rawRepresentation: keyData) {
            localKey = storedKey
        } else {
            // Pairing can survive even when this installation cannot persist a keychain item.
            // A fresh ECDH key is exchanged securely with the Android phone at reconnect.
            localKey = P256.KeyAgreement.PrivateKey()
            KeychainStore.remove(account: "bridge.local.private")
            try? KeychainStore.save(localKey.rawRepresentation, account: "bridge.local.private")
        }
        configureSession(payload: payload, privateKey: localKey)
        scanIfReady()
    }

    private func configureSession(payload: PairingPayload, privateKey: P256.KeyAgreement.PrivateKey) {
        pairing = payload
        self.privateKey = privateKey
        sessionKey = nil
        // The scanned full QR pins the Android public key before the Bluetooth handshake begins.
        guard !payload.publicKey.isEmpty else { return }
        do {
            guard let remoteKeyData = Data(base64Encoded: payload.publicKey) else { throw PairingError.invalidCode }
            sessionKey = try sessionKey(with: privateKey, remoteRawKey: remoteKeyData, pairingID: payload.pairingID)
        } catch {
            onError?(PairingError.invalidCode.localizedDescription)
        }
    }

    private func sessionKey(with privateKey: P256.KeyAgreement.PrivateKey, remoteRawKey: Data, pairingID: String) throws -> SymmetricKey {
        let remoteKey = try P256.KeyAgreement.PublicKey(rawRepresentation: remoteRawKey)
        let sharedSecret = try privateKey.sharedSecretFromKeyAgreement(with: remoteKey)
        return sharedSecret.hkdfDerivedSymmetricKey(
            using: SHA256.self,
            salt: Data(pairingID.utf8),
            sharedInfo: Data("SecondPhoneBridge.v1".utf8),
            outputByteCount: 32
        )
    }

    /// The session key the QR pairing agreed on. The direct Wi-Fi audio channel reuses it for
    /// authentication, so no second pairing is needed and no server is involved.
    func audioSessionKey() -> SymmetricKey? { sessionKey }

    func send(_ packet: BridgePacket) {
        let hello = packet.type == "hello"
        guard isConnected || (hello && peripheral != nil && sendCharacteristic != nil) else {
            onError?("The Android phone is not connected.")
            return
        }
        do {
            let encoded: Data
            if hello {
                encoded = try JSONEncoder().encode(packet)
            } else if let sessionKey {
                let plain = try JSONEncoder().encode(packet)
                let sealed = try AES.GCM.seal(plain, using: sessionKey)
                let envelope = SecureEnvelope(type: "secure", combined: sealed.combined!.base64EncodedString())
                encoded = try JSONEncoder().encode(envelope)
            } else {
                onError?("The secure Bluetooth session is not ready yet.")
                return
            }
            enqueueFrame(encoded, realtime: packet.type == "call.audio.uplink")
        } catch {
            onError?("Could not send data over the secure connection.")
        }
    }

    func disconnect() {
        isSearching = false
        isNearby = false
        if let peripheral { central.cancelPeripheralConnection(peripheral) }
    }

    func forgetPairing() {
        disconnect()
        pairing = nil
        privateKey = nil
        sessionKey = nil
        isConnected = false
        isSearching = false
        isNearby = false
        incomingBuffer.removeAll()
        outgoingFrames.removeAll()
        audioFrames.removeAll()
        activeFrameChunks.removeAll()
        activeChunkIndex = 0
        queuedAudioChunks = 0
        isWriting = false
        UserDefaults.standard.removeObject(forKey: "bridge.pairing")
        UserDefaults.standard.removeObject(forKey: "bridge.peripheralID")
        KeychainStore.remove(account: "bridge.local.private")
    }

    /// One-tap reconnect for when the Android phone is nearby but the link did not form.
    func reconnectNow() {
        guard !isConnected, pairing != nil else { return }
        attemptDirectReconnect()
    }

    /// Keeps the automatic reconnect going when the app returns to the foreground
    /// or the screen locks; the bluetooth-central background mode keeps the
    /// scan and the connection running while the app is suspended.
    func keepAlive() {
        guard central.state == .poweredOn, pairing != nil, !isConnected else { return }
        if central.isScanning || peripheral != nil { scanIfReady(); return }
        attemptDirectReconnect()
    }

    /// Reconnects without waiting for an advertisement: the system may still
    /// hold the link, or remember the peripheral from the last session.
    private func attemptDirectReconnect() {
        guard central.state == .poweredOn, pairing != nil, !isConnected else { return }
        if let held = central.retrieveConnectedPeripherals(withServices: [Self.serviceID]).first {
            attach(peripheral: held)
            return
        }
        if let id = UserDefaults.standard.string(forKey: "bridge.peripheralID"),
           let uuid = UUID(uuidString: id),
           let remembered = central.retrievePeripherals(withIdentifiers: [uuid]).first {
            connectionState = "Reconnecting to \(pairing?.displayName ?? "your Android phone")…"
            onStatus?(connectionState)
            attach(peripheral: remembered)
            return
        }
        scanIfReady()
    }

    private func attach(peripheral newPeripheral: CBPeripheral) {
        central.stopScan()
        isSearching = false
        peripheral = newPeripheral
        newPeripheral.delegate = self
        central.connect(newPeripheral)
    }

    private func scanIfReady() {
        guard central.state == .poweredOn, pairing != nil else { return }
        guard !isConnected else { return }
        connectionState = "Looking for your Android phone…"
        onStatus?(connectionState)
        isSearching = true
        central.scanForPeripherals(withServices: [Self.serviceID], options: [CBCentralManagerScanOptionAllowDuplicatesKey: false])
    }

    private func enqueueFrame(_ body: Data, realtime: Bool = false) {
        guard body.count <= maxFrameSize else {
            onError?("The message is too large to send.")
            return
        }
        var length = UInt32(body.count).bigEndian
        var framed = Data(bytes: &length, count: MemoryLayout<UInt32>.size)
        framed.append(body)
        let chunkSize = max(20, (peripheral?.maximumWriteValueLength(for: .withResponse) ?? 20))
        var offset = 0
        var chunks: [Data] = []
        while offset < framed.count {
            let end = min(offset + chunkSize, framed.count)
            chunks.append(framed.subdata(in: offset..<end))
            offset = end
        }
        // Never interleave chunks of one frame with another frame in the byte stream.
        // Realtime audio is prioritized only at whole-frame boundaries and is dropped
        // when the backlog grows so stale speech is not played late.
        if realtime {
            guard queuedAudioChunks + chunks.count <= maxAudioChunks else { return }
            queuedAudioChunks += chunks.count
            audioFrames.append(chunks)
        } else {
            outgoingFrames.append(chunks)
        }
        pumpWriteQueue()
    }

    private func pumpWriteQueue() {
        guard !isWriting, let peripheral, let sendCharacteristic else { return }
        if activeChunkIndex >= activeFrameChunks.count {
            activeFrameChunks.removeAll(keepingCapacity: true)
            activeChunkIndex = 0
            if !audioFrames.isEmpty {
                activeFrameChunks = audioFrames.removeFirst()
                queuedAudioChunks = max(0, queuedAudioChunks - activeFrameChunks.count)
            } else if !outgoingFrames.isEmpty {
                activeFrameChunks = outgoingFrames.removeFirst()
            } else {
                return
            }
        }
        guard activeChunkIndex < activeFrameChunks.count else {
            pumpWriteQueue()
            return
        }
        let chunk = activeFrameChunks[activeChunkIndex]
        activeChunkIndex += 1
        isWriting = true
        peripheral.writeValue(chunk, for: sendCharacteristic, type: .withResponse)
    }

    private func receiveChunk(_ data: Data) {
        incomingBuffer.append(data)
        while incomingBuffer.count >= 4 {
            let rawLength = incomingBuffer.prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
            let length = Int(rawLength)
            guard length > 0, length <= maxFrameSize else {
                incomingBuffer.removeAll()
                onError?("The Android phone sent an invalid data frame.")
                return
            }
            guard incomingBuffer.count >= length + 4 else { return }
            let body = incomingBuffer.subdata(in: 4..<(4 + length))
            incomingBuffer.removeSubrange(0..<(4 + length))
            handleFrame(body)
        }
    }

    private func handleFrame(_ data: Data) {
        if let envelope = try? JSONDecoder().decode(SecureEnvelope.self, from: data), envelope.type == "secure" {
            guard let sessionKey,
                  let combined = Data(base64Encoded: envelope.combined),
                  let box = try? AES.GCM.SealedBox(combined: combined),
                  let plain = try? AES.GCM.open(box, using: sessionKey),
                  let packet = try? JSONDecoder().decode(BridgePacket.self, from: plain) else {
                onError?("Could not authenticate data from the Android phone.")
                return
            }
            if !isConnected {
                // Receiving a valid AES-GCM packet proves the Android phone owns the
                // private key bound to the scanned QR's public identity.
                isConnected = true
                connectionState = "Connected — authenticated"
                onStatus?(connectionState)
                if hasConnectedBefore { onReconnect?() }
                hasConnectedBefore = true
            }
            onPacket?(packet)
            return
        }
        guard let packet = try? JSONDecoder().decode(BridgePacket.self, from: data) else {
            onError?("The Android phone sent an unsupported message.")
            return
        }
        if packet.type == "hello.ack" {
            guard let pairing,
                  packet.pairingID == pairing.pairingID,
                  let expectedKey = Data(base64Encoded: pairing.publicKey),
                  let announcedKey = packet.publicKey.flatMap({ Data(base64Encoded: $0) }),
                  expectedKey == announcedKey else {
                onError?("The Android identity does not match the public key in the scanned pairing QR.")
                disconnect()
                return
            }
            if sessionKey == nil, let privateKey {
                do {
                    sessionKey = try sessionKey(with: privateKey, remoteRawKey: expectedKey, pairingID: pairing.pairingID)
                } catch {
                    onError?("Could not agree on a session key with the Android phone.")
                    disconnect()
                    return
                }
            }
            guard sessionKey != nil else {
                onError?("Could not establish an authenticated session with the Android phone.")
                disconnect()
                return
            }
        }
        onPacket?(packet)
    }
}

private struct SecureEnvelope: Codable {
    var type: String
    var combined: String
}

private enum KeychainStore {
    static func save(_ data: Data, account: String) throws {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.secondphonebridge.pairing",
            kSecAttrAccount as String: account
        ]
        let updatedValue: [String: Any] = [kSecValueData as String: data]
        let updateStatus = SecItemUpdate(query as CFDictionary, updatedValue as CFDictionary)
        if updateStatus == errSecSuccess { return }
        guard updateStatus == errSecItemNotFound else {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(updateStatus))
        }
        var item = query
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let addStatus = SecItemAdd(item as CFDictionary, nil)
        if addStatus == errSecSuccess { return }
        if addStatus == errSecDuplicateItem {
            let retryStatus = SecItemUpdate(query as CFDictionary, updatedValue as CFDictionary)
            guard retryStatus == errSecSuccess else {
                throw NSError(domain: NSOSStatusErrorDomain, code: Int(retryStatus))
            }
            return
        }
        throw NSError(domain: NSOSStatusErrorDomain, code: Int(addStatus))
    }

    static func load(account: String) -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.secondphonebridge.pairing",
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess else { return nil }
        return result as? Data
    }

    static func remove(account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.secondphonebridge.pairing",
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}

extension BluetoothBridge: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            // Tries the remembered link first, then falls back to scanning, so the
            // phones reconnect on their own the moment they are back in range.
            attemptDirectReconnect()
        case .poweredOff:
            isConnected = false
            isSearching = false
            connectionState = "Bluetooth is off"
            onStatus?(connectionState)
        case .unauthorized:
            connectionState = "Bluetooth access is not authorized"
            onStatus?(connectionState)
        case .unsupported:
            connectionState = "Bluetooth is not supported on this device"
            onStatus?(connectionState)
        case .resetting, .unknown:
            connectionState = "Bluetooth is starting"
            onStatus?(connectionState)
        @unknown default:
            connectionState = "Bluetooth is unavailable"
            onStatus?(connectionState)
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String: Any], rssi RSSI: NSNumber) {
        guard let pairing else { return }
        let prefix = String(pairing.pairingID.prefix(8)).uppercased()
        let expectedName = "SPB-\(prefix)"
        let advertisedName = (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? peripheral.name ?? ""
        guard advertisedName.uppercased() == expectedName else { return }
        UserDefaults.standard.set(peripheral.identifier.uuidString, forKey: "bridge.peripheralID")
        markNearby()
        attach(peripheral: peripheral)
        connectionState = "Connecting to \(pairing.displayName)…"
        onStatus?(connectionState)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        UserDefaults.standard.set(peripheral.identifier.uuidString, forKey: "bridge.peripheralID")
        // The BLE link is up, but the app remains disconnected until the encrypted
        // handshake has verified the Android identity.
        isConnected = false
        isSearching = false
        isNearby = false
        nearbyTimeout?.cancel()
        connectionState = "Connected — securing…"
        onStatus?(connectionState)
        peripheral.discoverServices([Self.serviceID])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        isConnected = false
        connectionState = "Could not connect. Retrying…"
        onStatus?(connectionState)
        scanIfReady()
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        isConnected = false
        receiveCharacteristic = nil
        sendCharacteristic = nil
        incomingBuffer.removeAll()
        outgoingFrames.removeAll()
        audioFrames.removeAll()
        activeFrameChunks.removeAll()
        activeChunkIndex = 0
        queuedAudioChunks = 0
        isWriting = false
        connectionState = "Connection lost — reconnecting…"
        onStatus?(connectionState)
        // The Android phone may still be within reach; a direct reconnect is faster
        // than waiting for its next advertisement, and scanning continues as a fallback.
        attemptDirectReconnect()
    }

    /// The Android phone is advertising nearby but the link is not up yet.
    private func markNearby() {
        guard !isConnected else { return }
        isNearby = true
        connectionState = "Android phone nearby but not linked"
        onStatus?(connectionState)
        nearbyTimeout?.cancel()
        let timeout = DispatchWorkItem { [weak self] in self?.isNearby = false }
        nearbyTimeout = timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + 60, execute: timeout)
    }
}

extension BluetoothBridge: CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard error == nil, let service = peripheral.services?.first(where: { $0.uuid == Self.serviceID }) else {
            onError?("The paired Android phone does not expose the bridge service.")
            disconnect()
            return
        }
        peripheral.discoverCharacteristics([Self.phoneToAppID, Self.appToPhoneID], for: service)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        guard error == nil, let characteristics = service.characteristics else { return }
        guard let receiveCharacteristic = characteristics.first(where: { $0.uuid == Self.phoneToAppID }),
              let sendCharacteristic = characteristics.first(where: { $0.uuid == Self.appToPhoneID }) else {
            onError?("The paired Android phone is missing a required bridge channel.")
            disconnect()
            return
        }
        self.receiveCharacteristic = receiveCharacteristic
        self.sendCharacteristic = sendCharacteristic
        peripheral.setNotifyValue(true, for: receiveCharacteristic)
        // A larger ATT MTU means fewer round trips per call-audio frame.
        peripheral.maximumWriteValueLength(for: .withResponse)
        guard let pairing, let privateKey else { return }
        let localPublicKey = privateKey.publicKey.rawRepresentation.base64EncodedString()
        send(BridgePacket(type: "hello", pairingID: pairing.pairingID, publicKey: localPublicKey))
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        if let error { onError?("Could not enable secure Bluetooth notifications: \(error.localizedDescription)") }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard error == nil, let data = characteristic.value else { return }
        receiveChunk(data)
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        isWriting = false
        if let error {
            // A failed write leaves a partially transmitted frame. Reconnect and let the
            // next authenticated sync rebuild state instead of sending corrupted bytes.
            outgoingFrames.removeAll()
            audioFrames.removeAll()
            activeFrameChunks.removeAll()
            activeChunkIndex = 0
            queuedAudioChunks = 0
            onError?("Bluetooth write failed: \(error.localizedDescription)")
            central.cancelPeripheralConnection(peripheral)
            return
        }
        pumpWriteQueue()
    }
}
