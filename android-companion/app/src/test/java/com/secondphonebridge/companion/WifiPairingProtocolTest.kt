package com.secondphonebridge.companion

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiPairingProtocolTest {
    @Test
    fun `lists unique host candidate addresses from an answer sdp`() {
        val sdp = listOf(
            "v=0",
            "a=candidate:1 1 udp 2122260223 192.168.43.1 54400 typ host generation 0 network-cost 900",
            "a=candidate:2 1 udp 2122260223 10.20.30.40 54400 typ host generation 0",
            "a=candidate:3 1 udp 2122260223 192.168.43.1 54400 typ host generation 0",
            "a=candidate:4 1 udp 1686052607 203.0.113.5 3478 typ srflx raddr 192.168.43.1 rport 54400",
            "a=candidate:5 1 tcp 1518280447 192.168.43.1 9 typ host tcptype active"
        ).joinToString("\r\n")

        assertEquals(listOf("192.168.43.1", "10.20.30.40"), WifiPairingProtocol.hostCandidateAddresses(sdp))
    }

    @Test
    fun `ignores relay and missing candidates`() {
        val sdp = "a=candidate:1 1 udp 41885439 198.51.100.7 3478 typ relay raddr 192.168.43.1 rport 54400"

        assertEquals(emptyList<String>(), WifiPairingProtocol.hostCandidateAddresses(sdp))
        assertEquals(emptyList<String>(), WifiPairingProtocol.hostCandidateAddresses(""))
    }
}
