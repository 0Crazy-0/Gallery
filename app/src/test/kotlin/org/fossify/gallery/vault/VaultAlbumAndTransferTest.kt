package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_IMAGES
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.channels.SeekableByteChannel
import java.util.UUID

class VaultAlbumAndTransferTest {
    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun createAlbumStoresEncryptedKeepWhenEmptyMetadataAndSurvivesPruningAndRecovery() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val created = engine.createAlbum(parentId = null, name = "PrivateTrips")
        assertTrue(created is VaultAlbumCreateResult.Created)
        val rootAlbum = (created as VaultAlbumCreateResult.Created).album
        assertTrue(rootAlbum.keepWhenEmpty)
        assertTrue(rootAlbum.sourcePath.startsWith(VAULT_VIRTUAL_PATH_PREFIX))

        // Stored metadata must not expose the album name in plaintext.
        val rawRow = index.albums().single { it.id == rootAlbum.id }
        val rawText = String(rawRow.metadata, Charsets.UTF_8)
        assertFalse(rawText.contains("PrivateTrips"))

        // Duplicate name (case-insensitive) at same parent is rejected.
        assertEquals(VaultAlbumCreateResult.NameTaken, engine.createAlbum(parentId = null, name = "privatetrips"))

        // Nested album with same name under different parent is allowed.
        val nested = engine.createAlbum(parentId = rootAlbum.id, name = "PrivateTrips")
        assertTrue(nested is VaultAlbumCreateResult.Created)
        val childAlbum = (nested as VaultAlbumCreateResult.Created).album
        assertEquals(rootAlbum.id, childAlbum.parentId)
        assertTrue(childAlbum.keepWhenEmpty)

        // Recovery must preserve both empty kept albums without pruning them.
        val recovered = engine.open()
        assertNotNull(recovered)
        assertEquals(setOf(rootAlbum.id, childAlbum.id), recovered!!.contents.albums.map { it.id }.toSet())
    }

    @Test
    fun legacyAlbumRowWithoutKeepWhenEmptyDefaultsToFalse() {
        val masterKey = newMasterKey()
        val index = FakeVaultIndex()
        val id = "legacy-album-1"
        val metaKey = VaultCrypto.hkdf(masterKey, "gallery.vault.v1".toByteArray(), "metadata".toByteArray())
        val plain = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeByte(1) // METADATA_VERSION
                out.writeUTF("") // parentId
                out.writeUTF("Legacy")
                out.writeUTF("/storage/emulated/0/Legacy")
                out.writeInt(2) // sortOrder
                out.writeBoolean(true) // isPinned (ends before keepWhenEmpty)
            }
            buffer.toByteArray()
        }
        val box = VaultCrypto.seal(metaKey, plain, "album:$id".toByteArray())
        index.saveAlbum(VaultAlbumRow(id, box.iv + box.data))

        VaultCatalog(index, masterKey).use { catalog ->
            val album = catalog.albums().single()
            assertEquals("Legacy", album.name)
            assertEquals(2, album.sortOrder)
            assertTrue(album.isPinned)
            assertFalse(album.keepWhenEmpty)
            assertNull(album.coverItemId)

            catalog.pruneEmptyAlbums()
            assertTrue(catalog.albums().isEmpty())
        }
    }

    @Test
    fun setAlbumCoverStoresEncryptedCoverItemIdRejectsMissingItemsAndResetsToDefault() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val album = (engine.createAlbum(parentId = null, name = "Covers") as VaultAlbumCreateResult.Created).album
        val itemId = "cover-item-secret-id"
        session.withMasterKey { masterKey ->
            VaultCatalog(index, masterKey).use { catalog ->
                catalog.save(
                    VaultItem(
                        id = itemId,
                        albumId = album.id,
                        name = "sunset.jpg",
                        sourcePath = "/storage/emulated/0/Covers/sunset.jpg",
                        type = TYPE_IMAGES,
                        size = 100L,
                        modified = 1L,
                        taken = 1L,
                        state = VaultItemState.STORED
                    )
                )
            }
        }

        // Unknown item id is rejected.
        assertFalse(engine.setAlbumCover(album.id, "does-not-exist"))
        assertNull(engine.contents()!!.albums.single { it.id == album.id }.coverItemId)

        // Valid stored item id is saved encrypted.
        assertTrue(engine.setAlbumCover(album.id, itemId))
        val rawRow = index.albums().single { it.id == album.id }
        assertFalse(String(rawRow.metadata, Charsets.UTF_8).contains(itemId))
        assertEquals(itemId, engine.contents()!!.albums.single { it.id == album.id }.coverItemId)

        // Resetting to null restores automatic cover.
        assertTrue(engine.setAlbumCover(album.id, null))
        assertNull(engine.contents()!!.albums.single { it.id == album.id }.coverItemId)
    }

    @Test
    fun movingCoverItemToAnotherAlbumClearsSourceAlbumCover() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val sourceAlbum = (engine.createAlbum(parentId = null, name = "Source") as VaultAlbumCreateResult.Created).album
        val targetAlbum = (engine.createAlbum(parentId = null, name = "Target") as VaultAlbumCreateResult.Created).album
        val itemId = "moved-cover-id"
        session.withMasterKey { masterKey ->
            VaultCatalog(index, masterKey).use { catalog ->
                catalog.save(
                    VaultItem(
                        id = itemId,
                        albumId = sourceAlbum.id,
                        name = "cover.jpg",
                        sourcePath = "/storage/emulated/0/Source/cover.jpg",
                        type = TYPE_IMAGES,
                        size = 100L,
                        modified = 1L,
                        taken = 1L,
                        state = VaultItemState.STORED
                    )
                )
            }
        }

        assertTrue(engine.setAlbumCover(sourceAlbum.id, itemId))
        assertEquals(itemId, engine.contents()!!.albums.single { it.id == sourceAlbum.id }.coverItemId)

        val report = engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(itemId)),
            destinationAlbumId = targetAlbum.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.KEEP_BOTH }
        )
        assertNotNull(report)
        assertEquals(1, report!!.transferred)
        assertNull(engine.contents()!!.albums.single { it.id == sourceAlbum.id }.coverItemId)
        assertEquals(targetAlbum.id, engine.contents()!!.items.single { it.id == itemId }.albumId)
    }

    @Test
    fun movingCoverItemOrSubfolderUpdatesLostAncestorCoversOnly() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val parentA = (engine.createAlbum(parentId = null, name = "A") as VaultAlbumCreateResult.Created).album
        val childB = (engine.createAlbum(parentId = parentA.id, name = "B") as VaultAlbumCreateResult.Created).album
        val childC = (engine.createAlbum(parentId = parentA.id, name = "C") as VaultAlbumCreateResult.Created).album
        val other = (engine.createAlbum(parentId = null, name = "Other") as VaultAlbumCreateResult.Created).album
        val itemId = "nested-cover-id"
        session.withMasterKey { masterKey ->
            VaultCatalog(index, masterKey).use { catalog ->
                catalog.save(
                    VaultItem(
                        id = itemId,
                        albumId = childB.id,
                        name = "nested.jpg",
                        sourcePath = "/storage/emulated/0/A/B/nested.jpg",
                        type = TYPE_IMAGES,
                        size = 100L,
                        modified = 1L,
                        taken = 1L,
                        state = VaultItemState.STORED
                    )
                )
            }
        }

        assertTrue(engine.setAlbumCover(parentA.id, itemId))
        assertTrue(engine.setAlbumCover(childB.id, itemId))

        // Move item from A/B to A/C: B loses cover, A keeps cover because item stayed inside A.
        engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(itemId)),
            destinationAlbumId = childC.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.KEEP_BOTH }
        )
        assertNull(engine.contents()!!.albums.single { it.id == childB.id }.coverItemId)
        assertEquals(itemId, engine.contents()!!.albums.single { it.id == parentA.id }.coverItemId)

        // Set cover on C as well, then move subfolder C out of A into Other:
        // A loses cover (item left A), C keeps its own cover.
        assertTrue(engine.setAlbumCover(childC.id, itemId))
        engine.copyOrMove(
            selection = VaultSelection(albumIds = setOf(childC.id)),
            destinationAlbumId = other.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.KEEP_BOTH }
        )
        assertNull(engine.contents()!!.albums.single { it.id == parentA.id }.coverItemId)
        assertEquals(itemId, engine.contents()!!.albums.single { it.id == childC.id }.coverItemId)
    }

    @Test
    fun movingSubalbumClearsAncestorCoverPointingAtARestoringItem() {
        // empty target: a failed restore that is still shown. Otherwise: an interrupted one that recovery can undo
        for (restoreTarget in listOf("", "/storage/emulated/0/Restored/cover.jpg")) {
            val dir = trackedDir()
            val index = FakeVaultIndex()
            val session = newUnlockedSession()
            val engine = newEngine(dir, session, index)

            val parent = (engine.createAlbum(parentId = null, name = "A") as VaultAlbumCreateResult.Created).album
            val child = (engine.createAlbum(parentId = parent.id, name = "B") as VaultAlbumCreateResult.Created).album
            val other = (engine.createAlbum(parentId = null, name = "Other") as VaultAlbumCreateResult.Created).album
            val item = VaultItem(
                id = "restoring-cover-id",
                albumId = child.id,
                name = "cover.jpg",
                sourcePath = "/storage/emulated/0/A/B/cover.jpg",
                type = TYPE_IMAGES,
                size = 100L,
                modified = 1L,
                taken = 1L,
                state = VaultItemState.STORED
            )
            val save = { saved: VaultItem ->
                session.withMasterKey { masterKey -> VaultCatalog(index, masterKey).use { it.save(saved) } }
            }
            save(item)
            assertTrue(engine.setAlbumCover(parent.id, item.id))
            save(item.copy(state = VaultItemState.RESTORING, restoreTargetPath = restoreTarget))

            val report = engine.copyOrMove(
                selection = VaultSelection(albumIds = setOf(child.id)),
                destinationAlbumId = other.id,
                isCopyOperation = false,
                resolver = { VaultConflictResolution.KEEP_BOTH }
            )

            assertEquals(1, report!!.transferred)
            assertNull(engine.contents()!!.albums.single { it.id == parent.id }.coverItemId)
        }
    }

    @Test
    fun deletePersistsAlbumDeletionIntentSoRecoveryRemovesSelectedSubtreeAndKeepsParent() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        var failOnRemovalJournal = false
        val engine = newEngine(dir, session, index) { step ->
            if (failOnRemovalJournal && step == VaultStep.REMOVAL_JOURNALED) {
                throw IllegalStateException("simulated crash after journaling removal")
            }
        }

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child = (engine.createAlbum(parent.id, "Child") as VaultAlbumCreateResult.Created).album
        val grandChild = (engine.createAlbum(child.id, "GrandChild") as VaultAlbumCreateResult.Created).album
        val item = seedItem(dir, session, index, grandChild.id, "a.jpg", "secret-photo".toByteArray())

        failOnRemovalJournal = true
        val thrown = runCatching { engine.delete(VaultSelection(albumIds = setOf(child.id))) }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)

        session.withMasterKey { key ->
            VaultCatalog(index, key).use { catalog ->
                val albumsById = catalog.albums().associateBy { it.id }
                assertTrue(albumsById.getValue(parent.id).keepWhenEmpty)
                assertFalse(albumsById.getValue(child.id).keepWhenEmpty)
                assertFalse(albumsById.getValue(grandChild.id).keepWhenEmpty)
                assertEquals(VaultItemState.REMOVING, catalog.item(item.id)!!.state)
            }
        }

        failOnRemovalJournal = false
        val recovered = engine.open()!!
        assertEquals(listOf(parent.id), recovered.contents.albums.map { it.id })
        assertTrue(recovered.contents.albums.single().keepWhenEmpty)
        assertTrue(recovered.contents.items.isEmpty())
        session.withMasterKey { key ->
            val blobs = VaultBlobs(dir, key)
            assertFalse(blobs.blob(item.id).exists())
            assertFalse(blobs.thumbnail(item.id).exists())
        }
    }

    @Test
    fun deleteExplicitlyRemovesKeptEmptyAlbumWhilePreservingKeptParent() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child = (engine.createAlbum(parent.id, "Child") as VaultAlbumCreateResult.Created).album
        val grandChild = (engine.createAlbum(child.id, "GrandChild") as VaultAlbumCreateResult.Created).album
        val itemBytes = "secret-photo".toByteArray()
        val item = seedItem(dir, session, index, grandChild.id, "a.jpg", itemBytes)

        assertTrue(engine.delete(VaultSelection(albumIds = setOf(child.id))))

        val contents = engine.contents()!!
        assertEquals(listOf(parent.id), contents.albums.map { it.id })
        assertTrue(contents.items.isEmpty())
        session.withMasterKey { key ->
            val blobs = VaultBlobs(dir, key)
            assertFalse(blobs.blob(item.id).exists())
            assertFalse(blobs.thumbnail(item.id).exists())
        }
    }

    @Test
    fun copyMediaCreatesIndependentReEncryptedBlobAndThumbnail() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val src = (engine.createAlbum(null, "Src") as VaultAlbumCreateResult.Created).album
        val dst = (engine.createAlbum(null, "Dst") as VaultAlbumCreateResult.Created).album
        val payload = "image-payload-bytes".toByteArray()
        val thumbPayload = "thumb-bytes".toByteArray()
        val original = seedItem(dir, session, index, src.id, "photo.jpg", payload, thumbPayload)

        val report = engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(original.id)),
            destinationAlbumId = dst.id,
            isCopyOperation = true,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(VaultInternalTransferReport(transferred = 1, skipped = 0, failed = 0, sameLocation = 0), report)

        val contents = engine.contents()!!
        assertEquals(2, contents.items.size)
        val copied = contents.items.single { it.albumId == dst.id }
        assertNotEquals(original.id, copied.id)
        assertEquals("photo.jpg", copied.name)
        assertEquals(original.sha256, copied.sha256)

        session.withMasterKey { key ->
            val blobs = VaultBlobs(dir, key)
            assertArrayEquals(payload, blobs.openBlob(copied.id).use { it.readBytes() })
            assertArrayEquals(thumbPayload, blobs.openThumbnail(copied.id).use { it.readBytes() })
        }

        // Deleting the copy must not affect the original.
        assertTrue(engine.delete(VaultSelection(itemIds = setOf(copied.id))))
        session.withMasterKey { key ->
            val blobs = VaultBlobs(dir, key)
            assertArrayEquals(payload, blobs.openBlob(original.id).use { it.readBytes() })
            assertArrayEquals(thumbPayload, blobs.openThumbnail(original.id).use { it.readBytes() })
        }
    }

    @Test
    fun moveMediaPrunesNonKeptSourceAlbumAndHandlesConflicts() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val src = VaultAlbum(id = "src-imported", parentId = null, name = "Imported", sourcePath = "/storage/Imported", keepWhenEmpty = false)
        session.withMasterKey { key -> VaultCatalog(index, key).use { it.save(src) } }
        val dst = (engine.createAlbum(null, "Target") as VaultAlbumCreateResult.Created).album

        val movedSource = seedItem(dir, session, index, src.id, "dup.jpg", "new-data".toByteArray())
        val existingTarget = seedItem(dir, session, index, dst.id, "dup.jpg", "old-data".toByteArray())

        // SKIP leaves both intact.
        val skipReport = engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(movedSource.id)),
            destinationAlbumId = dst.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, skipReport.skipped)
        assertEquals(2, engine.contents()!!.items.size)

        // KEEP_BOTH moves source under renamed filename and prunes empty non-kept source album.
        val keepBothReport = engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(movedSource.id)),
            destinationAlbumId = dst.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.KEEP_BOTH }
        )!!
        assertEquals(1, keepBothReport.transferred)
        val contents = engine.contents()!!
        assertEquals(listOf(dst.id), contents.albums.map { it.id })
        assertEquals(setOf("dup.jpg", "dup(1).jpg"), contents.items.map { it.name }.toSet())

        // OVERWRITE replaces existing item when moving a new copy in.
        val src2 = (engine.createAlbum(null, "Src2") as VaultAlbumCreateResult.Created).album
        val replacement = seedItem(dir, session, index, src2.id, "dup.jpg", "replacement-data".toByteArray())
        val overwriteReport = engine.copyOrMove(
            selection = VaultSelection(itemIds = setOf(replacement.id)),
            destinationAlbumId = dst.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.OVERWRITE }
        )!!
        assertEquals(1, overwriteReport.transferred)
        val finalItems = engine.contents()!!.items
        assertFalse(finalItems.any { it.id == existingTarget.id })
        assertTrue(finalItems.any { it.id == replacement.id && it.albumId == dst.id })
        // src2 was created with keepWhenEmpty = true, so it survives being emptied.
        assertTrue(engine.contents()!!.albums.any { it.id == src2.id })
    }

    @Test
    fun albumMoveAndCopyPreserveSubtreesResolveNameCollisionsAndPreventCycles() {
        val dir = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index)

        val folderA = (engine.createAlbum(null, "Trips") as VaultAlbumCreateResult.Created).album
        val childA = (engine.createAlbum(folderA.id, "Day1") as VaultAlbumCreateResult.Created).album
        val itemA = seedItem(dir, session, index, childA.id, "view.jpg", "view-data".toByteArray())
        val folderB = (engine.createAlbum(null, "Archive") as VaultAlbumCreateResult.Created).album
        engine.createAlbum(folderB.id, "Trips") // force collision when moving/copying folderA into folderB

        // Cycle prevention: moving folderA into its own descendant childA must fail.
        val cycleReport = engine.copyOrMove(
            selection = VaultSelection(albumIds = setOf(folderA.id)),
            destinationAlbumId = childA.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, cycleReport.failed)
        assertNull(engine.contents()!!.albums.single { it.id == folderA.id }.parentId)

        // Same parent check on move.
        val sameReport = engine.copyOrMove(
            selection = VaultSelection(albumIds = setOf(folderA.id)),
            destinationAlbumId = null,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, sameReport.sameLocation)

        // Copy folderA into folderB: creates Trips(1) -> Day1 -> view.jpg without touching original.
        val copyReport = engine.copyOrMove(
            selection = VaultSelection(albumIds = setOf(folderA.id)),
            destinationAlbumId = folderB.id,
            isCopyOperation = true,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, copyReport.transferred)
        val afterCopy = engine.contents()!!
        val copiedRoot = afterCopy.albums.single { it.parentId == folderB.id && it.name == "Trips(1)" }
        val copiedChild = afterCopy.albums.single { it.parentId == copiedRoot.id && it.name == "Day1" }
        val copiedItem = afterCopy.items.single { it.albumId == copiedChild.id }
        assertNotEquals(itemA.id, copiedItem.id)
        assertEquals(itemA.sha256, copiedItem.sha256)

        // Move folderA into vault root stays sameLocation; move into folderB renames to Trips(2).
        val moveReport = engine.copyOrMove(
            selection = VaultSelection(albumIds = setOf(folderA.id)),
            destinationAlbumId = folderB.id,
            isCopyOperation = false,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, moveReport.transferred)
        val movedRoot = engine.contents()!!.albums.single { it.id == folderA.id }
        assertEquals(folderB.id, movedRoot.parentId)
        assertEquals("Trips(2)", movedRoot.name)
    }

    @Test
    fun retrieveSelectedEmptyAlbumCreatesDirectoryAndPreservesUnselectedParent() {
        val dir = trackedDir()
        val storageRoot = trackedDir()
        val destination = File(storageRoot, "Restored").apply { mkdirs() }
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index, storageRoot = storageRoot)

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child = (engine.createAlbum(parent.id, "Child") as VaultAlbumCreateResult.Created).album

        val report = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(child.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!

        assertEquals(1, report.moved)
        assertTrue(report.failures.isEmpty())
        assertTrue(File(destination, "Child").isDirectory)
        assertEquals(listOf(parent.id), engine.contents()!!.albums.map { it.id })
        assertTrue(engine.contents()!!.albums.single().keepWhenEmpty)
    }

    @Test
    fun retrieveSelectedNestedEmptyAlbumCreatesTreeAndRemovesAllWhenRestored() {
        val dir = trackedDir()
        val storageRoot = trackedDir()
        val destination = File(storageRoot, "Restored").apply { mkdirs() }
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index, storageRoot = storageRoot)

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child = (engine.createAlbum(parent.id, "Child") as VaultAlbumCreateResult.Created).album

        val report = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(parent.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!

        assertEquals(1, report.moved)
        assertTrue(report.failures.isEmpty())
        assertTrue(File(destination, "Parent/Child").isDirectory)
        assertTrue(engine.contents()!!.albums.isEmpty())
    }

    @Test
    fun retrieveSelectedEmptyAlbumPreservesAlbumOnFailureSyncFailureCancelOrRefusal() {
        val dir = trackedDir()
        val storageRoot = trackedDir()
        val destination = File(storageRoot, "Restored").apply { mkdirs() }
        val outside = trackedDir()
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        var failSync = false
        val engine = newEngine(
            dir = dir,
            session = session,
            index = index,
            storageRoot = storageRoot,
            directorySync = { if (failSync) throw IOException("sync failed") }
        )

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val blocked = (engine.createAlbum(parent.id, "Blocked") as VaultAlbumCreateResult.Created).album
        val ok = (engine.createAlbum(parent.id, "Ok") as VaultAlbumCreateResult.Created).album
        val single = (engine.createAlbum(null, "Single") as VaultAlbumCreateResult.Created).album
        val refused = (engine.createAlbum(null, "Refused") as VaultAlbumCreateResult.Created).album

        // Refused destination outside storageRoot preserves album.
        val refusalReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(refused.id)),
            destination = outside,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, refusalReport.failures.size)
        assertEquals(VaultOutcome.UNSUPPORTED_LOCATION, refusalReport.failures.single().outcome)
        assertTrue(engine.contents()!!.albums.any { it.id == refused.id && it.keepWhenEmpty })

        // Cancelled retrieval creates no directory and preserves album.
        val cancelledReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(single.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP },
            listener = object : VaultTransferListener {
                override fun isCancelled(): Boolean = true
            }
        )!!
        assertTrue(cancelledReport.results.isEmpty())
        assertFalse(File(destination, "Single").exists())
        assertTrue(engine.contents()!!.albums.any { it.id == single.id && it.keepWhenEmpty })

        // Sync failure after mkdirs reports RESTORED_NOT_SYNCED and preserves album.
        failSync = true
        val unsyncedReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(single.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, unsyncedReport.notSynced)
        assertTrue(File(destination, "Single").isDirectory)
        assertTrue(engine.contents()!!.albums.any { it.id == single.id && it.keepWhenEmpty })

        // Retrying while sync still fails must re-sync and keep preserving the album.
        val unsyncedRetryReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(single.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, unsyncedRetryReport.notSynced)
        assertEquals(0, unsyncedRetryReport.moved)
        assertTrue(engine.contents()!!.albums.any { it.id == single.id && it.keepWhenEmpty })

        // Retrying once sync succeeds completes restoration and removes the album.
        failSync = false
        val syncedRetryReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(single.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, syncedRetryReport.moved)
        assertEquals(0, syncedRetryReport.notSynced)
        assertFalse(engine.contents()!!.albums.any { it.id == single.id })

        // Partial failure under Parent: Blocked fails due to existing file, Ok succeeds, Parent stays kept.
        File(destination, "Parent/Blocked").apply {
            parentFile!!.mkdirs()
            writeText("not-a-directory")
        }
        val partialReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(parent.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(1, partialReport.moved)
        assertEquals(1, partialReport.failures.size)
        assertEquals(VaultOutcome.COPY_FAILED, partialReport.failures.single().outcome)
        assertTrue(File(destination, "Parent/Ok").isDirectory)
        val remaining = engine.contents()!!.albums.associateBy { it.id }
        assertNull(remaining[ok.id])
        assertTrue(remaining.getValue(blocked.id).keepWhenEmpty)
        assertTrue(remaining.getValue(parent.id).keepWhenEmpty)
    }

    @Test
    fun retrieveEmptyAlbumWithExistingUnsyncedAncestorSyncsThroughStorageRoot() {
        val dir = trackedDir()
        val storageRoot = trackedDir()
        val destination = File(storageRoot, "Restored").apply { mkdirs() }
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val synced = ArrayList<File>()
        var failDestinationSync = true
        val engine = newEngine(
            dir = dir,
            session = session,
            index = index,
            storageRoot = storageRoot,
            directorySync = { folder ->
                synced.add(folder.absoluteFile)
                if (failDestinationSync && folder.absoluteFile == destination.absoluteFile) {
                    throw IOException("destination sync failed")
                }
            }
        )

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child1 = (engine.createAlbum(parent.id, "Child1") as VaultAlbumCreateResult.Created).album
        val child2 = (engine.createAlbum(parent.id, "Child2") as VaultAlbumCreateResult.Created).album

        // Selecting Parent creates Parent/Child1 first (leaving Parent on disk unsynced when Restored sync fails),
        // then creates Parent/Child2 where Parent already exists. Both must sync Restored and stay retained.
        val firstReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(parent.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(2, firstReport.notSynced)
        assertEquals(0, firstReport.moved)
        assertTrue(File(destination, "Parent").isDirectory)
        assertTrue(destination.absoluteFile in synced)
        val retained = engine.contents()!!.albums.associateBy { it.id }
        assertTrue(retained.getValue(parent.id).keepWhenEmpty)
        assertTrue(retained.getValue(child1.id).keepWhenEmpty)
        assertTrue(retained.getValue(child2.id).keepWhenEmpty)

        // Once Restored and storageRoot sync succeed, retrying restores Child1 and Child2 durably.
        failDestinationSync = false
        synced.clear()
        val retryReport = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(parent.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!
        assertEquals(2, retryReport.moved)
        assertEquals(0, retryReport.notSynced)
        assertTrue(destination.absoluteFile in synced)
        assertTrue(storageRoot.absoluteFile in synced)
        assertTrue(engine.contents()!!.albums.isEmpty())
    }

    @Test
    fun retrieveParentWithOwnMediaPreservesKeepWhenEmptyIfChildFails() {
        val dir = trackedDir()
        val storageRoot = trackedDir()
        val destination = File(storageRoot, "Restored").apply { mkdirs() }
        val index = FakeVaultIndex()
        val session = newUnlockedSession()
        val engine = newEngine(dir, session, index, storageRoot = storageRoot)

        val parent = (engine.createAlbum(null, "Parent") as VaultAlbumCreateResult.Created).album
        val child = (engine.createAlbum(parent.id, "BlockedChild") as VaultAlbumCreateResult.Created).album
        seedItem(dir, session, index, parent.id, "own.jpg", "parent-photo".toByteArray())

        // Block child directory creation with a regular file so parent's photo succeeds while child fails.
        File(destination, "Parent/BlockedChild").apply {
            parentFile!!.mkdirs()
            writeText("blocker")
        }

        val report = engine.retrieve(
            selection = VaultSelection(albumIds = setOf(parent.id)),
            destination = destination,
            resolver = { VaultConflictResolution.SKIP }
        )!!

        assertEquals(1, report.moved)
        assertEquals(1, report.failures.size)
        assertEquals(VaultOutcome.COPY_FAILED, report.failures.single().outcome)
        assertTrue(File(destination, "Parent/own.jpg").isFile)

        val afterRetrieve = engine.contents()!!.albums.associateBy { it.id }
        assertTrue(afterRetrieve.getValue(parent.id).keepWhenEmpty)
        assertTrue(afterRetrieve.getValue(child.id).keepWhenEmpty)

        // Removing the failed child later must not prune the still-kept parent.
        assertTrue(engine.delete(VaultSelection(albumIds = setOf(child.id))))
        val afterChildDeleted = engine.contents()!!.albums.single()
        assertEquals(parent.id, afterChildDeleted.id)
        assertTrue(afterChildDeleted.keepWhenEmpty)
    }

    private fun seedItem(
        dir: File,
        session: VaultSession,
        index: VaultIndex,
        albumId: String?,
        name: String,
        content: ByteArray,
        thumbnail: ByteArray? = null
    ): VaultItem {
        val id = UUID.randomUUID().toString()
        var storedItem: VaultItem? = null
        session.withMasterKey { key ->
            val blobs = VaultBlobs(dir, key, directorySync = {})
            val sha256 = blobs.encrypt(id, content)
            blobs.publish(id)
            thumbnail?.let { blobs.writeThumbnail(id, it) }
            val item = VaultItem(
                id = id,
                albumId = albumId,
                name = name,
                sourcePath = "/storage/$name",
                type = TYPE_IMAGES,
                size = content.size.toLong(),
                modified = 123456L,
                taken = 123456L,
                state = VaultItemState.STORED,
                sha256 = sha256
            )
            VaultCatalog(index, key).use { it.save(item) }
            storedItem = item
        }
        return storedItem!!
    }

    private fun newUnlockedSession(): VaultSession = VaultSession().apply {
        open(newMasterKey(), generation)
    }

    private fun newEngine(
        dir: File,
        session: VaultSession,
        index: VaultIndex,
        storageRoot: File = dir,
        directorySync: (File) -> Unit = {},
        checkpoint: (VaultStep) -> Unit = {}
    ): VaultEngine {
        return VaultEngine(
            directory = dir,
            session = session,
            index = index,
            platform = FakeVaultPlatform(storageRoot),
            checkpoint = checkpoint,
            usableSpace = { 10L * 1024L * 1024L * 1024L },
            directorySync = directorySync
        )
    }

    private fun trackedDir(): File = createTempVaultDir().also(tempDirs::add)
}

private class FakeVaultIndex : VaultIndex {
    private val itemMap = LinkedHashMap<String, VaultItemRow>()
    private val albumMap = LinkedHashMap<String, VaultAlbumRow>()

    override fun items(): List<VaultItemRow> = itemMap.values.toList()
    override fun item(id: String): VaultItemRow? = itemMap[id]
    override fun albums(): List<VaultAlbumRow> = albumMap.values.toList()
    override fun saveItem(row: VaultItemRow) { itemMap[row.id] = row }
    override fun saveAlbum(row: VaultAlbumRow) { albumMap[row.id] = row }
    override fun deleteItem(id: String) { itemMap.remove(id) }
    override fun deleteAlbum(id: String) { albumMap.remove(id) }
}

private class FakeVaultPlatform(override val storageRoot: File) : VaultPlatform {
    override fun canModifyStorage(): Boolean = true
    override fun mediaType(file: File): Int? = TYPE_IMAGES
    override fun dateTaken(file: File): Long = 0L
    override fun videoDuration(file: File): Int = 0
    override fun videoDuration(content: SeekableByteChannel): Int = 0
    override fun createThumbnail(file: File): ByteArray? = null
    override fun onRemoved(path: String) = Unit
    override fun onFolderEmptied(path: String) = Unit
    override fun onRestored(path: String) = Unit
    override fun onImportFinished() = Unit
}
