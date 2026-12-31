package org.fossify.gallery.asynctasks

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.SORT_BY_DATE_MODIFIED
import org.fossify.commons.helpers.SORT_BY_DATE_TAKEN
import org.fossify.commons.helpers.SORT_BY_SIZE
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getFavoritePaths
import org.fossify.gallery.helpers.*
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ThumbnailItem
import java.util.concurrent.Executors

class GetMediaAsynctask(
    val context: Context,
    val mPath: String,
    val isPickImage: Boolean = false,
    val isPickVideo: Boolean = false,
    val showAll: Boolean,
    val respectActiveSpace: Boolean = true,
    val allowIncludeSubfolders: Boolean = true,
    val callback: (media: ArrayList<ThumbnailItem>) -> Unit
) {
    companion object {
        private val executor = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())
    }

    private val mediaFetcher = MediaFetcher(context)
    private val activeSpace = if (respectActiveSpace) context.config.getActiveSpace() else null

    private val spaceMatcher = activeSpace?.let { SpacePathMatcher(it) }

    @Volatile
    private var isCancelled = false

    fun execute() {
        executor.execute {
            if (isCancelled) {
                return@execute
            }

            val media = fetchMedia()
            if (!isCancelled) {
                mainHandler.post {
                    if (!isCancelled) {
                        callback(media)
                    }
                }
            }
        }
    }

    /**
     * For callers that are already off the main thread and want the media right away.
     * Pass the same [snapshot] when fetching several albums in a row, to read the shared data only once.
     */
    fun fetchMediaBlocking(snapshot: MediaSnapshot? = null): ArrayList<ThumbnailItem> {
        mediaFetcher.snapshot = snapshot
        return fetchMedia()
    }

    private fun fetchMedia(): ArrayList<ThumbnailItem> {
        val pathToUse = if (showAll) SHOW_ALL else mPath
        val folderGrouping = context.config.getFolderGrouping(pathToUse)
        val folderSorting = context.config.getFolderSorting(pathToUse)
        val getProperDateTaken = folderSorting and SORT_BY_DATE_TAKEN != 0 ||
            folderGrouping and GROUP_BY_DATE_TAKEN_DAILY != 0 ||
            folderGrouping and GROUP_BY_DATE_TAKEN_MONTHLY != 0

        val getProperLastModified = folderSorting and SORT_BY_DATE_MODIFIED != 0 ||
            folderGrouping and GROUP_BY_LAST_MODIFIED_DAILY != 0 ||
            folderGrouping and GROUP_BY_LAST_MODIFIED_MONTHLY != 0

        val getProperFileSize = folderSorting and SORT_BY_SIZE != 0
        val favoritePaths = mediaFetcher.readShared(SharedRead.FAVORITES) { context.getFavoritePaths() }
        val getVideoDurations = context.config.showThumbnailVideoDuration
        val lastModifieds = if (getProperLastModified) {
            mediaFetcher.readShared(SharedRead.LAST_MODIFIEDS) { mediaFetcher.getLastModifieds() }
        } else {
            HashMap()
        }
        val dateTakens = if (getProperDateTaken) {
            mediaFetcher.readShared(SharedRead.DATE_TAKENS) { mediaFetcher.getDateTakens() }
        } else {
            HashMap()
        }

        val media = if (showAll) {
            val foldersToScan = mediaFetcher.getFoldersToScan(respectActiveSpace = respectActiveSpace)
                .filter { it != RECYCLE_BIN && it != FAVORITES }
            val discoveredMedia = filterMediaBySpace(
                mediaFetcher.getFilesFromFolders(
                    foldersToScan, isPickImage, isPickVideo, getProperDateTaken, getProperLastModified, getProperFileSize,
                    favoritePaths, getVideoDurations, lastModifieds, dateTakens
                )
            )
            if (activeSpace != null && !activeSpace.files.isNullOrEmpty()) {
                val spaceMedia = mediaFetcher.getFilesFrom(
                    SPACE_FILES, isPickImage, isPickVideo, getProperDateTaken, getProperLastModified, getProperFileSize,
                    favoritePaths, getVideoDurations, lastModifieds, dateTakens, null
                )
                val existingPaths = discoveredMedia.mapTo(HashSet(discoveredMedia.size)) { it.path.lowercase() }
                spaceMedia.forEach { medium ->
                    if (existingPaths.add(medium.path.lowercase())) {
                        discoveredMedia.add(medium)
                    }
                }
            }

            mediaFetcher.sortMedia(discoveredMedia, context.config.getFolderSorting(SHOW_ALL))
            discoveredMedia
        } else if (allowIncludeSubfolders && context.config.getFolderIncludeSubfolders(mPath)) {
            val foldersToScan = mediaFetcher.getSubfoldersToScan(mPath).let { subfolders ->
                if (spaceMatcher == null) {
                    subfolders
                } else {
                    subfolders.filter { spaceMatcher.containsFolder(it) }
                }
            }
            val discoveredMedia = filterMediaBySpace(
                mediaFetcher.getFilesFromFolders(
                    foldersToScan, isPickImage, isPickVideo, getProperDateTaken, getProperLastModified, getProperFileSize,
                    favoritePaths, getVideoDurations, lastModifieds, dateTakens
                )
            )

            mediaFetcher.sortMedia(discoveredMedia, folderSorting)
            discoveredMedia
        } else {
            val videoDurations = if (getVideoDurations && !isPickImage && context.config.filterMedia and TYPE_VIDEOS != 0) {
                mediaFetcher.readShared(SharedRead.VIDEO_DURATIONS) { mediaFetcher.getAllVideoDurations() }
            } else {
                emptyMap()
            }
            filterMediaBySpace(
                mediaFetcher.getFilesFrom(
                    mPath, isPickImage, isPickVideo, getProperDateTaken, getProperLastModified, getProperFileSize, favoritePaths,
                    getVideoDurations, lastModifieds, dateTakens, null, videoDurations
                )
            )
        }

        return mediaFetcher.groupMedia(media, pathToUse)
    }

    private fun shouldFilterByActiveSpace(): Boolean {
        return activeSpace != null && (showAll || (mPath != RECYCLE_BIN && mPath != FAVORITES && mPath != SPACE_FILES))
    }

    /** Returns true when this request's active Space filter excludes [medium]. */
    fun isExcludedByActiveSpace(medium: Medium): Boolean {
        val matcher = spaceMatcher ?: return false
        if (!shouldFilterByActiveSpace()) {
            return false
        }

        val parentPath = medium.parentPath.ifEmpty { medium.path.getParentPath() }
        return !matcher.containsMedium(medium.path, parentPath)
    }

    private fun filterMediaBySpace(media: ArrayList<Medium>): ArrayList<Medium> {
        if (!shouldFilterByActiveSpace()) {
            return media
        }

        return media.filterTo(ArrayList(media.size)) { !isExcludedByActiveSpace(it) }
    }

    fun stopFetching() {
        isCancelled = true
        mediaFetcher.shouldStop = true
    }
}
