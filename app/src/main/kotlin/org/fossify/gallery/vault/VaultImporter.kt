package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.File
import java.io.IOException
import java.util.UUID

/** Moves files into the vault. An original is only deleted once its copy has been decrypted and compared. */
internal class VaultImporter(private val operation: VaultOperation, private val vaultDirectory: File) {

    fun import(plan: VaultImportPlan, listener: VaultTransferListener): VaultTransferReport {
        if (!operation.platform.canModifyStorage()) {
            val refused = plan.files.map { VaultTransferResult(it.file.path, VaultOutcome.NO_PERMISSION) }
            return VaultTransferReport(refused)
        }

        val albumIds = createAlbums(plan.folders)
        val albums = operation.catalog.albums().associateBy { it.id }
        val report = transferEach(plan.files, listener) {
            VaultTransferResult(it.file.path, importFile(it, albumIds[it.albumPath], albums))
        }

        operation.catalog.pruneEmptyAlbums()
        operation.platform.onImportFinished()
        return report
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

        val verified = try {
            copyIntoVault(item, source)
        } catch (ignored: IOException) {
            null
        } catch (ignored: SecurityException) {
            null
        }

        if (verified == null) {
            operation.discard(item)
            return VaultOutcome.COPY_FAILED
        }

        return deleteOriginal(verified, source, albums)
    }

    /** Returns null if what ended up in the vault is not what was read. */
    private fun copyIntoVault(item: VaultItem, source: File): VaultItem? {
        val blobs = operation.blobs
        val sha256 = blobs.encrypt(item.id, source)
        operation.checkpoint(VaultStep.BLOB_ENCRYPTED)
        if (!blobs.matches(blobs.temporaryBlob(item.id), item.id, sha256)) {
            return null
        }

        blobs.publish(item.id)
        operation.checkpoint(VaultStep.BLOB_PUBLISHED)
        operation.platform.createThumbnail(source)?.let { blobs.writeThumbnail(item.id, it) }

        val verified = item.copy(state = VaultItemState.VERIFIED, sha256 = sha256)
        operation.catalog.save(verified)
        operation.checkpoint(VaultStep.IMPORT_VERIFIED)
        return verified
    }

    private fun deleteOriginal(item: VaultItem, source: File, albums: Map<String, VaultAlbum>): VaultOutcome {
        // a file that is gone by now leaves the copy in the vault as the only one, so that one stays
        if (source.exists()) {
            val isUnchanged = source.length() == item.size &&
                source.lastModified() == item.modified &&
                source.holds(item.sha256)
            // it may have gone while being read, which again leaves the copy in the vault as the only one
            if (!isUnchanged && source.exists()) {
                operation.discard(item)
                return VaultOutcome.SOURCE_CHANGED
            }

            if (!source.delete() && source.exists()) {
                operation.discard(item)
                return VaultOutcome.DELETE_FAILED
            }
        }

        operation.checkpoint(VaultStep.ORIGINAL_DELETED)
        operation.completeImport(item, albums)
        return VaultOutcome.MOVED
    }
}
