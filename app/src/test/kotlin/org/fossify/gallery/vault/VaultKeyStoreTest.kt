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

class VaultKeyStoreTest {
    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun missingVaultReturnsNullAndNotExisting() {
        val store = VaultKeyStore(trackedDir(), directorySync = { true })

        assertFalse(store.exists())
        assertNull(store.load())
        assertNull(store.loadSnapshot())
        assertNull(store.loadSnapshotOrNull())
        assertNull(store.loadOrNull())
        assertFalse(store.isVisible("id-1"))
    }

    @Test
    fun saveWithDurabilityAndSyncDirectoryRespectSyncOutcome() {
        val dir = trackedDir()
        var syncOk = true
        val store = VaultKeyStore(dir, directorySync = { syncOk })
        val keys = sampleKeys("id-sync", hasPin = true, hasBiometric = false)

        assertEquals(VaultKeyStore.KeySaveStatus.DURABLE, store.saveWithDurability(keys))
        assertTrue(store.syncDirectory())
        assertTrue(store.isVisible("id-sync"))
        assertFalse(store.isVisible("other-id"))

        syncOk = false
        assertEquals(VaultKeyStore.KeySaveStatus.VISIBLE_NOT_SYNCED, store.saveWithDurability(keys))
        assertFalse(store.syncDirectory())
    }

    @Test
    fun saveIfUnchangedHandlesInitialCreateAndConflicts() {
        val dir = trackedDir()
        val store = VaultKeyStore(dir, directorySync = { true })
        val first = sampleKeys("id-1", hasPin = true, hasBiometric = false)
        val second = sampleKeys("id-2", hasPin = false, hasBiometric = true)

        val initial = store.saveIfUnchanged(expected = null, next = first)
        assertTrue(initial is VaultKeyStore.KeyCommitResult.Saved)
        assertEquals(VaultKeyStore.KeySaveStatus.DURABLE, (initial as VaultKeyStore.KeyCommitResult.Saved).status)
        assertEquals("id-1", store.load()!!.id)

        // Expected null must conflict once file exists.
        assertEquals(VaultKeyStore.KeyCommitResult.Conflict, store.saveIfUnchanged(expected = null, next = second))
        assertEquals("id-1", store.load()!!.id)

        val snap1 = store.loadSnapshot()!!
        val updated = store.saveIfUnchanged(expected = snap1, next = second)
        assertTrue(updated is VaultKeyStore.KeyCommitResult.Saved)
        assertEquals("id-2", store.load()!!.id)
        assertNull(store.load()!!.pin)
        assertNotNull(store.load()!!.biometric)

        // Stale snapshot must conflict and leave disk bytes unchanged.
        val bytesBeforeConflict = File(dir, "keys").readBytes()
        assertEquals(VaultKeyStore.KeyCommitResult.Conflict, store.saveIfUnchanged(expected = snap1, next = first))
        assertArrayEquals(bytesBeforeConflict, File(dir, "keys").readBytes())

        // Deleted file must conflict with non-null snapshot.
        val snap2 = store.loadSnapshot()!!
        assertTrue(File(dir, "keys").delete())
        assertEquals(VaultKeyStore.KeyCommitResult.Conflict, store.saveIfUnchanged(expected = snap2, next = first))
        assertFalse(store.exists())
    }

    @Test
    fun saveIfUnchangedReportsVisibleNotSyncedWhenSyncThrowsOrFails() {
        val dir = trackedDir()
        val failingSyncStore = VaultKeyStore(dir, directorySync = { false })
        val first = sampleKeys("id-unsynced", hasPin = true, hasBiometric = true)

        val failedResult = failingSyncStore.saveIfUnchanged(expected = null, next = first)
        assertTrue(failedResult is VaultKeyStore.KeyCommitResult.Saved)
        assertEquals(
            VaultKeyStore.KeySaveStatus.VISIBLE_NOT_SYNCED,
            (failedResult as VaultKeyStore.KeyCommitResult.Saved).status
        )
        assertEquals("id-unsynced", failingSyncStore.load()!!.id)

        val throwingSyncStore = VaultKeyStore(dir, directorySync = { throw IOException("fsync failed") })
        val second = sampleKeys("id-sync-threw", hasPin = true, hasBiometric = false)
        val snapshot = throwingSyncStore.loadSnapshot()!!

        val threwResult = throwingSyncStore.saveIfUnchanged(expected = snapshot, next = second)
        assertTrue(threwResult is VaultKeyStore.KeyCommitResult.Saved)
        assertEquals(
            VaultKeyStore.KeySaveStatus.VISIBLE_NOT_SYNCED,
            (threwResult as VaultKeyStore.KeyCommitResult.Saved).status
        )
        assertEquals("id-sync-threw", throwingSyncStore.load()!!.id)
    }

    @Test
    fun saveIfUnchangedRethrowsIoExceptionWhenBytesAreNotVisible() {
        val parentFile = File(trackedDir(), "not-a-directory")
        parentFile.writeText("blocker")
        val store = VaultKeyStore(parentFile, directorySync = { true })

        val error = runCatching {
            store.saveIfUnchanged(expected = null, next = sampleKeys("id-fail", hasPin = true, hasBiometric = false))
        }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun decodeRejectsInvalidFieldSizesAndAcceptsMaxFieldSize() {
        val dir = trackedDir()
        val store = VaultKeyStore(dir, directorySync = { true })
        val maxField = ByteArray(1024) { 0x5A }
        val keysAtMax = VaultKeys(
            id = "max-field",
            pin = VaultPinSlot(maxField, 100, VaultSealedBox(byteArrayOf(1), byteArrayOf(2))),
            recovery = VaultRecoverySlot(byteArrayOf(3), VaultSealedBox(byteArrayOf(4), byteArrayOf(5))),
            biometric = null
        )
        store.saveWithDurability(keysAtMax)
        assertArrayEquals(maxField, store.load()!!.pin!!.salt)
        assertEquals(1, store.load()!!.pin!!.box.iv.size)

        for (badSize in listOf(0, -1, 1025)) {
            val badBytes = ByteArrayOutputStream().use { buffer ->
                DataOutputStream(buffer).use { out ->
                    out.writeInt(1)
                    out.writeUTF("bad")
                    out.writeBoolean(false)
                    out.writeInt(badSize)
                }
                buffer.toByteArray()
            }
            File(dir, "keys").writeBytes(badBytes)
            assertTrue(runCatching { store.load() }.exceptionOrNull() is IOException)
            assertNull(store.loadOrNull())
        }
    }

    @Test
    fun vaultKeysCopyHelpersPreserveIdAndOtherSlots() {
        val base = sampleKeys("base-id", hasPin = true, hasBiometric = true)
        val newPin = VaultPinSlot(byteArrayOf(9), 200, VaultSealedBox(byteArrayOf(8), byteArrayOf(7)))
        val newRecovery = VaultRecoverySlot(byteArrayOf(6), VaultSealedBox(byteArrayOf(5), byteArrayOf(4)))
        val newBio = VaultSealedBox(byteArrayOf(3), byteArrayOf(2))

        val withPin = base.withPin(newPin)
        assertEquals("base-id", withPin.id)
        assertEquals(newPin, withPin.pin)
        assertEquals(base.recovery, withPin.recovery)
        assertEquals(base.biometric, withPin.biometric)

        val withRecovery = base.withRecovery(newRecovery)
        assertEquals("base-id", withRecovery.id)
        assertEquals(base.pin, withRecovery.pin)
        assertEquals(newRecovery, withRecovery.recovery)
        assertEquals(base.biometric, withRecovery.biometric)

        val withBio = base.withBiometric(newBio)
        assertEquals("base-id", withBio.id)
        assertEquals(base.pin, withBio.pin)
        assertEquals(base.recovery, withBio.recovery)
        assertEquals(newBio, withBio.biometric)

        val clearedBio = base.withBiometric(null)
        assertNull(clearedBio.biometric)
        assertEquals(base.pin, clearedBio.pin)
    }

    private fun sampleKeys(id: String, hasPin: Boolean, hasBiometric: Boolean): VaultKeys {
        return VaultKeys(
            id = id,
            pin = if (hasPin) {
                VaultPinSlot(byteArrayOf(1, 2), 100, VaultSealedBox(byteArrayOf(3), byteArrayOf(4)))
            } else {
                null
            },
            recovery = VaultRecoverySlot(byteArrayOf(5, 6), VaultSealedBox(byteArrayOf(7), byteArrayOf(8))),
            biometric = if (hasBiometric) VaultSealedBox(byteArrayOf(9), byteArrayOf(10)) else null
        )
    }

    private fun trackedDir(): File = createTempVaultDir().also(tempDirs::add)
}
