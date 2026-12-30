package org.fossify.gallery.helpers

import android.content.Context
import android.content.res.Configuration
import android.os.Environment
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.helpers.BaseConfig
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.PROTECTED_FOLDER_HASH
import org.fossify.commons.helpers.PROTECTED_FOLDER_TYPE
import org.fossify.commons.helpers.PROTECTION_NONE
import org.fossify.commons.helpers.PROTECTION_PATTERN
import org.fossify.commons.helpers.SORT_BY_DATE_MODIFIED
import org.fossify.commons.helpers.SORT_DESCENDING
import org.fossify.commons.helpers.SORT_FOLDER_PREFIX
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.gallery.R
import org.fossify.gallery.extensions.compactSpaceFolders
import org.fossify.gallery.extensions.getDistinctPath
import org.fossify.gallery.extensions.isFileInSpace
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.AlbumCover
import org.fossify.gallery.models.ScrollPositionState
import org.fossify.gallery.models.Space
import org.fossify.gallery.models.SpaceBrowsingState
import java.util.Locale
import java.util.UUID

class Config(context: Context) : BaseConfig(context) {
    companion object {
        fun newInstance(context: Context) = Config(context)

        // Config is instantiated on every `context.config` access, so the lock has to be process-wide
        @PublishedApi
        internal val spacesLock = Any()

        /**
         * Runs a complete read-modify-write of the Spaces under one shared lock. Writers must read
         * the latest state inside the block and save before leaving it. The lock is reentrant.
         */
        inline fun <T> withSpacesLock(block: () -> T): T = synchronized(spacesLock, block)

        // Compacting resolves every folder against the file system, and the Spaces are read many times while switching
        // between them. Only the compacted paths are kept, keyed by the exact saved JSON, so any change discards them
        @Volatile
        private var compactedFoldersCache: Pair<String, List<List<String>>>? = null
    }

    var directorySorting: Int
        get(): Int = prefs.getInt(DIRECTORY_SORT_ORDER, SORT_BY_DATE_MODIFIED or SORT_DESCENDING)
        set(order) = prefs.edit().putInt(DIRECTORY_SORT_ORDER, order).apply()

    fun saveFolderGrouping(path: String, value: Int) {
        if (path.isEmpty()) {
            groupBy = value
        } else {
            prefs.edit().putInt(GROUP_FOLDER_PREFIX + path.lowercase(Locale.getDefault()), value).apply()
        }
    }

    fun getFolderGrouping(path: String): Int {
        var groupBy = prefs.getInt(GROUP_FOLDER_PREFIX + path.lowercase(Locale.getDefault()), groupBy)
        if (path != SHOW_ALL && groupBy and GROUP_BY_FOLDER != 0) {
            groupBy -= GROUP_BY_FOLDER + 1
        }
        return groupBy
    }

    fun removeFolderGrouping(path: String) {
        prefs.edit().remove(GROUP_FOLDER_PREFIX + path.lowercase(Locale.getDefault())).apply()
    }

    fun hasCustomGrouping(path: String) = prefs.contains(GROUP_FOLDER_PREFIX + path.lowercase(Locale.getDefault()))

    fun saveFolderViewType(path: String, value: Int) {
        if (path.isEmpty()) {
            viewTypeFiles = value
        } else {
            prefs.edit().putInt(VIEW_TYPE_PREFIX + path.lowercase(Locale.getDefault()), value).apply()
        }
    }

    fun getFolderViewType(path: String) = prefs.getInt(VIEW_TYPE_PREFIX + path.lowercase(Locale.getDefault()), viewTypeFiles)

    fun removeFolderViewType(path: String) {
        prefs.edit().remove(VIEW_TYPE_PREFIX + path.lowercase(Locale.getDefault())).apply()
    }

    fun hasCustomViewType(path: String) = prefs.contains(VIEW_TYPE_PREFIX + path.lowercase(Locale.getDefault()))

    fun saveFolderIncludeSubfolders(path: String, include: Boolean) {
        if (path.isNotEmpty() && path != SHOW_ALL && path != FAVORITES && path != RECYCLE_BIN) {
            val key = INCLUDE_SUBFOLDERS_PREFIX + path.lowercase(Locale.getDefault())
            if (include) {
                prefs.edit().putBoolean(key, true).apply()
            } else {
                prefs.edit().remove(key).apply()
            }
        }
    }

    fun getFolderIncludeSubfolders(path: String): Boolean {
        return path.isNotEmpty() && path != SHOW_ALL && path != FAVORITES && path != RECYCLE_BIN &&
            prefs.getBoolean(INCLUDE_SUBFOLDERS_PREFIX + path.lowercase(Locale.getDefault()), false)
    }

    var wasHideFolderTooltipShown: Boolean
        get() = prefs.getBoolean(HIDE_FOLDER_TOOLTIP_SHOWN, false)
        set(wasShown) = prefs.edit().putBoolean(HIDE_FOLDER_TOOLTIP_SHOWN, wasShown).apply()

    var shouldShowHidden = showHiddenMedia || temporarilyShowHidden

    var showHiddenMedia: Boolean
        get() = prefs.getBoolean(SHOW_HIDDEN_MEDIA, false)
        set(showHiddenFolders) = prefs.edit().putBoolean(SHOW_HIDDEN_MEDIA, showHiddenFolders).apply()

    var temporarilyShowHidden: Boolean
        get() = prefs.getBoolean(TEMPORARILY_SHOW_HIDDEN, false)
        set(temporarilyShowHidden) = prefs.edit().putBoolean(TEMPORARILY_SHOW_HIDDEN, temporarilyShowHidden).apply()

    var temporarilyShowExcluded: Boolean
        get() = prefs.getBoolean(TEMPORARILY_SHOW_EXCLUDED, false)
        set(temporarilyShowExcluded) = prefs.edit().putBoolean(TEMPORARILY_SHOW_EXCLUDED, temporarilyShowExcluded).apply()

    var isThirdPartyIntent: Boolean
        get() = prefs.getBoolean(IS_THIRD_PARTY_INTENT, false)
        set(isThirdPartyIntent) = prefs.edit().putBoolean(IS_THIRD_PARTY_INTENT, isThirdPartyIntent).apply()

    var pinnedFolders: Set<String>
        get() = prefs.getStringSet(PINNED_FOLDERS, HashSet<String>())!!
        set(pinnedFolders) = prefs.edit().putStringSet(PINNED_FOLDERS, pinnedFolders).apply()

    // "Show all folders content" of the home space, every other space keeps its own value in its Space entry
    var homeShowAll: Boolean
        get() = prefs.getBoolean(SHOW_ALL, false)
        set(homeShowAll) = prefs.edit().putBoolean(SHOW_ALL, homeShowAll).apply()

    // "Show all folders content" of the active space
    var showAll: Boolean
        get() = getSpaceShowAll()
        set(showAll) = saveSpaceShowAll(getActiveSpace()?.id.orEmpty(), showAll)

    fun getSpaceShowAll(space: Space? = getActiveSpace()): Boolean {
        return space?.showAll ?: homeShowAll
    }

    fun getSpaceShowAll(spaceId: String): Boolean {
        if (spaceId.isEmpty()) {
            return homeShowAll
        }
        return getSpaces().firstOrNull { it.id == spaceId }?.showAll ?: homeShowAll
    }

    fun saveSpaceShowAll(spaceId: String, showAll: Boolean) {
        withSpacesLock {
            if (spaceId.isEmpty()) {
                homeShowAll = showAll
                return
            }

            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (index != -1 && spaces[index].showAll != showAll) {
                spaces[index] = spaces[index].copy(showAll = showAll)
                saveSpaces(spaces)
            }
        }
    }

    // the old folder lock is gone, this is only read to tell the user once which folders had it
    fun getLegacyLockedFolders(): List<String> = prefs.all
        .filter { it.key.startsWith(PROTECTED_FOLDER_TYPE) && it.value != PROTECTION_NONE }
        .map { it.key.removePrefix(PROTECTED_FOLDER_TYPE) }
        .sorted()

    fun removeLegacyFolderLocks() {
        val keys = prefs.all.keys.filter {
            it.startsWith(PROTECTED_FOLDER_HASH) || it.startsWith(PROTECTED_FOLDER_TYPE)
        }
        prefs.edit { keys.forEach { remove(it) } }
    }

    fun removeLegacyFolderLocks(folders: List<String>) {
        prefs.edit {
            folders.forEach {
                remove(PROTECTED_FOLDER_HASH + it)
                remove(PROTECTED_FOLDER_TYPE + it)
            }
        }
    }

    fun removeAlbumCoversShowing(path: String) {
        val covers = parseAlbumCovers()
        if (covers.removeAll { it.tmb.equals(path, ignoreCase = true) }) {
            albumCovers = Gson().toJson(covers)
        }
    }

    /** Forgets every setting that names a path for which [matches] is true. */
    fun removePathTraces(matches: (String) -> Boolean) {
        removePerPathSettings(matches)
        removePathLists(matches)
        removeRememberedPaths(matches)
        removeBrowsingStatesIn(matches)
    }

    // these keys end with the path, lowercased, which [matches] does not care about
    private fun removePerPathSettings(matches: (String) -> Boolean) {
        val prefixes = listOf(
            SORT_FOLDER_PREFIX,
            GROUP_FOLDER_PREFIX,
            VIEW_TYPE_PREFIX,
            INCLUDE_SUBFOLDERS_PREFIX,
            LAST_VIDEO_POSITION_PREFIX
        )
        val keys = prefs.all.keys.filter { key ->
            prefixes.any { key.startsWith(it) && matches(key.removePrefix(it)) }
        }
        prefs.edit { keys.forEach { remove(it) } }
    }

    private fun removePathLists(matches: (String) -> Boolean) {
        removePinnedFolders(pinnedFolders.filter(matches).toSet())
        includedFolders = includedFolders.filterNot(matches).toHashSet()
        excludedFolders = excludedFolders.filterNot(matches).toHashSet()
        removeAppCreatedFolders(appCreatedFolders.filter(matches))
        everShownFolders = everShownFolders.filterNot(matches).toHashSet()

        val order = customFoldersOrder
        if (order.isNotEmpty()) {
            customFoldersOrder = order.split("|||").filterNot(matches).joinToString("|||")
        }

        val covers = parseAlbumCovers()
        if (covers.removeAll { matches(it.path) || matches(it.tmb) }) {
            albumCovers = Gson().toJson(covers)
        }
    }

    private fun removeRememberedPaths(matches: (String) -> Boolean) {
        if (matches(defaultFolder)) {
            defaultFolder = ""
        }
        if (matches(tempFolderPath)) {
            tempFolderPath = ""
        }
        if (matches(lastFilepickerPath)) {
            lastFilepickerPath = ""
        }
        if (matches(lastCopyPath)) {
            lastCopyPath = ""
        }
        if (matches(lastExportedFavoritesFolder)) {
            lastExportedFavoritesFolder = ""
        }
        if (matches(lastExportedSettingsFolder)) {
            lastExportedSettingsFolder = ""
        }
    }

    private fun removeBrowsingStatesIn(matches: (String) -> Boolean) {
        if (matches(lastOpenedDirectory) || getLastOpenedSubfolders().any(matches)) {
            clearLastDirectoryState()
        }
        getSpaceBrowsingStates()
            .filterValues { matches(it.openedDirectory) || it.openedSubfolders.any(matches) }
            .keys
            .forEach(::removeSpaceBrowsingState)
    }

    fun addPinnedFolders(paths: Set<String>) {
        val currPinnedFolders = HashSet<String>(pinnedFolders)
        currPinnedFolders.addAll(paths)
        pinnedFolders = currPinnedFolders.filter { it.isNotEmpty() }.toHashSet()
        if (paths.contains(RECYCLE_BIN)) {
            showRecycleBinLast = false
        }
    }

    fun removePinnedFolders(paths: Set<String>) {
        val currPinnedFolders = HashSet<String>(pinnedFolders)
        currPinnedFolders.removeAll(paths)
        pinnedFolders = currPinnedFolders
    }

    fun addExcludedFolder(path: String) {
        addExcludedFolders(setOf(path))
    }

    fun addExcludedFolders(paths: Set<String>) {
        val currExcludedFolders = HashSet<String>(excludedFolders)
        currExcludedFolders.addAll(paths)
        excludedFolders = currExcludedFolders.filter { it.isNotEmpty() }.toHashSet()
    }

    fun removeExcludedFolder(path: String) {
        val currExcludedFolders = HashSet<String>(excludedFolders)
        currExcludedFolders.remove(path)
        excludedFolders = currExcludedFolders
    }

    var excludedFolders: MutableSet<String>
        get() = prefs.getStringSet(EXCLUDED_FOLDERS, HashSet())!!
        set(excludedFolders) = prefs.edit().remove(EXCLUDED_FOLDERS).putStringSet(EXCLUDED_FOLDERS, excludedFolders).apply()

    var isExcludedPasswordProtectionOn: Boolean
        get() = prefs.getBoolean(EXCLUDED_PASSWORD_PROTECTION, false)
        set(isExcludedPasswordProtectionOn) = prefs.edit().putBoolean(EXCLUDED_PASSWORD_PROTECTION, isExcludedPasswordProtectionOn).apply()

    var excludedPasswordHash: String
        get() = prefs.getString(EXCLUDED_PASSWORD_HASH, "")!!
        set(excludedPasswordHash) = prefs.edit().putString(EXCLUDED_PASSWORD_HASH, excludedPasswordHash).apply()

    var excludedProtectionType: Int
        get() = prefs.getInt(EXCLUDED_PROTECTION_TYPE, PROTECTION_PATTERN)
        set(excludedProtectionType) = prefs.edit().putInt(EXCLUDED_PROTECTION_TYPE, excludedProtectionType).apply()

    fun addIncludedFolder(path: String) {
        val currIncludedFolders = HashSet<String>(includedFolders)
        currIncludedFolders.add(path)
        includedFolders = currIncludedFolders
    }

    fun addIncludedFolders(paths: Set<String>) {
        val currIncludedFolders = HashSet<String>(includedFolders)
        currIncludedFolders.addAll(paths)
        includedFolders = currIncludedFolders.filter { it.isNotEmpty() }.toHashSet()
    }

    fun removeIncludedFolder(path: String) {
        val currIncludedFolders = HashSet<String>(includedFolders)
        currIncludedFolders.remove(path)
        includedFolders = currIncludedFolders
    }

    var includedFolders: MutableSet<String>
        get() = prefs.getStringSet(INCLUDED_FOLDERS, HashSet<String>())!!
        set(includedFolders) = prefs.edit().remove(INCLUDED_FOLDERS).putStringSet(INCLUDED_FOLDERS, includedFolders).apply()

    var autoplayVideos: Boolean
        get() = prefs.getBoolean(AUTOPLAY_VIDEOS, false)
        set(autoplayVideos) = prefs.edit().putBoolean(AUTOPLAY_VIDEOS, autoplayVideos).apply()

    var animateGifs: Boolean
        get() = prefs.getBoolean(ANIMATE_GIFS, false)
        set(animateGifs) = prefs.edit().putBoolean(ANIMATE_GIFS, animateGifs).apply()

    var maxBrightness: Boolean
        get() = prefs.getBoolean(MAX_BRIGHTNESS, false)
        set(maxBrightness) = prefs.edit().putBoolean(MAX_BRIGHTNESS, maxBrightness).apply()

    var ultraHdrRendering: Boolean
        get() = prefs.getBoolean(ULTRA_HDR_RENDERING, true)
        set(ultraHdrRendering) = prefs.edit().putBoolean(ULTRA_HDR_RENDERING, ultraHdrRendering).apply()

    var playbackSpeed: Float
        get() = prefs.getFloat(PLAYBACK_SPEED, 1f)
        set(playbackSpeed) = prefs.edit().putFloat(PLAYBACK_SPEED, playbackSpeed).apply()

    var playbackSpeedProgress: Int
        get() = prefs.getInt(PLAYBACK_SPEED_PROGRESS, -1)
        set(playbackSpeedProgress) = prefs.edit().putInt(PLAYBACK_SPEED_PROGRESS, playbackSpeedProgress).apply()

    var cropThumbnails: Boolean
        get() = prefs.getBoolean(CROP_THUMBNAILS, true)
        set(cropThumbnails) = prefs.edit().putBoolean(CROP_THUMBNAILS, cropThumbnails).apply()

    var showThumbnailVideoDuration: Boolean
        get() = prefs.getBoolean(SHOW_THUMBNAIL_VIDEO_DURATION, true)
        set(showThumbnailVideoDuration) = prefs.edit().putBoolean(SHOW_THUMBNAIL_VIDEO_DURATION, showThumbnailVideoDuration).apply()

    var showThumbnailFileTypes: Boolean
        get() = prefs.getBoolean(SHOW_THUMBNAIL_FILE_TYPES, true)
        set(showThumbnailFileTypes) = prefs.edit().putBoolean(SHOW_THUMBNAIL_FILE_TYPES, showThumbnailFileTypes).apply()

    var markFavoriteItems: Boolean
        get() = prefs.getBoolean(MARK_FAVORITE_ITEMS, true)
        set(markFavoriteItems) = prefs.edit().putBoolean(MARK_FAVORITE_ITEMS, markFavoriteItems).apply()

    var screenRotation: Int
        get() = prefs.getInt(SCREEN_ROTATION, ROTATE_BY_SYSTEM_SETTING)
        set(screenRotation) = prefs.edit().putInt(SCREEN_ROTATION, screenRotation).apply()

    var fileLoadingPriority: Int
        get() = prefs.getInt(FILE_LOADING_PRIORITY, PRIORITY_SPEED)
        set(fileLoadingPriority) = prefs.edit().putInt(FILE_LOADING_PRIORITY, fileLoadingPriority).apply()

    var loopVideos: Boolean
        get() = prefs.getBoolean(LOOP_VIDEOS, false)
        set(loop) = prefs.edit().putBoolean(LOOP_VIDEOS, loop).apply()

    var muteVideos: Boolean
        get() = prefs.getBoolean(MUTE_VIDEOS, false)
        set(muteVideos) = prefs.edit().putBoolean(MUTE_VIDEOS, muteVideos).apply()

    var gestureVideoPlayer: Boolean
        get() = prefs.getBoolean(GESTURE_VIDEO_PLAYER, false)
        set(gestureVideoPlayer) = prefs.edit().putBoolean(GESTURE_VIDEO_PLAYER, gestureVideoPlayer)
            .apply()

    var videoPlayerType: Int
        get() = prefs.getInt(VIDEO_PLAYER_TYPE, if (appRunCount <= 1) VIDEO_PLAYER_APP else VIDEO_PLAYER_SYSTEM)
        set(videoPlayerType) = prefs.edit().putInt(VIDEO_PLAYER_TYPE, videoPlayerType).apply()

    var displayFileNames: Boolean
        get() = prefs.getBoolean(DISPLAY_FILE_NAMES, false)
        set(display) = prefs.edit().putBoolean(DISPLAY_FILE_NAMES, display).apply()

    var blackBackground: Boolean
        get() = prefs.getBoolean(BLACK_BACKGROUND, true)
        set(blackBackground) = prefs.edit().putBoolean(BLACK_BACKGROUND, blackBackground).apply()

    var filterMedia: Int
        get() = prefs.getInt(FILTER_MEDIA, getDefaultFileFilter())
        set(filterMedia) = prefs.edit().putInt(FILTER_MEDIA, filterMedia).apply()

    var dirColumnCnt: Int
        get() = prefs.getInt(getDirectoryColumnsField(), getDefaultDirectoryColumnCount())
        set(dirColumnCnt) = prefs.edit().putInt(getDirectoryColumnsField(), dirColumnCnt).apply()

    var defaultFolder: String
        get() = prefs.getString(DEFAULT_FOLDER, "")!!
        set(defaultFolder) = prefs.edit().putString(DEFAULT_FOLDER, defaultFolder).apply()

    var allowInstantChange: Boolean
        get() = prefs.getBoolean(ALLOW_INSTANT_CHANGE, false)
        set(allowInstantChange) = prefs.edit().putBoolean(ALLOW_INSTANT_CHANGE, allowInstantChange).apply()

    private fun getDirectoryColumnsField(): String {
        val isPortrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        return if (isPortrait) {
            if (scrollHorizontally) {
                DIR_HORIZONTAL_COLUMN_CNT
            } else {
                DIR_COLUMN_CNT
            }
        } else {
            if (scrollHorizontally) {
                DIR_LANDSCAPE_HORIZONTAL_COLUMN_CNT
            } else {
                DIR_LANDSCAPE_COLUMN_CNT
            }
        }
    }

    private fun getDefaultDirectoryColumnCount() = context.resources.getInteger(
        if (scrollHorizontally) {
            R.integer.directory_columns_horizontal_scroll
        } else {
            R.integer.directory_columns_vertical_scroll
        }
    )

    var mediaColumnCnt: Int
        get() = prefs.getInt(getMediaColumnsField(), getDefaultMediaColumnCount())
        set(mediaColumnCnt) = prefs.edit().putInt(getMediaColumnsField(), mediaColumnCnt).apply()

    private fun getMediaColumnsField(): String {
        val isPortrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        return if (isPortrait) {
            if (scrollHorizontally) {
                MEDIA_HORIZONTAL_COLUMN_CNT
            } else {
                MEDIA_COLUMN_CNT
            }
        } else {
            if (scrollHorizontally) {
                MEDIA_LANDSCAPE_HORIZONTAL_COLUMN_CNT
            } else {
                MEDIA_LANDSCAPE_COLUMN_CNT
            }
        }
    }

    private fun getDefaultMediaColumnCount() = context.resources.getInteger(
        if (scrollHorizontally) {
            R.integer.media_columns_horizontal_scroll
        } else {
            R.integer.media_columns_vertical_scroll
        }
    )

    var albumCovers: String
        get() = prefs.getString(ALBUM_COVERS, "")!!
        set(albumCovers) = prefs.edit().putString(ALBUM_COVERS, albumCovers).apply()

    fun parseAlbumCovers(): ArrayList<AlbumCover> {
        val listType = object : TypeToken<List<AlbumCover>>() {}.type
        return Gson().fromJson<ArrayList<AlbumCover>>(albumCovers, listType) ?: ArrayList(1)
    }

    var hideSystemUI: Boolean
        get() = prefs.getBoolean(HIDE_SYSTEM_UI, false)
        set(hideSystemUI) = prefs.edit().putBoolean(HIDE_SYSTEM_UI, hideSystemUI).apply()

    var deleteEmptyFolders: Boolean
        get() = prefs.getBoolean(DELETE_EMPTY_FOLDERS, false)
        set(deleteEmptyFolders) = prefs.edit().putBoolean(DELETE_EMPTY_FOLDERS, deleteEmptyFolders).apply()

    // keep showing the folders that were already shown by the app, even when they run out of media files
    var keepEmptyFolders: Boolean
        get() = prefs.getBoolean(KEEP_EMPTY_FOLDERS, true)
        set(keepEmptyFolders) = prefs.edit().putBoolean(KEEP_EMPTY_FOLDERS, keepEmptyFolders).apply()

    // delete the folders created from the app, if they are still empty when leaving the app
    var deleteNewEmptyFoldersOnExit: Boolean
        get() = prefs.getBoolean(DELETE_NEW_EMPTY_FOLDERS_ON_EXIT, false)
        set(deleteNewEmptyFoldersOnExit) = prefs.edit().putBoolean(DELETE_NEW_EMPTY_FOLDERS_ON_EXIT, deleteNewEmptyFoldersOnExit).apply()

    // folders created from the app which did not receive any media yet, they are always shown
    var appCreatedFolders: Set<String>
        get() = prefs.getStringSet(APP_CREATED_FOLDERS, HashSet())!!
        set(appCreatedFolders) = prefs.edit().putStringSet(APP_CREATED_FOLDERS, appCreatedFolders).apply()

    fun addAppCreatedFolder(path: String) {
        appCreatedFolders = HashSet(appCreatedFolders).apply { add(path) }
    }

    fun removeAppCreatedFolders(paths: Collection<String>) {
        val current = HashSet(appCreatedFolders)
        if (current.removeAll(paths.toSet())) {
            appCreatedFolders = current
        }
    }

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEEP_SCREEN_ON, true)
        set(keepScreenOn) = prefs.edit().putBoolean(KEEP_SCREEN_ON, keepScreenOn).apply()

    var allowPhotoGestures: Boolean
        get() = prefs.getBoolean(ALLOW_PHOTO_GESTURES, false)
        set(allowPhotoGestures) = prefs.edit().putBoolean(ALLOW_PHOTO_GESTURES, allowPhotoGestures).apply()

    var allowVideoGestures: Boolean
        get() = prefs.getBoolean(ALLOW_VIDEO_GESTURES, true)
        set(allowVideoGestures) = prefs.edit().putBoolean(ALLOW_VIDEO_GESTURES, allowVideoGestures).apply()

    var slideshowInterval: Int
        get() = prefs.getInt(SLIDESHOW_INTERVAL, SLIDESHOW_DEFAULT_INTERVAL)
        set(slideshowInterval) = prefs.edit().putInt(SLIDESHOW_INTERVAL, slideshowInterval).apply()

    var slideshowIncludeVideos: Boolean
        get() = prefs.getBoolean(SLIDESHOW_INCLUDE_VIDEOS, false)
        set(slideshowIncludeVideos) = prefs.edit().putBoolean(SLIDESHOW_INCLUDE_VIDEOS, slideshowIncludeVideos).apply()

    var slideshowIncludeGIFs: Boolean
        get() = prefs.getBoolean(SLIDESHOW_INCLUDE_GIFS, false)
        set(slideshowIncludeGIFs) = prefs.edit().putBoolean(SLIDESHOW_INCLUDE_GIFS, slideshowIncludeGIFs).apply()

    var slideshowRandomOrder: Boolean
        get() = prefs.getBoolean(SLIDESHOW_RANDOM_ORDER, false)
        set(slideshowRandomOrder) = prefs.edit().putBoolean(SLIDESHOW_RANDOM_ORDER, slideshowRandomOrder).apply()

    var slideshowMoveBackwards: Boolean
        get() = prefs.getBoolean(SLIDESHOW_MOVE_BACKWARDS, false)
        set(slideshowMoveBackwards) = prefs.edit().putBoolean(SLIDESHOW_MOVE_BACKWARDS, slideshowMoveBackwards).apply()

    var slideshowAnimation: Int
        get() = prefs.getInt(SLIDESHOW_ANIMATION, SLIDESHOW_ANIMATION_SLIDE)
        set(slideshowAnimation) = prefs.edit().putInt(SLIDESHOW_ANIMATION, slideshowAnimation).apply()

    var loopSlideshow: Boolean
        get() = prefs.getBoolean(SLIDESHOW_LOOP, false)
        set(loopSlideshow) = prefs.edit().putBoolean(SLIDESHOW_LOOP, loopSlideshow).apply()

    var tempFolderPath: String
        get() = prefs.getString(TEMP_FOLDER_PATH, "")!!
        set(tempFolderPath) = prefs.edit().putString(TEMP_FOLDER_PATH, tempFolderPath).apply()

    var viewTypeFolders: Int
        get() = prefs.getInt(VIEW_TYPE_FOLDERS, VIEW_TYPE_GRID)
        set(viewTypeFolders) = prefs.edit().putInt(VIEW_TYPE_FOLDERS, viewTypeFolders).apply()

    var viewTypeFiles: Int
        get() = prefs.getInt(VIEW_TYPE_FILES, VIEW_TYPE_GRID)
        set(viewTypeFiles) = prefs.edit().putInt(VIEW_TYPE_FILES, viewTypeFiles).apply()

    var showExtendedDetails: Boolean
        get() = prefs.getBoolean(SHOW_EXTENDED_DETAILS, false)
        set(showExtendedDetails) = prefs.edit().putBoolean(SHOW_EXTENDED_DETAILS, showExtendedDetails).apply()

    var hideExtendedDetails: Boolean
        get() = prefs.getBoolean(HIDE_EXTENDED_DETAILS, true)
        set(hideExtendedDetails) = prefs.edit().putBoolean(HIDE_EXTENDED_DETAILS, hideExtendedDetails).apply()

    var extendedDetails: Int
        get() = prefs.getInt(EXTENDED_DETAILS, EXT_RESOLUTION or EXT_LAST_MODIFIED or EXT_EXIF_PROPERTIES)
        set(extendedDetails) = prefs.edit().putInt(EXTENDED_DETAILS, extendedDetails).apply()

    var wasNewAppShown: Boolean
        get() = prefs.getBoolean(WAS_NEW_APP_SHOWN, false)
        set(wasNewAppShown) = prefs.edit().putBoolean(WAS_NEW_APP_SHOWN, wasNewAppShown).apply()

    var lastFilepickerPath: String
        get() = prefs.getString(LAST_FILEPICKER_PATH, "")!!
        set(lastFilepickerPath) = prefs.edit().putString(LAST_FILEPICKER_PATH, lastFilepickerPath).apply()

    var tempSkipDeleteConfirmation: Boolean
        get() = prefs.getBoolean(TEMP_SKIP_DELETE_CONFIRMATION, false)
        set(tempSkipDeleteConfirmation) = prefs.edit().putBoolean(TEMP_SKIP_DELETE_CONFIRMATION, tempSkipDeleteConfirmation).apply()

    var tempSkipRecycleBin: Boolean
        get() = prefs.getBoolean(TEMP_SKIP_RECYCLE_BIN, false)
        set(tempSkipRecycleBin) = prefs.edit().putBoolean(TEMP_SKIP_RECYCLE_BIN, tempSkipRecycleBin).apply()

    var wereFavoritesPinned: Boolean
        get() = prefs.getBoolean(WERE_FAVORITES_PINNED, false)
        set(wereFavoritesPinned) = prefs.edit().putBoolean(WERE_FAVORITES_PINNED, wereFavoritesPinned).apply()

    var wasRecycleBinPinned: Boolean
        get() = prefs.getBoolean(WAS_RECYCLE_BIN_PINNED, false)
        set(wasRecycleBinPinned) = prefs.edit().putBoolean(WAS_RECYCLE_BIN_PINNED, wasRecycleBinPinned).apply()

    var wasSVGShowingHandled: Boolean
        get() = prefs.getBoolean(WAS_SVG_SHOWING_HANDLED, false)
        set(wasSVGShowingHandled) = prefs.edit().putBoolean(WAS_SVG_SHOWING_HANDLED, wasSVGShowingHandled).apply()

    var groupBy: Int
        get() = prefs.getInt(GROUP_BY, GROUP_BY_NONE)
        set(groupBy) = prefs.edit().putInt(GROUP_BY, groupBy).apply()

    var useRecycleBin: Boolean
        get() = prefs.getBoolean(USE_RECYCLE_BIN, true)
        set(useRecycleBin) = prefs.edit().putBoolean(USE_RECYCLE_BIN, useRecycleBin).apply()

    var bottomActions: Boolean
        get() = prefs.getBoolean(BOTTOM_ACTIONS, true)
        set(bottomActions) = prefs.edit().putBoolean(BOTTOM_ACTIONS, bottomActions).apply()

    fun removeLastVideoPosition(path: String) {
        prefs.edit().remove("$LAST_VIDEO_POSITION_PREFIX${path.lowercase(Locale.getDefault())}").apply()
    }

    fun saveLastVideoPosition(path: String, value: Int) {
        if (path.isNotEmpty()) {
            prefs.edit().putInt("$LAST_VIDEO_POSITION_PREFIX${path.lowercase(Locale.getDefault())}", value).apply()
        }
    }

    fun getLastVideoPosition(path: String) = prefs.getInt("$LAST_VIDEO_POSITION_PREFIX${path.lowercase(Locale.getDefault())}", 0)

    fun getAllLastVideoPositions() = prefs.all.filterKeys {
        it.startsWith(LAST_VIDEO_POSITION_PREFIX)
    }

    var rememberLastVideoPosition: Boolean
        get() = prefs.getBoolean(REMEMBER_LAST_VIDEO_POSITION, false)
        set(rememberLastVideoPosition) {
            if (!rememberLastVideoPosition) {
                getAllLastVideoPositions().forEach {
                    prefs.edit().remove(it.key).apply()
                }
            }
            prefs.edit().putBoolean(REMEMBER_LAST_VIDEO_POSITION, rememberLastVideoPosition).apply()
        }

    var visibleBottomActions: Int
        get() = prefs.getInt(VISIBLE_BOTTOM_ACTIONS, DEFAULT_BOTTOM_ACTIONS)
        set(visibleBottomActions) = prefs.edit().putInt(VISIBLE_BOTTOM_ACTIONS, visibleBottomActions).apply()

    // if a user hides a folder, then enables temporary hidden folder displaying, make sure we show it properly
    var everShownFolders: Set<String>
        get() = prefs.getStringSet(EVER_SHOWN_FOLDERS, getEverShownFolders())!!
        set(everShownFolders) = prefs.edit().putStringSet(EVER_SHOWN_FOLDERS, everShownFolders).apply()

    private fun getEverShownFolders() = hashSetOf(
        internalStoragePath,
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath,
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath,
        "${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath}/Screenshots",
        "$internalStoragePath/WhatsApp/Media/WhatsApp Images",
        "$internalStoragePath/WhatsApp/Media/WhatsApp Images/Sent",
        "$internalStoragePath/WhatsApp/Media/WhatsApp Video",
        "$internalStoragePath/WhatsApp/Media/WhatsApp Video/Sent",
        "$internalStoragePath/WhatsApp/Media/.Statuses",
        "$internalStoragePath/Android/media/com.whatsapp/WhatsApp/Media",
        "$internalStoragePath/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
        "$internalStoragePath/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video"
    )

    var showRecycleBinAtFolders: Boolean
        get() = prefs.getBoolean(SHOW_RECYCLE_BIN_AT_FOLDERS, true)
        set(showRecycleBinAtFolders) = prefs.edit().putBoolean(SHOW_RECYCLE_BIN_AT_FOLDERS, showRecycleBinAtFolders).apply()

    var allowZoomingImages: Boolean
        get() = prefs.getBoolean(ALLOW_ZOOMING_IMAGES, true)
        set(allowZoomingImages) = prefs.edit().putBoolean(ALLOW_ZOOMING_IMAGES, allowZoomingImages).apply()

    var lastBinCheck: Long
        get() = prefs.getLong(LAST_BIN_CHECK, 0L)
        set(lastBinCheck) = prefs.edit().putLong(LAST_BIN_CHECK, lastBinCheck).apply()

    var showHighestQuality: Boolean
        get() = prefs.getBoolean(SHOW_HIGHEST_QUALITY, false)
        set(showHighestQuality) = prefs.edit().putBoolean(SHOW_HIGHEST_QUALITY, showHighestQuality).apply()

    var showRecycleBinLast: Boolean
        get() = prefs.getBoolean(SHOW_RECYCLE_BIN_LAST, false)
        set(showRecycleBinLast) = prefs.edit().putBoolean(SHOW_RECYCLE_BIN_LAST, showRecycleBinLast).apply()

    var allowDownGesture: Boolean
        get() = prefs.getBoolean(ALLOW_DOWN_GESTURE, true)
        set(allowDownGesture) = prefs.edit().putBoolean(ALLOW_DOWN_GESTURE, allowDownGesture).apply()

    var lastEditorCropAspectRatio: Int
        get() = prefs.getInt(LAST_EDITOR_CROP_ASPECT_RATIO, ASPECT_RATIO_FREE)
        set(lastEditorCropAspectRatio) = prefs.edit().putInt(LAST_EDITOR_CROP_ASPECT_RATIO, lastEditorCropAspectRatio).apply()

    var lastEditorCropOtherAspectRatioX: Float
        get() = prefs.getFloat(LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_X, 2f)
        set(lastEditorCropOtherAspectRatioX) = prefs.edit().putFloat(LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_X, lastEditorCropOtherAspectRatioX).apply()

    var lastEditorCropOtherAspectRatioY: Float
        get() = prefs.getFloat(LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_Y, 1f)
        set(lastEditorCropOtherAspectRatioY) = prefs.edit().putFloat(LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_Y, lastEditorCropOtherAspectRatioY).apply()

    var groupDirectSubfolders: Boolean
        get() = prefs.getBoolean(GROUP_DIRECT_SUBFOLDERS, false)
        set(groupDirectSubfolders) = prefs.edit().putBoolean(GROUP_DIRECT_SUBFOLDERS, groupDirectSubfolders).apply()

    fun getSpaceGroupDirectSubfolders(space: Space? = getActiveSpace()): Boolean {
        return space?.groupDirectSubfolders ?: groupDirectSubfolders
    }

    fun getSpaceGroupDirectSubfolders(spaceId: String): Boolean {
        if (spaceId.isEmpty()) {
            return groupDirectSubfolders
        }
        return getSpaces().firstOrNull { it.id == spaceId }?.groupDirectSubfolders ?: groupDirectSubfolders
    }

    fun saveSpaceGroupDirectSubfolders(spaceId: String, group: Boolean) {
        withSpacesLock {
            if (spaceId.isEmpty()) {
                groupDirectSubfolders = group
                return
            }

            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (index != -1 && spaces[index].groupDirectSubfolders != group) {
                spaces[index] = spaces[index].copy(groupDirectSubfolders = group)
                saveSpaces(spaces)
            }
        }
    }

    var showWidgetFolderName: Boolean
        get() = prefs.getBoolean(SHOW_WIDGET_FOLDER_NAME, true)
        set(showWidgetFolderName) = prefs.edit().putBoolean(SHOW_WIDGET_FOLDER_NAME, showWidgetFolderName).apply()

    var allowOneToOneZoom: Boolean
        get() = prefs.getBoolean(ALLOW_ONE_TO_ONE_ZOOM, false)
        set(allowOneToOneZoom) = prefs.edit().putBoolean(ALLOW_ONE_TO_ONE_ZOOM, allowOneToOneZoom).apply()

    var allowRotatingWithGestures: Boolean
        get() = prefs.getBoolean(ALLOW_ROTATING_WITH_GESTURES, true)
        set(allowRotatingWithGestures) = prefs.edit().putBoolean(ALLOW_ROTATING_WITH_GESTURES, allowRotatingWithGestures).apply()

    var lastEditorDrawColor: Int
        get() = prefs.getInt(LAST_EDITOR_DRAW_COLOR, primaryColor)
        set(lastEditorDrawColor) = prefs.edit().putInt(LAST_EDITOR_DRAW_COLOR, lastEditorDrawColor).apply()

    var lastEditorBrushSize: Int
        get() = prefs.getInt(LAST_EDITOR_BRUSH_SIZE, 50)
        set(lastEditorBrushSize) = prefs.edit().putInt(LAST_EDITOR_BRUSH_SIZE, lastEditorBrushSize).apply()

    var showNotch: Boolean
        get() = prefs.getBoolean(SHOW_NOTCH, true)
        set(showNotch) = prefs.edit().putBoolean(SHOW_NOTCH, showNotch).apply()

    val showNotchFlow = ::showNotch.asFlowNonNull(true)

    var spamFoldersChecked: Boolean
        get() = prefs.getBoolean(SPAM_FOLDERS_CHECKED, false)
        set(spamFoldersChecked) = prefs.edit().putBoolean(SPAM_FOLDERS_CHECKED, spamFoldersChecked).apply()

    var editorBrushColor: Int
        get() = prefs.getInt(EDITOR_BRUSH_COLOR, -1)
        set(editorBrushColor) = prefs.edit().putInt(EDITOR_BRUSH_COLOR, editorBrushColor).apply()

    var editorBrushHardness: Float
        get() = prefs.getFloat(EDITOR_BRUSH_HARDNESS, 0.5f)
        set(editorBrushHardness) = prefs.edit().putFloat(EDITOR_BRUSH_HARDNESS, editorBrushHardness).apply()

    var editorBrushSize: Float
        get() = prefs.getFloat(EDITOR_BRUSH_SIZE, 0.05f)
        set(editorBrushSize) = prefs.edit().putFloat(EDITOR_BRUSH_SIZE, editorBrushSize).apply()

    var wereFavoritesMigrated: Boolean
        get() = prefs.getBoolean(WERE_FAVORITES_MIGRATED, false)
        set(wereFavoritesMigrated) = prefs.edit().putBoolean(WERE_FAVORITES_MIGRATED, wereFavoritesMigrated).apply()

    var showFolderMediaCount: Int
        get() = prefs.getInt(FOLDER_MEDIA_COUNT, FOLDER_MEDIA_CNT_LINE)
        set(showFolderMediaCount) = prefs.edit().putInt(FOLDER_MEDIA_COUNT, showFolderMediaCount).apply()

    var folderStyle: Int
        get() = prefs.getInt(FOLDER_THUMBNAIL_STYLE, FOLDER_STYLE_SQUARE)
        set(folderStyle) = prefs.edit().putInt(FOLDER_THUMBNAIL_STYLE, folderStyle).apply()

    var limitFolderTitle: Boolean
        get() = prefs.getBoolean(LIMIT_FOLDER_TITLE, false)
        set(limitFolderTitle) = prefs.edit().putBoolean(LIMIT_FOLDER_TITLE, limitFolderTitle).apply()

    var thumbnailSpacing: Int
        get() = prefs.getInt(THUMBNAIL_SPACING, 1)
        set(thumbnailSpacing) = prefs.edit().putInt(THUMBNAIL_SPACING, thumbnailSpacing).apply()

    var fileRoundedCorners: Boolean
        get() = prefs.getBoolean(FILE_ROUNDED_CORNERS, false)
        set(fileRoundedCorners) = prefs.edit().putBoolean(FILE_ROUNDED_CORNERS, fileRoundedCorners).apply()

    var customFoldersOrder: String
        get() = prefs.getString(CUSTOM_FOLDERS_ORDER, "")!!
        set(customFoldersOrder) = prefs.edit { putString(CUSTOM_FOLDERS_ORDER, customFoldersOrder) }

    var avoidShowingAllFilesPrompt: Boolean
        get() = prefs.getBoolean(AVOID_SHOWING_ALL_FILES_PROMPT, false)
        set(avoidShowingAllFilesPrompt) = prefs.edit { putBoolean(AVOID_SHOWING_ALL_FILES_PROMPT, avoidShowingAllFilesPrompt) }

    var searchAllFilesByDefault: Boolean
        get() = prefs.getBoolean(SEARCH_ALL_FILES_BY_DEFAULT, false)
        set(searchAllFilesByDefault) = prefs.edit { putBoolean(SEARCH_ALL_FILES_BY_DEFAULT, searchAllFilesByDefault) }

    var rememberLastDirectory: Boolean
        get() = prefs.getBoolean(REMEMBER_LAST_DIRECTORY, false)
        set(rememberLastDirectory) {
            prefs.edit { putBoolean(REMEMBER_LAST_DIRECTORY, rememberLastDirectory) }
            if (!rememberLastDirectory) {
                clearLastDirectoryState()
            }
        }

    var lastOpenedDirectory: String
        get() = prefs.getString(LAST_OPENED_DIRECTORY, "") ?: ""
        set(value) = prefs.edit { putString(LAST_OPENED_DIRECTORY, value) }

    var lastOpenedSubfoldersJson: String
        get() = prefs.getString(LAST_OPENED_SUBFOLDERS, "") ?: ""
        set(value) = prefs.edit { putString(LAST_OPENED_SUBFOLDERS, value) }

    fun getLastOpenedSubfolders(): ArrayList<String> {
        if (lastOpenedSubfoldersJson.isEmpty()) {
            return arrayListOf("")
        }

        return try {
            val listType = object : TypeToken<List<String>>() {}.type
            val folders = Gson().fromJson<ArrayList<String>>(lastOpenedSubfoldersJson, listType)
            if (folders.isNullOrEmpty()) {
                arrayListOf("")
            } else {
                folders
            }
        } catch (ignored: Exception) {
            arrayListOf("")
        }
    }

    fun saveLastOpenedSubfolders(subfolders: List<String>) {
        lastOpenedSubfoldersJson = Gson().toJson(normalizeSubfolders(subfolders))
    }

    var lastMainScrollPosition: ScrollPositionState?
        get() = parseScrollPositionJson(prefs.getString(LAST_MAIN_SCROLL_POSITION, "") ?: "")
        set(value) = saveScrollPositionPref(LAST_MAIN_SCROLL_POSITION, value)

    var lastDirectoryScrollPosition: ScrollPositionState?
        get() = parseScrollPositionJson(prefs.getString(LAST_DIRECTORY_SCROLL_POSITION, "") ?: "")
        set(value) = saveScrollPositionPref(LAST_DIRECTORY_SCROLL_POSITION, value)

    fun clearLastDirectoryState() {
        prefs.edit {
            remove(LAST_OPENED_DIRECTORY)
                .remove(LAST_OPENED_SUBFOLDERS)
                .remove(LAST_MAIN_SCROLL_POSITION)
                .remove(LAST_DIRECTORY_SCROLL_POSITION)
        }
    }

    var rememberSpaceDirectory: Boolean
        get() = prefs.getBoolean(REMEMBER_SPACE_DIRECTORY, false)
        set(rememberSpaceDirectory) {
            prefs.edit { putBoolean(REMEMBER_SPACE_DIRECTORY, rememberSpaceDirectory) }
            if (!rememberSpaceDirectory) {
                clearSpaceBrowsingStates()
            }
        }

    var spaceBrowsingStatesJson: String
        get() = prefs.getString(SPACE_BROWSING_STATES, "") ?: ""
        set(value) = prefs.edit { putString(SPACE_BROWSING_STATES, value) }

    fun getSpaceBrowsingStates(): HashMap<String, SpaceBrowsingState> {
        if (spaceBrowsingStatesJson.isEmpty()) {
            return HashMap()
        }

        return try {
            val mapType = object : TypeToken<HashMap<String, RawSpaceBrowsingState>>() {}.type
            val parsed = Gson().fromJson<HashMap<String, RawSpaceBrowsingState>>(
                spaceBrowsingStatesJson,
                mapType
            ) ?: HashMap()
            val normalized = HashMap<String, SpaceBrowsingState>(parsed.size)
            parsed.forEach { (spaceId, state) ->
                normalized[spaceId] = SpaceBrowsingState(
                    openedDirectory = state.openedDirectory.orEmpty(),
                    openedSubfolders = normalizeSubfolders(
                        state.openedSubfolders.orEmpty().filterNotNull()
                    ),
                    mainScrollPosition = state.mainScrollPosition?.toScrollPositionState(),
                    directoryScrollPosition = state.directoryScrollPosition?.toScrollPositionState()
                )
            }
            normalized
        } catch (ignored: Exception) {
            HashMap()
        }
    }

    private data class RawScrollPositionState(
        val position: Int? = null,
        val offset: Int? = null
    ) {
        fun toScrollPositionState(): ScrollPositionState? {
            val pos = position ?: 0
            val off = offset ?: 0
            return if (pos < 0 || (pos == 0 && off == 0)) null else ScrollPositionState(pos, off)
        }
    }

    private data class RawSpaceBrowsingState(
        val openedDirectory: String? = null,
        val openedSubfolders: List<String?>? = null,
        val mainScrollPosition: RawScrollPositionState? = null,
        val directoryScrollPosition: RawScrollPositionState? = null
    )

    fun getSpaceBrowsingState(spaceId: String): SpaceBrowsingState? = getSpaceBrowsingStates()[spaceId]

    fun saveSpaceBrowsingState(
        spaceId: String,
        openedDirectory: String,
        openedSubfolders: List<String>,
        mainScrollPosition: ScrollPositionState? = null,
        directoryScrollPosition: ScrollPositionState? = null
    ) {
        val states = getSpaceBrowsingStates()
        val normalizedSubfolders = normalizeSubfolders(openedSubfolders)
        val normalizedMainScroll = normalizeScrollPosition(mainScrollPosition)
        val normalizedDirScroll = normalizeScrollPosition(directoryScrollPosition)
        if (openedDirectory.isEmpty() &&
            normalizedSubfolders.size == 1 &&
            normalizedMainScroll == null &&
            normalizedDirScroll == null
        ) {
            states.remove(spaceId)
        } else {
            states[spaceId] = SpaceBrowsingState(
                openedDirectory = openedDirectory,
                openedSubfolders = normalizedSubfolders,
                mainScrollPosition = normalizedMainScroll,
                directoryScrollPosition = normalizedDirScroll
            )
        }
        saveSpaceBrowsingStatesMap(states)
    }

    fun saveSpaceOpenedDirectory(
        spaceId: String,
        openedDirectory: String,
        fallbackSubfolders: List<String>? = null,
        directoryScrollPosition: ScrollPositionState? = null
    ) {
        val existing = getSpaceBrowsingState(spaceId)
        val existingSubfolders = existing?.openedSubfolders
            ?.takeIf { it.size > 1 }
            ?: fallbackSubfolders
            ?: listOf("")
        saveSpaceBrowsingState(
            spaceId = spaceId,
            openedDirectory = openedDirectory,
            openedSubfolders = existingSubfolders,
            mainScrollPosition = existing?.mainScrollPosition,
            directoryScrollPosition = directoryScrollPosition ?: existing?.directoryScrollPosition
        )
    }

    fun saveSpaceMainScrollPosition(
        spaceId: String,
        scrollPosition: ScrollPositionState?,
        fallbackSubfolders: List<String>? = null
    ) {
        val existing = getSpaceBrowsingState(spaceId)
        val subfolders = existing?.openedSubfolders
            ?.takeIf { it.size > 1 }
            ?: fallbackSubfolders
            ?: listOf("")
        saveSpaceBrowsingState(
            spaceId = spaceId,
            openedDirectory = existing?.openedDirectory.orEmpty(),
            openedSubfolders = subfolders,
            mainScrollPosition = scrollPosition,
            directoryScrollPosition = existing?.directoryScrollPosition
        )
    }

    fun saveSpaceDirectoryScrollPosition(
        spaceId: String,
        scrollPosition: ScrollPositionState?
    ) {
        val existing = getSpaceBrowsingState(spaceId) ?: return
        if (existing.openedDirectory.isEmpty()) {
            return
        }
        saveSpaceBrowsingState(
            spaceId = spaceId,
            openedDirectory = existing.openedDirectory,
            openedSubfolders = existing.openedSubfolders,
            mainScrollPosition = existing.mainScrollPosition,
            directoryScrollPosition = scrollPosition
        )
    }

    fun clearSpaceOpenedDirectory(spaceId: String, onlyIfMatches: String? = null) {
        val states = getSpaceBrowsingStates()
        val existing = states[spaceId] ?: return
        if (onlyIfMatches != null && existing.openedDirectory != onlyIfMatches) {
            return
        }

        if (existing.openedSubfolders.size <= 1 && existing.mainScrollPosition == null) {
            states.remove(spaceId)
        } else {
            states[spaceId] = existing.copy(
                openedDirectory = "",
                directoryScrollPosition = null
            )
        }
        saveSpaceBrowsingStatesMap(states)
    }

    fun removeSpaceBrowsingState(spaceId: String) {
        val states = getSpaceBrowsingStates()
        if (states.remove(spaceId) != null) {
            saveSpaceBrowsingStatesMap(states)
        }
    }

    fun clearSpaceBrowsingStates() {
        prefs.edit { remove(SPACE_BROWSING_STATES) }
    }

    private fun saveSpaceBrowsingStatesMap(states: Map<String, SpaceBrowsingState>) {
        if (states.isEmpty()) {
            clearSpaceBrowsingStates()
        } else {
            spaceBrowsingStatesJson = Gson().toJson(states)
        }
    }

    private fun normalizeSubfolders(subfolders: List<String>): ArrayList<String> {
        val nonEmpty = subfolders.filter { it.isNotEmpty() }
        return ArrayList<String>(nonEmpty.size + 1).apply {
            add("")
            addAll(nonEmpty)
        }
    }

    private fun normalizeScrollPosition(state: ScrollPositionState?): ScrollPositionState? {
        if (state == null || state.position < 0 || (state.position == 0 && state.offset == 0)) {
            return null
        }
        return state
    }

    private fun parseScrollPositionJson(json: String): ScrollPositionState? {
        if (json.isEmpty()) {
            return null
        }
        return try {
            Gson().fromJson(json, RawScrollPositionState::class.java)?.toScrollPositionState()
        } catch (ignored: Exception) {
            null
        }
    }

    private fun saveScrollPositionPref(key: String, state: ScrollPositionState?) {
        val normalized = normalizeScrollPosition(state)
        if (normalized == null) {
            prefs.edit { remove(key) }
        } else {
            prefs.edit { putString(key, Gson().toJson(normalized)) }
        }
    }

    var lastExportedFavoritesFolder: String
        get() = prefs.getString(LAST_EXPORTED_FAVORITES_FOLDER, "")!!
        set(lastExportedFavoritesFolder) = prefs.edit { putString(LAST_EXPORTED_FAVORITES_FOLDER, lastExportedFavoritesFolder) }

    var showPermissionRationale: Boolean
        get() = prefs.getBoolean(SHOW_PERMISSION_RATIONALE, false)
        set(showPermissionRationale) = prefs.edit { putBoolean(SHOW_PERMISSION_RATIONALE, showPermissionRationale) }

    var spacesJson: String
        get() = prefs.getString(SPACES, "") ?: ""
        set(value) = prefs.edit { putString(SPACES, value) }

    var activeSpaceId: String
        get() = prefs.getString(ACTIVE_SPACE_ID, "") ?: ""
        set(value) = prefs.edit { putString(ACTIVE_SPACE_ID, value) }

    fun savePickDestinationOriginalActiveSpaceId(spaceId: String) {
        prefs.edit {
            putString(PICK_DESTINATION_ORIGINAL_ACTIVE_SPACE_ID, spaceId)
        }
    }

    fun getPickDestinationOriginalActiveSpaceId(): String? {
        return if (prefs.contains(PICK_DESTINATION_ORIGINAL_ACTIVE_SPACE_ID)) {
            prefs.getString(PICK_DESTINATION_ORIGINAL_ACTIVE_SPACE_ID, "") ?: ""
        } else {
            null
        }
    }

    fun clearPickDestinationOriginalActiveSpaceId() {
        prefs.edit {
            remove(PICK_DESTINATION_ORIGINAL_ACTIVE_SPACE_ID)
        }
    }

    fun restorePickDestinationOriginalActiveSpaceIfNeeded() {
        val originalSpaceId = getPickDestinationOriginalActiveSpaceId() ?: return
        val targetSpaceId = if (originalSpaceId.isEmpty() || getSpaces().any { it.id == originalSpaceId }) {
            originalSpaceId
        } else {
            ""
        }
        if (activeSpaceId != targetSpaceId) {
            activeSpaceId = targetSpaceId
        }
        clearPickDestinationOriginalActiveSpaceId()
    }

    fun getSpaces(): ArrayList<Space> {
        val json = spacesJson
        if (json.isEmpty()) {
            return ArrayList()
        }

        return try {
            val listType = object : TypeToken<List<Space>>() {}.type
            val spaces = Gson().fromJson<ArrayList<Space>>(json, listType) ?: ArrayList()
            val compactedFolders = compactedFoldersCache?.takeIf { it.first == json }?.second
                ?: spaces.map { it.folders.compactSpaceFolders(it.excludedFolders.orEmpty()) }
                    .also { compactedFoldersCache = json to it }

            spaces.indices.mapTo(ArrayList(spaces.size)) { index ->
                val space = spaces[index]
                val compacted = compactedFolders[index]
                // callers get their own list, so changing it can never alter the cached one
                if (compacted == space.folders) space else space.copy(folders = ArrayList(compacted))
            }
        } catch (ignored: Exception) {
            ArrayList()
        }
    }

    fun saveSpaces(spaces: List<Space>) {
        withSpacesLock {
            val compacted = spaces.map { space ->
                val cleanFolders = space.folders.compactSpaceFolders(space.excludedFolders.orEmpty())
                if (cleanFolders == space.folders) space else space.copy(folders = cleanFolders)
            }
            spacesJson = Gson().toJson(compacted)
        }
    }

    fun reorderSpaces(orderedSpaceIds: List<String>) {
        withSpacesLock {
            val currentSpaces = getSpaces()
            if (currentSpaces.size <= 1) {
                return
            }

            val spacesById = currentSpaces.associateBy { it.id }
            val reordered = ArrayList<Space>(currentSpaces.size)
            val addedIds = HashSet<String>(currentSpaces.size)
            orderedSpaceIds.forEach { id ->
                if (addedIds.add(id)) {
                    spacesById[id]?.let { reordered.add(it) }
                }
            }
            currentSpaces.forEach { space ->
                if (addedIds.add(space.id)) {
                    reordered.add(space)
                }
            }
            saveSpaces(reordered)
        }
    }

    fun getActiveSpace(): Space? {
        val id = activeSpaceId
        if (id.isEmpty()) {
            return null
        }

        return getSpaces().firstOrNull { it.id == id }
    }

    fun isHomeSpaceActive(): Boolean = getActiveSpace() == null

    fun createSpace(name: String): Space {
        return withSpacesLock {
            val spaces = getSpaces()
            val newSpace = Space(
                id = UUID.randomUUID().toString(),
                name = name.trim()
            )
            spaces.add(newSpace)
            saveSpaces(spaces)
            activeSpaceId = newSpace.id
            newSpace
        }
    }

    fun renameSpace(spaceId: String, newName: String) {
        withSpacesLock {
            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (index != -1) {
                spaces[index] = spaces[index].copy(name = newName.trim())
                saveSpaces(spaces)
            }
        }
    }

    fun deleteSpace(spaceId: String) {
        withSpacesLock {
            val spaces = getSpaces()
            val removed = spaces.removeAll { it.id == spaceId }
            if (removed) {
                saveSpaces(spaces)
            }
            removeSpaceBrowsingState(spaceId)
            if (activeSpaceId == spaceId) {
                activeSpaceId = ""
            }
        }
    }

    fun addFolderToSpace(spaceId: String, folderPath: String): Boolean {
        return addFoldersToSpace(spaceId, listOf(folderPath)).isNotEmpty()
    }

    fun addFoldersToSpace(spaceId: String, folderPaths: Collection<String>): List<String> {
        return withSpacesLock {
            val normalizedTargets = folderPaths
                .map { it.normalizeSpacePath() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (normalizedTargets.isEmpty() || index == -1) {
                return emptyList()
            }

            val currentSpace = spaces[index]
            val updatedFolders = ArrayList(currentSpace.folders)
            val updatedExcluded = ArrayList(currentSpace.excludedFolders.orEmpty())
            val updatedExcludedFiles = ArrayList(currentSpace.excludedFiles.orEmpty())
            val addedOrRestored = ArrayList<String>()

            normalizedTargets.forEach { normalized ->
                val beforeExcludedCount = updatedExcluded.size
                updatedExcluded.removeAll { excluded ->
                    excluded.isPathInSpace(listOf(normalized))
                }
                val beforeExcludedFilesCount = updatedExcludedFiles.size
                updatedExcludedFiles.removeAll { excludedFile ->
                    excludedFile.isPathInSpace(listOf(normalized))
                }
                val removedExclusion = updatedExcluded.size != beforeExcludedCount ||
                    updatedExcludedFiles.size != beforeExcludedFilesCount

                val effectiveSpace = currentSpace.copy(
                    folders = updatedFolders,
                    excludedFolders = updatedExcluded.ifEmpty { null },
                    excludedFiles = updatedExcludedFiles.ifEmpty { null }
                )
                val alreadyIncluded = normalized.isPathInSpace(effectiveSpace)
                if (!alreadyIncluded) {
                    updatedFolders.removeAll { existing ->
                        existing.isPathInSpace(listOf(normalized))
                    }
                    updatedFolders.add(normalized)
                }
                if (!alreadyIncluded || removedExclusion) {
                    addedOrRestored.add(normalized)
                }
            }

            val compactedFolders = updatedFolders.compactSpaceFolders(updatedExcluded)
            if (addedOrRestored.isEmpty() && compactedFolders == currentSpace.folders) {
                return emptyList()
            }

            spaces[index] = currentSpace.copy(
                folders = compactedFolders,
                excludedFolders = updatedExcluded.ifEmpty { null },
                excludedFiles = updatedExcludedFiles.ifEmpty { null }
            )
            saveSpaces(spaces)
            addedOrRestored
        }
    }

    // keep the folders, excluded folders, files and excluded files of every space pointing to the right place after renaming a folder or file
    fun renamePathInSpaces(oldPath: String, newPath: String) {
        withSpacesLock {
            val updatedSpaces = getSpaces().rewriteRenamedPath(oldPath, newPath) ?: return
            saveSpaces(updatedSpaces)
        }
    }

    fun removeFoldersFromSpace(spaceId: String, folderPaths: Collection<String>) {
        withSpacesLock {
            val targets = folderPaths.map { it.normalizeSpacePath() }.filter { it.isNotEmpty() }
            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (targets.isEmpty() || index == -1) {
                return
            }

            val currentSpace = spaces[index]
            val updatedFolders = currentSpace.folders.filterNot {
                it.isPathInSpace(targets)
            }.toCollection(ArrayList())

            val updatedExcluded = currentSpace.excludedFolders.orEmpty()
                .filter { it.isPathInSpace(updatedFolders) }
                .toCollection(ArrayList())

            targets.forEach { target ->
                val effectiveSpace = currentSpace.copy(
                    folders = updatedFolders,
                    excludedFolders = updatedExcluded.ifEmpty { null }
                )
                if (target.isPathInSpace(effectiveSpace)) {
                    updatedExcluded.removeAll { it.isPathInSpace(listOf(target)) }
                    updatedExcluded.add(target)
                }
            }

            val effectiveSpace = currentSpace.copy(
                folders = updatedFolders,
                excludedFolders = updatedExcluded.ifEmpty { null }
            )
            val updatedExcludedFiles = currentSpace.excludedFiles
                ?.filter { it.getParentPath().isPathInSpace(effectiveSpace) }
                ?.toCollection(ArrayList())
                ?.ifEmpty { null }

            spaces[index] = currentSpace.copy(
                folders = updatedFolders,
                excludedFolders = updatedExcluded.ifEmpty { null },
                excludedFiles = updatedExcludedFiles
            )
            saveSpaces(spaces)
        }
    }

    fun removeDeletedFoldersFromSpaces(folderPaths: Collection<String>): Boolean {
        return withSpacesLock {
            val targets = folderPaths.map { it.normalizeSpacePath() }.filter { it.isNotEmpty() }
            if (targets.isEmpty()) {
                return false
            }

            var changed = false
            val spaces = getSpaces().map { space ->
                val updatedFolders = space.folders
                    .filterNot { it.isPathInSpace(targets) }
                    .toCollection(ArrayList())

                val updatedExcluded = space.excludedFolders
                    ?.filterNot { it.isPathInSpace(targets) || !it.isPathInSpace(updatedFolders) }
                    ?.toCollection(ArrayList())
                    ?.ifEmpty { null }

                val updatedFiles = space.files
                    ?.filterNot { it.isPathInSpace(targets) }
                    ?.toCollection(ArrayList())
                    ?.ifEmpty { null }

                val effectiveSpace = space.copy(
                    folders = updatedFolders,
                    excludedFolders = updatedExcluded
                )
                val updatedExcludedFiles = space.excludedFiles
                    ?.filterNot { it.isPathInSpace(targets) }
                    ?.filter { it.getParentPath().isPathInSpace(effectiveSpace) }
                    ?.toCollection(ArrayList())
                    ?.ifEmpty { null }

                if (updatedFolders != space.folders ||
                    updatedExcluded != space.excludedFolders ||
                    updatedFiles != space.files ||
                    updatedExcludedFiles != space.excludedFiles
                ) {
                    changed = true
                    space.copy(
                        folders = updatedFolders,
                        excludedFolders = updatedExcluded,
                        files = updatedFiles,
                        excludedFiles = updatedExcludedFiles
                    )
                } else {
                    space
                }
            }

            if (changed) {
                saveSpaces(spaces)
            }
            changed
        }
    }

    fun addFileToSpace(spaceId: String, filePath: String): Boolean {
        return addFilesToSpace(spaceId, listOf(filePath)).isNotEmpty()
    }

    fun addFilesToSpace(spaceId: String, filePaths: Collection<String>): List<String> {
        return withSpacesLock {
            val normalizedTargets = filePaths
                .map { it.normalizeSpacePath() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.getDistinctPath().normalizeSpacePath().lowercase() }
            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (normalizedTargets.isEmpty() || index == -1) {
                return emptyList()
            }

            val currentSpace = spaces[index]
            val updatedFiles = ArrayList(currentSpace.files.orEmpty())
            val updatedExcludedFiles = ArrayList(currentSpace.excludedFiles.orEmpty())
            val added = ArrayList<String>()

            normalizedTargets.forEach { normalized ->
                val distinct = normalized.getDistinctPath().normalizeSpacePath()
                val beforeExcludedCount = updatedExcludedFiles.size
                updatedExcludedFiles.removeAll { excluded ->
                    val excludedNorm = excluded.normalizeSpacePath()
                    excludedNorm.equals(normalized, ignoreCase = true) ||
                        excluded.getDistinctPath().normalizeSpacePath().equals(distinct, ignoreCase = true)
                }
                val removedExclusion = updatedExcludedFiles.size != beforeExcludedCount

                val effectiveSpace = currentSpace.copy(
                    files = updatedFiles.ifEmpty { null },
                    excludedFiles = updatedExcludedFiles.ifEmpty { null }
                )
                val coveredByFolder = removedExclusion && normalized.getParentPath().isPathInSpace(effectiveSpace)
                var addedToFiles = false
                if (!coveredByFolder && !normalized.isFileInSpace(effectiveSpace)) {
                    updatedFiles.add(normalized)
                    addedToFiles = true
                }
                if (addedToFiles || removedExclusion) {
                    added.add(normalized)
                }
            }

            if (added.isEmpty()) {
                return emptyList()
            }

            spaces[index] = currentSpace.copy(
                files = updatedFiles.ifEmpty { null },
                excludedFiles = updatedExcludedFiles.ifEmpty { null }
            )
            saveSpaces(spaces)
            added
        }
    }

    fun removeFilesFromSpace(
        spaceId: String,
        filePaths: Collection<String>,
        excludeIfInFolder: Boolean = false
    ): Boolean {
        return withSpacesLock {
            val targets = filePaths
                .map { it.normalizeSpacePath() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.getDistinctPath().normalizeSpacePath().lowercase() }
            val spaces = getSpaces()
            val index = spaces.indexOfFirst { it.id == spaceId }
            if (targets.isEmpty() || index == -1) {
                return false
            }

            val currentSpace = spaces[index]
            val currentFiles = currentSpace.files.orEmpty()
            val currentExcludedFiles = currentSpace.excludedFiles.orEmpty()

            val targetSet = targets.flatMap {
                listOf(it.lowercase(), it.getDistinctPath().normalizeSpacePath().lowercase())
            }.toHashSet()

            val updatedFiles = currentFiles.filterNot { existing ->
                val norm = existing.normalizeSpacePath().lowercase()
                val dist = existing.getDistinctPath().normalizeSpacePath().lowercase()
                norm in targetSet || dist in targetSet
            }.toCollection(ArrayList())
            val removedFromFiles = updatedFiles.size != currentFiles.size

            val updatedExcludedFiles = ArrayList(currentExcludedFiles)
            var addedExclusion = false
            if (excludeIfInFolder && currentSpace.folders.isNotEmpty()) {
                val matcher = SpacePathMatcher(
                    currentSpace.copy(files = updatedFiles.ifEmpty { null })
                )
                targets.forEach { target ->
                    val parentPath = target.getParentPath()
                    if (matcher.containsFolder(parentPath) && !matcher.isFileExcluded(target)) {
                        updatedExcludedFiles.add(target)
                        addedExclusion = true
                    }
                }
            }

            if (!removedFromFiles && !addedExclusion) {
                return false
            }

            spaces[index] = currentSpace.copy(
                files = updatedFiles.ifEmpty { null },
                excludedFiles = updatedExcludedFiles.ifEmpty { null }
            )
            saveSpaces(spaces)
            true
        }
    }
}

internal fun List<Space>.rewriteRenamedPath(oldPath: String, newPath: String): List<Space>? {
    val oldNormalized = oldPath.normalizeSpacePath()
    val newNormalized = newPath.normalizeSpacePath()
    if (oldNormalized.isEmpty() || newNormalized.isEmpty() || oldNormalized == newNormalized) {
        return null
    }

    val rewrite: (String) -> String = { path ->
        val normalized = path.normalizeSpacePath()
        when {
            normalized.equals(oldNormalized, true) -> newNormalized
            normalized.startsWith("$oldNormalized/", true) -> newNormalized + normalized.substring(oldNormalized.length)
            else -> path
        }
    }

    var changed = false
    val updated = map { space ->
        val folders = ArrayList(space.folders.map(rewrite))
        val excludedFolders = space.excludedFolders?.let { ArrayList(it.map(rewrite)) }
        val files = space.files?.let { ArrayList(it.map(rewrite)) }
        val excludedFiles = space.excludedFiles?.let { ArrayList(it.map(rewrite)) }
        if (folders != space.folders ||
            excludedFolders != space.excludedFolders ||
            files != space.files ||
            excludedFiles != space.excludedFiles
        ) {
            changed = true
            space.copy(
                folders = folders,
                excludedFolders = excludedFolders,
                files = files,
                excludedFiles = excludedFiles
            )
        } else {
            space
        }
    }

    return if (changed) updated else null
}
