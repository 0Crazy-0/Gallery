package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_IMAGES
import java.io.File
import java.io.IOException
import java.util.UUID

/** An edited version of the item [sourceId], already encoded. [overwrite] replaces the item it came from. */
internal class VaultEdit(
    val sourceId: String,
    val name: String,
    val content: ByteArray,
    val thumbnail: ByteArray?,
    val overwrite: Boolean
)

internal sealed interface VaultRenameResult {
    class Renamed(val item: VaultItem) : VaultRenameResult
    object NameTaken : VaultRenameResult
}

internal sealed interface VaultAlbumRenameResult {
    class Renamed(val album: VaultAlbum) : VaultAlbumRenameResult
    object NameTaken : VaultAlbumRenameResult
}

/**
 * Stores edited images in the same album and path as the image they come from. The new item is complete and verified
 * before the old one is removed, so an interruption never loses both.
 */
internal class VaultEditor(private val operation: VaultOperation, private val vaultDirectory: File) {

    fun save(edit: VaultEdit): VaultItem? {
        val items = operation.catalog.items().filter { it.state == VaultItemState.STORED }
        val source = items.firstOrNull { it.id == edit.sourceId } ?: return null
        if (!operation.hasSpaceFor(vaultDirectory, edit.content.size.toLong())) {
            return null
        }

        val folder = File(source.sourcePath).parent
        val takenNames = items
            .filter { it.albumId == source.albumId && File(it.sourcePath).parent == folder }
            .filterNot { edit.overwrite && it.id == source.id }
            .mapTo(HashSet()) { it.name }
        val name = freeName(edit.name, takenNames)

        val item = source.copy(
            id = UUID.randomUUID().toString(),
            name = name,
            sourcePath = File(folder, name).path,
            type = TYPE_IMAGES,
            size = edit.content.size.toLong(),
            modified = System.currentTimeMillis(),
            state = VaultItemState.PENDING,
            sha256 = "",
            isEdit = true
        )
        operation.catalog.save(item)

        val stored = try {
            write(item, edit)
        } catch (ignored: IOException) {
            null
        }

        if (stored == null) {
            operation.discard(item)
            return null
        }

        if (edit.overwrite) {
            operation.remove(source)
        }

        return stored
    }

    /** Only the metadata changes, as files are stored under their id. Returns null if the item is gone. */
    fun rename(itemId: String, newName: String): VaultRenameResult? {
        val items = operation.catalog.items().filter { it.state == VaultItemState.STORED }
        val source = items.firstOrNull { it.id == itemId } ?: return null
        val folder = File(source.sourcePath).parent
        val isTaken = items.any {
            it.id != itemId && it.name == newName && it.albumId == source.albumId && File(it.sourcePath).parent == folder
        }
        if (isTaken) {
            return VaultRenameResult.NameTaken
        }

        val renamed = source.copy(name = newName, sourcePath = File(folder, newName).path)
        operation.catalog.save(renamed)
        return VaultRenameResult.Renamed(renamed)
    }

    /** Only the metadata changes, as items and subalbums reference the album by id. Returns null if the album is gone. */
    fun renameAlbum(albumId: String, newName: String): VaultAlbumRenameResult? {
        val albums = operation.catalog.albums()
        val source = albums.firstOrNull { it.id == albumId } ?: return null
        val isTaken = albums.any { it.id != albumId && it.parentId == source.parentId && it.name == newName }
        if (isTaken) {
            return VaultAlbumRenameResult.NameTaken
        }

        val parent = File(source.sourcePath).parent
        val newSourcePath = if (parent != null) File(parent, newName).path else newName
        val renamed = source.copy(name = newName, sourcePath = newSourcePath)
        operation.catalog.save(renamed)
        return VaultAlbumRenameResult.Renamed(renamed)
    }

    /** Stores the custom display order of albums inside the encrypted catalog. */
    fun reorderAlbums(orderedAlbumIds: List<String>) {
        val albumsById = operation.catalog.albums().associateBy { it.id }
        orderedAlbumIds.forEachIndexed { index, id ->
            val album = albumsById[id] ?: return@forEachIndexed
            if (album.sortOrder != index) {
                operation.catalog.save(album.copy(sortOrder = index))
            }
        }
    }

    /** Clears the custom display order for the given albums so normal sorting applies to their level. */
    fun clearAlbumOrder(albumIds: List<String>) {
        val albumsById = operation.catalog.albums().associateBy { it.id }
        for (id in albumIds) {
            val album = albumsById[id] ?: continue
            if (album.sortOrder != -1) {
                operation.catalog.save(album.copy(sortOrder = -1))
            }
        }
    }

    /** Stores which albums are pinned to the top inside the encrypted catalog. */
    fun setAlbumsPinned(albumIds: Set<String>, isPinned: Boolean) {
        operation.catalog.albums()
            .filter { it.id in albumIds && it.isPinned != isPinned }
            .forEach { operation.catalog.save(it.copy(isPinned = isPinned)) }
    }

    /** Reads the duration of a video from its encrypted copy and stores it. Returns 0 if there is none to show. */
    fun fillVideoDuration(itemId: String): Int {
        // it may have been deleted or filled in the meantime
        val item = operation.catalog.item(itemId)?.takeIf { it.state == VaultItemState.STORED } ?: return 0
        if (item.videoDuration > 0) {
            return item.videoDuration
        }

        val seconds = try {
            operation.blobs.openSeekableBlob(itemId).use { operation.platform.videoDuration(it) }
        } catch (ignored: IOException) {
            0
        }

        if (seconds > 0) {
            operation.catalog.save(item.copy(videoDuration = seconds))
        }

        return seconds
    }

    private fun write(item: VaultItem, edit: VaultEdit): VaultItem? {
        val blobs = operation.blobs
        val sha256 = blobs.encrypt(item.id, edit.content)
        if (!blobs.matches(blobs.temporaryBlob(item.id), item.id, sha256)) {
            return null
        }

        blobs.publish(item.id)
        edit.thumbnail?.let { blobs.writeThumbnail(item.id, it) }

        val stored = item.copy(state = VaultItemState.STORED, sha256 = sha256, isEdit = false)
        operation.catalog.save(stored)
        return stored
    }

    private fun freeName(wanted: String, taken: Set<String>): String {
        if (wanted !in taken) {
            return wanted
        }

        val dot = wanted.lastIndexOf('.').takeIf { it > 0 } ?: wanted.length
        return generateSequence(1) { it + 1 }
            .map { "${wanted.substring(0, dot)}($it)${wanted.substring(dot)}" }
            .first { it !in taken }
    }
}
