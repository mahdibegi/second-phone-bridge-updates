package com.secondphonebridge.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSyncTest {
    @Test
    fun `maps only delivery report statuses Android actually provides`() {
        assertEquals("complete", BridgeProtocol.deliveryState(0))
        assertEquals("pending", BridgeProtocol.deliveryState(64))
        assertEquals("failed", BridgeProtocol.deliveryState(128))
        assertNull(BridgeProtocol.deliveryState(-1))
        assertNull(BridgeProtocol.deliveryState(7))
    }

    @Test
    fun `incoming fallback id is stable for the same message and differs by content`() {
        val first = BridgeProtocol.incomingFallbackId("+98 912 123 4567", 1_700_000_000_000L, "Hello")
        val same = BridgeProtocol.incomingFallbackId("+989121234567", 1_700_000_000_000L, "Hello")
        assertEquals(first, same)
        assertTrue(first.startsWith("rx-1700000000000-"))
        assertNotEquals(first, BridgeProtocol.incomingFallbackId("+989121234567", 1_700_000_000_001L, "Hello"))
        assertNotEquals(first, BridgeProtocol.incomingFallbackId("+989121234567", 1_700_000_000_000L, "Other"))
    }
}
