package org.fossify.gallery.helpers

import android.content.Context
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.gallery.asynctasks.GetMediaAsynctask
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getCachedMedia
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
class IncludeSubfoldersCovers(private val context: Context) {
    @Volatile
    private var covers = emptyMap<String, String>()

    /** Fast pass over the cached media, to be shown before the folders are scanned again. Call off the main thread. */
    fun loadCached(dirs: List<Directory>, isPickImage: Boolean, isPickVideo: Boolean) {
        covers = resolve(dirs, isStillWanted = { true }) { path, key ->
            covers[key]?.takeIf { context.getDoesFilePathExist(it, context.config.OTGPath) }
                ?: findCachedCover(path, isPickImage, isPickVideo)
        }
    }

    /** Reads the folders the same way opening the album does. Call off the main thread. */
    fun refresh(dirs: List<Directory>, isPickImage: Boolean, isPickVideo: Boolean, isStillWanted: () -> Boolean) {
        // shared by all the albums, so the whole library is not read again for each one
        val snapshot = MediaSnapshot()
        val resolved = resolve(dirs, isStillWanted) { path, _ ->
            val task = GetMediaAsynctask(context, path, isPickImage, isPickVideo, showAll = false) {}
            findFirstPath(task.fetchMediaBlocking(snapshot))
        }

        if (isStillWanted()) {
            covers = resolved
        }
    }

    fun applyTo(dirs: ArrayList<Directory>): ArrayList<Directory> {
        val current = covers
        if (current.isEmpty()) {
            return dirs
        }

        val spaceId = context.config.getActiveSpace()?.id.orEmpty()
        val albumCovers = context.config.parseAlbumCovers()
        return dirs.mapTo(ArrayList(dirs.size)) { dir ->
            val cover = if (context.config.getFolderIncludeSubfolders(dir.path)) {
                current[getKey(dir.path, spaceId, albumCovers)]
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

    private fun resolve(
        dirs: List<Directory>,
        isStillWanted: () -> Boolean,
        findCover: (path: String, key: String) -> String?
    ): Map<String, String> {
        val albums = findAlbumsIncludingSubfolders(dirs)
        if (albums.isEmpty()) {
            return emptyMap()
        }

        val spaceId = context.config.getActiveSpace()?.id.orEmpty()
        val albumCovers = context.config.parseAlbumCovers()
        val resolved = HashMap<String, String>(albums.size)
        for (path in albums) {
            if (!isStillWanted()) {
                break
            }

            val key = getKey(path, spaceId, albumCovers)
            val cover = try {
                // a cover picked by the user wins, a random order has no first item to match
                getCustomCover(path, albumCovers)
                    ?: if (context.config.getFolderSorting(path) and SORT_BY_RANDOM != 0) null else findCover(path, key)
            } catch (ignored: Exception) {
                null
            }

            if (cover != null) {
                resolved[key] = cover
            }
        }
        return resolved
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

    // anything that changes which item comes first is part of the key, so an outdated cover is not reused
    private fun getKey(path: String, spaceId: String, albumCovers: List<AlbumCover>): String {
        val sorting = context.config.getFolderSorting(path)
        val grouping = context.config.getFolderGrouping(path)
        val pickedCover = albumCovers.lastOrNull { it.path == path }?.tmb.orEmpty()
        return "$spaceId|${path.lowercase(Locale.getDefault())}|$sorting|$grouping|$pickedCover"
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
}
