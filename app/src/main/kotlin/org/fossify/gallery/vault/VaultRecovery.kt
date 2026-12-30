package org.fossify.gallery.vault

import java.io.File

internal data class VaultRecoveryResult(
    val duplicates: List<String>,
    val contents: VaultContents,
    /** Files that are outside of the vault only, and no longer under the name they had. */
    val renamed: List<String> = emptyList()
)

/**
 * Finishes or undoes whatever was interrupted. Every step only goes ahead after checking what is on disk, so it can
 * itself be interrupted and run again.
 */
internal class VaultRecovery(private val operation: VaultOperation) {
    private val renamed = ArrayList<String>()

    /** Returns the paths of the files that are in the vault but also still outside of it. */
    fun recover(): List<String> = recoverWithContents().duplicates

    /**
     * Runs recovery and returns the resulting stored catalog contents without decrypting the index again when
     * nothing needed recovery or pruning.
     */
    fun recoverWithContents(): VaultRecoveryResult {
        val albums = operation.catalog.albums()
        val albumsById = albums.associateBy { it.id }
        val items = operation.catalog.items()
        var itemsChanged = false
        val duplicated = ArrayList<String>()

        for (item in items) {
            if (item.state != VaultItemState.STORED) {
                itemsChanged = true
            }
            recover(item, albumsById, duplicated)
        }

        val needsPrune = itemsChanged || hasEmptyAlbums(albums, items)
        if (needsPrune) {
            operation.catalog.pruneEmptyAlbums()
        }
        if (items.any { it.state == VaultItemState.PENDING || it.state == VaultItemState.VERIFIED }) {
            operation.platform.onImportFinished()
        }

        val contents = if (needsPrune) {
            val storedItems = operation.catalog.items().filter { it.isAvailable }
            VaultContents(operation.catalog.albums(), storedItems)
        } else {
            VaultContents(albums, items)
        }
        return VaultRecoveryResult(duplicated, contents, renamed)
    }

    private fun hasEmptyAlbums(albums: List<VaultAlbum>, items: List<VaultItem>): Boolean {
        if (albums.isEmpty()) {
            return false
        }
        val used = items.mapNotNullTo(HashSet()) { it.albumId }
        albums.filter { it.keepWhenEmpty }.mapTo(used) { it.id }
        albums.mapNotNullTo(used) { it.parentId }
        return albums.any { it.id !in used }
    }

    private fun recover(item: VaultItem, albums: Map<String, VaultAlbum>, duplicated: MutableList<String>) {
        when (item.state) {
            VaultItemState.PENDING -> recoverImport(item, albums)?.let(duplicated::add)
            VaultItemState.VERIFIED -> finishImport(item, albums, duplicated)
            VaultItemState.RESTORING -> finishRestore(item)
            VaultItemState.REMOVING -> operation.remove(item)
            VaultItemState.STORED -> Unit
        }
    }

    /**
     * The copy may be whole although it never got recorded as verified, as saving that can fail. It is only dropped
     * if the original is proven to be there to be kept instead, or if there is no whole copy to lose. An unfinished
     * edit is always dropped: it never had a file outside, and what it was made from is still in the vault.
     */
    private fun recoverImport(item: VaultItem, albums: Map<String, VaultAlbum>): String? {
        // its path is a made up one, so nothing outside is looked at or cleaned up for it
        if (item.isEdit) {
            operation.discard(item)
            return null
        }

        val source = File(item.sourcePath)
        val isUntouched = source.exists() && source.length() == item.size && source.lastModified() == item.modified
        val blobs = operation.blobs
        val sha256 = blobs.recoverableHash(item.id, item.size)
        // matching size and date do not prove that it still holds what was copied, so they only count when there is no
        // copy that could be whole; one that cannot be read right now may be the only one
        val isSpare = if (sha256 != null) source.holds(sha256) else isUntouched && !blobs.mayBeWhole(item.id, item.size)
        if (isSpare) {
            operation.discard(item)
            return null
        }

        // without access, an original that is there can look as if it was gone
        if (!operation.platform.canModifyStorage()) {
            return null
        }

        if (sha256 != null) {
            return adoptCopy(item.copy(sha256 = sha256), albums)
        }

        val isNothingWritten = !blobs.blob(item.id).exists() && !blobs.temporaryBlob(item.id).exists()
        if (isNothingWritten) {
            operation.discard(item)
        }

        return null
    }

    /**
     * Stores the whole copy of a pending [item]. An original that was never recorded as verified is not deleted, and
     * the item is not recorded as verified on the way, as that would let a later recovery delete it.
     */
    private fun adoptCopy(item: VaultItem, albums: Map<String, VaultAlbum>): String? {
        // left pending, for the next time, if the blob is not sure to stay in place
        if (!operation.blobs.publishLeftBehind(item.id) || !operation.blobs.trySyncBlobDirectory()) {
            return null
        }

        val source = File(item.sourcePath)
        if (source.exists()) {
            operation.catalog.save(item.copy(state = VaultItemState.STORED))
            return source.path
        }

        operation.completeImport(item, albums)
        return null
    }

    private fun finishImport(item: VaultItem, albums: Map<String, VaultAlbum>, duplicated: MutableList<String>) {
        if (!operation.platform.canModifyStorage()) {
            return
        }

        // left as it is, for the next time, if the blob is there but not sure to stay there
        if (operation.blobs.publishLeftBehind(item.id) && !operation.blobs.trySyncBlobDirectory()) {
            return
        }

        // an interrupted move may have left the original under another name, which is then the one to judge
        val source = File(item.sourcePath)
        val original = source.reclaim(item.id, operation.platform) ?: return
        // whatever took its place is left alone, but it is one more copy outside if it holds the same
        val isCopied = original != source && source.length() == item.size && source.holds(item.sha256)
        val isSound = operation.blobs.matches(operation.blobs.blob(item.id), item.id, item.sha256)
        when {
            // the deletion has to be sure to stay before what would repeat it is dropped
            !original.exists() -> if (isSound && original.trySyncParent()) operation.completeImport(item, albums)
            // the copy can only go if the original still holds what was copied, even while it cannot be read
            !isSound -> if (original.holds(item.sha256)) {
                operation.discard(item)
                if (original != source) {
                    renamed.add(original.path)
                }
                // nothing outside can be a duplicate of what is no longer in the vault
                return
            }

            else -> retireImported(item, original, albums)?.let(duplicated::add)
        }

        if (isCopied) {
            duplicated.add(source.path)
        }
    }

    /** Returns the path of what is left outside, if it is not what was copied. */
    private fun retireImported(item: VaultItem, original: File, albums: Map<String, VaultAlbum>): String? {
        when (val retirement = original.retire(item.id, item.sha256, item.size, operation.platform)) {
            // something else is at that path by now, and it may be the only copy of it
            is Retirement.Changed -> {
                operation.catalog.save(item.copy(state = VaultItemState.STORED))
                return retirement.path
            }

            Retirement.Retired, Retirement.Gone -> {
                // a new name is only looked at again, as removing by path could take a file put there meanwhile
                if (original.path != item.sourcePath) {
                    operation.platform.onRestored(original.path)
                }
                operation.completeImport(item, albums)
            }
            // left as verified, for the next time
            is Retirement.NotDeleted, Retirement.Stranded -> Unit
        }

        return null
    }

    private fun finishRestore(item: VaultItem) {
        if (!operation.platform.canModifyStorage()) {
            return
        }

        val temporary = File(item.restoreTemporaryPath)
        val target = item.restoreTargetPath.takeIf { it.isNotEmpty() }?.let(::File)
        val stored = item.copy(state = VaultItemState.STORED, restoreTemporaryPath = "", restoreTargetPath = "")
        when {
            temporary.exists() -> if (temporary.delete()) operation.catalog.save(stored)
            target != null && target.holds(item.sha256) -> {
                val isDurable = target.parentFile?.trySyncDirectory() == true
                operation.platform.onRestored(target.path)
                // the copy outside may not survive a power loss, so the one in the vault stays
                if (isDurable) operation.remove(item) else operation.catalog.save(stored)
            }

            else -> operation.catalog.save(stored)
        }
    }
}
