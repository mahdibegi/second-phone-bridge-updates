package com.secondphonebridge.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class IncomingFileTransferTest {
    @Test
    fun `accepts only ordered unique chunks of the declared size and hash`() {
        val bytes = ByteArray(IncomingFileTransfer.CHUNK_SIZE + 7) { it.toByte() }
        val transfer = newTransfer("photo.bin", bytes)
        val first = bytes.copyOfRange(0, IncomingFileTransfer.CHUNK_SIZE)
        val last = bytes.copyOfRange(IncomingFileTransfer.CHUNK_SIZE, bytes.size)

        assertFalse(transfer.isComplete())
        assertFalse(transfer.append(1, last))
        assertTrue(transfer.append(0, first))
        assertFalse(transfer.append(0, first))
        assertFalse(transfer.append(1, ByteArray(last.size - 1)))
        assertTrue(transfer.append(1, last))
        assertTrue(transfer.isComplete())
    }

    @Test
    fun `rejects size count and checksum mismatches`() {
        val bytes = "verified content".toByteArray()
        assertIllegalArgument { IncomingFileTransfer.create("a.txt", "text/plain", bytes.size, 2, sha256(bytes)) }
        assertIllegalArgument { IncomingFileTransfer.create("a.txt", "text/plain", bytes.size, 1, "not-a-hash") }

        val transfer = newTransfer("a.txt", bytes, sha256("different".toByteArray()))
        assertTrue(transfer.append(0, bytes))
        val directory = Files.createTempDirectory("spb-bad-hash").toFile()
        try {
            var rejected = false
            try {
                transfer.save(directory)
            } catch (_: IllegalArgumentException) {
                rejected = true
            }
            assertTrue("a hash mismatch must not save a file", rejected)
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `saves atomically under a safe unique file name without overwriting`() {
        val bytes = "file bytes".toByteArray()
        val directory = Files.createTempDirectory("spb-files").toFile()
        try {
            val first = newTransfer("../../report.txt", bytes)
            assertTrue(first.append(0, bytes))
            assertEquals("report.txt", first.save(directory))
            assertArrayEquals(bytes, File(directory, "report.txt").readBytes())

            val second = newTransfer("../../report.txt", bytes)
            assertTrue(second.append(0, bytes))
            assertEquals("report (1).txt", second.save(directory))
            assertArrayEquals(bytes, File(directory, "report (1).txt").readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun newTransfer(name: String, bytes: ByteArray, hash: String = sha256(bytes)): IncomingFileTransfer {
        val chunks = (bytes.size + IncomingFileTransfer.CHUNK_SIZE - 1) / IncomingFileTransfer.CHUNK_SIZE
        return IncomingFileTransfer.create(name, "application/octet-stream", bytes.size, chunks, hash)
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private fun assertIllegalArgument(action: () -> Unit) {
        var rejected = false
        try {
            action()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("invalid transfer metadata must be rejected", rejected)
    }
}
