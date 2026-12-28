package org.fossify.gallery.vault

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

private const val KEY_FILE_NAME = "keys"
private const val LEGACY_KEY_FILE_VERSION = 1
private const val KEY_FILE_VERSION = 2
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

internal class VaultKeyStore(directory: File) {
    private val file = File(directory, KEY_FILE_NAME)

    fun exists(): Boolean = file.exists()

    /** Returns null when there is no vault, and throws [IOException] when there is one that cannot be read. */
    fun load(): VaultKeys? {
        if (!exists()) {
            return null
        }

        return file.readData { input ->
            val version = input.readInt()
            if (version != LEGACY_KEY_FILE_VERSION && version != KEY_FILE_VERSION) {
                throw IOException("Unsupported vault key file")
            }

            val id = input.readUTF()
            val pin = if (version == LEGACY_KEY_FILE_VERSION || input.readBoolean()) {
                VaultPinSlot(input.readField(), input.readInt(), input.readBox())
            } else {
                null
            }
            VaultKeys(
                id = id,
                pin = pin,
                recovery = VaultRecoverySlot(input.readField(), input.readBox()),
                biometric = if (input.readBoolean()) input.readBox() else null
            )
        }
    }

    /** As [load], but a vault that cannot be read counts as not being there. */
    fun loadOrNull(): VaultKeys? {
        return try {
            load()
        } catch (ignored: IOException) {
            null
        }
    }

    enum class KeySaveStatus {
        /** Replacement is in place and the parent directory sync succeeded (or is unsupported). */
        DURABLE,

        /** Replacement is visible on disk, but the parent directory sync failed. */
        VISIBLE_NOT_SYNCED
    }

    fun save(keys: VaultKeys) {
        file.writeAtomically { output ->
            writeKeys(output, keys)
        }
    }

    /** Saves [keys] atomically and reports whether the parent directory sync succeeded. */
    fun saveWithDurability(keys: VaultKeys): KeySaveStatus {
        file.writeAtomically(syncDirectory = false) { output ->
            writeKeys(output, keys)
        }
        return if (file.parentFile?.trySyncDirectory() == true) {
            KeySaveStatus.DURABLE
        } else {
            KeySaveStatus.VISIBLE_NOT_SYNCED
        }
    }

    /** Whether [expectedId] is the currently visible key record on disk. */
    fun isVisible(expectedId: String): Boolean = loadOrNull()?.id == expectedId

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
