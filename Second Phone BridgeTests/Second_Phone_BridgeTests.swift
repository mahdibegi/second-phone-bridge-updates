//
//  Second_Phone_BridgeTests.swift
//  Second Phone BridgeTests
//

import Testing
import CryptoKit
@testable import Second_Phone_Bridge

struct Second_Phone_BridgeTests {

    @Test func pairingIdAloneIsNotAcceptedAsAnAuthenticatedPairing() {
        let id = "abcdef0123456789"
        #expect(PairingPayload.isIDOnly(id))
        #expect((try? PairingPayload.parse(id)) == nil)
    }

    @Test func fullBluetoothQrRequiresAnUncompressedP256PublicKey() throws {
        let publicKey = P256.KeyAgreement.PrivateKey().publicKey.rawRepresentation
        let valid = PairingPayload(version: 2, pairingID: "abcdef0123456789", displayName: "Android", publicKey: publicKey.base64EncodedString())
        let encoded = try JSONEncoder().encode(valid)
        #expect(try PairingPayload.parse(String(decoding: encoded, as: UTF8.self)) == valid)

        let invalid = PairingPayload(version: 2, pairingID: valid.pairingID, displayName: valid.displayName, publicKey: Data([0x02]).base64EncodedString())
        let invalidData = try JSONEncoder().encode(invalid)
        #expect((try? PairingPayload.parse(String(decoding: invalidData, as: UTF8.self))) == nil)
    }

}
