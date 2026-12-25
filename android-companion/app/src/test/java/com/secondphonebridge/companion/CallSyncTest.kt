package com.secondphonebridge.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallSyncTest {
    @Test
    fun `maps Android call log types to the three PWA directions`() {
        assertEquals("incoming", BridgeProtocol.callDirection(1))
        assertEquals("outgoing", BridgeProtocol.callDirection(2))
        assertEquals("missed", BridgeProtocol.callDirection(3))
        assertEquals("missed", BridgeProtocol.callDirection(4))
        assertEquals("missed", BridgeProtocol.callDirection(5))
        assertEquals("missed", BridgeProtocol.callDirection(6))
        assertEquals("incoming", BridgeProtocol.callDirection(7))
    }

    @Test
    fun `reports only real number presentation restrictions`() {
        assertNull(BridgeProtocol.callNumberPresentation(1))
        assertEquals("private", BridgeProtocol.callNumberPresentation(2))
        assertEquals("unknown", BridgeProtocol.callNumberPresentation(3))
        assertEquals("payphone", BridgeProtocol.callNumberPresentation(4))
        assertNull(BridgeProtocol.callNumberPresentation(0))
    }
}
