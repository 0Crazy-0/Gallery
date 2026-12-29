package org.fossify.gallery.vault

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.GeneralSecurityException
import java.security.ProviderException

class VaultEnrollmentAndUnlockTest {
    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun createValidatesPinCleansOrphansAndBlocksDuplicateVault() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys().apply {
            seedPinKey("gallery_vault_pin_orphan", newMasterKey(0x01))
            seedBiometricKey("gallery_vault_bio_orphan", newMasterKey(0x02))
            seedPinKey("unrelated_key", newMasterKey(0x03))
        }
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)

        assertTrue(runCatching { enrollment.create("12".toCharArray()) }.exceptionOrNull() is IllegalArgumentException)

        val firstPending = enrollment.create("1234".toCharArray())
        assertTrue(firstPending.hasPin)
        assertFalse(hardware.hasPinKey("gallery_vault_pin_orphan"))
        assertFalse(hardware.hasBiometricKey("gallery_vault_bio_orphan"))
        assertTrue(hardware.hasPinKey("unrelated_key"))
        assertEquals(listOf(VAULT_KEY_ALIAS_PREFIX), hardware.deletedPrefixes)
        assertFalse(env.store.exists())

        // Creating again discards the first pending keys.
        val deletedBefore = hardware.deletedAliases.size
        val secondPending = enrollment.create("5678".toCharArray())
        assertTrue(hardware.deletedAliases.size > deletedBefore)

        assertEquals(PendingCommitResult.OPENED, secondPending.commit(env.session.generation))
        assertTrue(env.store.exists())
        assertTrue(runCatching { enrollment.create("9999".toCharArray()) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun pendingVaultKeysBiometricOnlyCommitDiscardAndFinishedChecks() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)

        val pending = enrollment.create(pin = null)
        assertFalse(pending.hasPin)
        assertTrue(runCatching { pending.commit(env.session.generation) }.exceptionOrNull() is IllegalStateException)

        // Biometric cipher/wrap failures return null/false cleanly without finishing pending keys.
        hardware.createBiometricException = GeneralSecurityException("no keystore")
        assertNull(pending.biometricCipher())
        hardware.createBiometricException = ProviderException("provider down")
        assertNull(pending.biometricCipher())
        hardware.createBiometricException = null

        val cipher = pending.biometricCipher()!!
        assertFalse(pending.addBiometric(throwingCipher(GeneralSecurityException("wrap failed"))))
        assertFalse(pending.addBiometric(throwingCipher(ProviderException("provider failed"))))
        assertTrue(pending.addBiometric(cipher))

        val staleGeneration = env.session.generation
        env.session.lock()
        assertEquals(PendingCommitResult.SAVED_LOCKED, pending.commit(staleGeneration))
        assertFalse(env.session.isUnlocked)
        assertNull(env.store.load()!!.pin)
        assertNotNull(env.store.load()!!.biometric)

        // Operations after finish throw; discard after finish is a safe no-op.
        assertTrue(runCatching { pending.biometricCipher() }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { pending.addBiometric(cipher) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { pending.commit(env.session.generation) }.exceptionOrNull() is IllegalStateException)
        pending.discard()
    }

    @Test
    fun pendingCommitConflictDeletesNewKeysAndPreservesOldKeys() {
        val dir = trackedDir()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware)
        val enrollment = VaultEnrollment(env)

        val initial = enrollment.create("1234".toCharArray())
        val recoveryCode = initial.recoveryCode
        assertEquals(PendingCommitResult.OPENED, initial.commit(env.session.generation))
        val originalKeys = env.store.load()!!
        val originalPinAlias = originalKeys.pinKeyAlias

        val recovered = enrollment.recover(recoveryCode, "5678".toCharArray())!!
        // Simulate a concurrent credential change before commit.
        assertTrue(enrollment.changePin("9012".toCharArray()))
        val latestPinAlias = env.store.load()!!.pinKeyAlias
        assertEquals(originalPinAlias, latestPinAlias)

        val deletedBefore = hardware.deletedAliases.size
        assertEquals(PendingCommitResult.CONFLICT, recovered.commit(env.session.generation))
        assertTrue(hardware.deletedAliases.size > deletedBefore)
        assertTrue(hardware.hasPinKey(originalPinAlias))

        // Discarding an unfinished pending object deletes its keys once.
        val discardable = enrollment.recover(recoveryCode, "3456".toCharArray())!!
        val deletedBeforeDiscard = hardware.deletedAliases.size
        discardable.discard()
        val deletedAfterDiscard = hardware.deletedAliases.size
        assertTrue(deletedAfterDiscard > deletedBeforeDiscard)
        discardable.discard()
        assertEquals(deletedAfterDiscard, hardware.deletedAliases.size)
    }

    @Test
    fun pendingCommitDeletesOldKeysOnlyWhenDurable() {
        val dir = trackedDir()
        var syncOk = true
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware, directorySync = { syncOk })
        val enrollment = VaultEnrollment(env)

        val initial = enrollment.create("1234".toCharArray())
        val recoveryCode = initial.recoveryCode
        assertTrue(initial.addBiometric(initial.biometricCipher()!!))
        assertEquals(PendingCommitResult.OPENED, initial.commit(env.session.generation))
        val oldKeys = env.store.load()!!
        val oldPinAlias = oldKeys.pinKeyAlias
        val oldBioAlias = oldKeys.biometricKeyAlias

        // Non-durable save must keep old hardware keys alive.
        syncOk = false
        val firstRecovery = enrollment.recover(recoveryCode, "2222".toCharArray())!!
        assertEquals(PendingCommitResult.OPENED, firstRecovery.commit(env.session.generation))
        assertTrue(hardware.hasPinKey(oldPinAlias))
        assertTrue(hardware.hasBiometricKey(oldBioAlias))
        val midKeys = env.store.load()!!
        val midPinAlias = midKeys.pinKeyAlias
        val midBioAlias = midKeys.biometricKeyAlias
        assertNotEquals(oldPinAlias, midPinAlias)

        // Durable save deletes obsolete hardware keys.
        syncOk = true
        val secondRecovery = enrollment.recover(recoveryCode, "3333".toCharArray())!!
        assertEquals(PendingCommitResult.OPENED, secondRecovery.commit(env.session.generation))
        assertFalse(hardware.hasPinKey(midPinAlias))
        assertTrue(midBioAlias in hardware.deletedAliases)
    }

    @Test
    fun recoverWorksWhileThrottledAndKeepsRecoveryCodeAndMasterKey() {
        val dir = trackedDir()
        val clock = FakeVaultClock()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, clock = clock, hardware = hardware)
        val enrollment = VaultEnrollment(env)
        val unlocker = VaultUnlocker(env)

        val created = enrollment.create("1234".toCharArray())
        val recoveryCode = created.recoveryCode
        assertEquals(PendingCommitResult.OPENED, created.commit(env.session.generation))
        val masterKey = readCurrentMasterKey(env.session)!!
        val originalId = env.store.load()!!.id
        env.session.lock()

        repeat(5) {
            val result = unlocker.unlockWithPin("0000".toCharArray(), env.session.generation)
            assertEquals(VaultUnlockResult.WrongPin, result)
        }
        assertTrue(unlocker.unlockWithPin("1234".toCharArray(), env.session.generation) is VaultUnlockResult.Throttled)

        assertTrue(
            runCatching { enrollment.recover(recoveryCode, "12".toCharArray()) }.exceptionOrNull()
                is IllegalArgumentException
        )
        assertNull(enrollment.recover("not-a-code", "9999".toCharArray()))
        assertNull(enrollment.recover("00000000000000000000000000", "9999".toCharArray()))

        val recovered = enrollment.recover(VaultRecoveryCode.format(recoveryCode).lowercase(), "9999".toCharArray())!!
        assertEquals(recoveryCode, recovered.recoveryCode)
        assertEquals(PendingCommitResult.OPENED, recovered.commit(env.session.generation))
        assertNotEquals(originalId, env.store.load()!!.id)
        assertArrayEquals(masterKey, readCurrentMasterKey(env.session))
        assertEquals(0L, env.limiter.remainingWaitMillis())

        // Same recovery code remains valid after recovery; calling recover again discards prior pending keys.
        val firstPending = enrollment.recover(recoveryCode, "1111".toCharArray())
        assertNotNull(firstPending)
        val deletedBeforeSecondRecover = hardware.deletedAliases.size
        val secondPending = enrollment.recover(recoveryCode, "2222".toCharArray())
        assertNotNull(secondPending)
        assertTrue(hardware.deletedAliases.size > deletedBeforeSecondRecover)
        secondPending!!.discard()
    }

    @Test
    fun replaceRecoveryCodeHandlesAllResultStates() {
        val dir = trackedDir()
        var syncResults = ArrayDeque<Boolean>()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(
            dir,
            hardware = hardware,
            directorySync = { if (syncResults.isEmpty()) true else syncResults.removeFirst() }
        )
        val enrollment = VaultEnrollment(env)

        val created = enrollment.create("1234".toCharArray())
        val oldCode = created.recoveryCode
        assertEquals(PendingCommitResult.OPENED, created.commit(env.session.generation))
        val newCode = enrollment.generateRecoveryCode()
        env.session.lock()

        assertEquals(RecoveryCodeRotationResult.INVALID_CODE, enrollment.replaceRecoveryCode("bad"))
        assertEquals(RecoveryCodeRotationResult.LOCKED, enrollment.replaceRecoveryCode(newCode))

        val unlocker = VaultUnlocker(env)
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithPin("1234".toCharArray(), env.session.generation))
        assertTrue(enrollment.addBiometric(enrollment.biometricCipher()!!))
        val pinBefore = env.store.load()!!.pin!!.salt
        val bioBefore = env.store.load()!!.biometric!!.iv

        // First sync fails, follow-up syncDirectory() succeeds -> DURABLE.
        syncResults = ArrayDeque(listOf(false, true))
        assertEquals(
            RecoveryCodeRotationResult.DURABLE,
            enrollment.replaceRecoveryCode(VaultRecoveryCode.format(newCode).lowercase())
        )
        assertArrayEquals(pinBefore, env.store.load()!!.pin!!.salt)
        assertArrayEquals(bioBefore, env.store.load()!!.biometric!!.iv)
        assertNull(enrollment.recover(oldCode, "5555".toCharArray()))
        assertNotNull(enrollment.recover(newCode, "5555".toCharArray()))

        // Both sync attempts fail -> VISIBLE_NOT_SYNCED.
        val newerCode = enrollment.generateRecoveryCode()
        syncResults = ArrayDeque(listOf(false, false))
        assertEquals(RecoveryCodeRotationResult.VISIBLE_NOT_SYNCED, enrollment.replaceRecoveryCode(newerCode))

        // Corrupt key file -> FAILED.
        File(dir, "keys").writeBytes(byteArrayOf(0, 0, 0, 9))
        assertEquals(
            RecoveryCodeRotationResult.FAILED,
            enrollment.replaceRecoveryCode(enrollment.generateRecoveryCode())
        )
    }

    @Test
    fun changePinAndBiometricEnrollmentCoverLockedBiometricOnlyAndDurability() {
        val dir = trackedDir()
        var syncOk = true
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, hardware = hardware, directorySync = { syncOk })
        val enrollment = VaultEnrollment(env)
        val unlocker = VaultUnlocker(env)

        // Biometric-only setup.
        val created = enrollment.create(pin = null)
        assertTrue(created.addBiometric(created.biometricCipher()!!))
        assertEquals(PendingCommitResult.OPENED, created.commit(env.session.generation))
        assertNull(env.store.load()!!.pin)
        assertNull(enrollment.biometricCipher())
        assertFalse(enrollment.clearBiometric())

        // Adding a PIN to a biometric-only vault creates the PIN hardware key and resets limiter.
        val invalidPinError = runCatching { enrollment.changePin("1".toCharArray()) }.exceptionOrNull()
        assertTrue(invalidPinError is IllegalArgumentException)
        repeat(5) { env.limiter.registerAttempt() }
        assertTrue(env.limiter.remainingWaitMillis() > 0L)
        assertTrue(enrollment.changePin("2468".toCharArray()))
        assertEquals(0L, env.limiter.remainingWaitMillis())
        assertNotNull(env.store.load()!!.pin)
        assertNotNull(env.store.load()!!.biometric)

        // Calling biometricCipher() clears the existing biometric slot before enrollment completes.
        val reEnrollCipher = enrollment.biometricCipher()!!
        assertNull(env.store.load()!!.biometric)
        assertTrue(enrollment.addBiometric(reEnrollCipher))
        assertNotNull(env.store.load()!!.biometric)

        // Clearing biometric when sync is non-durable preserves hardware key.
        val firstBioAlias = env.store.load()!!.biometricKeyAlias
        syncOk = false
        assertTrue(enrollment.clearBiometric())
        assertNull(env.store.load()!!.biometric)
        assertTrue(hardware.hasBiometricKey(firstBioAlias))
        // Clearing again when already null returns true without rewriting.
        assertTrue(enrollment.clearBiometric())

        // Re-enroll and clear durably -> deletes hardware key.
        syncOk = true
        val bioCipher = enrollment.biometricCipher()!!
        assertTrue(enrollment.addBiometric(bioCipher))
        assertNotNull(env.store.load()!!.biometric)
        assertTrue(enrollment.clearBiometric())
        assertNull(env.store.load()!!.biometric)
        assertFalse(hardware.hasBiometricKey(firstBioAlias))

        // Locked operations fail cleanly.
        env.session.lock()
        assertFalse(enrollment.changePin("1357".toCharArray()))
        assertNull(enrollment.biometricCipher())
        assertFalse(enrollment.clearBiometric())

        // Unlocking by PIN works and biometric cipher returns None when disabled.
        assertEquals(VaultBiometricCipherResult.None, unlocker.biometricCipher())
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithPin("2468".toCharArray(), env.session.generation))
        assertFalse(enrollment.addBiometric(throwingCipher(GeneralSecurityException("wrap failed"))))
        assertFalse(enrollment.addBiometric(throwingCipher(ProviderException("provider failed"))))

        // Missing key file while unlocked causes credential mutations to return false cleanly.
        assertTrue(File(dir, "keys").delete())
        assertFalse(enrollment.changePin("1357".toCharArray()))
        assertFalse(enrollment.addBiometric(bioCipher))
        assertFalse(enrollment.clearBiometric())
        assertEquals(
            RecoveryCodeRotationResult.FAILED,
            enrollment.replaceRecoveryCode(enrollment.generateRecoveryCode())
        )
    }

    @Test
    fun unlockerHandlesUnavailableThrottledInterruptedAndInvalidatedDurability() {
        val dir = trackedDir()
        var syncOk = true
        val clock = FakeVaultClock()
        val hardware = FakeVaultHardwareKeys()
        val env = newTestEnvironment(dir, clock = clock, hardware = hardware, directorySync = { syncOk })
        val enrollment = VaultEnrollment(env)
        val unlocker = VaultUnlocker(env)

        // No vault yet.
        assertEquals(
            VaultUnlockResult.Unavailable,
            unlocker.unlockWithPin("1234".toCharArray(), env.session.generation)
        )
        assertEquals(VaultBiometricCipherResult.None, unlocker.biometricCipher())

        // Biometric-only vault rejects PIN unlock.
        val bioOnly = enrollment.create(pin = null)
        assertTrue(bioOnly.addBiometric(bioOnly.biometricCipher()!!))
        assertEquals(PendingCommitResult.OPENED, bioOnly.commit(env.session.generation))
        env.session.lock()
        assertEquals(
            VaultUnlockResult.Unavailable,
            unlocker.unlockWithPin("1234".toCharArray(), env.session.generation)
        )

        // Add PIN, lock, test wrong PIN + throttling does not invoke hardware.hmac.
        val bioCipher = (unlocker.biometricCipher() as VaultBiometricCipherResult.Available).cipher
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithBiometric(bioCipher, env.session.generation))
        assertTrue(enrollment.changePin("4321".toCharArray()))
        env.session.lock()

        repeat(5) {
            val result = unlocker.unlockWithPin("0000".toCharArray(), env.session.generation)
            assertEquals(VaultUnlockResult.WrongPin, result)
        }
        val callsBeforeThrottle = hardware.hmacCallCount
        val throttled = unlocker.unlockWithPin("4321".toCharArray(), env.session.generation)
        assertTrue(throttled is VaultUnlockResult.Throttled)
        assertEquals(30_000L, (throttled as VaultUnlockResult.Throttled).waitMillis)
        assertEquals(callsBeforeThrottle, hardware.hmacCallCount)

        // After wait passes, Interrupted still resets limiter and leaves vault locked.
        clock.elapsedMillis += 30_000L
        val staleGen = env.session.generation
        env.session.lock()
        assertEquals(VaultUnlockResult.Interrupted, unlocker.unlockWithPin("4321".toCharArray(), staleGen))
        assertFalse(env.session.isUnlocked)
        assertEquals(0L, env.limiter.remainingWaitMillis())

        // Interrupted biometric unlock also resets limiter and leaves vault locked.
        repeat(5) {
            val result = unlocker.unlockWithPin("0000".toCharArray(), env.session.generation)
            assertEquals(VaultUnlockResult.WrongPin, result)
        }
        clock.elapsedMillis += 30_000L
        val bioCipher2 = (unlocker.biometricCipher() as VaultBiometricCipherResult.Available).cipher
        val staleBioGen = env.session.generation
        env.session.lock()
        assertEquals(VaultUnlockResult.Interrupted, unlocker.unlockWithBiometric(bioCipher2, staleBioGen))
        assertFalse(env.session.isUnlocked)
        assertEquals(0L, env.limiter.remainingWaitMillis())

        // GeneralSecurityException / ProviderException on PIN unwrap map to Unavailable.
        hardware.hmacException = GeneralSecurityException("keystore fail")
        assertEquals(
            VaultUnlockResult.Unavailable,
            unlocker.unlockWithPin("4321".toCharArray(), env.session.generation)
        )
        hardware.hmacException = ProviderException("provider fail")
        assertEquals(
            VaultUnlockResult.Unavailable,
            unlocker.unlockWithPin("4321".toCharArray(), env.session.generation)
        )
        hardware.hmacException = null

        // Invalidated biometric with non-durable save keeps hardware key.
        val bioAlias = env.store.load()!!.biometricKeyAlias
        hardware.invalidateBiometricDecrypt = true
        syncOk = false
        assertEquals(VaultBiometricCipherResult.Invalidated, unlocker.biometricCipher())
        assertNull(env.store.load()!!.biometric)
        assertTrue(hardware.hasBiometricKey(bioAlias))

        // Unlocking by biometric when slot is gone returns Unavailable.
        assertEquals(VaultUnlockResult.Unavailable, unlocker.unlockWithBiometric(bioCipher2, env.session.generation))

        // Invalidated biometric with durable save deletes the obsolete hardware key.
        syncOk = true
        assertEquals(VaultUnlockResult.Success, unlocker.unlockWithPin("4321".toCharArray(), env.session.generation))
        hardware.invalidateBiometricDecrypt = false
        assertTrue(enrollment.addBiometric(enrollment.biometricCipher()!!))
        val bioAliasToDelete = env.store.load()!!.biometricKeyAlias
        env.session.lock()
        hardware.invalidateBiometricDecrypt = true
        assertEquals(VaultBiometricCipherResult.Invalidated, unlocker.biometricCipher())
        assertNull(env.store.load()!!.biometric)
        assertFalse(hardware.hasBiometricKey(bioAliasToDelete))
    }

    private fun trackedDir(): File = createTempVaultDir().also(tempDirs::add)
}
