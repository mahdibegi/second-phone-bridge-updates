import Foundation
import UIKit
import Combine

/// Caches the contact photos synced from the Android phone, keyed by normalised phone number.
/// The photo bytes live encrypted in `LocalVault`; the decoded images stay in memory for the views.
@MainActor
final class ContactPhotoStore: ObservableObject {
    static let shared = ContactPhotoStore()

    private static let indexKey = "photoKeys"

    @Published private(set) var images: [String: UIImage] = [:]

    init() {
        let keys = LocalVault.load([String].self, for: Self.indexKey) ?? []
        var loaded: [String: UIImage] = [:]
        for key in keys {
            if let data = LocalVault.loadAttachment(name: key), let image = UIImage(data: data) {
                loaded[key] = image
            }
        }
        images = loaded
    }

    /// Digits and a leading plus are what identify the same number across contacts and conversations.
    static func key(for phone: String?) -> String? {
        guard let phone else { return nil }
        let key = phone.filter { $0.isNumber || $0 == "+" }
        return key.isEmpty ? nil : key
    }

    func image(for phone: String?) -> UIImage? {
        guard let key = Self.key(for: phone) else { return nil }
        return images[key]
    }

    func store(_ data: Data, for phone: String) {
        guard let key = Self.key(for: phone), let image = UIImage(data: data) else { return }
        LocalVault.saveAttachment(data, name: key)
        var keys = Set(LocalVault.load([String].self, for: Self.indexKey) ?? [])
        if keys.insert(key).inserted {
            LocalVault.save(Array(keys), for: Self.indexKey)
        }
        images[key] = image
    }

    func removeAll() {
        images.removeAll()
        LocalVault.deleteAttachments()
        LocalVault.delete(Self.indexKey)
    }
}
