package org.fossify.gallery.vault

import java.util.UUID
import javax.crypto.Cipher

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
        return prepare(VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES), pin, replaced = null)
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
        val keys = environment.store.loadOrNull() ?: return null
        val masterKey = environment.wrapper.unwrapWithRecoveryCode(keys, code) ?: return null
        pending?.discard()
        return prepare(masterKey, newPin, replaced = keys, recoveryCode = code)
    }

    fun generateRecoveryCode(): String = VaultRecoveryCode.generate()

    /**
     * Replaces the recovery code of an open vault, invalidating the previous one while keeping PIN and biometrics
     * intact. Returns false if the vault is locked or the code is invalid.
     */
    @Synchronized
    fun replaceRecoveryCode(newCode: String): Boolean {
        val code = VaultRecoveryCode.normalize(newCode) ?: return false
        val keys = environment.store.loadOrNull() ?: return false
        return environment.session.withMasterKey { masterKey ->
            val slot = environment.wrapper.wrapWithRecoveryCode(code, keys.id, masterKey)
            environment.store.saveWithDurability(keys.withRecovery(slot))
        } != null
    }

    /** Sets or changes the PIN of an open vault. Returns false if it is locked. */
    @Synchronized
    fun changePin(newPin: CharArray): Boolean {
        require(VaultPin.isValid(newPin))
        val keys = environment.store.loadOrNull() ?: return false
        return environment.session.withMasterKey { masterKey ->
            if (keys.pin == null) {
                environment.hardware.createPinKey(keys.pinKeyAlias)
            }
            val slot = environment.wrapper.wrapWithPin(keys.pinKeyAlias, keys.id, newPin, masterKey)
            environment.store.saveWithDurability(keys.withPin(slot))
            environment.limiter.reset()
        } != null
    }

    /**
     * The cipher to hand to BiometricPrompt to add the fingerprint access to an open vault. Any previous fingerprint
     * access is removed first, because its key gets replaced.
     */
    @Synchronized
    fun biometricCipher(): Cipher? {
        val keys = environment.store.loadOrNull()?.takeIf { environment.session.isUnlocked } ?: return null
        environment.store.saveWithDurability(keys.withBiometric(null))
        return environment.createBiometricCipher(keys.biometricKeyAlias)
    }

    @Synchronized
    fun addBiometric(cipher: Cipher): Boolean {
        val keys = environment.store.loadOrNull() ?: return false
        return environment.session.withMasterKey { masterKey ->
            environment.wrapWithBiometric(cipher, keys.id, masterKey)?.let {
                environment.store.saveWithDurability(keys.withBiometric(it))
            }
        } != null
    }

    /** Removes the fingerprint slot from an open vault that has a PIN. */
    @Synchronized
    fun clearBiometric(): Boolean {
        val keys = environment.store.loadOrNull()?.takeIf { environment.session.isUnlocked && it.pin != null }
            ?: return false
        if (keys.biometric == null) {
            return true
        }
        val saveStatus = environment.store.saveWithDurability(keys.withBiometric(null))
        if (saveStatus == VaultKeyStore.KeySaveStatus.DURABLE) {
            environment.hardware.delete(keys.biometricKeyAlias)
        }
        return true
    }

    private fun prepare(
        masterKey: ByteArray,
        pin: CharArray?,
        replaced: VaultKeys?,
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

        return PendingVaultKeys(environment, keys, replaced, masterKey, recoveryCode).also { pending = it }
    }
}
