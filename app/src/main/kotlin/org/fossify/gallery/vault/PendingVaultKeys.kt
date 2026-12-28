package org.fossify.gallery.vault

import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher

internal enum class PendingCommitResult {
    OPENED,
    SAVED_LOCKED,
    CONFLICT
}

/**
 * Keys that are ready but not yet saved, so that nothing changes until the user confirms having written down
 * [recoveryCode]. Either [commit] or [discard] has to be called.
 */
internal class PendingVaultKeys(
    private val environment: VaultEnvironment,
    private var keys: VaultKeys,
    private val replacedSnapshot: VaultKeySnapshot?,
    private val masterKey: ByteArray,
    val recoveryCode: String
) {
    private var isFinished = false
    val hasPin: Boolean get() = keys.pin != null

    /** The cipher to hand to BiometricPrompt to also open the vault by fingerprint, or null if that is not possible. */
    @Synchronized
    fun biometricCipher(): Cipher? {
        check(!isFinished)
        return environment.createBiometricCipher(keys.biometricKeyAlias)
    }

    @Synchronized
    fun addBiometric(cipher: Cipher): Boolean {
        check(!isFinished)
        val box = environment.wrapWithBiometric(cipher, keys.id, masterKey) ?: return false
        keys = keys.withBiometric(box)
        return true
    }

    /**
     * Saves the keys if the persisted credential record has not changed since [replacedSnapshot] was read, and opens
     * the vault unless it was locked since [generation] was read. Saving does not depend on [generation].
     */
    @Synchronized
    fun commit(generation: Long): PendingCommitResult {
        check(!isFinished)
        check(keys.pin != null || keys.biometric != null) { "Vault requires at least one unlock method" }
        val result = environment.store.saveIfUnchanged(replacedSnapshot, keys)
        if (result !is VaultKeyStore.KeyCommitResult.Saved) {
            delete(keys)
            finish()
            return PendingCommitResult.CONFLICT
        }
        // Only delete obsolete hardware keys once the replacement rename is confirmed durable.
        if (result.status == VaultKeyStore.KeySaveStatus.DURABLE) {
            replacedSnapshot?.keys?.let { delete(it) }
        }
        val isOpen = environment.session.open(masterKey, generation)
        environment.limiter.reset()
        finish()
        return if (isOpen) PendingCommitResult.OPENED else PendingCommitResult.SAVED_LOCKED
    }

    @Synchronized
    fun discard() {
        if (!isFinished) {
            delete(keys)
            finish()
        }
    }

    private fun delete(obsolete: VaultKeys) {
        environment.hardware.delete(obsolete.pinKeyAlias)
        environment.hardware.delete(obsolete.biometricKeyAlias)
    }

    private fun finish() {
        masterKey.fill(0)
        isFinished = true
    }
}

internal fun VaultEnvironment.createBiometricCipher(alias: String): Cipher? {
    return try {
        hardware.createBiometricKey(alias)
        hardware.biometricEncryptCipher(alias)
    } catch (ignored: GeneralSecurityException) {
        null
    } catch (ignored: ProviderException) {
        null
    }
}

internal fun VaultEnvironment.wrapWithBiometric(cipher: Cipher, id: String, masterKey: ByteArray): VaultSealedBox? {
    return try {
        wrapper.wrapWithBiometric(cipher, id, masterKey)
    } catch (ignored: GeneralSecurityException) {
        null
    } catch (ignored: ProviderException) {
        null
    }
}
