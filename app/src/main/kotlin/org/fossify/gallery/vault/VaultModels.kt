package org.fossify.gallery.vault

/** Where an item is in the journal. Anything but [STORED] is an operation that has to be finished or undone. */
internal enum class VaultItemState(val code: Int) {
    /** Being copied into the vault. The original has not been touched. */
    PENDING(0),

    /** The copy in the vault is proven good, and the original may or may not have been deleted. */
    VERIFIED(1),

    STORED(2),

    /** Being copied out of the vault. The copy in the vault has not been touched. */
    RESTORING(3),

    /** Being deleted from the vault, for good. */
    REMOVING(4)
}

/** A folder moved into the vault. [sourcePath] is where it was. */
internal data class VaultAlbum(
    val id: String,
    val parentId: String?,
    val name: String,
    val sourcePath: String,
    /** Position set by manual reordering, or -1 if the album uses normal sorting. */
    val sortOrder: Int = -1,
    /** Pinned to the top, as folders can be outside of the vault. */
    val isPinned: Boolean = false,
    /** Kept visible and unpruned even when it has no media yet, like folders created in the gallery. */
    val keepWhenEmpty: Boolean = false,
    /** Explicit cover item chosen inside the vault, or null to use the automatic cover. */
    val coverItemId: String? = null
)

/** A photo or video in the vault. [type] is one of the TYPE_ constants of the gallery. */
internal data class VaultItem(
    val id: String,
    val albumId: String?,
    val name: String,
    val sourcePath: String,
    val type: Int,
    val size: Long,
    val modified: Long,
    val taken: Long,
    val state: VaultItemState,
    val sha256: String = "",
    val restoreTemporaryPath: String = "",
    val restoreTargetPath: String = "",
    /** In seconds. 0 for anything that is not a video, or if unknown. */
    val videoDuration: Int = 0,
    /** Set while an edited version is being written, whose [sourcePath] never held a file outside. */
    val isEdit: Boolean = false
)

internal class VaultContents(val albums: List<VaultAlbum>, val items: List<VaultItem>)

/** Whether the encrypted copy is intact and available to show; a failed restore awaiting temp cleanup stays visible. */
internal val VaultItem.isAvailable: Boolean
    get() = state == VaultItemState.STORED || (state == VaultItemState.RESTORING && restoreTargetPath.isEmpty())

/** What the user picked inside the vault. An album stands for everything under it. */
internal class VaultSelection(val albumIds: Set<String> = emptySet(), val itemIds: Set<String> = emptySet())

/** Maps every album under the ones in [ids] to its path, relative to the folder the selection is restored into. */
internal fun List<VaultAlbum>.subtreesOf(ids: Set<String>): Map<String, String> {
    val byId = associateBy { it.id }
    val children = groupBy { it.parentId }
    val paths = HashMap<String, String>()

    fun add(album: VaultAlbum, path: String) {
        paths[album.id] = path
        children[album.id].orEmpty().forEach { add(it, "$path/${it.name}") }
    }

    fun ancestors(album: VaultAlbum) = generateSequence(byId[album.parentId]) { byId[it.parentId] }

    // an album inside another selected one is reached through it
    filter { album -> album.id in ids && ancestors(album).none { it.id in ids } }
        .forEach { add(it, it.name) }
    return paths
}
