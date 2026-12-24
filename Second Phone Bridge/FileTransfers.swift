import Foundation
import CryptoKit
import UIKit
import UniformTypeIdentifiers

/// One picture or document the user picked to send to the Android phone.
struct FileTransfer: Identifiable, Equatable {
    enum State: Equatable {
        case waiting
        case sending
        case sent
        case failed
        case cancelled
    }

    var id: String
    var name: String
    var mime: String
    var size: Int
    var date: Date
    var state: State
    var progress: Double
    var savedAs: String?
    var errorText: String?
}

enum FileTransferSupport {
    /// Raw bytes per packet. 16 KB base64-encodes to ~22 KB, comfortably inside the BLE frames.
    static let chunkSize = 16_384
    /// Anything larger would tie up the Bluetooth link for hours.
    static let maxFileSize = 12 * 1024 * 1024

    static func sha256Hex(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    static func mimeType(for url: URL) -> String {
        if let type = UTType(filenameExtension: url.pathExtension) {
            return type.preferredMIMEType ?? "application/octet-stream"
        }
        return "application/octet-stream"
    }

    static func sizeText(_ bytes: Int) -> String {
        ByteCountFormatter.string(fromByteCount: Int64(bytes), countStyle: .file)
    }
}
