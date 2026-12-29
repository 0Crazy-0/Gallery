package org.fossify.gallery.vault

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

// Frozen v1 `keys` file generated externally (PBKDF2-HMAC-SHA256, HKDF-SHA256, HMAC-SHA256, AES-256-GCM)
// so compatibility tests cannot drift alongside production crypto changes.
// Inputs: id="upgrade-fixture-001", pin="4829", iterations=1200, recoveryCode=TEST_RECOVERY_CODE,
// masterKey=0x41.., pinHardwareKey=0x61.., bioHardwareKey=0x71..,
// pinSalt=0x10.., recoverySalt=0x20.., pinIv=0x30.., recoveryIv=0x40.., bioIv=0x50..
private const val FROZEN_V1_KEY_FILE_HEX =
    "000000010013757067726164652d666978747572652d30303101000000101011" +
        "12131415161718191a1b1c1d1e1f000004b00000000c30313233343536373839" +
        "3a3b000000300e467097276c0de8cc2062a9e659d2d5247c633bd6c0a9361d7a" +
        "a099c9ebc062e212392152ddf2700ac9aaf6681123bf00000010202122232425" +
        "262728292a2b2c2d2e2f0000000c404142434445464748494a4b000000306cd3" +
        "7215f6acd983d4c53e7876e27ae64ad60618ad61004d4f9930c566700b9f7bdd" +
        "0793922df0939d53f8765bc90cf7010000000c505152535455565758595a5b00" +
        "000030c6057955512f207a51770b8767f4f311857a3649f96e8173d4ae229fc4" +
        "bef3a9a32b17a3323362c48517dd3a2cc7f389"

class VaultUpgradeCompatibilityTest {
    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun keyFileVersionOneBinaryLayoutMatchesFrozenContract() {
        val dir = trackedDir()
        val store = VaultKeyStore(dir, directorySync = { true })
        val id = "vault-v1-id"
        val pinSalt = byteArrayOf(1, 2, 3, 4)
        val pinIv = byteArrayOf(5, 6, 7)
        val pinData = byteArrayOf(8, 9, 10, 11)
        val recoverySalt = byteArrayOf(12, 13, 14)
        val recoveryIv = byteArrayOf(15, 16)
        val recoveryData = byteArrayOf(17, 18, 19, 20, 21)
        val bioIv = byteArrayOf(22, 23, 24)
        val bioData = byteArrayOf(25, 26, 27, 28)

        val keys = VaultKeys(
            id = id,
            pin = VaultPinSlot(pinSalt, 600_000, VaultSealedBox(pinIv, pinData)),
            recovery = VaultRecoverySlot(recoverySalt, VaultSealedBox(recoveryIv, recoveryData)),
            biometric = VaultSealedBox(bioIv, bioData)
        )

        val expectedBytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(1)
                out.writeUTF(id)
                out.writeBoolean(true)
                out.writeInt(pinSalt.size)
                out.write(pinSalt)
                out.writeInt(600_000)
                out.writeInt(pinIv.size)
                out.write(pinIv)
                out.writeInt(pinData.size)
                out.write(pinData)
                out.writeInt(recoverySalt.size)
                out.write(recoverySalt)
                out.writeInt(recoveryIv.size)
                out.write(recoveryIv)
                out.writeInt(recoveryData.size)
                out.write(recoveryData)
                out.writeBoolean(true)
                out.writeInt(bioIv.size)
                out.write(bioIv)
                out.writeInt(bioData.size)
                out.write(bioData)
            }
            buffer.toByteArray()
        }

        assertEquals(VaultKeyStore.KeySaveStatus.DURABLE, store.saveWithDurability(keys))
        assertArrayEquals(expectedBytes, File(dir, "keys").readBytes())

        val reloaded = store.load()
        assertNotNull(reloaded)
        assertEquals(id, reloaded!!.id)
        assertEquals("gallery_vault_", VAULT_KEY_ALIAS_PREFIX)
        assertEquals("gallery_vault_pin_vault-v1-id", reloaded.pinKeyAlias)
        assertEquals("gallery_vault_bio_vault-v1-id", reloaded.biometricKeyAlias)
        assertArrayEquals(pinSalt, reloaded.pin!!.salt)
        assertEquals(600_000, reloaded.pin.iterations)
        assertArrayEquals(pinIv, reloaded.pin.box.iv)
        assertArrayEquals(pinData, reloaded.pin.box.data)
        assertArrayEquals(recoverySalt, reloaded.recovery.salt)
        assertArrayEquals(recoveryIv, reloaded.recovery.box.iv)
        assertArrayEquals(recoveryData, reloaded.recovery.box.data)
        assertArrayEquals(bioIv, reloaded.biometric!!.iv)
        assertArrayEquals(bioData, reloaded.biometric.data)
    }

    @Test
    fun frozenV1PinRecoveryAndBiometricBoxesStillUnwrapAcrossAppUpgrade() {
        val dir = trackedDir()
        val id = "upgrade-fixture-001"
        val pin = "4829".toCharArray()
        val masterKey = newMasterKey(0x41)
        val pinHardwareKey = newMasterKey(0x61)
        val bioHardwareKey = newMasterKey(0x71)

        File(dir, "keys").writeBytes(hexToBytes(FROZEN_V1_KEY_FILE_HEX))

        // Simulate an app update that raises PIN_ITERATIONS while keeping persisted keys and keystore keys.
        val hardware = FakeVaultHardwareKeys().apply {
            seedPinKey("gallery_vault_pin_$id", pinHardwareKey)
            seedBiometricKey("gallery_vault_bio_$id", bioHardwareKey)
        }
        val upgradedEnv = newTestEnvironment(dir, hardware = hardware, pinIterations = TEST_OTHER_ITERATIONS)
        val unlocker = VaultUnlocker(upgradedEnv)

        assertEquals(
            VaultUnlockResult.Success,
            unlocker.unlockWithPin(pin, upgradedEnv.session.generation)
        )
        assertArrayEquals(masterKey, readCurrentMasterKey(upgradedEnv.session))
        upgradedEnv.session.lock()

        val bioCipher = unlocker.biometricCipher()
        assertTrue(bioCipher is VaultBiometricCipherResult.Available)
        assertEquals(
            VaultUnlockResult.Success,
            unlocker.unlockWithBiometric(
                (bioCipher as VaultBiometricCipherResult.Available).cipher,
                upgradedEnv.session.generation
            )
        )
        assertArrayEquals(masterKey, readCurrentMasterKey(upgradedEnv.session))
        upgradedEnv.session.lock()

        val keys = upgradedEnv.store.load()!!
        val unwrappedByRecovery = upgradedEnv.wrapper.unwrapWithRecoveryCode(keys, TEST_RECOVERY_CODE)
        assertArrayEquals(masterKey, unwrappedByRecovery)

        // Purpose/ID swap must always fail due to AAD domain separation.
        val wrongIdKeys = VaultKeys("wrong-id", keys.pin, keys.recovery, keys.biometric)
        assertNull(upgradedEnv.wrapper.unwrapWithRecoveryCode(wrongIdKeys, TEST_RECOVERY_CODE))
        val swappedPinToRecovery = VaultKeys(
            id,
            keys.pin,
            VaultRecoverySlot(keys.pin!!.salt, keys.pin.box),
            keys.biometric
        )
        assertNull(upgradedEnv.wrapper.unwrapWithRecoveryCode(swappedPinToRecovery, TEST_RECOVERY_CODE))
    }

    @Test
    fun raisingPinIterationsAfterUpdateStillUnlocksOldPinAndUpgradesOnChangePin() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val oldEnv = newTestEnvironment(dir, hardware = hardware, pinIterations = TEST_PIN_ITERATIONS)
        val enrollmentV1 = VaultEnrollment(oldEnv)
        val pending = enrollmentV1.create("1357".toCharArray())
        assertEquals(PendingCommitResult.OPENED, pending.commit(oldEnv.session.generation))
        val originalMasterKey = readCurrentMasterKey(oldEnv.session)!!

        val upgradedEnv = newTestEnvironment(dir, hardware = hardware, pinIterations = TEST_OTHER_ITERATIONS)
        val unlockerV2 = VaultUnlocker(upgradedEnv)
        assertEquals(
            VaultUnlockResult.Success,
            unlockerV2.unlockWithPin("1357".toCharArray(), upgradedEnv.session.generation)
        )
        assertEquals(TEST_PIN_ITERATIONS, upgradedEnv.store.load()!!.pin!!.iterations)

        val enrollmentV2 = VaultEnrollment(upgradedEnv)
        assertTrue(enrollmentV2.changePin("2468".toCharArray()))
        assertEquals(TEST_OTHER_ITERATIONS, upgradedEnv.store.load()!!.pin!!.iterations)
        upgradedEnv.session.lock()

        assertEquals(
            VaultUnlockResult.WrongPin,
            unlockerV2.unlockWithPin("1357".toCharArray(), upgradedEnv.session.generation)
        )
        assertEquals(
            VaultUnlockResult.Success,
            unlockerV2.unlockWithPin("2468".toCharArray(), upgradedEnv.session.generation)
        )
        assertArrayEquals(originalMasterKey, readCurrentMasterKey(upgradedEnv.session))
    }

    @Test
    fun transientBiometricKeystoreErrorsDoNotEraseBiometricSlot() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)
        val pending = enrollment.create("4321".toCharArray())
        val bioCipher = pending.biometricCipher()!!
        assertTrue(pending.addBiometric(bioCipher))
        assertEquals(PendingCommitResult.OPENED, pending.commit(env.session.generation))
        val savedBioAlias = env.store.load()!!.biometricKeyAlias
        env.session.lock()

        val unlocker = VaultUnlocker(env)
        hardware.decryptCipherException = GeneralSecurityException("temporary keystore hiccup")
        assertEquals(VaultBiometricCipherResult.Unavailable, unlocker.biometricCipher())
        assertNotNull(env.store.load()!!.biometric)
        assertTrue(hardware.hasBiometricKey(savedBioAlias))

        hardware.decryptCipherException = ProviderException("temporary binder error")
        assertEquals(VaultBiometricCipherResult.Unavailable, unlocker.biometricCipher())
        assertNotNull(env.store.load()!!.biometric)

        hardware.decryptCipherException = null
        val recoveredCipher = unlocker.biometricCipher()
        assertTrue(recoveredCipher is VaultBiometricCipherResult.Available)
        assertEquals(
            VaultUnlockResult.Success,
            unlocker.unlockWithBiometric(
                (recoveredCipher as VaultBiometricCipherResult.Available).cipher,
                env.session.generation
            )
        )
    }

    @Test
    fun invalidatedBiometricLeavesPinAndRecoveryUsable() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)
        val pending = enrollment.create("7777".toCharArray())
        val recoveryCode = pending.recoveryCode
        assertTrue(pending.addBiometric(pending.biometricCipher()!!))
        assertEquals(PendingCommitResult.OPENED, pending.commit(env.session.generation))
        val masterKey = readCurrentMasterKey(env.session)!!
        env.session.lock()

        hardware.invalidateBiometricDecrypt = true
        val unlocker = VaultUnlocker(env)
        assertEquals(VaultBiometricCipherResult.Invalidated, unlocker.biometricCipher())
        assertNull(env.store.load()!!.biometric)

        // PIN still works.
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithPin("7777".toCharArray(), env.session.generation))
        assertArrayEquals(masterKey, readCurrentMasterKey(env.session))
        env.session.lock()

        // Recovery code still works.
        val recovered = enrollment.recover(VaultRecoveryCode.format(recoveryCode), "8888".toCharArray())
        assertNotNull(recovered)
        assertEquals(PendingCommitResult.OPENED, recovered!!.commit(env.session.generation))
        assertArrayEquals(masterKey, readCurrentMasterKey(env.session))
    }

    @Test
    fun missingPinHardwareKeyStillAllowsRecoveryOfOriginalMasterKey() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)
        val pending = enrollment.create("5555".toCharArray())
        val recoveryCode = pending.recoveryCode
        assertEquals(PendingCommitResult.OPENED, pending.commit(env.session.generation))
        val originalMasterKey = readCurrentMasterKey(env.session)!!
        val pinAlias = env.store.load()!!.pinKeyAlias
        env.session.lock()

        hardware.delete(pinAlias)
        val unlocker = VaultUnlocker(env)
        assertEquals(
            VaultUnlockResult.Unavailable,
            unlocker.unlockWithPin("5555".toCharArray(), env.session.generation)
        )

        val recovered = enrollment.recover(recoveryCode, "6666".toCharArray())
        assertNotNull(recovered)
        assertEquals(PendingCommitResult.OPENED, recovered!!.commit(env.session.generation))
        assertArrayEquals(originalMasterKey, readCurrentMasterKey(env.session))
        env.session.lock()
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithPin("6666".toCharArray(), env.session.generation))
    }

    @Test
    fun unsupportedFutureKeyFileVersionsAreRejectedSafely() {
        val validBytes = hexToBytes(FROZEN_V1_KEY_FILE_HEX)
        val baselineDir = trackedDir()
        File(baselineDir, "keys").writeBytes(validBytes)
        val baselineKeys = VaultKeyStore(baselineDir, directorySync = { true }).load()
        assertNotNull(baselineKeys)

        for (version in listOf(0, 2, 99)) {
            val dir = trackedDir()
            val keyFile = File(dir, "keys")
            val versionedBytes = validBytes.copyOf()
            versionedBytes[0] = (version ushr 24).toByte()
            versionedBytes[1] = (version ushr 16).toByte()
            versionedBytes[2] = (version ushr 8).toByte()
            versionedBytes[3] = version.toByte()
            keyFile.writeBytes(versionedBytes)
            val store = VaultKeyStore(dir, directorySync = { true })
            assertTrue(store.exists())
            assertNull(store.loadOrNull())
            assertNull(store.loadSnapshotOrNull())
            assertTrue(runCatching { store.load() }.exceptionOrNull() is IOException)
            assertFalse(store.isVisible(baselineKeys!!.id))
        }
    }

    private fun trackedDir(): File = createTempVaultDir().also(tempDirs::add)
}
