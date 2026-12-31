package org.fossify.gallery.extensions

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Process
import android.provider.MediaStore.Files
import android.provider.MediaStore.Images
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.integration.webp.WebpBitmapFactory
import com.bumptech.glide.integration.webp.decoder.WebpDownsampler
import com.bumptech.glide.integration.webp.decoder.WebpDrawable
import com.bumptech.glide.integration.webp.decoder.WebpDrawableTransformation
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.MultiTransformation
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.signature.ObjectKey
import com.squareup.picasso.Picasso
import org.fossify.commons.extensions.doesThisOrParentHaveNoMedia
import org.fossify.commons.extensions.getDocumentFile
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getDuration
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getMimeTypeFromUri
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getStringValue
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isPathOnSD
import org.fossify.commons.extensions.isPng
import org.fossify.commons.extensions.isPortrait
import org.fossify.commons.extensions.isRawFast
import org.fossify.commons.extensions.isSvg
import org.fossify.commons.extensions.isVideoFast
import org.fossify.commons.extensions.isWebP
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.otgPath
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.sdCardPath
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.AlphanumericComparator
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.NOMEDIA
import org.fossify.commons.helpers.SORT_BY_COUNT
import org.fossify.commons.helpers.SORT_BY_CUSTOM
import org.fossify.commons.helpers.SORT_BY_DATE_MODIFIED
import org.fossify.commons.helpers.SORT_BY_DATE_TAKEN
import org.fossify.commons.helpers.SORT_BY_NAME
import org.fossify.commons.helpers.SORT_BY_PATH
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.commons.helpers.SORT_BY_SIZE
import org.fossify.commons.helpers.SORT_DESCENDING
import org.fossify.commons.helpers.SORT_USE_NUMERIC_VALUE
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.helpers.sumByLong
import org.fossify.commons.views.MySquareImageView
import org.fossify.gallery.R
import org.fossify.gallery.asynctasks.GetMediaAsynctask
import org.fossify.gallery.databases.GalleryDatabase
import org.fossify.gallery.helpers.*
import org.fossify.gallery.helpers.GROUP_BY_DATE_TAKEN_DAILY
import org.fossify.gallery.helpers.GROUP_BY_DATE_TAKEN_MONTHLY
import org.fossify.gallery.helpers.GROUP_BY_LAST_MODIFIED_DAILY
import org.fossify.gallery.helpers.GROUP_BY_LAST_MODIFIED_MONTHLY
import org.fossify.gallery.helpers.IsoTypeReader
import org.fossify.gallery.helpers.LOCATION_INTERNAL
import org.fossify.gallery.helpers.LOCATION_OTG
import org.fossify.gallery.helpers.LOCATION_SD
import org.fossify.gallery.helpers.MediaFetcher
import org.fossify.gallery.helpers.MyWidgetProvider
import org.fossify.gallery.helpers.PicassoRoundedCornersTransformation
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.ROUNDED_CORNERS_NONE
import org.fossify.gallery.helpers.ROUNDED_CORNERS_SMALL
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.THUMBNAIL_FADE_DURATION_MS
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_PORTRAITS
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.interfaces.DateTakensDao
import org.fossify.gallery.interfaces.DirectoryDao
import org.fossify.gallery.interfaces.FavoritesDao
import org.fossify.gallery.interfaces.MediumDao
import org.fossify.gallery.interfaces.WidgetsDao
import org.fossify.gallery.models.AlbumCover
import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Favorite
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.Space
import org.fossify.gallery.models.ThumbnailItem
import org.fossify.gallery.svg.SvgSoftwareLayerSetter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

val Context.audioManager get() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

fun Context.getHumanizedFilename(path: String): String {
    val humanized = humanizePath(path)
    return humanized.substring(humanized.lastIndexOf("/") + 1)
}

val Context.config: Config get() = Config.newInstance(applicationContext)

val Context.widgetsDB: WidgetsDao
    get() = GalleryDatabase.getInstance(applicationContext).WidgetsDao()

val Context.mediaDB: MediumDao get() = GalleryDatabase.getInstance(applicationContext).MediumDao()

val Context.directoryDB: DirectoryDao
    get() = GalleryDatabase.getInstance(applicationContext).DirectoryDao()

val Context.favoritesDB: FavoritesDao
    get() = GalleryDatabase.getInstance(applicationContext).FavoritesDao()

val Context.dateTakensDB: DateTakensDao
    get() = GalleryDatabase.getInstance(applicationContext).DateTakensDao()

val Context.recycleBin: File get() = filesDir

fun Context.movePinnedDirectoriesToFront(
    dirs: ArrayList<Directory>,
    pinnedFolders: Set<String> = config.pinnedFolders
): ArrayList<Directory> {
    val foundFolders = ArrayList<Directory>()

    dirs.forEach {
        if (pinnedFolders.contains(it.path)) {
            foundFolders.add(it)
        }
    }

    dirs.removeAll(foundFolders.toSet())
    dirs.addAll(0, foundFolders)
    if (config.tempFolderPath.isNotEmpty()) {
        val newFolder = dirs.firstOrNull { it.path == config.tempFolderPath }
        if (newFolder != null) {
            dirs.remove(newFolder)
            dirs.add(0, newFolder)
        }
    }

    if (config.showRecycleBinAtFolders && config.showRecycleBinLast) {
        val binIndex = dirs.indexOfFirst { it.isRecycleBin() }
        if (binIndex != -1) {
            val bin = dirs.removeAt(binIndex)
            dirs.add(bin)
        }
    }
    return dirs
}

@Suppress("UNCHECKED_CAST")
fun Context.getSortedDirectories(source: ArrayList<Directory>): ArrayList<Directory> {
    val sorting = config.directorySorting
    val dirs = source.clone() as ArrayList<Directory>

    if (sorting and SORT_BY_RANDOM != 0) {
        dirs.shuffle()
        return movePinnedDirectoriesToFront(dirs)
    } else if (sorting and SORT_BY_CUSTOM != 0) {
        val newDirsOrdered = ArrayList<Directory>()
        config.customFoldersOrder.split("|||").forEach { path ->
            val index = dirs.indexOfFirst { it.path == path }
            if (index != -1) {
                val dir = dirs.removeAt(index)
                newDirsOrdered.add(dir)
            }
        }

        dirs.mapTo(newDirsOrdered) { it }
        return movePinnedDirectoriesToFront(newDirsOrdered)
    }

    dirs.sortWith { o1, o2 ->
        o1 as Directory
        o2 as Directory

        var result = when {
            sorting and SORT_BY_NAME != 0 -> {
                if (o1.sortValue.isEmpty()) {
                    o1.sortValue = o1.name.lowercase(Locale.getDefault())
                }

                if (o2.sortValue.isEmpty()) {
                    o2.sortValue = o2.name.lowercase(Locale.getDefault())
                }

                if (sorting and SORT_USE_NUMERIC_VALUE != 0) {
                    AlphanumericComparator().compare(
                        string1 = o1.sortValue.normalizeString().lowercase(Locale.getDefault()),
                        string2 = o2.sortValue.normalizeString().lowercase(Locale.getDefault())
                    )
                } else {
                    o1.sortValue.normalizeString().lowercase(Locale.getDefault())
                        .compareTo(o2.sortValue.normalizeString().lowercase(Locale.getDefault()))
                }
            }

            sorting and SORT_BY_PATH != 0 -> {
                if (o1.sortValue.isEmpty()) {
                    o1.sortValue = o1.path.lowercase(Locale.getDefault())
                }

                if (o2.sortValue.isEmpty()) {
                    o2.sortValue = o2.path.lowercase(Locale.getDefault())
                }

                if (sorting and SORT_USE_NUMERIC_VALUE != 0) {
                    AlphanumericComparator().compare(
                        string1 = o1.sortValue.lowercase(Locale.getDefault()),
                        string2 = o2.sortValue.lowercase(Locale.getDefault())
                    )
                } else {
                    o1.sortValue.lowercase(Locale.getDefault())
                        .compareTo(o2.sortValue.lowercase(Locale.getDefault()))
                }
            }

            // SORT_BY_SIZE, SORT_BY_COUNT, SORT_BY_DATE_MODIFIED are numerical
            else -> (o1.sortValue.toLongOrNull() ?: 0).compareTo(o2.sortValue.toLongOrNull() ?: 0)
        }

        if (sorting and SORT_DESCENDING != 0) {
            result *= -1
        }
        result
    }

    return movePinnedDirectoriesToFront(dirs)
}

fun Context.getDirsToShow(
    dirs: ArrayList<Directory>,
    allDirs: ArrayList<Directory>,
    currentPathPrefix: String,
    activeSpace: Space? = null,
    includeCurrentFolder: Boolean = true
): ArrayList<Directory> {
    return if (config.getSpaceGroupDirectSubfolders(activeSpace)) {
        dirs.forEach {
            it.subfoldersCount = 0
            it.subfoldersMediaCount = it.mediaCnt
        }

        // shared by the whole grouping, so the folders of the space are resolved once and not once per album
        val spaceMatcher = activeSpace?.let { SpacePathMatcher(it) }
        val filledDirs = fillWithSharedDirectParents(dirs, spaceMatcher)
        val parentDirs = getDirectParentSubfolders(filledDirs, currentPathPrefix, spaceMatcher)
        updateSubfolderCounts(filledDirs, parentDirs)
        val resolvedParentDirs = applySubfolderFallbackThumbnails(parentDirs, filledDirs)

        // show the current folder as an available option too, not just subfolders
        // callers that list the current folder's own media as loose items skip this tile
        if (currentPathPrefix.isNotEmpty() && includeCurrentFolder) {
            val currentFolder = allDirs.firstOrNull { dir ->
                resolvedParentDirs.firstOrNull {
                    it.path.equals(currentPathPrefix, true)
                } == null && dir.path.equals(currentPathPrefix, true)
            }

            currentFolder?.apply {
                subfoldersCount = 0
                resolvedParentDirs.add(this)
            }
        }

        getSortedDirectories(resolvedParentDirs)
    } else {
        dirs.forEach {
            it.subfoldersCount = 0
            it.subfoldersMediaCount = it.mediaCnt
        }
        dirs
    }
}

private fun Context.addParentWithoutMediaFiles(into: ArrayList<Directory>, path: String): Boolean {
    val isSortingAscending = config.sorting.isSortingAscending()
    val subDirs = into.filter { File(it.path).parent.equals(path, true) } as ArrayList<Directory>
    val newDirId = max(1000L, into.maxOf { it.id ?: 0L })
    if (subDirs.isNotEmpty()) {
        val lastModified = if (isSortingAscending) {
            subDirs.minByOrNull { it.modified }?.modified
        } else {
            subDirs.maxByOrNull { it.modified }?.modified
        } ?: 0

        val dateTaken = if (isSortingAscending) {
            subDirs.minByOrNull { it.taken }?.taken
        } else {
            subDirs.maxByOrNull { it.taken }?.taken
        } ?: 0

        var mediaTypes = 0
        subDirs.forEach {
            mediaTypes = mediaTypes or it.types
        }

        val directory = Directory(
            id = newDirId + 1,
            path = path,
            tmb = subDirs.firstOrNull { it.tmb.isNotEmpty() }?.tmb.orEmpty(),
            name = getFolderNameFromPath(path),
            mediaCnt = subDirs.sumOf { it.mediaCnt },
            modified = lastModified,
            taken = dateTaken,
            size = subDirs.sumByLong { it.size },
            location = getPathLocation(path),
            types = mediaTypes,
            sortValue = ""
        )

        directory.containsMediaFilesDirectly = false
        into.add(directory)
        return true
    }
    return false
}

private fun String?.canBeGroupedAsVirtualParent(spaceMatcher: SpacePathMatcher?): Boolean {
    return this != null && (spaceMatcher == null || spaceMatcher.containsFolder(this))
}

private fun shouldGroupFolderUnderParent(
    path: String,
    folders: Set<String>,
    spaceMatcher: SpacePathMatcher?
): Boolean {
    val parent = File(path).parent ?: return false
    val hasParentInFolders = folders.any { !it.equals(path, true) && parent.equals(it, true) }
    val canGroupWithSiblings = parent.canBeGroupedAsVirtualParent(spaceMatcher) && folders.any {
        !it.equals(path, true) && File(it).parent.equals(parent, true)
    }
    return hasParentInFolders || canGroupWithSiblings
}

fun Context.fillWithSharedDirectParents(
    dirs: ArrayList<Directory>,
    spaceMatcher: SpacePathMatcher? = null
): ArrayList<Directory> {
    val allDirs = ArrayList<Directory>(dirs)
    val childCounts = mutableMapOf<String, Int>()
    for (dir in dirs) {
        File(dir.path).parent?.let {
            val current = childCounts[it] ?: 0
            childCounts.put(it, current + 1)
        }
    }

    childCounts
        .filter { dir ->
            dir.value > 1 &&
                dirs.none { it.path.equals(dir.key, true) } &&
                dir.key.canBeGroupedAsVirtualParent(spaceMatcher)
        }
        .toList()
        .sortedByDescending { it.first.length }
        .forEach { (parent, _) ->
            addParentWithoutMediaFiles(allDirs, parent)
        }
    return allDirs
}

fun Context.getDirectParentSubfolders(
    dirs: ArrayList<Directory>,
    currentPathPrefix: String,
    spaceMatcher: SpacePathMatcher? = null
): ArrayList<Directory> {
    val folders = dirs.map { it.path }.sorted().toMutableSet() as HashSet<String>
    val currentPaths = LinkedHashSet<String>()
    val foldersWithoutMediaFiles = ArrayList<String>()

    for (path in folders) {
        if (path == RECYCLE_BIN || path == FAVORITES) {
            continue
        }

        if (currentPathPrefix.isNotEmpty()) {
            if (!path.startsWith(currentPathPrefix, true)) {
                continue
            }

            if (!File(path).parent.equals(currentPathPrefix, true)) {
                continue
            }
        }

        if (
            currentPathPrefix.isNotEmpty() &&
            path.equals(currentPathPrefix, true)
            || File(path).parent.equals(currentPathPrefix, true)
        ) {
            currentPaths.add(path)
        } else if (shouldGroupFolderUnderParent(path, folders, spaceMatcher)) {
            // if we have folders like
            // /storage/emulated/0/Pictures/Images and
            // /storage/emulated/0/Pictures/Screenshots,
            // but /storage/emulated/0/Pictures is empty, still Pictures with the first folders thumbnails and proper other info
            val parent = File(path).parent
            if (
                parent != null
                && !folders.contains(parent)
                && dirs.none { it.path.equals(parent, true) }
            ) {
                currentPaths.add(parent)
                if (addParentWithoutMediaFiles(dirs, parent)) {
                    foldersWithoutMediaFiles.add(parent)
                }
            }
        } else {
            currentPaths.add(path)
        }
    }

    var areDirectSubfoldersAvailable = false
    currentPaths.forEach { path ->
        currentPaths.forEach { candidate ->
            if (
                !foldersWithoutMediaFiles.contains(candidate)
                && !candidate.equals(path, true)
                && File(candidate).parent?.equals(path, true) == true
            ) {
                areDirectSubfoldersAvailable = true
            }
        }
    }

    if (currentPathPrefix.isEmpty() && folders.contains(RECYCLE_BIN)) {
        currentPaths.add(RECYCLE_BIN)
    }

    if (currentPathPrefix.isEmpty() && folders.contains(FAVORITES)) {
        currentPaths.add(FAVORITES)
    }

    if (folders.size == currentPaths.size) {
        return dirs.filter { currentPaths.contains(it.path) } as ArrayList<Directory>
    }

    folders.clear()
    folders.addAll(currentPaths)

    val dirsToShow = dirs.filter { folders.contains(it.path) } as ArrayList<Directory>
    return if (areDirectSubfoldersAvailable) {
        getDirectParentSubfolders(dirsToShow, currentPathPrefix, spaceMatcher)
    } else {
        dirsToShow
    }
}

fun updateSubfolderCounts(
    children: ArrayList<Directory>,
    parentDirs: ArrayList<Directory>
) {
    for (child in children) {
        var longestSharedPath = ""
        for (parentDir in parentDirs) {
            if (parentDir.path.equals(child.path, true)) {
                longestSharedPath = parentDir.path
                break
            }

            val parentPrefix = "${parentDir.path.trimEnd('/')}/"
            if (
                child.path.startsWith(parentPrefix, true)
                && parentDir.path.length > longestSharedPath.length
            ) {
                longestSharedPath = parentDir.path
            }
        }

        // count only the direct child folders that will actually be shown inside this parent, never the parent itself
        parentDirs.firstOrNull { it.path == longestSharedPath }?.apply {
            if (path.equals(child.path, true)) {
                return@apply
            }

            val parentPath = File(child.path).parent
            val isDirectChild = path.trimEnd('/').equals(parentPath?.trimEnd('/'), true)
            if (isDirectChild) {
                subfoldersCount++
                subfoldersMediaCount += child.mediaCnt
            } else if (children.any { it.path.equals(parentPath, true) && it.containsMediaFilesDirectly }) {
                subfoldersMediaCount += child.mediaCnt
            }
        }
    }
}

/**
 * When grouping direct subfolders is enabled, a parent album with no direct media can still be listed
 * (for example, an empty folder added to a space or kept via settings). Copy the thumbnail from a
 * grouped descendant instead of showing the empty folder icon, without mutating the source list.
 */
internal fun applySubfolderFallbackThumbnails(
    parentDirs: ArrayList<Directory>,
    allDirs: List<Directory>
): ArrayList<Directory> {
    if (parentDirs.none { it.tmb.isEmpty() && it.mediaCnt == 0 && !it.areFavorites() && !it.isRecycleBin() }) {
        return parentDirs
    }

    val visiblePaths = parentDirs.mapTo(HashSet()) { it.path.trimEnd('/').lowercase(Locale.ROOT) }
    val resolved = ArrayList<Directory>(parentDirs.size)
    var changed = false

    for (parentDir in parentDirs) {
        if (parentDir.tmb.isNotEmpty() || parentDir.mediaCnt > 0 || parentDir.areFavorites() || parentDir.isRecycleBin()) {
            resolved.add(parentDir)
            continue
        }

        val normalizedParent = parentDir.path.trimEnd('/')
        if (normalizedParent.isEmpty()) {
            resolved.add(parentDir)
            continue
        }

        val prefix = "$normalizedParent/"
        var directFallbackTmb = ""
        var nestedFallbackTmb = ""

        for (candidate in allDirs) {
            if (candidate.tmb.isEmpty() || visiblePaths.contains(candidate.path.trimEnd('/').lowercase(Locale.ROOT))) {
                continue
            }

            if (!candidate.path.startsWith(prefix, ignoreCase = true)) {
                continue
            }

            if (File(candidate.path).parent?.trimEnd('/').equals(normalizedParent, ignoreCase = true)) {
                directFallbackTmb = candidate.tmb
                break
            }

            if (nestedFallbackTmb.isEmpty()) {
                nestedFallbackTmb = candidate.tmb
            }
        }

        val fallbackTmb = directFallbackTmb.ifEmpty { nestedFallbackTmb }
        if (fallbackTmb.isNotEmpty()) {
            resolved.add(parentDir.copy(tmb = fallbackTmb))
            changed = true
        } else {
            resolved.add(parentDir)
        }
    }

    return if (changed) resolved else parentDirs
}

fun Context.getNoMediaFolders(callback: (folders: ArrayList<String>) -> Unit) {
    ensureBackgroundThread {
        callback(getNoMediaFoldersSync())
    }
}

fun Context.getNoMediaFoldersSync(): ArrayList<String> {
    val folders = ArrayList<String>()

    val uri = Files.getContentUri("external")
    val projection = arrayOf(Files.FileColumns.DATA)
    val selection = "${Files.FileColumns.MEDIA_TYPE} = ? AND ${Files.FileColumns.TITLE} LIKE ?"
    val selectionArgs = arrayOf(Files.FileColumns.MEDIA_TYPE_NONE.toString(), "%$NOMEDIA%")
    val sortOrder = "${Files.FileColumns.DATE_MODIFIED} DESC"
    val otgPath = config.OTGPath

    var cursor: Cursor? = null
    try {
        cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
        if (cursor?.moveToFirst() == true) {
            do {
                val path = cursor.getStringValue(Files.FileColumns.DATA) ?: continue
                val noMediaFile = File(path)
                if (
                    getDoesFilePathExist(noMediaFile.absolutePath, otgPath)
                    && noMediaFile.name == NOMEDIA
                ) {
                    noMediaFile.parent?.let { folders.add(it) }
                }
            } while (cursor.moveToNext())
        }
    } catch (ignored: Exception) {
    } finally {
        cursor?.close()
    }

    return folders
}

fun Context.rescanFolderMedia(path: String) {
    ensureBackgroundThread {
        rescanFolderMediaSync(path)
    }
}

fun Context.rescanFolderMediaSync(path: String) {
    getCachedMedia(path, respectActiveSpace = false) { cached ->
        GetMediaAsynctask(
            context = applicationContext,
            mPath = path,
            isPickImage = false,
            isPickVideo = false,
            showAll = false,
            respectActiveSpace = false
        ) { newMedia ->
            ensureBackgroundThread {
                val media = newMedia.filterIsInstance<Medium>() as ArrayList<Medium>
                try {
                    mediaDB.insertAll(media)

                    cached.forEach { thumbnailItem ->
                        if (!newMedia.contains(thumbnailItem)) {
                            val mediumPath = (thumbnailItem as? Medium)?.path
                            if (mediumPath != null) {
                                deleteDBPath(mediumPath)
                            }
                        }
                    }
                } catch (ignored: Exception) {
                }
            }
        }.execute()
    }
}

fun Context.storeDirectoryItems(items: ArrayList<Directory>) {
    ensureBackgroundThread {
        directoryDB.insertAll(items)
    }
}

fun Context.checkAppendingHidden(
    path: String,
    hidden: String,
    includedFolders: MutableSet<String>,
    noMediaFolders: ArrayList<String>
): String {
    val dirName = getFolderNameFromPath(path)
    val folderNoMediaStatuses = HashMap<String, Boolean>()
    noMediaFolders.forEach { folder ->
        folderNoMediaStatuses["$folder/$NOMEDIA"] = true
    }

    return if (
        path.doesThisOrParentHaveNoMedia(folderNoMediaStatuses, null)
        && !path.isThisOrParentIncluded(includedFolders)
    ) {
        "$dirName $hidden"
    } else {
        dirName
    }
}

fun Context.getFolderNameFromPath(path: String): String {
    return when (path) {
        internalStoragePath -> getString(org.fossify.commons.R.string.internal)
        sdCardPath -> getString(org.fossify.commons.R.string.sd_card)
        otgPath -> getString(org.fossify.commons.R.string.usb)
        FAVORITES -> getString(org.fossify.commons.R.string.favorites)
        RECYCLE_BIN -> getString(org.fossify.commons.R.string.recycle_bin)
        else -> path.getFilenameFromPath()
    }
}

fun Context.loadImage(
    type: Int,
    path: String,
    target: MySquareImageView,
    horizontalScroll: Boolean,
    animateGifs: Boolean,
    cropThumbnails: Boolean,
    roundCorners: Int,
    signature: ObjectKey,
    skipMemoryCacheAtPaths: ArrayList<String>? = null,
    onError: (() -> Unit)? = null
) {
    target.isHorizontalScrolling = horizontalScroll
    if (type == TYPE_SVGS) {
        loadSVG(
            path = path,
            target = target,
            cropThumbnails = cropThumbnails,
            roundCorners = roundCorners,
            signature = signature
        )
    } else {
        loadImageBase(
            path = path,
            target = target,
            cropThumbnails = cropThumbnails,
            roundCorners = roundCorners,
            signature = signature,
            skipMemoryCacheAtPaths = skipMemoryCacheAtPaths,
            animate = animateGifs,
            tryLoadingWithPicasso = type == TYPE_IMAGES && path.isPng(),
            onError = onError
        )
    }
}

fun Context.isAppCreatedFolder(path: String): Boolean {
    return config.appCreatedFolders.any { it.equals(path, true) }
}

/**
 * A folder that was added by hand to the active space. Only the folders saved in the space count, the ones inside
 * an added folder are part of it and follow the regular rules.
 */
fun Context.isFolderAddedToActiveSpace(path: String): Boolean {
    val space = config.getActiveSpace() ?: return false
    val normalizedPath = path.normalizeSpacePath()
    if (normalizedPath.isEmpty() || space.folders.isEmpty()) {
        return false
    }

    if (space.folders.any { it.normalizeSpacePath().equals(normalizedPath, true) }) {
        return true
    }

    val distinctPath = normalizedPath.getDistinctPath()
    return space.folders.any { it.normalizeSpacePath().getDistinctPath() == distinctPath }
}

/**
 * Folders that have to stay in the folder list even though they have no media files at the moment:
 * the folder created in this session, the folders created from the app which are still empty,
 * the folders added by hand to the active space, and every folder that was already shown if the user wants to keep
 * empty folders.
 */
fun Context.shouldKeepFolderWithoutMedia(path: String): Boolean {
    if (path == RECYCLE_BIN || path == FAVORITES) {
        return false
    }

    return config.keepEmptyFolders
        || path == config.tempFolderPath
        || isAppCreatedFolder(path)
        || isFolderAddedToActiveSpace(path)
}

/**
 * Checks if the folder has no media files directly inside it, no matter the currently active media filters.
 * If the folder cannot be listed (Android 11+ without the all files access), [fallback] is returned.
 */
fun Context.isFolderWithoutMediaFiles(path: String, fallback: Boolean): Boolean {
    val canListFolders = !isRPlus() || isExternalStorageManager()
    val children = when {
        isPathOnOTG(path) -> getOTGFolderChildrenNames(path)
        canListFolders -> File(path).list()?.asList()
        else -> null
    } ?: return fallback

    val showHidden = config.shouldShowHidden
    return children.none { child ->
        child != null &&
            !child.startsWith(".trashed-", ignoreCase = true) &&
            (showHidden || !child.startsWith('.')) &&
            (child.isMediaFile() || (child.startsWith("img_", true) && File(path, child).isDirectory))
    }
}

fun Context.addTempFolderIfNeeded(
    dirs: ArrayList<Directory>,
    respectActiveSpace: Boolean = false,
    includeCreatedFolders: Boolean = true,
    includePendingEmptyFolders: Boolean = false
): ArrayList<Directory> {
    var tempFolderPath = config.tempFolderPath
    val activeSpace = if (respectActiveSpace) config.getActiveSpace() else null
    val emptyFolderPaths = LinkedHashSet<String>()

    // a folder that was deleted is not a folder created in this session anymore. An empty folder that cannot be
    // listed is assumed to still be empty, so without this check it would be listed again as a folder without media
    if (tempFolderPath.isNotEmpty() && !getDoesFilePathExist(tempFolderPath, config.OTGPath)) {
        config.tempFolderPath = ""
        tempFolderPath = ""
    }

    if (tempFolderPath.isNotEmpty() && isFolderWithoutMediaFiles(tempFolderPath, fallback = true)) {
        emptyFolderPaths.add(tempFolderPath)
    }

    if (includeCreatedFolders) {
        val otgPath = config.OTGPath
        val createdFolders = config.appCreatedFolders
        val missingFolders = createdFolders.filter { !getDoesFilePathExist(it, otgPath) }
        if (missingFolders.isNotEmpty()) {
            config.removeAppCreatedFolders(missingFolders)
        }

        val existingFolders = createdFolders.filter { !missingFolders.contains(it) }.sorted()
        if (existingFolders.isNotEmpty()) {
            val shouldShowHidden = config.shouldShowHidden
            val excludedPaths = if (config.temporarilyShowExcluded) HashSet() else config.excludedFolders
            val includedPaths = config.includedFolders
            val folderNoMediaStatuses = HashMap<String, Boolean>()
            getNoMediaFoldersSync().forEach { folder ->
                folderNoMediaStatuses["$folder/$NOMEDIA"] = true
            }

            val nonEmptyFolders = ArrayList<String>()
            existingFolders.forEach { path ->
                val isListedWithMedia = dirs.any { it.path.equals(path, true) && it.mediaCnt > 0 }
                val isEmpty = isFolderWithoutMediaFiles(
                    path = path,
                    fallback = !isListedWithMedia
                )
                // media files that are not listed yet can still be pending, so the folder stays tracked
                if (!isEmpty && isListedWithMedia) {
                    nonEmptyFolders.add(path)
                } else if (isEmpty || includePendingEmptyFolders) {
                    val isVisible = path.shouldFolderBeVisible(
                        excludedPaths = excludedPaths,
                        includedPaths = includedPaths,
                        showHidden = shouldShowHidden,
                        folderNoMediaStatuses = folderNoMediaStatuses
                    ) { noMediaPath, hasNoMedia ->
                        folderNoMediaStatuses[noMediaPath] = hasNoMedia
                    }

                    if (isVisible) {
                        emptyFolderPaths.add(path)
                    }
                }
            }
            if (nonEmptyFolders.isNotEmpty()) {
                config.removeAppCreatedFolders(nonEmptyFolders)
            }
        }
    }

    if (includeCreatedFolders && activeSpace != null) {
        getEmptyFoldersAddedToSpace(activeSpace, dirs, includePendingEmptyFolders).forEach { path ->
            if (emptyFolderPaths.none { it.equals(path, true) }) {
                emptyFolderPaths.add(path)
            }
        }
    }

    val newFolders = emptyFolderPaths.filter { path ->
        (activeSpace == null || path.isPathInSpace(activeSpace)) && dirs.none { it.path.equals(path, true) }
    }

    return if (newFolders.isNotEmpty()) {
        val directories = ArrayList<Directory>()
        newFolders.mapTo(directories) { path ->
            val lastModified = try {
                File(path).lastModified()
            } catch (ignored: Exception) {
                0L
            }

            Directory(
                id = null,
                path = path,
                tmb = "",
                name = path.getFilenameFromPath(),
                mediaCnt = 0,
                modified = lastModified,
                taken = lastModified,
                size = 0L,
                location = getPathLocation(path),
                types = 0,
                sortValue = ""
            )
        }
        directories.addAll(dirs)
        directories
    } else {
        dirs
    }
}

/**
 * The folders added by hand to the space that have no media at all, nothing else would list them. A folder that only
 * has media in its subfolders is not one of them, it is listed as the group of those subfolders.
 */
private fun Context.getEmptyFoldersAddedToSpace(
    space: Space,
    dirs: List<Directory>,
    includePendingEmptyFolders: Boolean = false
): List<String> {
    if (config.filterMedia == 0) {
        return emptyList()
    }

    val otgPath = config.OTGPath
    val candidates = space.folders
        .map { it.normalizeSpacePath() }
        .distinctBy { it.lowercase() }
        .filter { path ->
            path.isNotEmpty()
                && dirs.none { it.path.equals(path, true) || it.path.startsWith("$path/", true) }
                && getDoesFilePathExist(path, otgPath)
        }

    if (candidates.isEmpty()) {
        return emptyList()
    }

    val storageRoots = getStorageRoots(this)
    val shouldShowHidden = config.shouldShowHidden
    val excludedPaths = if (config.temporarilyShowExcluded) HashSet() else config.excludedFolders
    val includedPaths = config.includedFolders
    val folderNoMediaStatuses = HashMap<String, Boolean>()
    getNoMediaFoldersSync().forEach { folder ->
        folderNoMediaStatuses["$folder/$NOMEDIA"] = true
    }

    return candidates.filter { path ->
        !isProtectedSystemPath(path, storageRoots, this)
            && path.shouldFolderBeVisible(
                excludedPaths = excludedPaths,
                includedPaths = includedPaths,
                showHidden = shouldShowHidden,
                folderNoMediaStatuses = folderNoMediaStatuses
            ) { noMediaPath, hasNoMedia ->
                folderNoMediaStatuses[noMediaPath] = hasNoMedia
            }
            // when the folder cannot be listed it is not known to be empty, so it is left out
            && (includePendingEmptyFolders || isFolderWithoutMediaFiles(path, fallback = false))
            // an unknown subtree is not taken as empty
            && hasMediaInSubfolders(path, shouldShowHidden) == false
    }
}

// returns null when the subtree cannot be read, so it is unknown whether there is media in it
fun Context.hasMediaInSubfolders(path: String, showHidden: Boolean): Boolean? {
    if (isPathOnOTG(path)) {
        return hasMediaInOTGSubfolders(path, showHidden)
    }

    if (isRPlus() && !isExternalStorageManager()) {
        return null
    }

    val root = File(path)
    return root.walkTopDown()
        .onEnter { it == root || showHidden || !it.name.startsWith('.') }
        .any { file ->
            file.isFile
                && !file.name.startsWith(".trashed-", ignoreCase = true)
                && (showHidden || !file.name.startsWith('.'))
                && file.name.isMediaFile()
        }
}

private fun Context.hasMediaInOTGSubfolders(path: String, showHidden: Boolean): Boolean? {
    val pending = getDocumentFile(path)?.let { mutableListOf(it) } ?: return null
    while (pending.isNotEmpty()) {
        val folder = pending.removeAt(pending.lastIndex)
        if (!folder.canRead()) {
            return null
        }

        for (child in folder.listFiles()) {
            val name = child.name ?: return null
            if (!showHidden && name.startsWith('.')) {
                continue
            }

            if (child.isDirectory) {
                pending.add(child)
            } else if (!name.startsWith(".trashed-", ignoreCase = true) && name.isMediaFile()) {
                return true
            }
        }
    }

    return false
}

/**
 * A folder without media files of its own is only listed as the group of its subfolders, it has no row in the database.
 * When all of those subfolders are deleted nothing keeps it in the list anymore, so the parents left in that situation
 * are saved as empty folders, the same way any other folder that was emptied stays listed.
 */
fun Context.keepEmptiedParentFolders(deletedPaths: Collection<String>) {
    if (deletedPaths.isEmpty()) {
        return
    }

    val otgPath = config.OTGPath
    val deleted = deletedPaths.mapTo(HashSet()) { it.trimEnd('/').lowercase() }
    val parents = deletedPaths
        .mapNotNull { File(it.trimEnd('/')).parent }
        .distinctBy { it.lowercase() }
        .filter { parent ->
            !deleted.contains(parent.lowercase())
                && shouldKeepFolderWithoutMedia(parent)
                && getDoesFilePathExist(parent, otgPath)
        }

    if (parents.isEmpty()) {
        return
    }

    try {
        val storageRoots = getStorageRoots(this)
        val savedPaths = directoryDB.getAll().map { it.path }
        parents.forEach { parent ->
            // folders that are already listed, or still listed through the subfolders that remain, are left as they are
            val isListed = savedPaths.any { path ->
                path.equals(parent, true)
                    || (path.startsWith("$parent/", true) && getDoesFilePathExist(path, otgPath))
            }

            if (
                isListed
                || isProtectedSystemPath(parent, storageRoots, this)
                || !isFolderWithoutMediaFiles(parent, fallback = true)
            ) {
                return@forEach
            }

            val lastModified = try {
                File(parent).lastModified()
            } catch (ignored: Exception) {
                0L
            }

            directoryDB.insert(
                Directory(
                    id = null,
                    path = parent,
                    tmb = "",
                    name = parent.getFilenameFromPath(),
                    mediaCnt = 0,
                    modified = lastModified,
                    taken = lastModified,
                    size = 0L,
                    location = getPathLocation(parent),
                    types = 0,
                    sortValue = ""
                )
            )
        }
    } catch (ignored: Exception) {
    }
}

fun Context.getPathLocation(path: String): Int {
    return when {
        isPathOnSD(path) -> LOCATION_SD
        isPathOnOTG(path) -> LOCATION_OTG
        else -> LOCATION_INTERNAL
    }
}

@SuppressLint("CheckResult")
fun Context.loadImageBase(
    path: String,
    target: MySquareImageView,
    cropThumbnails: Boolean,
    roundCorners: Int,
    signature: ObjectKey,
    skipMemoryCacheAtPaths: ArrayList<String>? = null,
    animate: Boolean = false,
    tryLoadingWithPicasso: Boolean = false,
    crossFadeDuration: Int = THUMBNAIL_FADE_DURATION_MS,
    onError: (() -> Unit)? = null
) {
    val options = RequestOptions()
        .signature(signature)
        .skipMemoryCache(skipMemoryCacheAtPaths?.contains(path) == true)
        .priority(Priority.LOW)
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .format(DecodeFormat.PREFER_ARGB_8888)

    if (cropThumbnails) {
        options.optionalTransform(CenterCrop())
        options.optionalTransform(
            WebpDrawable::class.java,
            WebpDrawableTransformation(CenterCrop())
        )
    } else {
        options.optionalTransform(FitCenter())
        options.optionalTransform(WebpDrawable::class.java, WebpDrawableTransformation(FitCenter()))
    }

    // animation is only supported without rounded corners and the file must be a GIF or WEBP.
    if (animate && roundCorners == ROUNDED_CORNERS_NONE && (path.isGif() || path.isWebP())) {
        // this is required to make glide cache aware of changes
        options.decode(Drawable::class.java)
    } else {
        options.dontAnimate()
        // don't animate is not enough for webp files, decode as bitmap forces first frame use in animated webps
        options.decode(Bitmap::class.java)
    }

    if (roundCorners != ROUNDED_CORNERS_NONE) {
        val cornerSize =
            if (roundCorners == ROUNDED_CORNERS_SMALL) org.fossify.commons.R.dimen.rounded_corner_radius_small else org.fossify.commons.R.dimen.rounded_corner_radius_big
        val cornerRadius = resources.getDimension(cornerSize).toInt()
        val roundedCornersTransform = RoundedCorners(cornerRadius)
        options.optionalTransform(MultiTransformation(CenterCrop(), roundedCornersTransform))
        options.optionalTransform(
            WebpDrawable::class.java,
            MultiTransformation(
                WebpDrawableTransformation(CenterCrop()),
                WebpDrawableTransformation(roundedCornersTransform)
            )
        )
    }

    WebpBitmapFactory.sCVE2023_4863_Workaround = true // CVE-2023-4863
    var builder = Glide.with(applicationContext)
        .load(path)
        .apply(options)
        .set(WebpDownsampler.CVE_2023_4863_WORKAROUND, true) // CVE-2023-4863
        .transition(getOptionalCrossFadeTransition(crossFadeDuration))

    builder = builder.listener(object : RequestListener<Drawable> {
        override fun onLoadFailed(
            e: GlideException?,
            model: Any?,
            targetBitmap: Target<Drawable>,
            isFirstResource: Boolean
        ): Boolean {
            if (tryLoadingWithPicasso) {
                tryLoadingWithPicasso(path, target, cropThumbnails, roundCorners, signature)
            } else {
                onError?.invoke()
            }

            return true
        }

        override fun onResourceReady(
            resource: Drawable,
            model: Any,
            targetBitmap: Target<Drawable>,
            dataSource: DataSource,
            isFirstResource: Boolean,
        ) = false
    })

    builder.into(target)
}

fun Context.loadSVG(
    path: String,
    target: MySquareImageView,
    cropThumbnails: Boolean,
    roundCorners: Int,
    signature: ObjectKey,
    crossFadeDuration: Int = THUMBNAIL_FADE_DURATION_MS,
) {
    target.scaleType = if (cropThumbnails) {
        ImageView.ScaleType.CENTER_CROP
    } else {
        ImageView.ScaleType.FIT_CENTER
    }

    val options = RequestOptions().signature(signature)
    var builder = Glide.with(applicationContext)
        .`as`(PictureDrawable::class.java)
        .listener(SvgSoftwareLayerSetter())
        .load(path)
        .apply(options)
        .transition(getOptionalCrossFadeTransition(crossFadeDuration))

    if (roundCorners != ROUNDED_CORNERS_NONE) {
        val cornerSize = when (roundCorners) {
            ROUNDED_CORNERS_SMALL -> org.fossify.commons.R.dimen.rounded_corner_radius_small
            else -> org.fossify.commons.R.dimen.rounded_corner_radius_big
        }

        val cornerRadius = resources.getDimension(cornerSize).toInt()
        builder = builder.transform(CenterCrop(), RoundedCorners(cornerRadius))
    }

    builder.into(target)
}

// intended mostly for Android 11 issues, that fail loading PNG files bigger than 10 MB
fun Context.tryLoadingWithPicasso(
    path: String,
    view: MySquareImageView,
    cropThumbnails: Boolean,
    roundCorners: Int,
    signature: ObjectKey
) {
    var pathToLoad = "file://$path"
    pathToLoad = pathToLoad.replace("%", "%25").replace("#", "%23")

    try {
        var builder = Picasso.get()
            .load(pathToLoad)
            .stableKey(signature.toString())

        builder = if (cropThumbnails) {
            builder.centerCrop().fit()
        } else {
            builder.centerInside()
        }

        if (roundCorners != ROUNDED_CORNERS_NONE) {
            val cornerSize =
                if (roundCorners == ROUNDED_CORNERS_SMALL) org.fossify.commons.R.dimen.rounded_corner_radius_small else org.fossify.commons.R.dimen.rounded_corner_radius_big
            val cornerRadius = resources.getDimension(cornerSize).toInt()
            builder = builder.transform(PicassoRoundedCornersTransformation(cornerRadius.toFloat()))
        }

        builder.into(view)
    } catch (e: Exception) {
    }
}

fun Context.getCachedDirectories(
    getVideosOnly: Boolean = false,
    getImagesOnly: Boolean = false,
    forceShowHidden: Boolean = false,
    forceShowExcluded: Boolean = false,
    respectActiveSpace: Boolean = false,
    includeEmptyFolders: Boolean = false,
    callback: (ArrayList<Directory>) -> Unit,
) {
    ensureBackgroundThread {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE)
        } catch (ignored: Exception) {
        }

        val activeSpace = if (respectActiveSpace) config.getActiveSpace() else null
        if (activeSpace != null && activeSpace.folders.isEmpty()) {
            callback(ArrayList())
            return@ensureBackgroundThread
        }

        val directories = try {
            directoryDB.getAll() as ArrayList<Directory>
        } catch (e: Exception) {
            ArrayList()
        }

        if (!config.showRecycleBinAtFolders || activeSpace != null) {
            directories.removeAll { it.isRecycleBin() }
        }
        if (activeSpace != null) {
            directories.removeAll { it.areFavorites() }
        }

        val shouldShowHidden = config.shouldShowHidden || forceShowHidden
        val excludedPaths = if (config.temporarilyShowExcluded || forceShowExcluded) {
            HashSet()
        } else {
            config.excludedFolders
        }

        val includedPaths = config.includedFolders

        val folderNoMediaStatuses = HashMap<String, Boolean>()
        val noMediaFolders = getNoMediaFoldersSync()
        noMediaFolders.forEach { folder ->
            folderNoMediaStatuses["$folder/$NOMEDIA"] = true
        }

        // one matcher for every cached folder, a new one per folder resolves all the folders of the space each time
        val spaceMatcher = activeSpace?.let { SpacePathMatcher(it) }
        var filteredDirectories = directories.filter {
            val matchesSpace = spaceMatcher == null || spaceMatcher.containsFolder(it.path)
            matchesSpace && it.path.shouldFolderBeVisible(
                excludedPaths = excludedPaths,
                includedPaths = includedPaths,
                showHidden = shouldShowHidden,
                folderNoMediaStatuses = folderNoMediaStatuses
            ) { path, hasNoMedia ->
                folderNoMediaStatuses[path] = hasNoMedia
            }
        } as ArrayList<Directory>

        val filterMedia = config.filterMedia

        // folders without media files have no media types, show the ones that were emptied, if it is wanted
        val showEmptyFolders = includeEmptyFolders && config.keepEmptyFolders && filterMedia != 0
        filteredDirectories = (when {
            getVideosOnly -> filteredDirectories.filter { it.types and TYPE_VIDEOS != 0 }
            getImagesOnly -> filteredDirectories.filter { it.types and TYPE_IMAGES != 0 }
            else -> filteredDirectories.filter {
                (showEmptyFolders
                        && it.types == 0
                        && !it.areFavorites()
                        && !it.isRecycleBin())
                        || (filterMedia and TYPE_IMAGES != 0 && it.types and TYPE_IMAGES != 0)
                        || (filterMedia and TYPE_VIDEOS != 0 && it.types and TYPE_VIDEOS != 0)
                        || (filterMedia and TYPE_GIFS != 0 && it.types and TYPE_GIFS != 0)
                        || (filterMedia and TYPE_RAWS != 0 && it.types and TYPE_RAWS != 0)
                        || (filterMedia and TYPE_SVGS != 0 && it.types and TYPE_SVGS != 0)
                        || (filterMedia and TYPE_PORTRAITS != 0 && it.types and TYPE_PORTRAITS != 0)
            }
        }) as ArrayList<Directory>

        if (shouldShowHidden) {
            val hiddenString = resources.getString(R.string.hidden)
            filteredDirectories.forEach {
                val noMediaPath = "${it.path}/$NOMEDIA"
                val hasNoMedia = if (folderNoMediaStatuses.keys.contains(noMediaPath)) {
                    folderNoMediaStatuses[noMediaPath]!!
                } else {
                    it.path.doesThisOrParentHaveNoMedia(folderNoMediaStatuses) { path, hasNoMedia ->
                        val newPath = "$path/$NOMEDIA"
                        folderNoMediaStatuses[newPath] = hasNoMedia
                    }
                }

                it.name = if (hasNoMedia && !it.path.isThisOrParentIncluded(includedPaths)) {
                    "${it.name.removeSuffix(hiddenString).trim()} $hiddenString"
                } else {
                    it.name.removeSuffix(hiddenString).trim()
                }
            }
        }

        val clone = ArrayList(filteredDirectories)
        callback(clone.distinctBy { it.path.getDistinctPath() } as ArrayList<Directory>)
        removeInvalidDBDirectories(filteredDirectories)
    }
}

fun Context.getCachedMedia(
    path: String,
    getVideosOnly: Boolean = false,
    getImagesOnly: Boolean = false,
    respectActiveSpace: Boolean = true,
    allowIncludeSubfolders: Boolean = true,
    fromCachedFolders: Boolean = false,
    callback: (ArrayList<ThumbnailItem>) -> Unit
) {
    ensureBackgroundThread {
        val mediaFetcher = MediaFetcher(this)
        val activeSpace = if (respectActiveSpace) config.getActiveSpace() else null
        val shouldShowHidden = config.shouldShowHidden
        var media = ArrayList<Medium>()
        val spaceMatcher = activeSpace?.let { SpacePathMatcher(it) }

        if (path == SPACE_FILES) {
            val spaceFiles = activeSpace?.files.orEmpty()
            if (spaceFiles.isNotEmpty()) {
                spaceFiles.chunked(900).forEach { chunk ->
                    try {
                        media.addAll(mediaDB.getMediaFromFullPaths(chunk))
                    } catch (ignored: Exception) {
                    }
                }
            }
        } else if (allowIncludeSubfolders && path.isNotEmpty() && config.getFolderIncludeSubfolders(path)) {
            media.addAll(getCachedSubfolderMedia(path, shouldShowHidden))
        } else {
            if (fromCachedFolders && path.isEmpty()) {
                media.addAll(getVisibleCachedMedia(spaceMatcher, shouldShowHidden))
            } else {
                val foldersToScan = when {
                    path.isEmpty() -> mediaFetcher.getFoldersToScan(respectActiveSpace = respectActiveSpace)
                    activeSpace == null || path == FAVORITES || path == RECYCLE_BIN -> arrayListOf(path)
                    path.isPathInSpace(activeSpace) -> arrayListOf(path)
                    else -> ArrayList()
                }

                if (path == FAVORITES) {
                    media.addAll(mediaDB.getFavorites())
                }

                if (path == RECYCLE_BIN) {
                    media.addAll(getUpdatedDeletedMedia())
                }

                if (config.filterMedia and TYPE_PORTRAITS != 0) {
                    val foldersToAdd = ArrayList<String>()
                    for (folder in foldersToScan) {
                        val allFiles = File(folder).listFiles() ?: continue
                        allFiles.filter { it.name.startsWith("img_", true) && it.isDirectory }.forEach {
                            foldersToAdd.add(it.absolutePath)
                        }
                    }
                    foldersToScan.addAll(
                        foldersToAdd.filterNot {
                            spaceMatcher != null && !spaceMatcher.containsFolder(it)
                        }
                    )
                }

                val folders = foldersToScan.distinct()
                media.addAll(getCachedFolderMedia(folders))
            }

            if (path.isEmpty() && activeSpace != null && !activeSpace.files.isNullOrEmpty()) {
                val spaceFiles = activeSpace.files.orEmpty()
                val existingPaths = media.mapTo(HashSet(media.size)) { it.path.lowercase() }
                spaceFiles.chunked(900).forEach { chunk ->
                    try {
                        mediaDB.getMediaFromFullPaths(chunk).forEach { medium ->
                            if (existingPaths.add(medium.path.lowercase())) {
                                media.add(medium)
                            }
                        }
                    } catch (ignored: Exception) {
                    }
                }
            }
        }

        if (spaceMatcher != null && path != FAVORITES && path != RECYCLE_BIN && path != SPACE_FILES) {
            media = media.filterTo(ArrayList(media.size)) { medium ->
                val parentPath = medium.parentPath.ifEmpty { medium.path.getParentPath() }
                spaceMatcher.containsMedium(medium.path, parentPath)
            }
        }

        if (!shouldShowHidden) {
            media = media.filter { !it.path.contains("/.") } as ArrayList<Medium>
        }

        val filterMedia = config.filterMedia
        media = (when {
            getVideosOnly -> media.filter { it.type == TYPE_VIDEOS }
            getImagesOnly -> media.filter { it.type == TYPE_IMAGES }
            else -> media.filter {
                (filterMedia and TYPE_IMAGES != 0 && it.type == TYPE_IMAGES)
                        || (filterMedia and TYPE_VIDEOS != 0 && it.type == TYPE_VIDEOS)
                        || (filterMedia and TYPE_GIFS != 0 && it.type == TYPE_GIFS)
                        || (filterMedia and TYPE_RAWS != 0 && it.type == TYPE_RAWS)
                        || (filterMedia and TYPE_SVGS != 0 && it.type == TYPE_SVGS)
                        || (filterMedia and TYPE_PORTRAITS != 0 && it.type == TYPE_PORTRAITS)
            }
        }) as ArrayList<Medium>

        val pathToUse = path.ifEmpty { SHOW_ALL }
        mediaFetcher.sortMedia(media, config.getFolderSorting(pathToUse))
        val grouped = mediaFetcher.groupMedia(media, pathToUse)
        callback(ArrayList(grouped))
        val otgPath = config.OTGPath

        try {
            val mediaToDelete = ArrayList<Medium>()
            // creating a new thread intentionally, do not reuse the common background thread
            Thread {
                media.filter { !getDoesFilePathExist(it.path, otgPath) }.forEach {
                    if (it.path.startsWith(recycleBinPath)) {
                        deleteDBPath(it.path)
                    } else {
                        mediaToDelete.add(it)
                    }
                }

                if (mediaToDelete.isNotEmpty()) {
                    try {
                        mediaDB.deleteMedia(*mediaToDelete.toTypedArray())

                        mediaToDelete.filter { it.isFavorite }.forEach {
                            favoritesDB.deleteFavoritePath(it.path)
                        }
                    } catch (ignored: Exception) {
                    }
                }
            }.start()
        } catch (ignored: Exception) {
        }
    }
}

// The cached grid of "Show all folders content". Discovering the folders like the full load does (MediaStore and the
// folders on disk) keeps the grid empty until it is done, so they come from the cache and are only checked here
private fun Context.getVisibleCachedMedia(spaceMatcher: SpacePathMatcher?, showHidden: Boolean): List<Medium> {
    val cachedMedia = try {
        mediaDB.getAllMedia()
    } catch (ignored: Exception) {
        return emptyList()
    }

    val showPortraits = config.filterMedia and TYPE_PORTRAITS != 0
    val otgPath = config.OTGPath
    val isVisible = folderVisibilityCheck(showHidden)

    // cache base folder checks by parentPath so folders containing both portrait and regular items are only stat'd once
    val folderState = HashMap<String, Int>()
    val folderStateRejected = 0
    val folderStateVisible = 1
    val folderStateCheckPortrait = 2
    val folderStateCheckParent = 3

    return cachedMedia.filter { medium ->
        val parentPath = medium.parentPath.ifEmpty { medium.path.getParentPath() }
        val state = folderState.getOrPut(parentPath) {
            val folder = File(parentPath)
            when {
                spaceMatcher != null && !spaceMatcher.containsFolder(parentPath) -> folderStateRejected
                // USB storage is not part of "Show all folders content"
                otgPath.isNotEmpty() && parentPath.startsWith(otgPath) -> folderStateRejected
                !folder.exists() -> folderStateRejected
                isVisible(parentPath) -> folderStateVisible
                // burst folders are hidden on their own, their photos and the portrait covers
                // also show up through the folder holding them
                showPortraits && folder.name.startsWith("img_", true) -> {
                    val parentVisible = folder.parent?.let { isVisible(it) } == true
                    when {
                        !parentVisible -> folderStateRejected
                        parentPath.isBurstFolder() -> folderStateCheckParent
                        else -> folderStateCheckPortrait
                    }
                }
                else -> folderStateRejected
            }
        }
        when (state) {
            folderStateVisible, folderStateCheckParent -> true
            folderStateCheckPortrait -> medium.isPortrait()
            else -> false
        }
    }
}

private fun Context.folderVisibilityCheck(showHidden: Boolean): (String) -> Boolean {
    val excludedPaths = if (config.temporarilyShowExcluded) HashSet() else config.excludedFolders
    val includedPaths = config.includedFolders
    val folderNoMediaStatuses = HashMap<String, Boolean>()
    if (!showHidden) {
        getNoMediaFoldersSync().forEach { folder ->
            folderNoMediaStatuses["$folder/$NOMEDIA"] = true
        }
    }

    return { folder ->
        folder.shouldFolderBeVisible(
            excludedPaths, includedPaths, showHidden, folderNoMediaStatuses
        ) { path, hasNoMedia ->
            folderNoMediaStatuses[path] = hasNoMedia
        }
    }
}

// parent_path has no index, so each query reads the whole table: ask for the folders in batches
private fun Context.getCachedFolderMedia(folders: List<String>): List<Medium> {
    if (folders.size > 1) {
        try {
            val mediaByParent = HashMap<String, MutableList<Medium>>()
            folders.map { it.toNoCaseKey() }.distinct().chunked(900).forEach { chunk ->
                mediaDB.getMediaFromPaths(chunk).forEach { medium ->
                    mediaByParent.getOrPut(medium.parentPath.toNoCaseKey()) { ArrayList() }.add(medium)
                }
            }
            return folders.flatMap { mediaByParent[it.toNoCaseKey()].orEmpty() }
        } catch (ignored: Exception) {
            // fall back to one query per folder, so a single bad read does not hide them all
        }
    }

    return folders.flatMap {
        try {
            mediaDB.getMediaFromPath(it)
        } catch (ignored: Exception) {
            emptyList()
        }
    }
}

// same folding as SQLite NOCASE, which only ignores the case of ASCII letters
private fun String.toNoCaseKey(): String {
    val chars = toCharArray()
    for (i in chars.indices) {
        if (chars[i] in 'A'..'Z') {
            chars[i] = chars[i].lowercaseChar()
        }
    }
    return String(chars)
}

private fun Context.getCachedSubfolderMedia(rootPath: String, showHidden: Boolean): List<Medium> {
    val normalizedRoot = rootPath.trimEnd('/').ifEmpty { "/" }
    val subfolderPrefix = if (normalizedRoot == "/") "/" else "$normalizedRoot/"
    val subfolderPattern = if (normalizedRoot == "/") "/%" else "${escapeSqlLike(normalizedRoot)}/%"
    val cachedMedia = try {
        mediaDB.getMediaFromPathWithSubfolders(normalizedRoot, subfolderPattern)
    } catch (ignored: Exception) {
        return emptyList()
    }

    val excludedPaths = if (config.temporarilyShowExcluded) HashSet() else config.excludedFolders
    val includedPaths = config.includedFolders
    val showPortraits = config.filterMedia and TYPE_PORTRAITS != 0
    val folderNoMediaStatuses = HashMap<String, Boolean>()
    if (!showHidden) {
        getNoMediaFoldersSync().forEach { folder ->
            folderNoMediaStatuses["$folder/$NOMEDIA"] = true
        }
    }
    val subfolderVisibilityCache = HashMap<String, Boolean>()

    return cachedMedia.filter { medium ->
        val parentPath = medium.parentPath.ifEmpty { medium.path.getParentPath() }.trimEnd('/').ifEmpty { "/" }
        when {
            parentPath.equals(normalizedRoot, ignoreCase = true) -> true
            !parentPath.startsWith(subfolderPrefix, ignoreCase = true) -> false
            else -> subfolderVisibilityCache.getOrPut(parentPath) {
                isCachedSubfolderVisible(
                    folderPath = parentPath,
                    excludedPaths = excludedPaths,
                    includedPaths = includedPaths,
                    showHidden = showHidden,
                    showPortraits = showPortraits,
                    folderNoMediaStatuses = folderNoMediaStatuses
                )
            }
        }
    }
}

private fun Context.isCachedSubfolderVisible(
    folderPath: String,
    excludedPaths: MutableSet<String>,
    includedPaths: MutableSet<String>,
    showHidden: Boolean,
    showPortraits: Boolean,
    folderNoMediaStatuses: HashMap<String, Boolean>
): Boolean {
    return when {
        !showPortraits && folderPath.isBurstFolder() -> false
        includedPaths.any { folderPath.equals(it, ignoreCase = true) } -> true
        !showHidden && folderPath.hasNoMedia(folderNoMediaStatuses) -> false
        excludedPaths.any { folderPath.equals(it, ignoreCase = true) } -> false
        folderPath.isThisOrParentIncluded(includedPaths) -> true
        folderPath.isThisOrParentExcluded(excludedPaths) -> false
        !showHidden -> !folderPath.hasParentNoMedia(folderNoMediaStatuses)
        else -> true
    }
}

private fun String.hasNoMedia(folderNoMediaStatuses: HashMap<String, Boolean>): Boolean {
    val noMediaPath = "$this/$NOMEDIA"
    folderNoMediaStatuses[noMediaPath]?.let { return it }
    val exists = (!isRPlus() || isExternalStorageManager()) && File(this, NOMEDIA).exists()
    folderNoMediaStatuses[noMediaPath] = exists
    return exists
}

private fun String.hasParentNoMedia(folderNoMediaStatuses: HashMap<String, Boolean>): Boolean {
    var curPath = this
    repeat(count { it == '/' } - 1) {
        curPath = curPath.substringBeforeLast('/')
        if (curPath.hasNoMedia(folderNoMediaStatuses)) {
            return true
        }
    }
    return false
}

internal fun String.isBurstFolder(): Boolean {
    val file = File(this)
    return file.name.startsWith("img_", true) &&
        file.isDirectory &&
        file.list()?.any { it.contains("burst", true) } == true
}

private fun escapeSqlLike(value: String): String {
    return value
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
}

fun Context.removeInvalidDBDirectories(dirs: ArrayList<Directory>? = null) {
    val dirsToCheck = dirs ?: directoryDB.getAll()
    val otgPath = config.OTGPath
    dirsToCheck.filter {
        !it.areFavorites()
                && !it.isRecycleBin()
                && !getDoesFilePathExist(it.path, otgPath)
                && it.path != config.tempFolderPath
    }.forEach {
        try {
            directoryDB.deleteDirPath(it.path)
        } catch (ignored: Exception) {
        }
    }
}

fun Context.updateDBMediaPath(oldPath: String, newPath: String) {
    val newFilename = newPath.getFilenameFromPath()
    val newParentPath = newPath.getParentPath()
    try {
        mediaDB.updateMedium(newFilename, newPath, newParentPath, oldPath)
        favoritesDB.updateFavorite(newFilename, newPath, newParentPath, oldPath)
    } catch (ignored: Exception) {
    }
}

fun Context.updateDBDirectory(directory: Directory) {
    try {
        directoryDB.updateDirectory(
            path = directory.path,
            thumbnail = directory.tmb,
            mediaCnt = directory.mediaCnt,
            lastModified = directory.modified,
            dateTaken = directory.taken,
            size = directory.size,
            mediaTypes = directory.types,
            sortValue = directory.sortValue
        )
    } catch (ignored: Exception) {
    }
}

fun Context.getOTGFolderChildren(path: String) = getDocumentFile(path)?.listFiles()

fun Context.getOTGFolderChildrenNames(path: String): MutableList<String?>? {
    return getOTGFolderChildren(path)?.map { it.name }?.toMutableList()
}

fun Context.getFavoritePaths(): ArrayList<String> {
    return try {
        favoritesDB.getValidFavoritePaths() as ArrayList<String>
    } catch (e: Exception) {
        ArrayList()
    }
}

fun getFavoriteFromPath(path: String): Favorite {
    return Favorite(null, path, path.getFilenameFromPath(), path.getParentPath())
}

fun Context.updateFavorite(path: String, isFavorite: Boolean) {
    try {
        if (isFavorite) {
            favoritesDB.insert(getFavoriteFromPath(path))
        } else {
            favoritesDB.deleteFavoritePath(path)
        }
        // the cached media is listed by this flag, keep it in step with the favorites
        mediaDB.updateFavorite(path, isFavorite)
    } catch (e: Exception) {
        toast(org.fossify.commons.R.string.unknown_error_occurred)
    }
}

// remove the "recycle_bin" from the file path prefix, replace it with real bin path /data/user...
fun Context.getUpdatedDeletedMedia(): ArrayList<Medium> {
    val media = try {
        mediaDB.getDeletedMedia() as ArrayList<Medium>
    } catch (ignored: Exception) {
        ArrayList()
    }

    media.forEach {
        it.path = File(recycleBinPath, it.path.removePrefix(RECYCLE_BIN)).toString()
    }
    return media
}

fun Context.deleteDBPath(path: String) {
    deleteMediumWithPath(path.replaceFirst(recycleBinPath, RECYCLE_BIN))
}

fun Context.deleteMediumWithPath(path: String) {
    try {
        mediaDB.deleteMediumPath(path)
    } catch (ignored: Exception) {
    }
}

fun Context.updateWidgets() {
    val widgetIDs = AppWidgetManager.getInstance(applicationContext)
        ?.getAppWidgetIds(ComponentName(applicationContext, MyWidgetProvider::class.java))
        ?: return

    if (widgetIDs.isNotEmpty()) {
        Intent(applicationContext, MyWidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, widgetIDs)
            sendBroadcast(this)
        }
    }
}

// based on https://github.com/sannies/mp4parser/blob/master/examples/src/main/java/com/google/code/mp4parser/example/PrintStructure.java
fun Context.parseFileChannel(
    path: String,
    fc: FileChannel,
    level: Int,
    start: Long,
    end: Long,
    callback: () -> Unit
) {
    val fileChannelContainers = arrayListOf("moov", "trak", "mdia", "minf", "udta", "stbl")
    try {
        var iteration = 0
        var currEnd = end
        fc.position(start)
        if (currEnd <= 0) {
            currEnd = start + fc.size()
        }

        while (currEnd - fc.position() > 8) {
            // just a check to avoid deadloop at some videos
            if (iteration++ > 50) {
                return
            }

            val begin = fc.position()
            val byteBuffer = ByteBuffer.allocate(8)
            fc.read(byteBuffer)
            byteBuffer.rewind()
            val size = IsoTypeReader.readUInt32(byteBuffer)
            val type = IsoTypeReader.read4cc(byteBuffer)
            val newEnd = begin + size

            if (type == "uuid") {
                val fis = FileInputStream(File(path))
                fis.skip(begin)

                val sb = StringBuilder()
                val buffer = ByteArray(1024)
                while (sb.length < size) {
                    val n = fis.read(buffer)
                    if (n != -1) {
                        sb.append(String(buffer, 0, n))
                    } else {
                        break
                    }
                }

                val xmlString = sb.toString().lowercase(Locale.getDefault())
                if (
                    xmlString.contains("gspherical:projectiontype>equirectangular")
                    || xmlString.contains("gspherical:projectiontype=\"equirectangular\"")
                ) {
                    callback.invoke()
                }
                return
            }

            if (fileChannelContainers.contains(type)) {
                parseFileChannel(path, fc, level + 1, begin + 8, newEnd, callback)
            }

            fc.position(newEnd)
        }
    } catch (ignored: Exception) {
    }
}

fun Context.addPathToDB(path: String) {
    ensureBackgroundThread {
        if (!getDoesFilePathExist(path)) {
            return@ensureBackgroundThread
        }

        try {
            val file = File(path)
            val fileModified = file.lastModified().takeIf { it > 0L }?.let { (it / 1000L) * 1000L }
                ?: System.currentTimeMillis()
            val fileSize = file.length()
            val existing = mediaDB.getMediaFromFullPaths(listOf(path)).firstOrNull()
            // Keep existing dates/duration when the file was not replaced in place.
            if (
                existing != null &&
                existing.size > 0L &&
                existing.size == fileSize &&
                existing.modified > 0L &&
                existing.modified / 1000L == fileModified / 1000L
            ) {
                return@ensureBackgroundThread
            }

            mediaDB.insert(createMediumFromPath(path, fileModified, fileModified))
        } catch (ignored: Exception) {
        }
    }
}

fun Context.createMediumFromPath(path: String, modified: Long, taken: Long): Medium {
    val type = when {
        path.isVideoFast() -> TYPE_VIDEOS
        path.isGif() -> TYPE_GIFS
        path.isRawFast() -> TYPE_RAWS
        path.isSvg() -> TYPE_SVGS
        path.isPortrait() -> TYPE_PORTRAITS
        else -> TYPE_IMAGES
    }

    return Medium(
        id = null,
        name = path.getFilenameFromPath(),
        path = path,
        parentPath = path.getParentPath(),
        modified = modified,
        taken = taken,
        size = File(path).length(),
        type = type,
        videoDuration = if (type == TYPE_VIDEOS) getDuration(path) ?: 0 else 0,
        isFavorite = favoritesDB.isFavorite(path),
        deletedTS = 0L,
        mediaStoreId = 0L
    )
}

fun Context.createDirectoryFromMedia(
    path: String,
    curMedia: ArrayList<Medium>,
    albumCovers: ArrayList<AlbumCover>,
    hiddenString: String,
    includedFolders: MutableSet<String>,
    getProperFileSize: Boolean,
    noMediaFolders: ArrayList<String>,
): Directory {
    val otgPath = config.OTGPath
    val grouped = MediaFetcher(this).groupMedia(curMedia, path)
    var thumbnail: String? = null

    albumCovers.forEach {
        if (it.path == path && getDoesFilePathExist(it.tmb, otgPath)) {
            thumbnail = it.tmb
        }
    }

    if (thumbnail == null) {
        val sortedMedia = grouped.filterIsInstance<Medium>()
        thumbnail = sortedMedia.firstOrNull { getDoesFilePathExist(it.path, otgPath) }?.path ?: ""
    }

    if (config.OTGPath.isNotEmpty() && thumbnail.startsWith(config.OTGPath)) {
        thumbnail = thumbnail.getOTGPublicPath(applicationContext)
    }

    val isSortingAscending = config.directorySorting.isSortingAscending()
    val defaultMedium = Medium(0, "", "", "", 0L, 0L, 0L, 0, 0, false, 0L, 0L)
    val firstItem = curMedia.firstOrNull() ?: defaultMedium
    val lastItem = curMedia.lastOrNull() ?: defaultMedium
    val dirName = checkAppendingHidden(path, hiddenString, includedFolders, noMediaFolders)
    val lastModified = if (isSortingAscending) {
        min(firstItem.modified, lastItem.modified)
    } else {
        max(firstItem.modified, lastItem.modified)
    }

    val dateTaken = if (isSortingAscending) {
        min(firstItem.taken, lastItem.taken)
    } else {
        max(firstItem.taken, lastItem.taken)
    }

    val size = if (getProperFileSize) curMedia.sumByLong { it.size } else 0L
    val mediaTypes = curMedia.getDirMediaTypes()
    val count = curMedia.size
    val sortValue = getDirectorySortingValue(curMedia, path, dirName, size, count)
    return Directory(
        id = null,
        path = path,
        tmb = thumbnail,
        name = dirName,
        mediaCnt = curMedia.size,
        modified = lastModified,
        taken = dateTaken,
        size = size,
        location = getPathLocation(path),
        types = mediaTypes,
        sortValue = sortValue
    )
}

fun Context.getDirectorySortingValue(
    media: ArrayList<Medium>,
    path: String,
    name: String,
    size: Long,
    count: Int
): String {
    val sorting = config.directorySorting
    val sorted = when {
        sorting and SORT_BY_NAME != 0 -> return name
        sorting and SORT_BY_PATH != 0 -> return path
        sorting and SORT_BY_SIZE != 0 -> return size.toString()
        sorting and SORT_BY_COUNT != 0 -> return count.toString()
        sorting and SORT_BY_DATE_MODIFIED != 0 -> media.sortedBy { it.modified }
        sorting and SORT_BY_DATE_TAKEN != 0 -> media.sortedBy { it.taken }
        else -> media
    }

    val relevantMedium = if (sorting.isSortingAscending()) {
        sorted.firstOrNull() ?: return ""
    } else {
        sorted.lastOrNull() ?: return ""
    }

    val result: Any = when {
        sorting and SORT_BY_DATE_MODIFIED != 0 -> relevantMedium.modified
        sorting and SORT_BY_DATE_TAKEN != 0 -> relevantMedium.taken
        else -> 0
    }

    return result.toString()
}

fun Context.updateDirectoryPath(path: String) {
    val mediaFetcher = MediaFetcher(applicationContext)
    val getImagesOnly = false
    val getVideosOnly = false
    val hiddenString = getString(R.string.hidden)
    val albumCovers = config.parseAlbumCovers()
    val includedFolders = config.includedFolders
    val noMediaFolders = getNoMediaFoldersSync()

    val sorting = config.getFolderSorting(path)
    val grouping = config.getFolderGrouping(path)
    val getProperDateTaken = config.directorySorting and SORT_BY_DATE_TAKEN != 0
            || sorting and SORT_BY_DATE_TAKEN != 0
            || grouping and GROUP_BY_DATE_TAKEN_DAILY != 0
            || grouping and GROUP_BY_DATE_TAKEN_MONTHLY != 0

    val getProperLastModified = config.directorySorting and SORT_BY_DATE_MODIFIED != 0
            || sorting and SORT_BY_DATE_MODIFIED != 0
            || grouping and GROUP_BY_LAST_MODIFIED_DAILY != 0
            || grouping and GROUP_BY_LAST_MODIFIED_MONTHLY != 0

    val getProperFileSize = config.directorySorting and SORT_BY_SIZE != 0

    val lastModifieds = if (getProperLastModified) {
        mediaFetcher.getFolderLastModifieds(path)
    } else {
        HashMap()
    }

    val dateTakens = mediaFetcher.getFolderDateTakens(path)
    val favoritePaths = getFavoritePaths()
    val curMedia = mediaFetcher.getFilesFrom(
        curPath = path,
        isPickImage = getImagesOnly,
        isPickVideo = getVideosOnly,
        getProperDateTaken = getProperDateTaken,
        getProperLastModified = getProperLastModified,
        getProperFileSize = getProperFileSize || sorting and SORT_BY_SIZE != 0,
        favoritePaths = favoritePaths,
        getVideoDurations = false,
        lastModifieds = lastModifieds,
        dateTakens = dateTakens,
        android11Files = null
    )
    val directory = createDirectoryFromMedia(
        path = path,
        curMedia = curMedia,
        albumCovers = albumCovers,
        hiddenString = hiddenString,
        includedFolders = includedFolders,
        getProperFileSize = getProperFileSize,
        noMediaFolders = noMediaFolders
    )
    updateDBDirectory(directory)
}

fun Context.getFileDateTaken(path: String): Long {
    val projection = arrayOf(
        Images.Media.DATE_TAKEN
    )

    val uri = Files.getContentUri("external")
    val selection = "${Images.Media.DATA} = ?"
    val selectionArgs = arrayOf(path)

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getLongValue(Images.Media.DATE_TAKEN)
            }
        }
    } catch (ignored: Exception) {
    }

    return 0L
}

@Suppress("DEPRECATION")
fun Context.getCompressionFormatFromUri(uri: Uri, quality: Int): CompressFormat {
    val type = getMimeTypeFromUri(uri)
    return when {
        type.equals("image/png", true) -> CompressFormat.PNG
        type.equals("image/webp", true) -> if (isRPlus()) {
            // Same behavior as the deprecated WEBP: lossless at quality 100, lossy otherwise.
            if (quality == 100) CompressFormat.WEBP_LOSSLESS else CompressFormat.WEBP_LOSSY
        } else {
            CompressFormat.WEBP
        }

        else -> CompressFormat.JPEG
    }
}

fun Context.resolveUriScheme(
    uri: Uri,
    onPath: (String) -> Unit,
    onContentUri: (Uri) -> Unit,
    onUnknown: () -> Unit = { toast(R.string.unknown_file_location) }
) {
    when (uri.scheme) {
        "file" -> onPath(uri.path!!)
        "content" -> onContentUri(uri)
        else -> onUnknown()
    }
}

fun Context.isExistingSpaceId(spaceId: String): Boolean {
    return spaceId.isEmpty() || config.getSpaces().any { it.id == spaceId }
}

fun Context.isValidGalleryDirectoryPath(path: String): Boolean {
    if (isPathOnOTG(path)) {
        return getDoesFilePathExist(path, config.OTGPath)
    }
    val dir = File(path)
    return dir.exists() && dir.isDirectory
}

fun Context.isDirectoryValidForSpace(path: String, space: Space?): Boolean {
    if (path.isEmpty()) {
        return false
    }
    val isValidSpecial = when (path) {
        RECYCLE_BIN -> config.useRecycleBin
        FAVORITES -> space == null
        else -> false
    }
    val matchesSpace = space == null ||
        path == RECYCLE_BIN ||
        (path != FAVORITES && path.isPathInSpace(space))
    return matchesSpace && (isValidSpecial || isValidGalleryDirectoryPath(path))
}

fun Context.validateSubfoldersForSpace(
    savedSubfolders: List<String>,
    space: Space?
): ArrayList<String> {
    if (!config.getSpaceGroupDirectSubfolders(space)) {
        return arrayListOf("")
    }

    val validSubfolders = arrayListOf("")
    for (path in savedSubfolders.filter { it.isNotEmpty() }) {
        val matchesSpace = space == null || path.isPathInSpace(space)
        if (!matchesSpace || !isValidGalleryDirectoryPath(path)) {
            break
        }
        validSubfolders.add(path)
    }
    return validSubfolders
}
