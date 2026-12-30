package org.fossify.gallery.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files

// room left free beyond what a file needs, which also covers the little that encrypting adds
private const val FREE_SPACE_MARGIN_BYTES = 33_554_432L

internal enum class VaultStep {
    IMPORT_JOURNALED,
    BLOB_ENCRYPTED,
    BLOB_PUBLISHED,
    IMPORT_VERIFIED,
    ORIGINAL_DELETED,
    IMPORT_FINISHED,
    RESTORE_JOURNALED,
    RESTORE_DECRYPTED,
    RESTORE_RENAMED,
    REMOVAL_JOURNALED,
    FILES_REMOVED
}

/** What one operation on an open vault works with, along with the steps shared by several operations. */
internal class VaultOperation(
    val catalog: VaultCatalog,
    val blobs: VaultBlobs,
    val platform: VaultPlatform,
    private val usableSpace: (File) -> Long,
    val checkpoint: (VaultStep) -> Unit,
    private val directorySync: (File) -> Unit = File::syncDirectory
) : AutoCloseable {

    fun trySyncDirectory(directory: File): Boolean {
        return try {
            directorySync(directory)
            true
        } catch (ignored: IOException) {
            false
        }
    }

    fun hasSpaceFor(directory: File, size: Long) = usableSpace(directory) - FREE_SPACE_MARGIN_BYTES >= size

    /** Records that the original is gone, which makes [item] a regular member of the vault. */
    fun completeImport(item: VaultItem, albums: Map<String, VaultAlbum>) {
        // the original is already gone, so what is left to record goes ahead even if this fails
        File(item.sourcePath).parentFile?.trySyncDirectory()
        platform.onRemoved(item.sourcePath)
        // deleting only works on folders that have been left empty, whose names would give the albums away
        generateSequence(albums[item.albumId]) { albums[it.parentId] }
            .map { File(it.sourcePath) }
            .forEach { folder ->
                if (folder.isDirectory) {
                    folder.delete()
                }
                // a folder that got new photos in the meantime stays in the gallery, along with its settings
                if (!folder.holdsMedia()) {
                    platform.onFolderEmptied(folder.path)
                }
            }
        catalog.save(item.copy(state = VaultItemState.STORED))
        checkpoint(VaultStep.IMPORT_FINISHED)
    }

    /** Drops the copy in the vault of a file that was never taken away from where it was. */
    fun discard(item: VaultItem) {
        catalog.save(item.copy(state = VaultItemState.REMOVING))
        if (blobs.delete(item.id)) {
            catalog.removeItem(item.id)
        }
    }

    /** Deletes [item] from the vault, in a way that is finished later if it gets interrupted. */
    fun remove(item: VaultItem) {
        catalog.save(item.copy(state = VaultItemState.REMOVING))
        checkpoint(VaultStep.REMOVAL_JOURNALED)
        if (blobs.delete(item.id)) {
            checkpoint(VaultStep.FILES_REMOVED)
            catalog.removeItem(item.id)
        }
    }

    private fun File.holdsMedia(): Boolean {
        return walkTopDown()
            .onEnter { !Files.isSymbolicLink(it.toPath()) }
            .any { it.isFile && platform.mediaType(it) != null }
    }

    override fun close() = catalog.close()
}
