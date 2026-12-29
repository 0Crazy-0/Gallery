package org.fossify.gallery.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSecretsAndCryptoTest {

    @Test
    fun pinValidationAcceptsFourToSixDigitsOnly() {
        assertFalse(VaultPin.isValid("".toCharArray()))
        assertFalse(VaultPin.isValid("123".toCharArray()))
        assertTrue(VaultPin.isValid("0000".toCharArray()))
        assertTrue(VaultPin.isValid("12345".toCharArray()))
        assertTrue(VaultPin.isValid("987654".toCharArray()))
        assertFalse(VaultPin.isValid("1234567".toCharArray()))
        assertFalse(VaultPin.isValid("12a4".toCharArray()))
        assertFalse(VaultPin.isValid("12/4".toCharArray()))
        assertFalse(VaultPin.isValid("12:4".toCharArray()))
        assertFalse(VaultPin.isValid("12 4".toCharArray()))
    }

    @Test
    fun recoveryCodeGenerationUsesValidAlphabetAndLength() {
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toSet()
        val samples = List(20) { VaultRecoveryCode.generate() }
        val first = samples[0]
        val second = samples[1]

        assertEquals(26, first.length)
        assertTrue(first.all { it in alphabet })
        assertFalse(first.any { it in "ILOU" })
        assertEquals(first, VaultRecoveryCode.normalize(first))
        assertTrue(first != second)
        // Ensures bit-shift positions span the full code rather than collapsing the tail characters.
        assertTrue(samples.any { it.takeLast(5).toSet().size > 1 })
    }

    @Test
    fun recoveryCodeFormatGroupsByFour() {
        val formatted = VaultRecoveryCode.format(TEST_RECOVERY_CODE)
        assertEquals("0123-4567-89AB-CDEF-GHJK-MNPQ-RS", formatted)
    }

    @Test
    fun recoveryCodeNormalizeHandlesUserInputAndRejectsInvalidValues() {
        val expected = "011123456789ABCDEFGHJKMNPQ"
        assertEquals(expected, VaultRecoveryCode.normalize("o-i l 1-2345 6789\tabcd\nefgh-jkmn-pq"))
        assertNull(VaultRecoveryCode.normalize(""))
        assertNull(VaultRecoveryCode.normalize("0123456789ABCDEFGHJKMNPQR"))
        assertNull(VaultRecoveryCode.normalize("0123456789ABCDEFGHJKMNPQRST"))
        assertNull(VaultRecoveryCode.normalize("0123456789ABCDEFGHJKMNPQRU"))
        assertNull(VaultRecoveryCode.normalize("0123456789ABCDEFGHJKMNPQR!"))
    }

    @Test
    fun cryptoSealAndOpenRoundTripAndDetectTampering() {
        val key = VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES)
        val wrongKey = key.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val plain = newMasterKey(0x21)
        val aad = "gallery.vault.v1:pin:test".toByteArray()

        val box = VaultCrypto.seal(key, plain, aad)
        assertEquals(12, box.iv.size)
        assertArrayEquals(plain, VaultCrypto.open(key, box, aad))
        assertArrayEquals(ByteArray(0), VaultCrypto.open(key, VaultCrypto.seal(key, ByteArray(0), aad), aad))

        assertNull(VaultCrypto.open(wrongKey, box, aad))
        val tamperedData = box.data.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(VaultCrypto.open(key, VaultSealedBox(box.iv, tamperedData), aad))
        val tamperedIv = box.iv.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(VaultCrypto.open(key, VaultSealedBox(tamperedIv, box.data), aad))
        assertNull(VaultCrypto.open(key, box, "gallery.vault.v1:recovery:test".toByteArray()))
    }

    @Test
    fun cryptoRandomBytesProducesRequestedSizeAndDistinctValues() {
        val first = VaultCrypto.randomBytes(VAULT_SALT_SIZE_BYTES)
        val second = VaultCrypto.randomBytes(VAULT_SALT_SIZE_BYTES)

        assertEquals(VAULT_SALT_SIZE_BYTES, first.size)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun cryptoStretchPinIsDeterministicAndSensitiveToAllInputs() {
        val salt = ByteArray(VAULT_SALT_SIZE_BYTES) { it.toByte() }
        val otherSalt = ByteArray(VAULT_SALT_SIZE_BYTES) { (it + 1).toByte() }

        val first = VaultCrypto.stretchPin("1234".toCharArray(), salt, TEST_PIN_ITERATIONS)
        val repeat = VaultCrypto.stretchPin("1234".toCharArray(), salt, TEST_PIN_ITERATIONS)
        val diffPin = VaultCrypto.stretchPin("1235".toCharArray(), salt, TEST_PIN_ITERATIONS)
        val diffSalt = VaultCrypto.stretchPin("1234".toCharArray(), otherSalt, TEST_PIN_ITERATIONS)
        val diffIterations = VaultCrypto.stretchPin("1234".toCharArray(), salt, TEST_PIN_ITERATIONS + 1)

        assertEquals(VAULT_KEY_SIZE_BYTES, first.size)
        assertArrayEquals(first, repeat)
        assertFalse(first.contentEquals(diffPin))
        assertFalse(first.contentEquals(diffSalt))
        assertFalse(first.contentEquals(diffIterations))
    }

    @Test
    fun cryptoStretchPinMatchesPbkdf2HmacSha256TestVector() {
        val expected = hexToBytes("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a")
        val actual = VaultCrypto.stretchPin("password".toCharArray(), "salt".toByteArray(), 4096)

        assertArrayEquals(expected, actual)
    }

    @Test
    fun cryptoHkdfMatchesRfc5869TestVectorOneFirstBlock() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = hexToBytes("000102030405060708090a0b0c")
        val info = hexToBytes("f0f1f2f3f4f5f6f7f8f9")
        val expected = hexToBytes("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf")

        assertArrayEquals(expected, VaultCrypto.hkdf(ikm, salt, info))
    }

    @Test
    fun sessionLifecycleCopiesWipesAndHonorsGeneration() {
        val session = VaultSession()
        assertFalse(session.isUnlocked)
        assertEquals(0L, session.generation)
        assertNull(session.withMasterKey { it })

        val sourceKey = newMasterKey(0x33)
        val expected = sourceKey.copyOf()
        assertTrue(session.open(sourceKey, expectedGeneration = session.generation))
        sourceKey.fill(0)

        assertTrue(session.isUnlocked)
        var capturedRef: ByteArray? = null
        val result = session.withMasterKey { key ->
            capturedRef = key
            assertArrayEquals(expected, key)
            "ok"
        }
        assertEquals("ok", result)
        assertNotNull(capturedRef)
        assertArrayEquals(ByteArray(VAULT_KEY_SIZE_BYTES), capturedRef)

        var thrownRef: ByteArray? = null
        val threw = runCatching {
            session.withMasterKey<Unit> { key ->
                thrownRef = key
                throw IllegalStateException("boom")
            }
        }.isFailure
        assertTrue(threw)
        assertNotNull(thrownRef)
        assertArrayEquals(ByteArray(VAULT_KEY_SIZE_BYTES), thrownRef)

        val oldGeneration = session.generation
        session.lock()
        assertFalse(session.isUnlocked)
        assertEquals(oldGeneration + 1L, session.generation)
        assertNull(session.withMasterKey { it })
        assertFalse(session.open(expected, oldGeneration))
        assertFalse(session.isUnlocked)

        val replacement = newMasterKey(0x55)
        assertTrue(session.open(replacement, session.generation))
        assertArrayEquals(replacement, readCurrentMasterKey(session))
    }
}
