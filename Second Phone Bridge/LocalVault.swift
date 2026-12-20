import Foundation
import CryptoKit
import Security

/// Encrypts synchronized contact, call and SMS snapshots before they are stored locally.
enum LocalVault {
    private static let service = "com.secondphonebridge.local-vault"

    static func save<T: Encodable>(_ value: T, for account: String) {
        guard let key = loadOrCreateKey(),
              let cleartext = try? JSONEncoder().encode(value),
              let sealed = try? AES.GCM.seal(cleartext, using: SymmetricKey(data: key)),
              let combined = sealed.combined else { return }
        UserDefaults.standard.set(combined, forKey: "bridge.vault.\(account)")
    }

    static func load<T: Decodable>(_ type: T.Type, for account: String) -> T? {
        guard let combined = UserDefaults.standard.data(forKey: "bridge.vault.\(account)"),
              let key = loadOrCreateKey(),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let cleartext = try? AES.GCM.open(box, using: SymmetricKey(data: key)) else { return nil }
        return try? JSONDecoder().decode(type, from: cleartext)
    }

    static func delete(_ account: String) {
        UserDefaults.standard.removeObject(forKey: "bridge.vault.\(account)")
    }

    /// Encrypted blobs (contact photos) kept as files in Application Support instead of UserDefaults.
    static func saveAttachment(_ data: Data, name: String) {
        guard let key = loadOrCreateKey(),
              let sealed = try? AES.GCM.seal(data, using: SymmetricKey(data: key)),
              let combined = sealed.combined,
              let directory = attachmentsDirectory() else { return }
        try? combined.write(to: directory.appendingPathComponent(fileName(for: name)), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    static func loadAttachment(name: String) -> Data? {
        guard let directory = attachmentsDirectory(),
              let combined = try? Data(contentsOf: directory.appendingPathComponent(fileName(for: name))),
              let key = loadOrCreateKey(),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let clear = try? AES.GCM.open(box, using: SymmetricKey(data: key)) else { return nil }
        return clear
    }

    static func deleteAttachments() {
        guard let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else { return }
        try? FileManager.default.removeItem(at: base.appendingPathComponent("VaultAttachments", isDirectory: true))
    }

    private static func attachmentsDirectory() -> URL? {
        guard let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else { return nil }
        let directory = base.appendingPathComponent("VaultAttachments", isDirectory: true)
        if !FileManager.default.fileExists(atPath: directory.path) {
            try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        }
        return directory
    }

    private static func fileName(for name: String) -> String {
        let digest = SHA256.hash(data: Data(name.utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private static func loadOrCreateKey() -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: "snapshot-key",
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        if SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess {
            return result as? Data
        }

        let key = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
        var item = query
        item.removeValue(forKey: kSecReturnData as String)
        item.removeValue(forKey: kSecMatchLimit as String)
        item[kSecValueData as String] = key
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { return nil }
        return key
    }
}
