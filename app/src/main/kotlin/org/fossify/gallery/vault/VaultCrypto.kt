package org.fossify.gallery.vault

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal const val VAULT_KEY_SIZE_BYTES = 32
internal const val VAULT_SALT_SIZE_BYTES = 16
internal const val VAULT_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
internal const val VAULT_GCM_TAG_SIZE_BITS = 128

private const val GCM_IV_SIZE_BYTES = 12
private const val HMAC_ALGORITHM = "HmacSHA256"
private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"

/** An AES-GCM ciphertext (tag included) together with the IV it was sealed with. */
internal class VaultSealedBox(val iv: ByteArray, val data: ByteArray)

internal object VaultCrypto {
    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    fun seal(key: ByteArray, plain: ByteArray, associatedData: ByteArray): VaultSealedBox {
        val iv = randomBytes(GCM_IV_SIZE_BYTES)
        val cipher = gcmCipher(Cipher.ENCRYPT_MODE, key, iv, associatedData)
        return VaultSealedBox(iv, cipher.doFinal(plain))
    }

    /** Returns null when the key is wrong or the box or its associated data were tampered with. */
    fun open(key: ByteArray, box: VaultSealedBox, associatedData: ByteArray): ByteArray? {
        val cipher = gcmCipher(Cipher.DECRYPT_MODE, key, box.iv, associatedData)
        return try {
            cipher.doFinal(box.data)
        } catch (ignored: AEADBadTagException) {
            null
        }
    }

    fun stretchPin(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, VAULT_KEY_SIZE_BYTES * Byte.SIZE_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** HKDF-SHA256 (RFC 5869) limited to a single output block, which is all a 256 bit key needs. */
    fun hkdf(inputKey: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val pseudoRandomKey = hmac(salt, inputKey)
        return try {
            hmac(pseudoRandomKey, info + 1.toByte())
        } finally {
            pseudoRandomKey.fill(0)
        }
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))
        return mac.doFinal(data)
    }

    private fun gcmCipher(mode: Int, key: ByteArray, iv: ByteArray, associatedData: ByteArray): Cipher {
        val cipher = Cipher.getInstance(VAULT_GCM_TRANSFORMATION)
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(VAULT_GCM_TAG_SIZE_BITS, iv))
        cipher.updateAAD(associatedData)
        return cipher
    }
}
