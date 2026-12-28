package org.fossify.gallery.vault

import javax.crypto.Cipher

private const val PIN_PURPOSE = "pin"
private const val RECOVERY_PURPOSE = "recovery"
private const val BIOMETRIC_PURPOSE = "biometric"

internal sealed interface VaultPinOpening {
    class Opened(val masterKey: ByteArray) : VaultPinOpening
    data object WrongPin : VaultPinOpening
    data object KeyMissing : VaultPinOpening
}

/** Wraps and unwraps the master key for each of the ways of opening the vault. */
internal class VaultKeyWrapper(private val hardware: VaultHardwareKeys, private val pinIterations: Int) {

    /** The hardware key behind [alias] must already exist. */
    fun wrapWithPin(alias: String, id: String, pin: CharArray, masterKey: ByteArray): VaultPinSlot {
        val salt = VaultCrypto.randomBytes(VAULT_SALT_SIZE_BYTES)
        val wrappingKey = checkNotNull(derivePinKey(alias, pin, salt, pinIterations)) { "Missing vault PIN key" }
        return try {
            VaultPinSlot(salt, pinIterations, VaultCrypto.seal(wrappingKey, masterKey, context(PIN_PURPOSE, id)))
        } finally {
            wrappingKey.fill(0)
        }
    }

    fun unwrapWithPin(keys: VaultKeys, pin: CharArray): VaultPinOpening {
        val slot = keys.pin ?: return VaultPinOpening.KeyMissing
        val wrappingKey = derivePinKey(keys.pinKeyAlias, pin, slot.salt, slot.iterations)
            ?: return VaultPinOpening.KeyMissing

        return try {
            VaultCrypto.open(wrappingKey, slot.box, context(PIN_PURPOSE, keys.id))
                ?.let { VaultPinOpening.Opened(it) }
                ?: VaultPinOpening.WrongPin
        } finally {
            wrappingKey.fill(0)
        }
    }

    fun wrapWithRecoveryCode(code: String, id: String, masterKey: ByteArray): VaultRecoverySlot {
        val salt = VaultCrypto.randomBytes(VAULT_SALT_SIZE_BYTES)
        val wrappingKey = deriveRecoveryKey(code, salt)
        return try {
            VaultRecoverySlot(salt, VaultCrypto.seal(wrappingKey, masterKey, context(RECOVERY_PURPOSE, id)))
        } finally {
            wrappingKey.fill(0)
        }
    }

    fun unwrapWithRecoveryCode(keys: VaultKeys, code: String): ByteArray? {
        val wrappingKey = deriveRecoveryKey(code, keys.recovery.salt)
        return try {
            VaultCrypto.open(wrappingKey, keys.recovery.box, context(RECOVERY_PURPOSE, keys.id))
        } finally {
            wrappingKey.fill(0)
        }
    }

    /** [cipher] must come out of a successful BiometricPrompt. */
    fun wrapWithBiometric(cipher: Cipher, id: String, masterKey: ByteArray): VaultSealedBox {
        cipher.updateAAD(context(BIOMETRIC_PURPOSE, id))
        val data = cipher.doFinal(masterKey)
        return VaultSealedBox(cipher.iv, data)
    }

    /** [cipher] must come out of a successful BiometricPrompt. */
    fun unwrapWithBiometric(cipher: Cipher, id: String, box: VaultSealedBox): ByteArray {
        cipher.updateAAD(context(BIOMETRIC_PURPOSE, id))
        return cipher.doFinal(box.data)
    }

    // the hardware key has to take part in every guess, so a copy of the files cannot be attacked elsewhere
    private fun derivePinKey(alias: String, pin: CharArray, salt: ByteArray, iterations: Int): ByteArray? {
        val stretched = VaultCrypto.stretchPin(pin, salt, iterations)
        return try {
            hardware.hmac(alias, stretched)
        } finally {
            stretched.fill(0)
        }
    }

    private fun deriveRecoveryKey(code: String, salt: ByteArray): ByteArray {
        return VaultCrypto.hkdf(code.toByteArray(), salt, "gallery.vault.recovery".toByteArray())
    }

    // binds each wrapped key to its purpose and vault, so they cannot be swapped around
    private fun context(purpose: String, id: String) = "gallery.vault.v1:$purpose:$id".toByteArray()
}
