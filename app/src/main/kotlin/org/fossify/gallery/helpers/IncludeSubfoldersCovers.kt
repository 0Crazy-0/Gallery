package org.fossify.gallery.helpers

import android.content.Context
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.gallery.asynctasks.GetMediaAsynctask
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getCachedMedia
import org.fossify.gallery.extensions.getNoMediaFoldersSync
import org.fossify.gallery.models.AlbumCover
import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ThumbnailItem
import java.io.File
import java.util.Locale

/**
 * Covers of the albums that include their subfolders. Such an album opens with the media of its whole tree,
 * so its cover has to be the first item of that same list, not the first item placed directly in the folder.
 *
 * The covers are only shown, they are never written into the folders or the database.
 */
@Suppress("TooManyFunctions")
class IncludeSubfoldersCovers(private val context: Context) {
    @Volatile
    private var covers = Covers()

    // bumped by [removeCoversInside], so a pass that was already running does not bring the removed covers back
    private var removals = 0

    /** Fast pass over the cached media, to be shown before the folders are scanned again. Call off the main thread. */
    fun loadCached(dirs: List<Directory>, isPickImage: Boolean, isPickVideo: Boolean) {
        resolveAndStore(dirs, isStillWanted = { true }) { path, key, noMediaFolders ->
            // read here, so a cover removed by [removeCoversInside] is not taken from an older copy
            val previous = covers
            previous.paths[key]?.takeIf {
                previous.noMediaFolders == noMediaFolders && context.getDoesFilePathExist(it, context.config.OTGPath)
            } ?: findCachedCover(path, isPickImage, isPickVideo)
        }
    }

    /** Reads the folders the same way opening the album does. Call off the main thread. */
    fun refresh(dirs: List<Directory>, isPickImage: Boolean, isPickVideo: Boolean, isStillWanted: () -> Boolean) {
        // shared by all the albums, so the whole library is not read again for each one
        val snapshot = MediaSnapshot()
        resolveAndStore(dirs, isStillWanted) { path, _, _ ->
            val task = GetMediaAsynctask(context, path, isPickImage, isPickVideo, showAll = false) {}
            findFirstPath(task.fetchMediaBlocking(snapshot))
        }
    }

    /** Forgets the covers shown from inside a folder that has just been hidden. A cover picked by the user stays. */
    @Synchronized
    fun removeCoversInside(folderPath: String) {
        val prefix = "${folderPath.trimEnd('/')}/"
        val remaining = covers.paths.filter { (key, cover) ->
            cover == key.pickedCover || !cover.startsWith(prefix, ignoreCase = true)
        }
        covers = Covers(remaining, covers.noMediaFolders)
        removals++
    }

    fun applyTo(dirs: ArrayList<Directory>): ArrayList<Directory> {
        val current = covers.paths
        if (current.isEmpty()) {
            return dirs
        }

        val state = getContentState()
        val albumCovers = context.config.parseAlbumCovers()
        return dirs.mapTo(ArrayList(dirs.size)) { dir ->
            val cover = if (context.config.getFolderIncludeSubfolders(dir.path)) {
                current[getKey(dir.path, state, albumCovers)]
            } else {
                null
            }

            if (cover == null || cover == dir.tmb) dir else dir.copy(tmb = cover, storedTmb = dir.storedTmb ?: dir.tmb)
        }
    }

    /** Undoes [applyTo]. Shown folders have to go through this before they are saved or loaded again. */
    fun removeFrom(dirs: ArrayList<Directory>): ArrayList<Directory> {
        if (dirs.none { it.storedTmb != null }) {
            return dirs
        }

        return dirs.mapTo(ArrayList(dirs.size)) { dir ->
            val storedTmb = dir.storedTmb
            if (storedTmb == null) dir else dir.copy(tmb = storedTmb, storedTmb = null)
        }
    }

    private fun resolveAndStore(
        dirs: List<Directory>,
        isStillWanted: () -> Boolean,
        findCover: (path: String, key: CoverKey, noMediaFolders: Set<String>) -> String?
    ) {
        val removalsAtStart = synchronized(this) { removals }
        val albums = findAlbumsIncludingSubfolders(dirs)
        if (albums.isEmpty()) {
            if (isStillWanted()) {
                store(Covers(), removalsAtStart)
            }
            return
        }

        val state = getContentState()
        // hiding a folder can just add a .nomedia file to it, which changes no setting
        val noMediaFolders = if (state.showHidden) emptySet() else context.getNoMediaFoldersSync().toSet()
        val albumCovers = context.config.parseAlbumCovers()
        val resolved = HashMap<CoverKey, String>(albums.size)
        for (path in albums) {
            if (!isStillWanted()) {
                break
            }

            val key = getKey(path, state, albumCovers)
            val cover = try {
                // a cover picked by the user wins, a random order has no first item to match
                getCustomCover(path, albumCovers)
                    ?: if (key.sorting and SORT_BY_RANDOM != 0) null else findCover(path, key, noMediaFolders)
            } catch (ignored: Exception) {
                null
            }

            if (cover != null) {
                resolved[key] = cover
            }
        }

        // covers read while a setting or the Space was changing must not be kept under the previous state
        if (isStillWanted() && state == getContentState()) {
            store(Covers(resolved, noMediaFolders), removalsAtStart)
        }
    }

    @Synchronized
    private fun store(newCovers: Covers, removalsAtStart: Int) {
        if (removals == removalsAtStart) {
            covers = newCovers
        }
    }

    // a parent without media of its own is not among the folders, so the ancestors have to be checked too
    private fun findAlbumsIncludingSubfolders(dirs: List<Directory>): Set<String> {
        val albums = LinkedHashSet<String>()
        val visited = HashSet<String>()
        dirs.forEach { dir ->
            var path: String? = dir.path
            while (!path.isNullOrEmpty() && visited.add(path)) {
                if (context.config.getFolderIncludeSubfolders(path)) {
                    albums.add(path)
                }
                path = File(path).parent
            }
        }
        return albums
    }

    // the collections are copied, so a key never changes after it is stored
    private fun getContentState(): ContentState {
        val config = context.config
        val space = config.getActiveSpace()
        return ContentState(
            spaceId = space?.id.orEmpty(),
            spaceFolders = space?.folders.orEmpty().toList(),
            spaceExcludedFolders = space?.excludedFolders.orEmpty().toList(),
            spaceFiles = space?.files.orEmpty().toList(),
            spaceExcludedFiles = space?.excludedFiles.orEmpty().toList(),
            filterMedia = config.filterMedia,
            showHidden = config.shouldShowHidden,
            excludedFolders = if (config.temporarilyShowExcluded) emptySet() else config.excludedFolders.toSet(),
            includedFolders = config.includedFolders.toSet()
        )
    }

    // anything that changes which item comes first is part of the key, so an outdated cover is not reused
    private fun getKey(path: String, state: ContentState, albumCovers: List<AlbumCover>): CoverKey {
        return CoverKey(
            state = state,
            path = path.lowercase(Locale.getDefault()),
            sorting = context.config.getFolderSorting(path),
            grouping = context.config.getFolderGrouping(path),
            pickedCover = albumCovers.lastOrNull { it.path == path }?.tmb.orEmpty()
        )
    }

    private fun getCustomCover(path: String, albumCovers: List<AlbumCover>): String? {
        return albumCovers.lastOrNull {
            it.path == path && context.getDoesFilePathExist(it.tmb, context.config.OTGPath)
        }?.tmb
    }

    private fun findCachedCover(path: String, isPickImage: Boolean, isPickVideo: Boolean): String? {
        var cover: String? = null
        // runs inline, as this is already a background thread
        context.getCachedMedia(path, getVideosOnly = isPickVideo, getImagesOnly = isPickImage) {
            cover = findFirstPath(it)
        }
        return cover
    }

    private fun findFirstPath(items: List<ThumbnailItem>): String? {
        val otgPath = context.config.OTGPath
        val path = items.asSequence()
            .filterIsInstance<Medium>()
            .firstOrNull { context.getDoesFilePathExist(it.path, otgPath) }
            ?.path

        return if (path != null && otgPath.isNotEmpty() && path.startsWith(otgPath)) {
            path.getOTGPublicPath(context)
        } else {
            path
        }
    }

    private data class ContentState(
        val spaceId: String,
        val spaceFolders: List<String>,
        val spaceExcludedFolders: List<String>,
        val spaceFiles: List<String>,
        val spaceExcludedFiles: List<String>,
        val filterMedia: Int,
        val showHidden: Boolean,
        val excludedFolders: Set<String>,
        val includedFolders: Set<String>
    )

    private data class CoverKey(
        val state: ContentState,
        val path: String,
        val sorting: Int,
        val grouping: Int,
        val pickedCover: String
    )

    private class Covers(
        val paths: Map<CoverKey, String> = emptyMap(),
        val noMediaFolders: Set<String> = emptySet()
    )
}
