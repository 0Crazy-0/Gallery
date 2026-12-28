package org.fossify.gallery.vault

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher

/**
 * Keys that are ready but not yet saved, so that nothing changes until the user confirms having written down
 * [recoveryCode]. Either [commit] or [discard] has to be called.
 */
internal class PendingVaultKeys(
    private val environment: VaultEnvironment,
    private var keys: VaultKeys,
    private val replaced: VaultKeys?,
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
     * Saves the keys, and opens the vault unless it was locked since [generation] was read. Saving does not depend
     * on that. Returns whether the vault was opened.
     */
    @Synchronized
    fun commit(generation: Long): Boolean {
        check(!isFinished)
        check(keys.pin != null || keys.biometric != null) { "Vault requires at least one unlock method" }
        check(replaced != null || !environment.store.exists()) { "There is a vault already" }
        val saveStatus = try {
            environment.store.saveWithDurability(keys)
        } catch (error: IOException) {
            if (!environment.store.isVisible(keys.id)) {
                throw error
            }
            VaultKeyStore.KeySaveStatus.VISIBLE_NOT_SYNCED
        }
        // Only delete obsolete hardware keys once the replacement rename is confirmed durable.
        if (saveStatus == VaultKeyStore.KeySaveStatus.DURABLE) {
            replaced?.let { delete(it) }
        }
        val isOpen = environment.session.open(masterKey, generation)
        environment.limiter.reset()
        finish()
        return isOpen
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
