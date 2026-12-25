package org.fossify.gallery.vault

import javax.crypto.Cipher

internal const val VAULT_KEY_ALIAS_PREFIX = "gallery_vault_"

/** Keys that live in the device's secure hardware and can be used but never read. */
internal interface VaultHardwareKeys {
    fun createPinKey(alias: String)

    /** Returns null if the key no longer exists. */
    fun hmac(alias: String, data: ByteArray): ByteArray?

    fun createBiometricKey(alias: String)

    /** The returned cipher only works once a BiometricPrompt has authorized it. Null if the key is unusable. */
    fun biometricEncryptCipher(alias: String): Cipher?

    /** As [biometricEncryptCipher]. Null also once the fingerprints enrolled in the system have changed. */
    fun biometricDecryptCipher(alias: String, iv: ByteArray): Cipher?

    fun delete(alias: String)

    fun deleteAll(aliasPrefix: String)
}
