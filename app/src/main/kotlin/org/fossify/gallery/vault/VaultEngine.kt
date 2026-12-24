package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Everything that changes or reads the content of an open vault, one operation at a time. All of its functions do slow
 * work and must be called off the main thread, and all of them return null or false if the vault is locked.
 *
 * An operation that has started keeps its own copy of the master key until it is done, so locking the vault, as when
 * the app goes to the background, does not cut a transfer in half.
 */
internal class VaultEngine(
    private val directory: File,
    private val session: VaultSession,
    private val index: VaultIndex,
    private val platform: VaultPlatform,
    private val checkpoint: (VaultStep) -> Unit = {},
    private val usableSpace: (File) -> Long = File::getUsableSpace
) {
    private val lock = Any()

    // videos whose duration could not be read, so that they are not decrypted over and over
    private val unreadableVideos = ConcurrentHashMap.newKeySet<String>()

    fun contents(): VaultContents? = withVault { operation ->
        val items = operation.catalog.items().filter { it.state == VaultItemState.STORED }
        VaultContents(operation.catalog.albums(), items)
    }

    /**
     * Reads and stores the missing durations of videos, such as those moved in before durations were stored.
     * [onRead] gets each one as it is found. Other operations can run in between videos.
     */
    fun fillVideoDurations(onRead: (itemId: String, seconds: Int) -> Unit) {
        val missing = contents()?.items.orEmpty().filter { it.type == TYPE_VIDEOS && it.videoDuration == 0 }
        for (video in missing) {
            if (video.id in unreadableVideos) {
                continue
            }

            val seconds = withVault { VaultEditor(it, directory).fillVideoDuration(video.id) } ?: break
            if (seconds == 0) {
                unreadableVideos.add(video.id)
            } else {
                onRead(video.id, seconds)
            }
        }
    }

    fun import(plan: VaultImportPlan, listener: VaultTransferListener = silent()): VaultTransferReport? {
        return withVault { VaultImporter(it, directory).import(plan, listener) }
    }

    fun retrieve(
        selection: VaultSelection,
        destination: File,
        resolver: VaultConflictResolver,
        listener: VaultTransferListener = silent()
    ): VaultTransferReport? {
        return withVault { VaultRetriever(it, resolver).retrieve(selection, destination, listener) }
    }

    /** Returns the stored item, or null if it could not be saved. */
    fun saveEdited(edit: VaultEdit): VaultItem? = withVault { VaultEditor(it, directory).save(edit) }

    /** Returns null if the vault is locked or the item is gone. */
    fun rename(itemId: String, newName: String): VaultRenameResult? {
        return withVault { VaultEditor(it, directory).rename(itemId, newName) }
    }

    /** Returns null if the vault is locked or the album is gone. */
    fun renameAlbum(albumId: String, newName: String): VaultAlbumRenameResult? {
        return withVault { VaultEditor(it, directory).renameAlbum(albumId, newName) }
    }

    /** Persists the custom display order of albums inside the encrypted catalog. */
    fun reorderAlbums(orderedAlbumIds: List<String>): Boolean {
        return withVault { VaultEditor(it, directory).reorderAlbums(orderedAlbumIds) } != null
    }

    /** Clears the custom display order for the given albums inside the encrypted catalog. */
    fun clearAlbumOrder(albumIds: List<String>): Boolean {
        return withVault { VaultEditor(it, directory).clearAlbumOrder(albumIds) } != null
    }

    /** Persists which albums are pinned to the top inside the encrypted catalog. */
    fun setAlbumsPinned(albumIds: Set<String>, isPinned: Boolean): Boolean {
        return withVault { VaultEditor(it, directory).setAlbumsPinned(albumIds, isPinned) } != null
    }

    /** Deletes for good. There is no recycle bin in the vault. */
    fun delete(selection: VaultSelection): Boolean = withVault { operation ->
        val albums = operation.catalog.albums().subtreesOf(selection.albumIds)
        operation.catalog.items()
            .filter { it.state == VaultItemState.STORED && (it.id in selection.itemIds || it.albumId in albums) }
            .forEach(operation::remove)
        operation.catalog.pruneEmptyAlbums()
    } != null

    /**
     * To be called every time the vault gets opened. Returns the paths of the files that are both in the vault and
     * outside of it, which only happens if they changed while an import was interrupted.
     */
    fun recover(): List<String>? = withVault { VaultRecovery(it).recover() }

    private fun silent() = object : VaultTransferListener {}

    private fun <T> withVault(block: (VaultOperation) -> T): T? = synchronized(lock) {
        session.withMasterKey { masterKey ->
            val catalog = VaultCatalog(index, masterKey)
            val blobs = VaultBlobs(directory, masterKey)
            VaultOperation(catalog, blobs, platform, usableSpace, checkpoint).use(block)
        }
    }
}
