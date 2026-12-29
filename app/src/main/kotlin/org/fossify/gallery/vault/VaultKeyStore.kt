package org.fossify.gallery.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

private const val KEY_FILE_NAME = "keys"
private const val KEY_FILE_VERSION = 1
private const val MAX_FIELD_SIZE_BYTES = 1024

internal class VaultPinSlot(val salt: ByteArray, val iterations: Int, val box: VaultSealedBox)

internal class VaultRecoverySlot(val salt: ByteArray, val box: VaultSealedBox)

/** The master key, wrapped once for every way of opening the vault. Nothing here is usable on its own. */
internal class VaultKeys(
    val id: String,
    val pin: VaultPinSlot?,
    val recovery: VaultRecoverySlot,
    val biometric: VaultSealedBox?
) {
    val pinKeyAlias get() = "${VAULT_KEY_ALIAS_PREFIX}pin_$id"
    val biometricKeyAlias get() = "${VAULT_KEY_ALIAS_PREFIX}bio_$id"

    fun withPin(slot: VaultPinSlot?) = VaultKeys(id, slot, recovery, biometric)

    fun withRecovery(slot: VaultRecoverySlot) = VaultKeys(id, pin, slot, biometric)

    fun withBiometric(box: VaultSealedBox?) = VaultKeys(id, pin, recovery, box)
}

internal class VaultKeySnapshot(
    val keys: VaultKeys,
    internal val rawBytes: ByteArray
)

/**
 * Reads and writes vault credential records (version 1). There is no pre-release compatibility reader for older
 * unshipped layouts; unsupported versions are rejected with [IOException].
 */
internal class VaultKeyStore(
    directory: File,
    private val directorySync: (File) -> Boolean = File::trySyncDirectory
) {
    private val file = File(directory, KEY_FILE_NAME)

    fun exists(): Boolean = file.exists()

    /** Returns null when there is no vault, and throws [IOException] when there is one that cannot be read. */
    @Synchronized
    fun load(): VaultKeys? = loadSnapshot()?.keys

    /** Reads the current key record together with its raw bytes for revision-checked writes. */
    @Synchronized
    fun loadSnapshot(): VaultKeySnapshot? {
        if (!exists()) {
            return null
        }

        val rawBytes = file.readBytes()
        return VaultKeySnapshot(decode(rawBytes), rawBytes)
    }

    /** As [loadSnapshot], but a vault that cannot be read counts as not being there. */
    @Synchronized
    fun loadSnapshotOrNull(): VaultKeySnapshot? {
        return try {
            loadSnapshot()
        } catch (ignored: IOException) {
            null
        }
    }

    /** As [load], but a vault that cannot be read counts as not being there. */
    @Synchronized
    fun loadOrNull(): VaultKeys? = loadSnapshotOrNull()?.keys

    enum class KeySaveStatus {
        /** Replacement is in place and the parent directory sync succeeded (or is unsupported). */
        DURABLE,

        /** Replacement is visible on disk, but the parent directory sync failed. */
        VISIBLE_NOT_SYNCED
    }

    sealed interface KeyCommitResult {
        class Saved(val status: KeySaveStatus) : KeyCommitResult
        data object Conflict : KeyCommitResult
    }

    @Synchronized
    fun save(keys: VaultKeys) {
        val bytes = encode(keys)
        file.writeAtomically { output ->
            output.write(bytes)
        }
    }

    /** Saves [keys] atomically and reports whether the parent directory sync succeeded. */
    @Synchronized
    fun saveWithDurability(keys: VaultKeys): KeySaveStatus = writeWithDurability(encode(keys))

    /**
     * Atomically saves [next] only if the persisted record still matches [expected] (or does not exist when
     * [expected] is null). Prevents stale writers from overwriting concurrent credential changes.
     */
    @Synchronized
    fun saveIfUnchanged(expected: VaultKeySnapshot?, next: VaultKeys): KeyCommitResult {
        val currentBytes = if (exists()) file.readBytes() else null
        val matches = if (expected == null) {
            currentBytes == null
        } else {
            currentBytes != null && currentBytes.contentEquals(expected.rawBytes)
        }
        if (!matches) {
            return KeyCommitResult.Conflict
        }

        val nextBytes = encode(next)
        val status = try {
            writeWithDurability(nextBytes)
        } catch (error: IOException) {
            if (isBytesVisible(nextBytes)) {
                KeySaveStatus.VISIBLE_NOT_SYNCED
            } else {
                throw error
            }
        }
        return KeyCommitResult.Saved(status)
    }

    /** Attempts to sync the parent directory of the key file. Returns true if synced or unsupported. */
    @Synchronized
    fun syncDirectory(): Boolean = file.parentFile?.let(directorySync) == true

    /** Whether [expectedId] is the currently visible key record on disk. */
    @Synchronized
    fun isVisible(expectedId: String): Boolean = loadOrNull()?.id == expectedId

    private fun writeWithDurability(bytes: ByteArray): KeySaveStatus {
        file.writeAtomically(syncDirectory = false) { output ->
            output.write(bytes)
        }
        return if (file.parentFile?.let(directorySync) == true) {
            KeySaveStatus.DURABLE
        } else {
            KeySaveStatus.VISIBLE_NOT_SYNCED
        }
    }

    private fun isBytesVisible(expectedBytes: ByteArray): Boolean {
        return try {
            exists() && file.readBytes().contentEquals(expectedBytes)
        } catch (ignored: IOException) {
            false
        }
    }

    private fun decode(bytes: ByteArray): VaultKeys {
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            if (input.readInt() != KEY_FILE_VERSION) {
                throw IOException("Unsupported vault key file")
            }

            VaultKeys(
                id = input.readUTF(),
                pin = if (input.readBoolean()) {
                    VaultPinSlot(input.readField(), input.readInt(), input.readBox())
                } else {
                    null
                },
                recovery = VaultRecoverySlot(input.readField(), input.readBox()),
                biometric = if (input.readBoolean()) input.readBox() else null
            )
        }
    }

    private fun encode(keys: VaultKeys): ByteArray {
        return ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { output ->
                writeKeys(output, keys)
            }
            buffer.toByteArray()
        }
    }

    private fun writeKeys(output: DataOutputStream, keys: VaultKeys) {
        output.writeInt(KEY_FILE_VERSION)
        output.writeUTF(keys.id)
        output.writeBoolean(keys.pin != null)
        keys.pin?.let { pin ->
            output.writeField(pin.salt)
            output.writeInt(pin.iterations)
            output.writeBox(pin.box)
        }
        output.writeField(keys.recovery.salt)
        output.writeBox(keys.recovery.box)
        output.writeBoolean(keys.biometric != null)
        keys.biometric?.let { output.writeBox(it) }
    }

    private fun DataInputStream.readField(): ByteArray {
        val size = readInt()
        if (size !in 1..MAX_FIELD_SIZE_BYTES) {
            throw IOException("Corrupted vault key file")
        }

        return ByteArray(size).also { readFully(it) }
    }

    private fun DataInputStream.readBox() = VaultSealedBox(readField(), readField())

    private fun DataOutputStream.writeField(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private fun DataOutputStream.writeBox(box: VaultSealedBox) {
        writeField(box.iv)
        writeField(box.data)
    }
}
