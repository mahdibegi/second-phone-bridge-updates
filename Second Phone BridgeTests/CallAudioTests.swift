//
//  CallAudioTests.swift
//  Second Phone BridgeTests
//

import Testing
import Foundation
@testable import Second_Phone_Bridge

struct CallAudioTests {

    @Test func capabilityReadsEveryWireValue() {
        #expect(CallAudioCapability(raw: "twoWay") == .twoWay)
        #expect(CallAudioCapability(raw: "downlinkOnly") == .downlinkOnly)
        #expect(CallAudioCapability(raw: "unsupported") == .unsupported)
        #expect(CallAudioCapability(raw: nil) == .unknown)
        #expect(CallAudioCapability(raw: "nonsense") == .unknown)
    }

    @Test func onlyAudibleCapabilitiesStartRelay() {
        #expect(CallAudioCapability.twoWay.canHearCaller)
        #expect(CallAudioCapability.downlinkOnly.canHearCaller)
        #expect(!CallAudioCapability.unsupported.canHearCaller)
        #expect(!CallAudioCapability.unknown.canHearCaller)

        // Talking through the iPhone needs the two-way path only.
        #expect(CallAudioCapability.twoWay.canCarryMicrophone)
        #expect(!CallAudioCapability.downlinkOnly.canCarryMicrophone)
    }

    @Test func mulawRoundTripKeepsTheSignal() {
        // A sine sweep must survive encoding and decoding with a small, bounded error.
        for index in 0..<800 {
            let angle = Double(index) / 800.0 * 2 * .pi * 4
            let sample = Int16(sin(angle) * 12000)
            let restored = G711.expand(G711.compress(sample))
            #expect(abs(Int(restored) - Int(sample)) <= 512)
        }
    }

    @Test func mulawMatchesTheStandardTable() {
        // Values from the G.711 µ-law definition, so both phones stay byte compatible.
        #expect(G711.compress(0) == 0xFF)
        #expect(G711.compress(Int16.max) == 0x80)
        #expect(G711.compress(Int16.min) == 0x00)
        #expect(G711.expand(0xFF) == 0)
        #expect(G711.expand(0x80) == 32124)
        #expect(G711.expand(0x00) == -32124)
    }

    @Test func fullRangeRoundTripStaysBounded() {
        var sample: Int32 = -32767
        while sample <= 32767 {
            let restored = G711.expand(G711.compress(Int16(sample)))
            #expect(abs(Int(restored) - Int(sample)) <= 1024)
            sample += 137
        }
    }

    @Test func encodedFrameIsOneBytePerSample() {
        let samples = (0..<160).map { Int16($0 * 100) }
        #expect(G711.encode(samples).count == 160)
        #expect(G711.decode(G711.encode(samples)).count == 160)
    }

    @Test func audioPacketsCarryPayloadOverTheWire() throws {
        let packet = BridgePacket(type: "call.audio", audio: "AAAA", audioSequence: 7)
        let data = try JSONEncoder().encode(packet)
        let restored = try JSONDecoder().decode(BridgePacket.self, from: data)
        #expect(restored.type == "call.audio")
        #expect(restored.audio == "AAAA")
        #expect(restored.audioSequence == 7)
    }

    @Test func uplinkPacketIsDistinguishableFromDownlink() throws {
        let packet = BridgePacket(type: "call.audio.uplink", audio: "////", audioSequence: 1)
        let data = try JSONEncoder().encode(packet)
        let restored = try JSONDecoder().decode(BridgePacket.self, from: data)
        #expect(restored.type == "call.audio.uplink")
        #expect(restored.audioCapability == nil)
    }

    @Test func unsupportedAudioIsReportedHonestly() throws {
        let packet = BridgePacket(
            type: "call.audio_status",
            audioCapability: "unsupported",
            detail: "This Android phone does not share cellular call audio with apps"
        )
        let data = try JSONEncoder().encode(packet)
        let restored = try JSONDecoder().decode(BridgePacket.self, from: data)
        #expect(CallAudioCapability(raw: restored.audioCapability) == .unsupported)
        #expect(restored.detail?.isEmpty == false)
    }
}