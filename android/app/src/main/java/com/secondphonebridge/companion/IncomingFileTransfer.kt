package com.secondphonebridge.companion

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

/** Validates a bounded, ordered native-iOS-to-Android file transfer before it is saved. */
internal class IncomingFileTransfer private constructor(
    val name: String,
    val mime: String,
    val size: Int,
    val chunkCount: Int,
    private val expectedSha256: String
) {
    private val chunks = ArrayList<ByteArray>(chunkCount)
    private var receivedBytes = 0

    fun append(index: Int, data: ByteArray): Boolean {
        if (index != chunks.size || index !in 0 until chunkCount) return false
        val expectedSize = minOf(CHUNK_SIZE, size - receivedBytes)
        if (data.size != expectedSize) return false
        chunks.add(data.copyOf())
        receivedBytes += data.size
        return true
    }

    fun isComplete(): Boolean = chunks.size == chunkCount && receivedBytes == size

    fun save(directory: File): String {
        val bytes = verifiedBytes()
        require(directory.isDirectory || directory.mkdirs()) { "Could not create the received-files folder" }
        val temporary = File.createTempFile(".phonebridge-", ".part", directory)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            val destination = uniqueDestination(directory, name)
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath())
            }
            return destination.name
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun verifiedBytes(): ByteArray {
        require(isComplete()) { "The file is missing one or more chunks" }
        val bytes = ByteArray(size)
        var offset = 0
        chunks.forEach { chunk ->
            chunk.copyInto(bytes, offset)
            offset += chunk.size
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        require(MessageDigest.isEqual(actual.toByteArray(Charsets.US_ASCII), expectedSha256.toByteArray(Charsets.US_ASCII))) {
            "The received file failed its SHA-256 check"
        }
        return bytes
    }

    private fun uniqueDestination(directory: File, requestedName: String): File {
        var candidate = File(directory, requestedName)
        if (!candidate.exists()) return candidate
        val dot = requestedName.lastIndexOf('.')
        val stem = if (dot > 0) requestedName.substring(0, dot) else requestedName
        val extension = if (dot > 0) requestedName.substring(dot) else ""
        var suffix = 1
        do {
            candidate = File(directory, "$stem ($suffix)$extension")
            suffix += 1
        } while (candidate.exists())
        return candidate
    }

    companion object {
        const val CHUNK_SIZE = 16_384
        const val MAX_FILE_BYTES = 12 * 1024 * 1024

        fun create(name: String, mime: String, size: Int, chunkCount: Int, sha256: String): IncomingFileTransfer {
            require(name.isNotBlank() && name.length <= 512) { "Invalid file name" }
            require(mime.length <= 128) { "Invalid file type" }
            require(size in 1..MAX_FILE_BYTES) { "File size is outside the supported limit" }
            val requiredChunks = (size + CHUNK_SIZE - 1) / CHUNK_SIZE
            require(chunkCount == requiredChunks) { "File chunk count does not match its size" }
            require(sha256.matches(Regex("[0-9a-fA-F]{64}"))) { "File SHA-256 is missing or invalid" }
            return IncomingFileTransfer(safeName(name), mime, size, chunkCount, sha256.lowercase(Locale.ROOT))
        }

        private fun safeName(rawName: String): String {
            val leaf = rawName.replace('\\', '/').substringAfterLast('/')
            val sanitized = leaf.map { character ->
                if (character.code < 32 || character in "<>:\"/\\|?*") '_' else character
            }.joinToString("").trim().trim('.').take(120)
            return sanitized.ifBlank { "file" }
        }
    }
}
