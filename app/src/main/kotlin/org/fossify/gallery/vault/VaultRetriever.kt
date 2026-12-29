package org.fossify.gallery.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private class Restore(val item: VaultItem, val directory: File)

/** Moves files out of the vault. They only leave it once the plain copy has been compared with the original. */
internal class VaultRetriever(private val operation: VaultOperation, private val resolver: VaultConflictResolver) {

    fun retrieve(selection: VaultSelection, destination: File, listener: VaultTransferListener): VaultTransferReport {
        val albums = operation.catalog.albums()
        val folders = albums.subtreesOf(selection.albumIds)
        val restores = restores(folders, selection, destination)
        val emptyAlbums = emptyAlbums(albums, folders)
        val refusal = refusal(destination)
        if (refusal != null) {
            val fileResults = restores.map { VaultTransferResult(it.item.name, refusal) }
            val albumResults = emptyAlbums.map { VaultTransferResult(File(destination, folders.getValue(it.id)).path, refusal) }
            return VaultTransferReport(fileResults + albumResults)
        }

        val fileReport = transferEach(restores, listener, ::restore)
        val restoredEmptyAlbumIds = HashSet<String>()
        val emptyAlbumReport = transferEach(emptyAlbums, listener) { album ->
            val target = File(destination, folders.getValue(album.id))
            val outcome = createDirectory(target)
            if (outcome == VaultOutcome.MOVED) {
                restoredEmptyAlbumIds.add(album.id)
            }
            VaultTransferResult(target.path, outcome)
        }
        clearRestoredAlbumRetention(folders, restores, restoredEmptyAlbumIds)
        operation.catalog.pruneEmptyAlbums()
        return VaultTransferReport(fileReport.results + emptyAlbumReport.results)
    }

    private fun emptyAlbums(albums: List<VaultAlbum>, folders: Map<String, String>): List<VaultAlbum> {
        if (folders.isEmpty()) {
            return emptyList()
        }
        val itemAlbumIds = operation.catalog.items().mapNotNullTo(HashSet()) { it.albumId }
        val parentAlbumIds = albums.mapNotNullTo(HashSet()) { it.parentId }
        return albums.filter { it.id in folders && it.id !in itemAlbumIds && it.id !in parentAlbumIds }
    }

    private fun createDirectory(directory: File): VaultOutcome {
        val target = directory.absoluteFile
        val existingAncestor = if (target.isDirectory) {
            operation.platform.storageRoot.absoluteFile
        } else {
            val ancestor = generateSequence(target) { it.parentFile }.firstOrNull { it.isDirectory }
            val created = try {
                target.mkdirs()
            } catch (ignored: SecurityException) {
                return VaultOutcome.COPY_FAILED
            }
            if (!created && !target.isDirectory) {
                return VaultOutcome.COPY_FAILED
            }
            ancestor
        }

        // Sync every directory along the path up to the existing ancestor (or storageRoot on retry)
        // so the folder survives power loss before pruning the vault, even when retrying an unsynced create.
        val stopAt = existingAncestor?.parentFile
        var dir = target.parentFile
        while (dir != null && dir != stopAt) {
            if (!operation.trySyncDirectory(dir)) {
                return VaultOutcome.RESTORED_NOT_SYNCED
            }
            dir = dir.parentFile
        }
        return VaultOutcome.MOVED
    }

    private fun clearRestoredAlbumRetention(
        folders: Map<String, String>,
        restores: List<Restore>,
        restoredEmptyAlbumIds: Set<String>
    ) {
        if (folders.isEmpty() || (restores.isEmpty() && restoredEmptyAlbumIds.isEmpty())) {
            return
        }

        val remainingItemAlbumIds = operation.catalog.items().mapNotNullTo(HashSet()) { it.albumId }
        val restoredSources = restores.mapNotNullTo(HashSet()) { it.item.albumId }
        val albums = operation.catalog.albums()
        val childrenByParent = albums.groupBy { it.parentId }
        val cleared = HashSet<String>()

        do {
            val newlyCleared = albums.filter { album ->
                if (album.id !in folders || album.id in cleared || album.id in remainingItemAlbumIds) {
                    return@filter false
                }
                val children = childrenByParent[album.id].orEmpty()
                if (children.isEmpty()) {
                    album.id in restoredSources || album.id in restoredEmptyAlbumIds
                } else {
                    children.all { it.id in cleared }
                }
            }
            newlyCleared.forEach { album ->
                cleared.add(album.id)
                if (album.keepWhenEmpty) {
                    operation.catalog.save(album.copy(keepWhenEmpty = false))
                }
            }
        } while (newlyCleared.isNotEmpty())
    }

    private fun refusal(destination: File): VaultOutcome? {
        val root = operation.platform.storageRoot.absolutePath
        val path = destination.absolutePath
        return when {
            path != root && !path.startsWith(root + File.separator) -> VaultOutcome.UNSUPPORTED_LOCATION
            !operation.platform.canModifyStorage() -> VaultOutcome.NO_PERMISSION
            else -> null
        }
    }

    /** Albums keep their folder structure under [destination], and loose files go straight into it. */
    private fun restores(folders: Map<String, String>, selection: VaultSelection, destination: File): List<Restore> {
        return operation.catalog.items()
            .filter { it.state == VaultItemState.STORED }
            .mapNotNull { item ->
                val folder = folders[item.albumId]
                when {
                    folder != null -> Restore(item, File(destination, folder))
                    item.id in selection.itemIds -> Restore(item, destination)
                    else -> null
                }
            }
    }

    private fun restore(restore: Restore): VaultTransferResult {
        val item = restore.item
        val directory = restore.directory
        var target = File(directory, item.name)
        var overwrite = false
        if (target.exists()) {
            when (resolver.resolve(target)) {
                VaultConflictResolution.SKIP -> return VaultTransferResult(target.path, VaultOutcome.SKIPPED)
                VaultConflictResolution.OVERWRITE -> overwrite = true
                VaultConflictResolution.KEEP_BOTH -> target = target.freeName()
            }
        }

        return VaultTransferResult(target.path, restoreTo(item, target, overwrite))
    }

    private fun restoreTo(item: VaultItem, target: File, overwrite: Boolean): VaultOutcome {
        val directory = target.parentFile ?: return VaultOutcome.COPY_FAILED
        if (!directory.isDirectory && !directory.mkdirs()) {
            return VaultOutcome.COPY_FAILED
        }

        if (!operation.hasSpaceFor(directory, item.size)) {
            return VaultOutcome.NOT_ENOUGH_SPACE
        }

        // hidden and without a media extension, so that no app picks up a half written file
        val temporary = File(directory, ".vault-${item.id}.part")
        val journaled = item.copy(
            state = VaultItemState.RESTORING,
            restoreTemporaryPath = temporary.path,
            restoreTargetPath = target.path
        )
        operation.catalog.save(journaled)
        operation.checkpoint(VaultStep.RESTORE_JOURNALED)

        val isRestored = try {
            copyOutOfVault(item, temporary, target, overwrite)
        } catch (ignored: IOException) {
            false
        } catch (ignored: SecurityException) {
            false
        }

        if (!isRestored) {
            if (temporary.delete() || !temporary.exists()) {
                operation.catalog.save(item)
            } else {
                // publication failed, so only the temporary file remains to be cleaned up
                operation.catalog.save(journaled.copy(restoreTargetPath = ""))
            }
            return VaultOutcome.COPY_FAILED
        }

        operation.checkpoint(VaultStep.RESTORE_RENAMED)
        val isDurable = operation.trySyncDirectory(directory)
        operation.platform.onRestored(target.path)
        if (!isDurable) {
            // the copy outside may not survive a power loss, so the one in the vault stays
            operation.catalog.save(item)
            return VaultOutcome.RESTORED_NOT_SYNCED
        }
        operation.remove(journaled)
        return VaultOutcome.MOVED
    }

    private fun copyOutOfVault(item: VaultItem, temporary: File, target: File, overwrite: Boolean): Boolean {
        operation.blobs.decrypt(item.id, temporary)
        operation.checkpoint(VaultStep.RESTORE_DECRYPTED)
        if (temporary.sha256() != item.sha256) {
            return false
        }

        temporary.setLastModified(item.modified)
        if (overwrite) {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } else {
            // fails instead of replacing a file that has shown up in the meantime
            Files.move(temporary.toPath(), target.toPath())
        }

        return true
    }
}
