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
