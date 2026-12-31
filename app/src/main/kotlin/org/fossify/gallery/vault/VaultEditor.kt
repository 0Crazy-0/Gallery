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

internal sealed interface VaultAlbumCreateResult {
    class Created(val album: VaultAlbum) : VaultAlbumCreateResult
    object NameTaken : VaultAlbumCreateResult
}

internal data class VaultInternalTransferReport(
    val transferred: Int,
    val skipped: Int,
    val failed: Int,
    val sameLocation: Int
)

internal const val VAULT_VIRTUAL_PATH_PREFIX = "vault/"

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

    /** Creates a new empty album whose metadata is encrypted in the catalog and kept visible until removed. */
    fun createAlbum(parentId: String?, name: String): VaultAlbumCreateResult? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return null
        }

        val albums = operation.catalog.albums()
        val parent = if (parentId != null) {
            albums.firstOrNull { it.id == parentId } ?: return null
        } else {
            null
        }
        val isTaken = albums.any { it.parentId == parentId && it.name.equals(trimmed, ignoreCase = true) }
        if (isTaken) {
            return VaultAlbumCreateResult.NameTaken
        }

        val album = VaultAlbum(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            name = trimmed,
            sourcePath = virtualAlbumSourcePath(parent, trimmed),
            keepWhenEmpty = true
        )
        operation.catalog.save(album)
        return VaultAlbumCreateResult.Created(album)
    }

    /**
     * Copies or moves albums and/or loose items into [destinationAlbumId] (or vault root when null).
     * Copies re-encrypt each item under a new id and AAD; moves update only encrypted metadata.
     * In-progress copies set `isEdit = true` so recovery discards them cleanly if interrupted.
     */
    fun copyOrMove(
        selection: VaultSelection,
        destinationAlbumId: String?,
        isCopyOperation: Boolean,
        resolver: VaultConflictResolver,
        listener: VaultTransferListener
    ): VaultInternalTransferReport {
        val allAlbums = operation.catalog.albums()
        val albumsById = allAlbums.associateByTo(HashMap()) { it.id }
        val destinationAlbum = if (destinationAlbumId != null) {
            albumsById[destinationAlbumId]
                ?: return VaultInternalTransferReport(
                    transferred = 0,
                    skipped = 0,
                    failed = selection.albumIds.size + selection.itemIds.size,
                    sameLocation = 0
                )
        } else {
            null
        }

        val destinationAncestors = if (destinationAlbum != null) {
            generateSequence(destinationAlbum) { albumsById[it.parentId] }
                .mapTo(HashSet()) { it.id }
        } else {
            emptySet()
        }

        val childrenByParent = allAlbums.groupBy { it.parentId }
        val takenAlbumNamesByParent = HashMap<String?, HashSet<String>>()
        allAlbums.forEach { album ->
            takenAlbumNamesByParent.getOrPut(album.parentId) { HashSet() }.add(album.name.lowercase())
        }

        // keep only top-level selected albums; nested ones travel with their selected ancestor
        val topLevelAlbums = allAlbums.filter { album ->
            album.id in selection.albumIds &&
                generateSequence(albumsById[album.parentId]) { albumsById[it.parentId] }
                    .none { it.id in selection.albumIds }
        }

        val allItems = operation.catalog.items()
        val allStoredItems = allItems.filter { it.state == VaultItemState.STORED }
        val itemsByAlbum = allStoredItems.groupBy { it.albumId }
        // only for covers: an item being restored moves with its album and can still end up stored again
        val coverCandidatesByAlbum = allItems
            .filter { it.state == VaultItemState.STORED || it.state == VaultItemState.RESTORING }
            .groupBy { it.albumId }
        val selectedSubtreeIds = allAlbums.subtreesOf(selection.albumIds).keys
        val looseItems = allStoredItems.filter { it.id in selection.itemIds && it.albumId !in selectedSubtreeIds }

        val destItemsByName = HashMap<String, VaultItem>()
        itemsByAlbum[destinationAlbumId].orEmpty().forEach { item ->
            destItemsByName[item.name.lowercase()] = item
        }

        val totalWork = topLevelAlbums.sumOf { album ->
            val count = if (isCopyOperation) countSubtreeItems(album.id, childrenByParent, itemsByAlbum) else 1
            count.coerceAtLeast(1)
        } + looseItems.size
        var done = 0
        var transferred = 0
        var skipped = 0
        var failed = 0
        var sameLocation = 0

        for (album in topLevelAlbums) {
            if (listener.isCancelled()) {
                break
            }

            if (album.id in destinationAncestors) {
                failed++
                done++
                listener.onProgress(done, totalWork)
                continue
            }

            if (!isCopyOperation && album.parentId == destinationAlbumId) {
                sameLocation++
                done++
                listener.onProgress(done, totalWork)
                continue
            }

            if (!isCopyOperation) {
                val siblingNames = takenAlbumNamesByParent.getOrPut(destinationAlbumId) { HashSet() }
                val newName = freeNameCaseInsensitive(album.name, siblingNames)
                val newSourcePath = if (newName == album.name) {
                    album.sourcePath
                } else {
                    renamedAlbumSourcePath(album.sourcePath, newName)
                }
                val movedAlbum = album.copy(
                    parentId = destinationAlbumId,
                    name = newName,
                    sourcePath = newSourcePath,
                    sortOrder = -1
                )
                operation.catalog.save(movedAlbum)
                val movedSubtreeItemIds = collectSubtreeItemIds(album.id, childrenByParent, coverCandidatesByAlbum)
                clearCoversInLostAncestors(
                    startAlbumId = album.parentId,
                    destinationAncestors = destinationAncestors,
                    movedItemIds = movedSubtreeItemIds,
                    albumsById = albumsById
                )
                takenAlbumNamesByParent[album.parentId]?.remove(album.name.lowercase())
                siblingNames.add(newName.lowercase())
                albumsById[movedAlbum.id] = movedAlbum
                transferred++
                done++
                listener.onProgress(done, totalWork)
            } else {
                val result = copyAlbumSubtree(
                    source = album,
                    targetParentId = destinationAlbumId,
                    targetParentAlbum = destinationAlbum,
                    childrenByParent = childrenByParent,
                    itemsByAlbum = itemsByAlbum,
                    takenAlbumNamesByParent = takenAlbumNamesByParent,
                    listener = listener
                ) {
                    done++
                    listener.onProgress(done, totalWork)
                }
                transferred += result.first
                failed += result.second
                if (result.first == 0 && result.second == 0) {
                    done++
                    listener.onProgress(done, totalWork)
                }
            }
        }

        val destDisplayName = destinationAlbum?.name.orEmpty()
        for (source in looseItems) {
            if (listener.isCancelled()) {
                break
            }

            if (source.albumId == destinationAlbumId) {
                sameLocation++
                done++
                listener.onProgress(done, totalWork)
                continue
            }

            var targetName = source.name
            var overwriteTarget: VaultItem? = null
            val existing = destItemsByName[source.name.lowercase()]
            if (existing != null) {
                when (resolver.resolve(File(destDisplayName, source.name))) {
                    VaultConflictResolution.SKIP -> {
                        skipped++
                        done++
                        listener.onProgress(done, totalWork)
                        continue
                    }

                    VaultConflictResolution.KEEP_BOTH -> {
                        targetName = freeNameCaseInsensitive(source.name, destItemsByName.keys)
                    }

                    VaultConflictResolution.OVERWRITE -> {
                        overwriteTarget = existing
                    }
                }
            }

            val newSourcePath = targetItemSourcePath(destinationAlbum, source.sourcePath, targetName)
            if (!isCopyOperation) {
                val moved = source.copy(
                    albumId = destinationAlbumId,
                    name = targetName,
                    sourcePath = newSourcePath
                )
                operation.catalog.save(moved)
                clearCoversInLostAncestors(
                    startAlbumId = source.albumId,
                    destinationAncestors = destinationAncestors,
                    movedItemIds = setOf(source.id),
                    albumsById = albumsById
                )
                if (overwriteTarget != null) {
                    operation.remove(overwriteTarget)
                }
                destItemsByName[targetName.lowercase()] = moved
                transferred++
            } else {
                val copied = copyItem(source, destinationAlbumId, targetName, newSourcePath)
                if (copied != null) {
                    if (overwriteTarget != null) {
                        operation.remove(overwriteTarget)
                    }
                    destItemsByName[targetName.lowercase()] = copied
                    transferred++
                } else {
                    failed++
                }
            }

            done++
            listener.onProgress(done, totalWork)
        }

        if (!isCopyOperation) {
            operation.catalog.pruneEmptyAlbums()
        }

        return VaultInternalTransferReport(transferred, skipped, failed, sameLocation)
    }

    private fun countSubtreeItems(
        albumId: String,
        childrenByParent: Map<String?, List<VaultAlbum>>,
        itemsByAlbum: Map<String?, List<VaultItem>>
    ): Int {
        return itemsByAlbum[albumId].orEmpty().size +
            childrenByParent[albumId].orEmpty().sumOf { countSubtreeItems(it.id, childrenByParent, itemsByAlbum) }
    }

    private fun collectSubtreeItemIds(
        albumId: String,
        childrenByParent: Map<String?, List<VaultAlbum>>,
        itemsByAlbum: Map<String?, List<VaultItem>>
    ): Set<String> {
        val result = HashSet<String>()
        fun visit(id: String) {
            itemsByAlbum[id].orEmpty().forEach { result.add(it.id) }
            childrenByParent[id].orEmpty().forEach { visit(it.id) }
        }
        visit(albumId)
        return result
    }

    private fun clearCoversInLostAncestors(
        startAlbumId: String?,
        destinationAncestors: Set<String>,
        movedItemIds: Set<String>,
        albumsById: HashMap<String, VaultAlbum>
    ) {
        if (movedItemIds.isEmpty()) {
            return
        }
        var cursorId = startAlbumId
        while (cursorId != null && cursorId !in destinationAncestors) {
            val ancestor = albumsById[cursorId] ?: break
            if (ancestor.coverItemId in movedItemIds) {
                val cleared = ancestor.copy(coverItemId = null)
                operation.catalog.save(cleared)
                albumsById[cursorId] = cleared
            }
            cursorId = ancestor.parentId
        }
    }

    private fun copyAlbumSubtree(
        source: VaultAlbum,
        targetParentId: String?,
        targetParentAlbum: VaultAlbum?,
        childrenByParent: Map<String?, List<VaultAlbum>>,
        itemsByAlbum: Map<String?, List<VaultItem>>,
        takenAlbumNamesByParent: HashMap<String?, HashSet<String>>,
        listener: VaultTransferListener,
        onItemDone: () -> Unit
    ): Pair<Int, Int> {
        val siblingNames = takenAlbumNamesByParent.getOrPut(targetParentId) { HashSet() }
        val newName = freeNameCaseInsensitive(source.name, siblingNames)
        val cloned = VaultAlbum(
            id = UUID.randomUUID().toString(),
            parentId = targetParentId,
            name = newName,
            sourcePath = virtualAlbumSourcePath(targetParentAlbum, newName),
            sortOrder = -1,
            isPinned = false,
            keepWhenEmpty = source.keepWhenEmpty
        )
        operation.catalog.save(cloned)
        siblingNames.add(newName.lowercase())

        var copiedCount = 0
        var failedCount = 0
        val childItems = itemsByAlbum[source.id].orEmpty()
        val usedItemNames = HashSet<String>()
        for (item in childItems) {
            if (listener.isCancelled()) {
                break
            }
            val itemName = freeNameCaseInsensitive(item.name, usedItemNames)
            val newSourcePath = targetItemSourcePath(cloned, item.sourcePath, itemName)
            val copied = copyItem(item, cloned.id, itemName, newSourcePath)
            if (copied != null) {
                usedItemNames.add(itemName.lowercase())
                copiedCount++
            } else {
                failedCount++
            }
            onItemDone()
        }

        for (childAlbum in childrenByParent[source.id].orEmpty()) {
            if (listener.isCancelled()) {
                break
            }
            val (subCopied, subFailed) = copyAlbumSubtree(
                source = childAlbum,
                targetParentId = cloned.id,
                targetParentAlbum = cloned,
                childrenByParent = childrenByParent,
                itemsByAlbum = itemsByAlbum,
                takenAlbumNamesByParent = takenAlbumNamesByParent,
                listener = listener,
                onItemDone = onItemDone
            )
            copiedCount += subCopied
            failedCount += subFailed
        }

        // an empty copied album only counts as transferred when it is intentionally kept empty
        if (copiedCount == 0 && failedCount == 0 && source.keepWhenEmpty) {
            copiedCount = 1
        }
        return copiedCount to failedCount
    }

    private fun copyItem(
        source: VaultItem,
        destinationAlbumId: String?,
        targetName: String,
        newSourcePath: String
    ): VaultItem? {
        if (!operation.hasSpaceFor(vaultDirectory, source.size)) {
            return null
        }

        val newId = UUID.randomUUID().toString()
        val pending = source.copy(
            id = newId,
            albumId = destinationAlbumId,
            name = targetName,
            sourcePath = newSourcePath,
            state = VaultItemState.PENDING,
            sha256 = "",
            restoreTemporaryPath = "",
            restoreTargetPath = "",
            isEdit = true
        )
        operation.catalog.save(pending)

        val blobs = operation.blobs
        val stored = try {
            val sha256 = blobs.openBlob(source.id).use { input ->
                blobs.encrypt(newId, input)
            }
            if (!blobs.matches(blobs.temporaryBlob(newId), newId, sha256)) {
                null
            } else {
                blobs.publish(newId)
                if (blobs.thumbnail(source.id).isFile) {
                    try {
                        blobs.openThumbnail(source.id).use { thumbInput ->
                            blobs.writeThumbnail(newId, thumbInput.readBytes())
                        }
                    } catch (ignored: IOException) {
                        // missing thumbnail does not corrupt the encrypted media copy
                    }
                }
                pending.copy(state = VaultItemState.STORED, sha256 = sha256, isEdit = false).also {
                    operation.catalog.save(it)
                }
            }
        } catch (ignored: Exception) {
            null
        }

        if (stored == null) {
            operation.discard(pending)
        }
        return stored
    }

    private fun virtualAlbumSourcePath(parent: VaultAlbum?, name: String): String {
        return if (parent != null && parent.sourcePath.startsWith(VAULT_VIRTUAL_PATH_PREFIX)) {
            "${parent.sourcePath.trimEnd('/')}/$name"
        } else {
            "$VAULT_VIRTUAL_PATH_PREFIX$name"
        }
    }

    private fun renamedAlbumSourcePath(sourcePath: String, newName: String): String {
        val parent = File(sourcePath).parent
        return if (parent != null) File(parent, newName).path else newName
    }

    private fun targetItemSourcePath(destinationAlbum: VaultAlbum?, fallbackSourcePath: String, targetName: String): String {
        val folder = destinationAlbum?.sourcePath?.takeIf { it.isNotEmpty() }
            ?: if (destinationAlbum == null) "" else File(fallbackSourcePath).parent.orEmpty()
        return if (folder.isEmpty()) targetName else File(folder, targetName).path
    }

    private fun freeNameCaseInsensitive(wanted: String, takenLowercase: Set<String>): String {
        if (wanted.lowercase() !in takenLowercase) {
            return wanted
        }

        val dot = wanted.lastIndexOf('.').takeIf { it > 0 } ?: wanted.length
        return generateSequence(1) { it + 1 }
            .map { "${wanted.substring(0, dot)}($it)${wanted.substring(dot)}" }
            .first { it.lowercase() !in takenLowercase }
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

    /** Stores an explicit cover item id (or null for default) for an album inside the encrypted catalog. */
    fun setAlbumCover(albumId: String, coverItemId: String?): Boolean {
        val album = operation.catalog.albums().firstOrNull { it.id == albumId } ?: return false
        if (coverItemId != null) {
            val itemExists = operation.catalog.item(coverItemId)?.state == VaultItemState.STORED
            if (!itemExists) {
                return false
            }
        }
        if (album.coverItemId != coverItemId) {
            operation.catalog.save(album.copy(coverItemId = coverItemId))
        }
        return true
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
