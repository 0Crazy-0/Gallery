package org.fossify.gallery.vault

import java.io.IOException
import java.util.UUID
import javax.crypto.Cipher

internal enum class RecoveryCodeRotationResult {
    DURABLE,
    VISIBLE_NOT_SYNCED,
    LOCKED,
    INVALID_CODE,
    CONFLICT,
    FAILED
}

/** Creates the vault and changes how it is opened. Its functions must be called off the main thread. */
internal class VaultEnrollment(private val environment: VaultEnvironment) {
    private var pending: PendingVaultKeys? = null

    @Synchronized
    fun create(pin: CharArray? = null): PendingVaultKeys {
        if (pin != null) {
            require(VaultPin.isValid(pin))
        }
        check(!environment.store.exists()) { "There is a vault already" }
        pending?.discard()
        // without a vault, any key still around was left behind by a setup that never finished
        environment.hardware.deleteAll(VAULT_KEY_ALIAS_PREFIX)
        return prepare(VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES), pin, replacedSnapshot = null)
    }

    /**
     * For a forgotten PIN or invalidated biometrics. Returns null if the code is not the right one. Committing the
     * result replaces the unlock methods while keeping the same recovery code.
     */
    @Synchronized
    fun recover(recoveryCode: String, newPin: CharArray? = null): PendingVaultKeys? {
        if (newPin != null) {
            require(VaultPin.isValid(newPin))
        }
        val code = VaultRecoveryCode.normalize(recoveryCode) ?: return null
        val snapshot = environment.store.loadSnapshotOrNull() ?: return null
        val masterKey = environment.wrapper.unwrapWithRecoveryCode(snapshot.keys, code) ?: return null
        pending?.discard()
        return prepare(masterKey, newPin, replacedSnapshot = snapshot, recoveryCode = code)
    }

    fun generateRecoveryCode(): String = VaultRecoveryCode.generate()

    /**
     * Replaces the recovery code of an open vault while keeping PIN and biometrics intact.
     * Reports [RecoveryCodeRotationResult.DURABLE] only when the replacement is synced to storage.
     */
    @Synchronized
    fun replaceRecoveryCode(newCode: String): RecoveryCodeRotationResult {
        val code = VaultRecoveryCode.normalize(newCode) ?: return RecoveryCodeRotationResult.INVALID_CODE
        return environment.session.withMasterKey { masterKey ->
            val snapshot = environment.store.loadSnapshotOrNull() ?: return@withMasterKey RecoveryCodeRotationResult.FAILED
            val slot = environment.wrapper.wrapWithRecoveryCode(code, snapshot.keys.id, masterKey)
            val result = try {
                environment.store.saveIfUnchanged(snapshot, snapshot.keys.withRecovery(slot))
            } catch (ignored: IOException) {
                return@withMasterKey RecoveryCodeRotationResult.FAILED
            }
            when (result) {
                is VaultKeyStore.KeyCommitResult.Saved -> {
                    if (result.status == VaultKeyStore.KeySaveStatus.DURABLE || environment.store.syncDirectory()) {
                        RecoveryCodeRotationResult.DURABLE
                    } else {
                        RecoveryCodeRotationResult.VISIBLE_NOT_SYNCED
                    }
                }
                VaultKeyStore.KeyCommitResult.Conflict -> RecoveryCodeRotationResult.CONFLICT
            }
        } ?: RecoveryCodeRotationResult.LOCKED
    }

    /** Sets or changes the PIN of an open vault. Returns false if it is locked or the record changed concurrently. */
    @Synchronized
    fun changePin(newPin: CharArray): Boolean {
        require(VaultPin.isValid(newPin))
        return environment.session.withMasterKey { masterKey ->
            val snapshot = environment.store.loadSnapshotOrNull() ?: return@withMasterKey false
            if (snapshot.keys.pin == null) {
                environment.hardware.createPinKey(snapshot.keys.pinKeyAlias)
            }
            val slot = environment.wrapper.wrapWithPin(snapshot.keys.pinKeyAlias, snapshot.keys.id, newPin, masterKey)
            val saved = environment.store.saveIfUnchanged(snapshot, snapshot.keys.withPin(slot))
            if (saved is VaultKeyStore.KeyCommitResult.Saved) {
                environment.limiter.reset()
                true
            } else {
                false
            }
        } ?: false
    }

    /**
     * The cipher to hand to BiometricPrompt to add the fingerprint access to an open vault that has a PIN. Any
     * previous fingerprint access is removed first, because its key gets replaced.
     */
    @Synchronized
    fun biometricCipher(): Cipher? {
        val snapshot = environment.store.loadSnapshotOrNull()
            ?.takeIf { environment.session.isUnlocked && it.keys.pin != null }
            ?: return null
        val saved = environment.store.saveIfUnchanged(snapshot, snapshot.keys.withBiometric(null))
        if (saved !is VaultKeyStore.KeyCommitResult.Saved) {
            return null
        }
        return environment.createBiometricCipher(snapshot.keys.biometricKeyAlias)
    }

    @Synchronized
    fun addBiometric(cipher: Cipher): Boolean {
        return environment.session.withMasterKey { masterKey ->
            val snapshot = environment.store.loadSnapshotOrNull() ?: return@withMasterKey false
            val box = environment.wrapWithBiometric(cipher, snapshot.keys.id, masterKey) ?: return@withMasterKey false
            environment.store.saveIfUnchanged(snapshot, snapshot.keys.withBiometric(box)) is VaultKeyStore.KeyCommitResult.Saved
        } ?: false
    }

    /** Removes the fingerprint slot from an open vault that has a PIN. */
    @Synchronized
    fun clearBiometric(): Boolean {
        val snapshot = environment.store.loadSnapshotOrNull()
            ?.takeIf { environment.session.isUnlocked && it.keys.pin != null }
            ?: return false
        if (snapshot.keys.biometric == null) {
            return true
        }
        val saved = environment.store.saveIfUnchanged(snapshot, snapshot.keys.withBiometric(null))
        if (saved !is VaultKeyStore.KeyCommitResult.Saved) {
            return false
        }
        if (saved.status == VaultKeyStore.KeySaveStatus.DURABLE) {
            environment.hardware.delete(snapshot.keys.biometricKeyAlias)
        }
        return true
    }

    private fun prepare(
        masterKey: ByteArray,
        pin: CharArray?,
        replacedSnapshot: VaultKeySnapshot?,
        recoveryCode: String = VaultRecoveryCode.generate()
    ): PendingVaultKeys {
        // a new id means new hardware keys, which leaves the ones in use untouched until the change is committed
        val id = UUID.randomUUID().toString()
        val recovery = environment.wrapper.wrapWithRecoveryCode(recoveryCode, id, masterKey)
        val pinSlot = pin?.let {
            val pinKeyAlias = "${VAULT_KEY_ALIAS_PREFIX}pin_$id"
            environment.hardware.createPinKey(pinKeyAlias)
            environment.wrapper.wrapWithPin(pinKeyAlias, id, it, masterKey)
        }
        val keys = VaultKeys(id, pinSlot, recovery, biometric = null)

        return PendingVaultKeys(environment, keys, replacedSnapshot, masterKey, recoveryCode).also { pending = it }
    }
}
