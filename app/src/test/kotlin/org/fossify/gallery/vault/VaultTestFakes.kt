package org.fossify.gallery.vault

import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal const val TEST_PIN_ITERATIONS = 1_000
internal const val TEST_OTHER_ITERATIONS = 2_500
internal const val TEST_RECOVERY_CODE = "0123456789ABCDEFGHJKMNPQRS"

internal class FakeVaultClock(
    var elapsedMillis: Long = 10_000L,
    var bootCount: Int = 1
) : VaultClock {
    override fun elapsedMillis(): Long = elapsedMillis

    override fun bootCount(): Int = bootCount
}

internal class FakeVaultHardwareKeys : VaultHardwareKeys {
    private val pinKeys = LinkedHashMap<String, ByteArray>()
    private val biometricKeys = LinkedHashMap<String, ByteArray>()

    val deletedAliases = ArrayList<String>()
    val deletedPrefixes = ArrayList<String>()
    var hmacCallCount = 0

    var hmacException: Exception? = null
    var createBiometricException: Exception? = null
    var decryptCipherException: Exception? = null
    var invalidateBiometricDecrypt = false

    override fun createPinKey(alias: String) {
        pinKeys[alias] = VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES)
    }

    override fun hmac(alias: String, data: ByteArray): ByteArray? {
        hmacCallCount++
        hmacException?.let { throw it }
        val key = pinKeys[alias] ?: return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    override fun createBiometricKey(alias: String) {
        createBiometricException?.let { throw it }
        biometricKeys[alias] = VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES)
    }

    override fun biometricEncryptCipher(alias: String): Cipher? {
        val key = biometricKeys[alias] ?: return null
        return Cipher.getInstance(VAULT_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        }
    }

    override fun biometricDecryptCipher(alias: String, iv: ByteArray): Cipher? {
        decryptCipherException?.let { throw it }
        if (invalidateBiometricDecrypt) {
            return null
        }
        val key = biometricKeys[alias] ?: return null
        return Cipher.getInstance(VAULT_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(VAULT_GCM_TAG_SIZE_BITS, iv))
        }
    }

    override fun delete(alias: String) {
        deletedAliases.add(alias)
        pinKeys.remove(alias)
        biometricKeys.remove(alias)
    }

    override fun deleteAll(aliasPrefix: String) {
        deletedPrefixes.add(aliasPrefix)
        pinKeys.keys.filter { it.startsWith(aliasPrefix) }.toList().forEach(pinKeys::remove)
        biometricKeys.keys.filter { it.startsWith(aliasPrefix) }.toList().forEach(biometricKeys::remove)
    }

    fun hasPinKey(alias: String): Boolean = alias in pinKeys

    fun hasBiometricKey(alias: String): Boolean = alias in biometricKeys

    fun seedPinKey(alias: String, keyBytes: ByteArray) {
        pinKeys[alias] = keyBytes.copyOf()
    }

    fun seedBiometricKey(alias: String, keyBytes: ByteArray) {
        biometricKeys[alias] = keyBytes.copyOf()
    }
}

internal fun createTempVaultDir(): File = Files.createTempDirectory("vault-test-").toFile()

internal fun newTestEnvironment(
    directory: File,
    clock: FakeVaultClock = FakeVaultClock(),
    hardware: FakeVaultHardwareKeys = FakeVaultHardwareKeys(),
    pinIterations: Int = TEST_PIN_ITERATIONS,
    directorySync: (File) -> Boolean = { true }
): VaultEnvironment {
    return VaultEnvironment(
        directory = directory,
        clock = clock,
        hardware = hardware,
        pinIterations = pinIterations,
        directorySync = directorySync
    )
}

internal fun newMasterKey(seed: Byte = 0x11): ByteArray = ByteArray(VAULT_KEY_SIZE_BYTES) { index ->
    (seed + index).toByte()
}

internal fun hexToBytes(hex: String): ByteArray {
    val clean = hex.replace(" ", "").replace("\n", "")
    require(clean.length % 2 == 0)
    return ByteArray(clean.length / 2) { index ->
        clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}

internal fun readCurrentMasterKey(session: VaultSession): ByteArray? {
    return session.withMasterKey { it.copyOf() }
}

internal fun throwingCipher(failure: Throwable): Cipher {
    val spi = object : javax.crypto.CipherSpi() {
        override fun engineSetMode(mode: String?) = Unit
        override fun engineSetPadding(padding: String?) = Unit
        override fun engineGetBlockSize(): Int = 16
        override fun engineGetOutputSize(inputLen: Int): Int = inputLen
        override fun engineGetIV(): ByteArray = ByteArray(12)
        override fun engineGetParameters(): java.security.AlgorithmParameters? = null
        override fun engineInit(opmode: Int, key: java.security.Key?, random: java.security.SecureRandom?) = Unit
        override fun engineInit(
            opmode: Int,
            key: java.security.Key?,
            params: java.security.spec.AlgorithmParameterSpec?,
            random: java.security.SecureRandom?
        ) = Unit
        override fun engineInit(
            opmode: Int,
            key: java.security.Key?,
            params: java.security.AlgorithmParameters?,
            random: java.security.SecureRandom?
        ) = Unit
        override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray = ByteArray(0)
        override fun engineUpdate(
            input: ByteArray?,
            inputOffset: Int,
            inputLen: Int,
            output: ByteArray?,
            outputOffset: Int
        ): Int = 0
        override fun engineUpdateAAD(src: ByteArray?, offset: Int, len: Int) = Unit
        override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray = throw failure
        override fun engineDoFinal(
            input: ByteArray?,
            inputOffset: Int,
            inputLen: Int,
            output: ByteArray?,
            outputOffset: Int
        ): Int = throw failure
    }
    val provider = object : java.security.Provider("VaultTest", 1.0, "Vault test cipher provider") {}
    return object : Cipher(spi, provider, VAULT_GCM_TRANSFORMATION) {}.apply {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(newMasterKey(), "AES"))
    }
}
