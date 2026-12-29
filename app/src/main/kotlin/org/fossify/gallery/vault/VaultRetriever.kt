package org.fossify.gallery.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private class Restore(val item: VaultItem, val directory: File)

/** Moves files out of the vault. They only leave it once the plain copy has been compared with the original. */
internal class VaultRetriever(private val operation: VaultOperation, private val resolver: VaultConflictResolver) {

    fun retrieve(selection: VaultSelection, destination: File, listener: VaultTransferListener): VaultTransferReport {
        val restores = restores(selection, destination)
        val refusal = refusal(destination)
        if (refusal != null) {
            return VaultTransferReport(restores.map { VaultTransferResult(it.item.name, refusal) })
        }

        val report = transferEach(restores, listener, ::restore)
        val restoredAlbumIds = operation.catalog.albums().subtreesOf(selection.albumIds).keys
        if (restoredAlbumIds.isNotEmpty() && restores.isNotEmpty()) {
            val remainingItemAlbumIds = operation.catalog.items().mapNotNullTo(HashSet()) { it.albumId }
            val restoredSources = restores.mapNotNullTo(HashSet()) { it.item.albumId }
            operation.catalog.albums()
                .filter { it.id in restoredAlbumIds && it.id in restoredSources && it.id !in remainingItemAlbumIds && it.keepWhenEmpty }
                .forEach { operation.catalog.save(it.copy(keepWhenEmpty = false)) }
        }
        operation.catalog.pruneEmptyAlbums()
        return report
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
    private fun restores(selection: VaultSelection, destination: File): List<Restore> {
        val folders = operation.catalog.albums().subtreesOf(selection.albumIds)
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
        val isDurable = directory.trySyncDirectory()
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
