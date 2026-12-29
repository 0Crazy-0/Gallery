package org.fossify.gallery.vault

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.Closeable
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
private const val ITEM_KEYS_DIRECTORY = "item_keys"
private const val ITEM_KEY_HKDF_SALT = "gallery.vault.v1"
private const val ITEM_KEY_HKDF_INFO = "item_keys"
private const val ITEM_KEY_IV_SIZE_BYTES = 12
private const val ITEM_KEY_MIN_DATA_SIZE_BYTES = 16
private const val ITEM_KEY_MAX_DATA_SIZE_BYTES = 256

/** The encrypted files of the vault, named after ids so that they say nothing about their content. */
internal class VaultBlobs(
    directory: File,
    private val masterKey: ByteArray,
    private val directorySync: (File) -> Unit = File::syncDirectory
) {
    private val blobDirectory = File(directory, "blobs")
    private val thumbnailDirectory = File(directory, "thumbs")
    private val itemKeyDirectory = File(directory, ITEM_KEYS_DIRECTORY)
    private val streaming =
        AesGcmHkdfStreaming(masterKey, HKDF_ALGORITHM, VAULT_KEY_SIZE_BYTES, SEGMENT_SIZE_BYTES, 0)
    private val itemKeyWrapKey by lazy {
        VaultCrypto.hkdf(masterKey, ITEM_KEY_HKDF_SALT.toByteArray(), ITEM_KEY_HKDF_INFO.toByteArray())
    }

    fun blob(id: String) = File(blobDirectory, id)

    fun temporaryBlob(id: String) = File(blobDirectory, "$id.tmp")

    fun thumbnail(id: String) = File(thumbnailDirectory, id)

    fun itemKeyFile(id: String) = File(itemKeyDirectory, id)

    /**
     * Seals a per-item encryption key under [masterKey] so the blob does not need to be re-encrypted on ingest.
     *
     * Callers passing [syncDirectory] = false MUST call [syncItemKeysDirectory] before recording any catalog row
     * that references this item id.
     */
    fun saveItemKey(id: String, itemKey: ByteArray, syncDirectory: Boolean = true) {
        require(itemKey.size == VAULT_KEY_SIZE_BYTES) { "Invalid item key size" }
        val box = VaultCrypto.seal(itemKeyWrapKey, itemKey, itemKeyAad(id))
        itemKeyFile(id).writeAtomically(syncDirectory = false) { output ->
            output.writeInt(box.iv.size)
            output.write(box.iv)
            output.writeInt(box.data.size)
            output.write(box.data)
        }
        if (syncDirectory) {
            syncItemKeysDirectory()
        }
    }

    /** Makes recently saved item key files durable in the directory before catalog writes reference them. */
    fun syncItemKeysDirectory() {
        directorySync(itemKeyDirectory)
    }

    /** Encrypts [source] into the temporary blob and returns the SHA-256 of what was read. */
    fun encrypt(id: String, source: File): String = source.inputStream().use { input ->
        encrypt(id, input)
    }

    /** Encrypts [input] into the temporary blob and returns the SHA-256 of what was read. */
    fun encrypt(id: String, input: InputStream): String {
        return seal(id, temporaryBlob(id), id) { input.copyHashing(it) }
    }

    fun encrypt(id: String, content: ByteArray): String {
        return seal(id, temporaryBlob(id), id) { content.inputStream().copyHashing(it) }
    }

    /** Whether [file], a blob of [id], decrypts to exactly the content with that [sha256]. */
    fun matches(file: File, id: String, sha256: String): Boolean {
        return try {
            open(id, file, id).use { it.copyHashing() } == sha256
        } catch (ignored: IOException) {
            false
        }
    }

    /** Like [matches], with the key of [id] at hand instead of the saved one, which may not be there yet. */
    fun matches(file: File, id: String, sha256: String, itemKey: ByteArray): Boolean {
        return try {
            decrypting(streamingWith(itemKey), file, id).use { it.copyHashing() } == sha256
        } catch (ignored: IOException) {
            false
        }
    }

    /** Whether there is a copy of [id] long enough to hold [size] bytes, which does not prove that it does. */
    fun mayBeWhole(id: String, size: Long): Boolean {
        val temporary = temporaryBlob(id)
        // encrypting only adds to the size
        return blob(id).isFile || temporary.isFile && temporary.length() >= size
    }

    /**
     * The SHA-256 of a whole copy of [id], which the journal may not have recorded as verified, or null if there is
     * none. Only verified copies get published. A temporary one has to hold [size] bytes: as it is authenticated,
     * decrypting it to the end proves that they are the ones that were written.
     */
    fun recoverableHash(id: String, size: Long): String? {
        val isPublished = blob(id).isFile
        val copy = if (isPublished) blob(id) else temporaryBlob(id)
        // one that is shorter than that cannot be whole, which saves decrypting it
        if (!mayBeWhole(id, size)) {
            return null
        }

        var count = 0L
        val counter = object : OutputStream() {
            override fun write(byte: Int) {
                count++
            }

            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                count += length
            }
        }

        return try {
            val sha256 = open(id, copy, id).use { it.copyHashing(counter) }
            sha256.takeIf { isPublished || count == size }
        } catch (ignored: IOException) {
            null
        }
    }

    fun publish(id: String) {
        Files.move(temporaryBlob(id).toPath(), blob(id).toPath(), StandardCopyOption.ATOMIC_MOVE)
        directorySync(blobDirectory)
    }

    /**
     * Moves into place a verified copy that [publish] left behind, without asking for it to be synced. Returns
     * whether the blob is there. Only for ids that are recorded as verified, or whose whole copy was just read.
     *
     * Callers MUST get true from [trySyncBlobDirectory] before recording the item as stored, or deleting anything
     * that could be needed to finish the publication.
     */
    fun publishLeftBehind(id: String): Boolean {
        if (!blob(id).isFile && temporaryBlob(id).isFile) {
            temporaryBlob(id).renameTo(blob(id))
        }
        return blob(id).isFile
    }

    /**
     * Makes the blobs moved into place stay there after a power loss, including those whose publication failed
     * halfway. Returns false if that could not be done.
     */
    fun trySyncBlobDirectory(): Boolean = blobDirectory.trySyncDirectory()

    fun writeThumbnail(id: String, content: ByteArray) {
        seal(id, thumbnail(id), "$id/thumb") { it.write(content) }
        directorySync(thumbnailDirectory)
    }

    fun decrypt(id: String, target: File) {
        open(id, blob(id), id).use { input ->
            target.outputStream().use { input.copyHashing(it) }
        }
        target.sync()
    }

    fun openThumbnail(id: String): InputStream = open(id, thumbnail(id), "$id/thumb")

    fun openBlob(id: String): InputStream = open(id, blob(id), id)

    fun openSeekableBlob(id: String): SeekableByteChannel {
        val channel = FileChannel.open(blob(id).toPath(), StandardOpenOption.READ)
        return try {
            streamingFor(id).newSeekableDecryptingChannel(channel, id.toByteArray())
        } catch (error: GeneralSecurityException) {
            closeSuppressing(channel, error)
            throw IOException("Could not decrypt", error)
        } catch (error: Throwable) {
            closeSuppressing(channel, error)
            throw error
        }
    }

    /** Deletes all vault files for [id]. Returns false if any file still exists afterward. */
    fun delete(id: String): Boolean {
        return listOf(temporaryBlob(id), blob(id), thumbnail(id), itemKeyFile(id))
            .count { file -> !file.delete() && file.exists() } == 0
    }

    private fun <T> seal(itemId: String, target: File, associatedData: String, write: (OutputStream) -> T): T {
        target.parentFile?.ensureDirectory()
        val result = try {
            FileOutputStream(target).use { file ->
                streamingFor(itemId).newEncryptingStream(file, associatedData.toByteArray()).use(write)
            }
        } catch (error: GeneralSecurityException) {
            throw IOException("Could not encrypt", error)
        }

        target.sync()
        return result
    }

    private fun open(itemId: String, file: File, associatedData: String): InputStream {
        return decrypting(streamingFor(itemId), file, associatedData)
    }

    private fun decrypting(cipher: AesGcmHkdfStreaming, file: File, associatedData: String): InputStream {
        val input = file.inputStream()
        return try {
            cipher.newDecryptingStream(input, associatedData.toByteArray())
        } catch (error: GeneralSecurityException) {
            closeSuppressing(input, error)
            throw IOException("Could not decrypt", error)
        } catch (error: Throwable) {
            closeSuppressing(input, error)
            throw error
        }
    }

    private fun closeSuppressing(closeable: Closeable, cause: Throwable) {
        try {
            closeable.close()
        } catch (closeError: Throwable) {
            cause.addSuppressed(closeError)
        }
    }

    private fun streamingFor(id: String): AesGcmHkdfStreaming {
        val file = itemKeyFile(id)
        if (!file.isFile) {
            return streaming
        }
        val itemKey = loadItemKey(id, file) ?: throw IOException("Could not unwrap item key")
        return try {
            streamingWith(itemKey)
        } finally {
            itemKey.fill(0)
        }
    }

    private fun streamingWith(itemKey: ByteArray) =
        AesGcmHkdfStreaming(itemKey, HKDF_ALGORITHM, VAULT_KEY_SIZE_BYTES, SEGMENT_SIZE_BYTES, 0)

    private fun loadItemKey(id: String, file: File): ByteArray? {
        return try {
            val box = file.readData { input ->
                val ivSize = input.readInt()
                if (ivSize != ITEM_KEY_IV_SIZE_BYTES) {
                    return@readData null
                }
                val iv = ByteArray(ivSize).also(input::readFully)
                val dataSize = input.readInt()
                if (dataSize !in ITEM_KEY_MIN_DATA_SIZE_BYTES..ITEM_KEY_MAX_DATA_SIZE_BYTES) {
                    return@readData null
                }
                val data = ByteArray(dataSize).also(input::readFully)
                VaultSealedBox(iv, data)
            } ?: return null
            VaultCrypto.open(itemKeyWrapKey, box, itemKeyAad(id))
                ?.takeIf { it.size == VAULT_KEY_SIZE_BYTES }
        } catch (ignored: IOException) {
            null
        }
    }

    private fun itemKeyAad(id: String): ByteArray = "itemkey:$id".toByteArray()
}
