package org.fossify.gallery.vault

import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher

internal sealed interface VaultUnlockResult {
    data object Success : VaultUnlockResult

    /** The vault was locked while authenticating, so it stays locked. */
    data object Interrupted : VaultUnlockResult
    data object WrongPin : VaultUnlockResult
    class Throttled(val waitMillis: Long) : VaultUnlockResult

    /** There is no vault, or its keys cannot be used. For the latter the recovery code is the way back. */
    data object Unavailable : VaultUnlockResult
}

/** Opens the vault. All of its functions do slow work and must be called off the main thread. */
internal class VaultUnlocker(private val environment: VaultEnvironment) {

    @Synchronized
    fun unlockWithPin(pin: CharArray, generation: Long): VaultUnlockResult {
        val keys = environment.store.loadOrNull() ?: return VaultUnlockResult.Unavailable
        if (keys.pin == null) {
            return VaultUnlockResult.Unavailable
        }
        val wait = environment.limiter.remainingWaitMillis()
        if (wait > 0) {
            return VaultUnlockResult.Throttled(wait)
        }

        environment.limiter.registerAttempt()
        return when (val opening = tryPin(keys, pin)) {
            is VaultPinOpening.Opened -> open(opening.masterKey, generation)
            VaultPinOpening.WrongPin -> VaultUnlockResult.WrongPin
            VaultPinOpening.KeyMissing -> VaultUnlockResult.Unavailable
        }
    }

    /**
     * The cipher to hand to BiometricPrompt, or null if the fingerprint cannot open the vault. When the fingerprints
     * of the device have changed, the fingerprint access is removed here and has to be enabled again with the PIN.
     */
    @Synchronized
    fun biometricCipher(): Cipher? {
        val keys = environment.store.loadOrNull() ?: return null
        val box = keys.biometric ?: return null
        return try {
            environment.hardware.biometricDecryptCipher(keys.biometricKeyAlias, box.iv).also { cipher ->
                if (cipher == null) {
                    val saveStatus = environment.store.saveWithDurability(keys.withBiometric(null))
                    if (saveStatus == VaultKeyStore.KeySaveStatus.DURABLE) {
                        environment.hardware.delete(keys.biometricKeyAlias)
                    }
                }
            }
        } catch (ignored: GeneralSecurityException) {
            null
        } catch (ignored: ProviderException) {
            null
        }
    }

    @Synchronized
    fun unlockWithBiometric(cipher: Cipher, generation: Long): VaultUnlockResult {
        val keys = environment.store.loadOrNull() ?: return VaultUnlockResult.Unavailable
        val box = keys.biometric ?: return VaultUnlockResult.Unavailable
        return try {
            open(environment.wrapper.unwrapWithBiometric(cipher, keys.id, box), generation)
        } catch (ignored: GeneralSecurityException) {
            VaultUnlockResult.Unavailable
        } catch (ignored: ProviderException) {
            VaultUnlockResult.Unavailable
        }
    }

    private fun tryPin(keys: VaultKeys, pin: CharArray): VaultPinOpening {
        return try {
            environment.wrapper.unwrapWithPin(keys, pin)
        } catch (ignored: GeneralSecurityException) {
            VaultPinOpening.KeyMissing
        } catch (ignored: ProviderException) {
            VaultPinOpening.KeyMissing
        }
    }

    private fun open(masterKey: ByteArray, generation: Long): VaultUnlockResult {
        val isOpen = environment.session.open(masterKey, generation)
        masterKey.fill(0)
        // the authentication was right either way
        environment.limiter.reset()
        return if (isOpen) VaultUnlockResult.Success else VaultUnlockResult.Interrupted
    }
}
