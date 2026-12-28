package org.fossify.gallery.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"

private fun KeyStore.secretKey(alias: String) = getKey(alias, null) as? SecretKey

internal class AndroidVaultHardwareKeys : VaultHardwareKeys {
    private val keyStore by lazy { KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) } }

    override fun createPinKey(alias: String) {
        generateKey(KeyProperties.KEY_ALGORITHM_HMAC_SHA256) {
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        }
    }

    override fun hmac(alias: String, data: ByteArray): ByteArray? {
        val key = keyStore.secretKey(alias) ?: return null
        val mac = Mac.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
        mac.init(key)
        return mac.doFinal(data)
    }

    override fun createBiometricKey(alias: String) {
        generateKey(KeyProperties.KEY_ALGORITHM_AES) {
            val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            KeyGenParameterSpec.Builder(alias, purposes)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(VAULT_KEY_SIZE_BYTES * Byte.SIZE_BITS)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .apply {
                    // older versions already require a fingerprint for every use unless a validity is set
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    }
                }
        }
    }

    override fun biometricEncryptCipher(alias: String): Cipher? {
        return initCipher(alias) { cipher, key -> cipher.init(Cipher.ENCRYPT_MODE, key) }
    }

    override fun biometricDecryptCipher(alias: String, iv: ByteArray): Cipher? {
        return initCipher(alias) { cipher, key ->
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(VAULT_GCM_TAG_SIZE_BITS, iv))
        }
    }

    override fun delete(alias: String) {
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    override fun deleteAll(aliasPrefix: String) {
        keyStore.aliases().toList()
            .filter { it.startsWith(aliasPrefix) }
            .forEach(::delete)
    }

    private fun initCipher(alias: String, init: (Cipher, SecretKey) -> Unit): Cipher? {
        val key = keyStore.secretKey(alias) ?: return null
        return try {
            Cipher.getInstance(VAULT_GCM_TRANSFORMATION).also { init(it, key) }
        } catch (ignored: KeyPermanentlyInvalidatedException) {
            null
        }
    }

    private fun generateKey(algorithm: String, spec: () -> KeyGenParameterSpec.Builder) {
        val generator = KeyGenerator.getInstance(algorithm, KEYSTORE_PROVIDER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && generateInStrongBox(generator, spec())) {
            return
        }

        generator.init(spec().build())
        generator.generateKey()
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun generateInStrongBox(generator: KeyGenerator, spec: KeyGenParameterSpec.Builder): Boolean {
        return try {
            generator.init(spec.setIsStrongBoxBacked(true).build())
            generator.generateKey()
            true
        } catch (ignored: ProviderException) {
            // StrongBoxUnavailableException, or a StrongBox that cannot hold this kind of key
            false
        }
    }
}
