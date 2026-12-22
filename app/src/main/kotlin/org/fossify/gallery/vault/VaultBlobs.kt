package org.fossify.gallery.vault

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException

// with a 256 bit key and no first segment offset, these are the parameters of AES256_GCM_HKDF_1MB
private const val HKDF_ALGORITHM = "HmacSha256"
private const val SEGMENT_SIZE_BYTES = 1_048_576

/** The encrypted files of the vault, named after ids so that they say nothing about their content. */
internal class VaultBlobs(directory: File, masterKey: ByteArray) {
    private val blobDirectory = File(directory, "blobs")
    private val thumbnailDirectory = File(directory, "thumbs")
    private val streaming =
        AesGcmHkdfStreaming(masterKey, HKDF_ALGORITHM, VAULT_KEY_SIZE_BYTES, SEGMENT_SIZE_BYTES, 0)

    fun blob(id: String) = File(blobDirectory, id)

    fun temporaryBlob(id: String) = File(blobDirectory, "$id.tmp")

    fun thumbnail(id: String) = File(thumbnailDirectory, id)

    /** Encrypts [source] into the temporary blob and returns the SHA-256 of what was read. */
    fun encrypt(id: String, source: File): String = source.inputStream().use { input ->
        seal(temporaryBlob(id), id) { input.copyHashing(it) }
    }

    fun encrypt(id: String, content: ByteArray): String {
        return seal(temporaryBlob(id), id) { content.inputStream().copyHashing(it) }
    }

    /** Whether [file], a blob of [id], decrypts to exactly the content with that [sha256]. */
    fun matches(file: File, id: String, sha256: String): Boolean {
        return try {
            open(file, id).use { it.copyHashing() } == sha256
        } catch (ignored: IOException) {
            false
        }
    }

    fun publish(id: String) {
        Files.move(temporaryBlob(id).toPath(), blob(id).toPath(), StandardCopyOption.ATOMIC_MOVE)
        blobDirectory.syncDirectory()
    }

    fun writeThumbnail(id: String, content: ByteArray) {
        seal(thumbnail(id), "$id/thumb") { it.write(content) }
        thumbnailDirectory.syncDirectory()
    }

    fun decrypt(id: String, target: File) {
        open(blob(id), id).use { input ->
            target.outputStream().use { input.copyHashing(it) }
        }
        target.sync()
    }

    fun openThumbnail(id: String): InputStream = open(thumbnail(id), "$id/thumb")

    fun openBlob(id: String): InputStream = open(blob(id), id)

    fun openSeekableBlob(id: String): SeekableByteChannel {
        val channel = FileChannel.open(blob(id).toPath(), StandardOpenOption.READ)
        return try {
            streaming.newSeekableDecryptingChannel(channel, id.toByteArray())
        } catch (error: GeneralSecurityException) {
            channel.close()
            throw IOException("Could not decrypt", error)
        }
    }

    fun delete(id: String) {
        temporaryBlob(id).delete()
        blob(id).delete()
        thumbnail(id).delete()
    }

    private fun <T> seal(target: File, associatedData: String, write: (OutputStream) -> T): T {
        target.parentFile?.ensureDirectory()
        val result = try {
            FileOutputStream(target).use { file ->
                streaming.newEncryptingStream(file, associatedData.toByteArray()).use(write)
            }
        } catch (error: GeneralSecurityException) {
            throw IOException("Could not encrypt", error)
        }

        target.sync()
        return result
    }

    private fun open(file: File, associatedData: String): InputStream {
        val input = file.inputStream()
        return try {
            streaming.newDecryptingStream(input, associatedData.toByteArray())
        } catch (error: GeneralSecurityException) {
            input.close()
            throw IOException("Could not decrypt", error)
        }
    }
}
