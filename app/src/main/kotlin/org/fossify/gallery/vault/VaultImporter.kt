package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.File
import java.util.UUID

/** Moves files into the vault. An original is only deleted once its copy has been decrypted and compared. */
internal class VaultImporter(private val operation: VaultOperation, private val vaultDirectory: File) {
    // where the files that stayed outside under another name are now
    private val renamed = ArrayList<String>()

    fun import(plan: VaultImportPlan, listener: VaultTransferListener): VaultTransferReport {
        if (!operation.platform.canModifyStorage()) {
            val refused = plan.files.map { VaultTransferResult(it.file.path, VaultOutcome.NO_PERMISSION) }
            return VaultTransferReport(refused)
        }

        val albumIds = createAlbums(plan.folders)
        val albums = operation.catalog.albums().associateBy { it.id }
        val report = transferEach(plan.files, listener) {
            // whatever goes wrong with one file, the rest are still moved and all of them reported
            val outcome = try {
                importFile(it, albumIds[it.albumPath], albums)
            } catch (ignored: Exception) {
                VaultOutcome.COPY_FAILED
            }
            VaultTransferResult(it.file.path, outcome)
        }

        operation.catalog.pruneEmptyAlbums()
        operation.platform.onImportFinished()
        return VaultTransferReport(report.results, renamed)
    }

    /** Returns the album of each folder, reusing the one there is if the folder was moved before. */
    private fun createAlbums(folders: List<File>): Map<String, String> {
        val albums = operation.catalog.albums().associateByTo(HashMap()) { it.sourcePath }
        folders.forEach { folder ->
            if (folder.path !in albums) {
                val parentId = folder.parent?.let(albums::get)?.id
                val album = VaultAlbum(UUID.randomUUID().toString(), parentId, folder.name, folder.path)
                operation.catalog.save(album)
                albums[folder.path] = album

                // folders inside this one that were moved on their own now go inside it
                albums.values
                    .filter { it.parentId == null && File(it.sourcePath).parent == folder.path }
                    .forEach { child ->
                        val adopted = child.copy(parentId = album.id)
                        operation.catalog.save(adopted)
                        albums[child.sourcePath] = adopted
                    }
            }
        }

        return albums.mapValues { it.value.id }
    }

    private fun importFile(
        planned: VaultPlannedFile,
        albumId: String?,
        albums: Map<String, VaultAlbum>
    ): VaultOutcome {
        val source = planned.file
        if (!source.isFile) {
            return VaultOutcome.SOURCE_MISSING
        }

        if (!operation.hasSpaceFor(vaultDirectory, source.length())) {
            return VaultOutcome.NOT_ENOUGH_SPACE
        }

        val item = VaultItem(
            id = UUID.randomUUID().toString(),
            albumId = albumId,
            name = source.name,
            sourcePath = source.path,
            type = planned.type,
            size = source.length(),
            modified = source.lastModified(),
            taken = operation.platform.dateTaken(source),
            state = VaultItemState.PENDING,
            videoDuration = if (planned.type == TYPE_VIDEOS) operation.platform.videoDuration(source) else 0
        )
        operation.catalog.save(item)
        operation.checkpoint(VaultStep.IMPORT_JOURNALED)

        // set once the copy is proven good, from which point it must outlive an original that disappears
        var proven: VaultItem? = null
        val verified = try {
            proven = encryptIntoVault(item, source)
            proven?.also { publishIntoVault(it, source) }
        } catch (ignored: Exception) {
            // saving to the catalog can fail with more than an IOException
            null
        }

        if (verified != null) {
            return deleteOriginal(verified, source, albums)
        }

        val copy = proven
        if (copy == null || source.exists()) {
            operation.discard(item)
            return VaultOutcome.COPY_FAILED
        }

        return keepOnlyCopy(copy, albums)
    }

    /** Returns null if what ended up in the vault is not what was read. */
    private fun encryptIntoVault(item: VaultItem, source: File): VaultItem? {
        val blobs = operation.blobs
        val sha256 = blobs.encrypt(item.id, source)
        operation.checkpoint(VaultStep.BLOB_ENCRYPTED)
        if (!blobs.matches(blobs.temporaryBlob(item.id), item.id, sha256)) {
            return null
        }

        return item.copy(state = VaultItemState.VERIFIED, sha256 = sha256)
    }

    private fun publishIntoVault(verified: VaultItem, source: File) {
        val blobs = operation.blobs
        blobs.publish(verified.id)
        operation.checkpoint(VaultStep.BLOB_PUBLISHED)
        operation.platform.createThumbnail(source)?.let { blobs.writeThumbnail(verified.id, it) }

        operation.catalog.save(verified)
        operation.checkpoint(VaultStep.IMPORT_VERIFIED)
    }

    /** For a failure after the original has already gone. Recorded as verified first, so that recovery keeps it. */
    private fun keepOnlyCopy(item: VaultItem, albums: Map<String, VaultAlbum>): VaultOutcome {
        operation.catalog.save(item)
        // left as verified if the blob is not sure to stay in place, so that recovery finishes it later
        if (!operation.blobs.publishLeftBehind(item.id) || !operation.blobs.trySyncBlobDirectory()) {
            return VaultOutcome.COPY_FAILED
        }

        operation.completeImport(item, albums)
        return VaultOutcome.MOVED
    }

    private fun deleteOriginal(item: VaultItem, source: File, albums: Map<String, VaultAlbum>): VaultOutcome {
        // a file that is gone by now leaves the copy in the vault as the only one, so that one stays
        if (source.exists()) {
            val retirement = if (source.lastModified() != item.modified && source.exists()) {
                Retirement.Changed(source.path)
            } else {
                source.retire(item.id, item.sha256, item.size, operation.platform)
            }

            when (retirement) {
                is Retirement.Changed -> {
                    noteRenamed(retirement.path, source)
                    operation.discard(item)
                    return VaultOutcome.SOURCE_CHANGED
                }

                is Retirement.NotDeleted -> {
                    noteRenamed(retirement.path, source)
                    operation.discard(item)
                    return VaultOutcome.DELETE_FAILED
                }

                // left as verified, so that recovery gives the original its name back and finishes the move
                Retirement.Stranded -> return VaultOutcome.DELETE_FAILED
                Retirement.Retired, Retirement.Gone -> Unit
            }
        }

        operation.checkpoint(VaultStep.ORIGINAL_DELETED)
        operation.completeImport(item, albums)
        return VaultOutcome.MOVED
    }

    private fun noteRenamed(path: String, source: File) {
        if (path != source.path) {
            renamed.add(path)
        }
    }
}
