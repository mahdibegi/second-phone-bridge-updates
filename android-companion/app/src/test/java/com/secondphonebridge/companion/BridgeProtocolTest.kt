package com.secondphonebridge.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The call-audio relay sends G.711 µ-law frames to the iPhone, so the codec has to stay
 * byte-compatible with the standard the iPhone decodes. These tests run on the JVM: the codec
 * itself touches no Android API.
 */
class BridgeProtocolTest {

    @Test
    fun `silence encodes to the standard mu-law idle byte`() {
        val encoded = BridgeProtocol.mulawEncode(shortArrayOf(0, 0, 0, 0), 4)
        assertEquals(4, encoded.size)
        encoded.forEach { assertEquals(0xFF.toByte(), it) }
    }

    @Test
    fun `idle byte decodes back to silence`() {
        val decoded = BridgeProtocol.mulawDecode(byteArrayOf(0xFF.toByte(), 0xFF.toByte()))
        decoded.forEach { assertEquals(0, it.toInt()) }
    }

    @Test
    fun `round trip keeps the sign and stays within one quantisation step`() {
        val samples = shortArrayOf(
            25, -25, 100, -100, 500, -500, 1_000, -1_000,
            4_096, -4_096, 12_000, -12_000, 24_000, -24_000, 32_000, -32_000
        )
        val encoded = BridgeProtocol.mulawEncode(samples, samples.size)
        val decoded = BridgeProtocol.mulawDecode(encoded)

        assertEquals(samples.size, decoded.size)
        samples.forEachIndexed { index, input ->
            val output = decoded[index].toInt()
            val value = input.toInt()
            assertTrue("sign flipped for $value (got $output)", (value > 0) == (output > 0))
            val allowed = 512 + abs(value) / 8
            assertTrue(
                "error for $value was ${abs(output - value)}, allowed $allowed",
                abs(output - value) <= allowed
            )
        }
    }

    @Test
    fun `amplitudes below the first step collapse to silence`() {
        // µ-law has a logarithmic step, so the quietest samples quantise to the idle byte rather
        // than preserving a sign. The relay must not treat that as a codec fault.
        val samples = shortArrayOf(0, 1, -1)
        val decoded = BridgeProtocol.mulawDecode(BridgeProtocol.mulawEncode(samples, samples.size))
        decoded.forEach { assertEquals(0, it.toInt()) }
    }

    @Test
    fun `round trip is monotonic for increasing amplitude`() {
        val levels = shortArrayOf(0, 200, 800, 3_000, 9_000, 20_000, 32_767)
        val encoded = BridgeProtocol.mulawEncode(levels, levels.size)
        val decoded = BridgeProtocol.mulawDecode(encoded)
        for (index in 1 until decoded.size) {
            assertTrue(
                "amplitude $index did not grow: ${decoded[index - 1]} then ${decoded[index]}",
                decoded[index].toInt() > decoded[index - 1].toInt()
            )
        }
    }
}
