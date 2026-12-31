package org.fossify.gallery.activities

import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Images
import android.provider.MediaStore.Video
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.dialogs.CreateNewFolderDialog
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.checkWhatsNew
import org.fossify.commons.extensions.deleteFiles
import org.fossify.commons.extensions.deleteFromMediaStore
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getDefaultCopyDestinationPath
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFileCount
import org.fossify.commons.extensions.getFilePublicUri
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getLatestMediaByDateId
import org.fossify.commons.extensions.getLatestMediaId
import org.fossify.commons.extensions.getMimeType
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperSize
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getStorageDirectories
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.handleHiddenFolderPasswordProtection
import org.fossify.commons.extensions.hasAllPermissions
import org.fossify.commons.extensions.hasOTGConnected
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isGone
import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isInDownloadDir
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isRawFast
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.isRestrictedWithSAFSdk30
import org.fossify.commons.extensions.isSvg
import org.fossify.commons.extensions.isVideoFast
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.scanPathRecursively
import org.fossify.commons.extensions.sdCardPath
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toFileDirItem
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.DAY_SECONDS
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.NOMEDIA
import org.fossify.commons.helpers.PERMISSION_READ_STORAGE
import org.fossify.commons.helpers.SORT_BY_DATE_MODIFIED
import org.fossify.commons.helpers.SORT_BY_DATE_TAKEN
import org.fossify.commons.helpers.SORT_BY_SIZE
import org.fossify.commons.helpers.SORT_USE_NUMERIC_VALUE
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.Release
import org.fossify.commons.views.MyGridLayoutManager
import org.fossify.commons.views.MyRecyclerView
import org.fossify.gallery.BuildConfig
import org.fossify.gallery.R
import org.fossify.gallery.adapters.DirectoryAdapter
import org.fossify.gallery.databases.GalleryDatabase
import org.fossify.gallery.databinding.ActivityMainBinding
import org.fossify.gallery.dialogs.BusyOverlay
import org.fossify.gallery.dialogs.ChangeSortingDialog
import org.fossify.gallery.dialogs.ChangeViewTypeDialog
import org.fossify.gallery.dialogs.FilterMediaDialog
import org.fossify.gallery.dialogs.GrantAllFilesDialog
import org.fossify.gallery.dialogs.ManageSpaceFoldersDialog
import org.fossify.gallery.dialogs.MultiFolderPickerDialog
import org.fossify.gallery.dialogs.isBulkOperation
import org.fossify.gallery.extensions.addTempFolderIfNeeded
import org.fossify.gallery.extensions.captureScrollPosition
import org.fossify.gallery.extensions.checkRecycleBinAccepts
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.createDirectoryFromMedia
import org.fossify.gallery.extensions.createMediumFromPath
import org.fossify.gallery.extensions.deleteMediumWithPath
import org.fossify.gallery.extensions.directoryDB
import org.fossify.gallery.extensions.getCachedDirectories
import org.fossify.gallery.extensions.getCachedMedia
import org.fossify.gallery.extensions.getDirectorySortingValue
import org.fossify.gallery.extensions.getDirsToShow
import org.fossify.gallery.extensions.getDistinctPath
import org.fossify.gallery.extensions.getFavoritePaths
import org.fossify.gallery.extensions.getNoMediaFoldersSync
import org.fossify.gallery.extensions.getOTGFolderChildrenNames
import org.fossify.gallery.extensions.getSortedDirectories
import org.fossify.gallery.extensions.handleExcludedFolderPasswordProtection
import org.fossify.gallery.extensions.handleMediaManagementPrompt
import org.fossify.gallery.extensions.hasMediaInSubfolders
import org.fossify.gallery.extensions.isDirectoryValidForSpace
import org.fossify.gallery.extensions.isExistingSpaceId
import org.fossify.gallery.extensions.isFolderAddedToActiveSpace
import org.fossify.gallery.extensions.isFolderWithoutMediaFiles
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.keepEmptiedParentFolders
import org.fossify.gallery.extensions.launchAbout
import org.fossify.gallery.extensions.launchGesturePlayer
import org.fossify.gallery.extensions.launchSettings
import org.fossify.gallery.extensions.mediaDB
import org.fossify.gallery.extensions.movePathsInRecycleBin
import org.fossify.gallery.extensions.movePinnedDirectoriesToFront
import org.fossify.gallery.extensions.openPath
import org.fossify.gallery.extensions.openRecycleBin
import org.fossify.gallery.extensions.putScrollPositionExtra
import org.fossify.gallery.extensions.removeInvalidDBDirectories
import org.fossify.gallery.extensions.restoreScrollPosition
import org.fossify.gallery.extensions.revertRecycleBinCopies
import org.fossify.gallery.extensions.shouldKeepFolderWithoutMedia
import org.fossify.gallery.extensions.storeDirectoryItems
import org.fossify.gallery.extensions.suppressNextTransition
import org.fossify.gallery.extensions.tryDeleteFileDirItem
import org.fossify.gallery.extensions.updateDBDirectory
import org.fossify.gallery.extensions.updateWidgets
import org.fossify.gallery.extensions.validateSubfoldersForSpace
import org.fossify.gallery.helpers.ANIMATE_DRAWER_CLOSE_ON_ENTER
import org.fossify.gallery.helpers.IncludeSubfoldersCovers
import org.fossify.gallery.helpers.MediaThumbnailBoundsRegistry
import org.fossify.gallery.helpers.DESTINATION_SOURCE_PATH
import org.fossify.gallery.helpers.DIRECTORY
import org.fossify.gallery.helpers.DIRECTORY_PATH
import org.fossify.gallery.helpers.GET_ANY_INTENT
import org.fossify.gallery.helpers.GET_IMAGE_INTENT
import org.fossify.gallery.helpers.GET_VIDEO_INTENT
import org.fossify.gallery.helpers.GROUP_BY_DATE_TAKEN_DAILY
import org.fossify.gallery.helpers.GROUP_BY_DATE_TAKEN_MONTHLY
import org.fossify.gallery.helpers.GROUP_BY_LAST_MODIFIED_DAILY
import org.fossify.gallery.helpers.GROUP_BY_LAST_MODIFIED_MONTHLY
import org.fossify.gallery.helpers.GROUP_DESCENDING
import org.fossify.gallery.helpers.IS_COPY_OPERATION
import org.fossify.gallery.helpers.IS_PICK_DESTINATION_INTENT
import org.fossify.gallery.helpers.IS_PICK_SOURCE_INTENT
import org.fossify.gallery.helpers.LOCATION_INTERNAL
import org.fossify.gallery.asynctasks.GetMediaAsynctask
import org.fossify.gallery.helpers.MAX_COLUMN_COUNT
import org.fossify.gallery.helpers.MONTH_MILLISECONDS
import org.fossify.gallery.helpers.MediaFetcher
import org.fossify.gallery.helpers.PATH
import org.fossify.gallery.helpers.PICKED_DESTINATION_PATH
import org.fossify.gallery.helpers.PICKED_DESTINATION_SPACE_ID
import org.fossify.gallery.helpers.PICKED_PATHS
import org.fossify.gallery.helpers.PICK_SOURCE_TARGET_PATH
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.RESPECT_ACTIVE_SPACE
import org.fossify.gallery.helpers.RESULT_PICK_SOURCE_CANCELLED
import org.fossify.gallery.helpers.RESULT_PICK_SOURCE_NAVIGATE_BACK
import org.fossify.gallery.helpers.RESULT_OPEN_SUBFOLDERS
import org.fossify.gallery.helpers.RESULT_RETURN_TO_SPACE_ROOT
import org.fossify.gallery.helpers.SAVED_PICKED_SOURCE_PATHS
import org.fossify.gallery.helpers.SET_WALLPAPER_INTENT
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.SHOW_TEMP_HIDDEN_DURATION
import org.fossify.gallery.helpers.SPACE_FILES
import org.fossify.gallery.helpers.SPACE_PARENT_SUBFOLDERS
import org.fossify.gallery.helpers.SpacePathMatcher
import org.fossify.gallery.helpers.SpaceSwitchInteractionGuard
import org.fossify.gallery.helpers.SpaceSwitchTransition
import org.fossify.gallery.helpers.SpacesDrawerHelper
import org.fossify.gallery.helpers.SelectionActionBarHelper
import org.fossify.gallery.helpers.SelectionHeaderMorphHelper
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_PORTRAITS
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.getStorageRoots
import org.fossify.gallery.helpers.isProtectedSystemPath
import java.nio.file.Files
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.helpers.VIDEO_PLAYER_APP
import org.fossify.gallery.helpers.VIDEO_PLAYER_SYSTEM
import org.fossify.gallery.helpers.getDefaultFileFilter
import org.fossify.gallery.helpers.getPermissionToRequest
import org.fossify.gallery.helpers.getPermissionsToRequest
import org.fossify.gallery.interfaces.DirectoryOperationsListener
import org.fossify.gallery.jobs.NewPhotoFetcher
import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ScrollPositionState
import org.fossify.gallery.models.Space
import org.fossify.gallery.vault.VaultScreenTransition
import org.fossify.gallery.vault.showRemovedLockNotice
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MainActivity : SimpleActivity(), DirectoryOperationsListener {
    override var isSearchBarEnabled = true
    
    companion object {
        private const val LAST_MEDIA_CHECK_PERIOD = 3000L
        private const val SAVED_CURRENT_PATH_PREFIX = "saved_current_path_prefix"
        private const val SAVED_OPENED_SUBFOLDERS = "saved_opened_subfolders"
        private const val SAVED_WAS_DEFAULT_FOLDER_CHECKED = "saved_was_default_folder_checked"
        private const val SAVED_DISPLAYED_SPACE_ID = "saved_displayed_space_id"
        private const val SAVED_RELOAD_DIRS_ON_RESUME = "saved_reload_dirs_on_resume"
        private const val SAVED_PENDING_MAIN_SCROLL_POSITION = "saved_pending_main_scroll_position"
        private const val SAVED_PENDING_MAIN_SCROLL_OFFSET = "saved_pending_main_scroll_offset"
        private const val SAVED_ORIGINAL_ACTIVE_SPACE_ID = "saved_original_active_space_id"
        private const val SAVED_MEDIA_LAUNCHED_IN_SHOW_ALL = "saved_media_launched_in_show_all"
        private const val SAVED_MEDIA_LAUNCH_SPACE_ID = "saved_media_launch_space_id"
        private const val SAVED_OWNS_PICK_DESTINATION_RECOVERY_STATE = "saved_owns_pick_destination_recovery_state"
    }

    private data class DirectoryFetchIdentity(
        val generation: Long,
        val spaceId: String,
        val spaceFolders: List<String>?,
        val spaceExcludedFolders: List<String>?,
        val spaceFiles: List<String>?,
        val spaceExcludedFiles: List<String>?,
        val shouldShowHidden: Boolean,
        val filterMedia: Int
    ) {
        fun spaceMediaKey() = SpaceMediaCacheKey(spaceId, shouldShowHidden, filterMedia)
    }

    private data class SpaceMediaCacheKey(
        val spaceId: String,
        val shouldShowHidden: Boolean,
        val filterMedia: Int
    )

    private var mIsPickImageIntent = false
    private var mIsPickVideoIntent = false
    private var mIsGetImageContentIntent = false
    private var mIsGetVideoContentIntent = false
    private var mIsGetAnyContentIntent = false
    private var mIsSetWallpaperIntent = false
    private var mAllowPickingMultiple = false
    private var mIsThirdPartyIntent = false
    private var mIsPickDestinationIntent = false
    private var mIsPickSourceIntent = false
    private var mPickSourceTargetPath = ""
    private val mPickedSourcePaths = LinkedHashSet<String>()
    private var mDestinationSourcePath = ""
    private var mIsCopyOperation = false
    private var mOriginalActiveSpaceId: String? = null
    private var mOwnsPickDestinationRecoveryState = false

    // "Show all folders content" and the active space at the moment the media screen was opened. A canceled result only
    // means "backed out of the show all view" while the space is still the same, switching spaces also returns canceled
    private var mMediaLaunchedInShowAll = false
    private var mMediaLaunchSpaceId = ""

    // the destination picker (copy or move) and the media picker (fill an empty folder) are both launched from inside the app
    // and share the look, the spaces handling and the restoring of the originally active space
    private val mIsInPickMode: Boolean
        get() = mIsPickDestinationIntent || mIsPickSourceIntent
    private var mIsGettingDirs = false
    private var mLoadedInitialPhotos = false
    @Volatile
    private var mLoadedSpaceMedia = false
    private var mShouldStopFetching = false
    private val mDirsFetchLock = Any()
    private val mSpaceFetchGeneration = AtomicLong(0L)
    private var mWasDefaultFolderChecked = false
    private var mWasMediaManagementPromptShown = false
    private var mIsRemovedLockNoticeShowing = false
    private var mResumeGalleryAfterRemovedLockNotice = false
    private var mLatestMediaId = 0L
    private var mLatestMediaDateId = 0L

    // used at "Group direct subfolders" for navigation
    @Volatile
    private var mCurrentPathPrefix = ""
    private val mNavigationGeneration = AtomicLong(0L)

    // used at "Group direct subfolders" for navigating Up with the back button
    private var mOpenedSubfolders = arrayListOf("")
    private var mShouldRefreshDirsOnStop = false
    // the grid still shows the folder that was left, so its scroll position does not belong to the current one
    private var mIsGridBehindNavigation = false
    private var mResetMainScrollOnNextUpdate = false
    private val mScreenTransition by lazy { VaultScreenTransition(this, binding.root) }
    private val mSpaceSwitchTransition by lazy { SpaceSwitchTransition(this, binding.directoriesHolder) }
    private val mSpaceSwitchInteractionGuard by lazy {
        SpaceSwitchInteractionGuard(
            recyclerView = binding.directoriesGrid,
            refreshLayout = binding.directoriesRefreshLayout,
            fastScroller = binding.directoriesFastscroller
        )
    }

    private var mDateFormat = ""
    private var mTimeFormat = ""
    private var mLastMediaHandler = Handler(Looper.getMainLooper())
    private var mTempShowHiddenHandler = Handler(Looper.getMainLooper())
    private val pickMediaLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OPEN_SUBFOLDERS && result.data != null) {
            handleOpenSubfoldersResult(result.data!!)
        } else if (result.resultCode == RESULT_RETURN_TO_SPACE_ROOT) {
            if (mIsPickSourceIntent && result.data != null) {
                updatePickedSourcePathsFromIntent(result.data!!)
            }
            returnToSpaceRoot()
        } else if (result.resultCode == RESULT_PICK_SOURCE_CANCELLED) {
            cancelDestinationPicking()
        } else if (result.resultCode == RESULT_PICK_SOURCE_NAVIGATE_BACK) {
            if (mIsPickSourceIntent && result.data != null) {
                updatePickedSourcePathsFromIntent(result.data!!)
            }
        } else if (result.resultCode == RESULT_OK && result.data != null) {
            handlePickMediaResult(result.data!!)
        } else if (result.resultCode == RESULT_CANCELED && shouldFinishOnCanceledMedia()) {
            finish()
        }
    }
    private val pickWallpaperLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OPEN_SUBFOLDERS && result.data != null) {
            handleOpenSubfoldersResult(result.data!!)
        } else if (result.resultCode == RESULT_RETURN_TO_SPACE_ROOT) {
            returnToSpaceRoot()
        } else if (result.resultCode == RESULT_OK) {
            setResult(RESULT_OK)
            finish()
        } else if (result.resultCode == RESULT_CANCELED && shouldFinishOnCanceledMedia()) {
            finish()
        }
    }
    private var mZoomListener: MyRecyclerView.MyZoomListener? = null
    private var mLastMediaFetcher: MediaFetcher? = null
    private val mIncludeSubfoldersCovers by lazy { IncludeSubfoldersCovers(applicationContext) }
    private var mSpaceMediaTask: GetMediaAsynctask? = null
    private var mFolderMediaTask: GetMediaAsynctask? = null
    private var mDirs = ArrayList<Directory>()
    private var mDirsIgnoringSearch = ArrayList<Directory>()
    private var mSpaceMedia = ArrayList<Medium>()

    // space id and visibility settings for which mSpaceMedia is currently populated, null when not set
    private var mSpaceMediaCacheKey: SpaceMediaCacheKey? = null

    // media placed directly inside the opened album while grouping direct subfolders, shown as loose items
    // instead of a fake album tile, and the space and album they were loaded for
    @Volatile
    private var mFolderMedia = ArrayList<Medium>()

    @Volatile
    private var mFolderMediaKey = ""

    @Volatile
    private var mFolderMediaRequestedKey = ""
    private val mFolderMediaFetchToken = AtomicInteger(0)

    private var mStoredAnimateGifs = true
    private var mStoredCropThumbnails = true
    private var mStoredScrollHorizontally = true
    private var mStoredTextColor = 0
    private var mStoredPrimaryColor = 0
    private var mStoredStyleString = ""
    private var mDisplayedSpaceId = ""
    private var mSnapDrawerClosedOnStop = false
    private var mReloadDirsOnResume = false
    private var mPendingMainScrollRestore: ScrollPositionState? = null
    private var mSpacesDrawerHelper: SpacesDrawerHelper? = null
    private var mSelectionActionBarHelper: SelectionActionBarHelper? = null
    private var mSelectionHeaderMorphHelper: SelectionHeaderMorphHelper? = null
    private val binding by viewBinding(ActivityMainBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mIsPickDestinationIntent = intent.getBooleanExtra(IS_PICK_DESTINATION_INTENT, false)
        mIsPickSourceIntent = intent.getBooleanExtra(IS_PICK_SOURCE_INTENT, false)
        mPickSourceTargetPath = intent.getStringExtra(PICK_SOURCE_TARGET_PATH).orEmpty()
        mDestinationSourcePath = intent.getStringExtra(DESTINATION_SOURCE_PATH).orEmpty()
        mIsCopyOperation = intent.getBooleanExtra(IS_COPY_OPERATION, false)
        if (!mIsInPickMode && savedInstanceState == null) {
            config.restorePickDestinationOriginalActiveSpaceIfNeeded()
        }
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)

        if (savedInstanceState == null) {
            if (mIsInPickMode) {
                val currentActiveSpaceId = config.activeSpaceId
                mOriginalActiveSpaceId = currentActiveSpaceId
                if (config.getPickDestinationOriginalActiveSpaceId() == null) {
                    config.savePickDestinationOriginalActiveSpaceId(currentActiveSpaceId)
                    mOwnsPickDestinationRecoveryState = true
                } else {
                    mOwnsPickDestinationRecoveryState = false
                }
            } else {
                config.temporarilyShowHidden = false
                config.temporarilyShowExcluded = false
                config.tempSkipDeleteConfirmation = false
                config.tempSkipRecycleBin = false
                removeTempFolder()
                checkRecycleBinItems()
                startNewPhotoFetcher()
            }
            mDisplayedSpaceId = config.getActiveSpace()?.id.orEmpty()
            if (!mIsInPickMode) {
                intent.getStringArrayListExtra(SPACE_PARENT_SUBFOLDERS)?.let { parentSubfolders ->
                    val valid = validateSubfoldersForSpace(parentSubfolders, config.getActiveSpace())
                    mOpenedSubfolders = valid
                    mCurrentPathPrefix = valid.last()
                    if (config.rememberSpaceDirectory && !mIsInPickMode) {
                        mPendingMainScrollRestore = if (valid.size < parentSubfolders.size) {
                            null
                        } else {
                            config.getSpaceBrowsingState(mDisplayedSpaceId)?.mainScrollPosition
                        }
                    }
                }
            }
        } else {
            mCurrentPathPrefix = savedInstanceState.getString(SAVED_CURRENT_PATH_PREFIX, "")
            mOpenedSubfolders = savedInstanceState.getStringArrayList(SAVED_OPENED_SUBFOLDERS)
                ?.takeIf { it.isNotEmpty() }
                ?.let { ArrayList(it) }
                ?: arrayListOf("")
            mWasDefaultFolderChecked =
                savedInstanceState.getBoolean(SAVED_WAS_DEFAULT_FOLDER_CHECKED, false)
            mDisplayedSpaceId = savedInstanceState.getString(SAVED_DISPLAYED_SPACE_ID)
                ?: config.getActiveSpace()?.id.orEmpty()
            mReloadDirsOnResume = savedInstanceState.getBoolean(SAVED_RELOAD_DIRS_ON_RESUME, false)
            mMediaLaunchedInShowAll = savedInstanceState.getBoolean(SAVED_MEDIA_LAUNCHED_IN_SHOW_ALL, false)
            mMediaLaunchSpaceId = savedInstanceState.getString(SAVED_MEDIA_LAUNCH_SPACE_ID).orEmpty()
            if (mIsPickSourceIntent) {
                savedInstanceState.getStringArrayList(SAVED_PICKED_SOURCE_PATHS)?.let { paths ->
                    mPickedSourcePaths.clear()
                    mPickedSourcePaths.addAll(paths)
                }
            }
            mOwnsPickDestinationRecoveryState = savedInstanceState.getBoolean(
                SAVED_OWNS_PICK_DESTINATION_RECOVERY_STATE,
                false
            )
            if (savedInstanceState.containsKey(SAVED_ORIGINAL_ACTIVE_SPACE_ID)) {
                mOriginalActiveSpaceId = savedInstanceState.getString(SAVED_ORIGINAL_ACTIVE_SPACE_ID)
            } else if (mIsInPickMode && mOwnsPickDestinationRecoveryState) {
                mOriginalActiveSpaceId = config.getPickDestinationOriginalActiveSpaceId()
            }
            if (savedInstanceState.containsKey(SAVED_PENDING_MAIN_SCROLL_POSITION)) {
                mPendingMainScrollRestore = ScrollPositionState(
                    position = savedInstanceState.getInt(SAVED_PENDING_MAIN_SCROLL_POSITION, 0),
                    offset = savedInstanceState.getInt(SAVED_PENDING_MAIN_SCROLL_OFFSET, 0)
                )
            }
        }

        mIsPickImageIntent = isPickImageIntent(intent)
        mIsPickVideoIntent = isPickVideoIntent(intent)
        mIsGetImageContentIntent = isGetImageContentIntent(intent)
        mIsGetVideoContentIntent = isGetVideoContentIntent(intent)
        mIsGetAnyContentIntent = isGetAnyContentIntent(intent)
        mIsSetWallpaperIntent = isSetWallpaperIntent(intent)
        mAllowPickingMultiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        mIsThirdPartyIntent = mIsPickImageIntent
                || mIsPickVideoIntent
                || mIsGetImageContentIntent
                || mIsGetVideoContentIntent
                || mIsGetAnyContentIntent
                || mIsSetWallpaperIntent

        setupOptionsMenu()
        mSelectionHeaderMorphHelper = SelectionHeaderMorphHelper(this, binding.mainMenu).also {
            attachSelectionHeaderMorphHelper(it)
        }
        refreshMenuItems()
        setupSpacesDrawer()
        setupDestinationUi()
        mSelectionActionBarHelper = SelectionActionBarHelper(
            activity = this,
            binding = binding.selectionActionBarLayout,
            targetRecyclerView = binding.directoriesGrid,
            onAction = { action -> getRecyclerAdapter()?.performSelectionAction(action) }
        )

        setupEdgeToEdge()

        binding.directoriesRefreshLayout.setOnRefreshListener { getDirectories() }
        binding.directoriesGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    mPendingMainScrollRestore = null
                }
            }
        })
        storeStateVariables()
        if (!mIsInPickMode) {
            checkWhatsNewDialog()
            setupLatestMediaId()
        }

        if (!config.wereFavoritesPinned) {
            config.addPinnedFolders(hashSetOf(FAVORITES))
            config.wereFavoritesPinned = true
        }

        if (!config.wasRecycleBinPinned) {
            config.addPinnedFolders(hashSetOf(RECYCLE_BIN))
            config.wasRecycleBinPinned = true
            config.saveFolderGrouping(SHOW_ALL, GROUP_BY_DATE_TAKEN_DAILY or GROUP_DESCENDING)
        }

        if (!config.wasSVGShowingHandled) {
            config.wasSVGShowingHandled = true
            if (config.filterMedia and TYPE_SVGS == 0) {
                config.filterMedia += TYPE_SVGS
            }
        }

        if (!config.wasSortingByNumericValueAdded) {
            config.wasSortingByNumericValueAdded = true
            config.sorting = config.sorting or SORT_USE_NUMERIC_VALUE
        }

        if (!mIsInPickMode) {
            updateWidgets()
            registerFileUpdateListener()
        }

        if (!mIsInPickMode) {
            binding.directoriesSwitchSearching.setOnClickListener {
                launchSearchActivity()
            }
        }

        // just request the permission, tryLoadGallery will then trigger in onResume
        handleMediaPermissions()
    }

    private fun handleMediaPermissions(callback: (() -> Unit)? = null) {
        requestMediaPermissions(enableRationale = true) {
            callback?.invoke()
            if (isRPlus() && !mWasMediaManagementPromptShown) {
                mWasMediaManagementPromptShown = true
                handleMediaManagementPrompt { }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        mTempShowHiddenHandler.removeCallbacksAndMessages(null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val currentSpaceId = config.getActiveSpace()?.id.orEmpty()
        intent.getStringArrayListExtra(SPACE_PARENT_SUBFOLDERS)?.let { parentSubfolders ->
            intent.removeExtra(SPACE_PARENT_SUBFOLDERS)
            val spaceChanged = mDisplayedSpaceId != currentSpaceId
            if (spaceChanged) {
                // the media screen can switch spaces in place and already saved the state of the space it left, so it is
                // not saved again here. The displayed space is synchronized, so onResume does not take it as a space
                // switch that restores the saved state (nothing is saved when rememberSpaceDirectory is off) and drops
                // the requested subfolders
                invalidateDirectoryFetch()
                mDisplayedSpaceId = currentSpaceId
            }

            val valid = validateSubfoldersForSpace(parentSubfolders, config.getActiveSpace())
            if (binding.mainMenu.isSearchOpen) {
                binding.mainMenu.closeSearch()
            }
            if (spaceChanged || mOpenedSubfolders != valid || mCurrentPathPrefix != valid.last()) {
                mOpenedSubfolders = valid
                mCurrentPathPrefix = valid.last()
                mPendingMainScrollRestore = null
                mReloadDirsOnResume = true
                if (spaceChanged) {
                    // nothing from the previous space may be shown or captured as the scroll position of this one
                    mDirs = ArrayList()
                    mDirsIgnoringSearch = ArrayList()
                    clearDirectoriesAdapter()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateMenuColors()
        val currentSpaceId = config.getActiveSpace()?.id.orEmpty()
        val spaceChanged = mDisplayedSpaceId != currentSpaceId
        if (spaceChanged) {
            switchToSpace(currentSpaceId, savePreviousState = false)
        } else {
            if (mReloadDirsOnResume) {
                mReloadDirsOnResume = false
                mLoadedInitialPhotos = false
                mLoadedSpaceMedia = false
                mDirs = ArrayList()
                mDirsIgnoringSearch = ArrayList()
                clearDirectoriesAdapter()
                if (mPendingMainScrollRestore == null) {
                    mPendingMainScrollRestore = if (config.rememberSpaceDirectory) {
                        config.getSpaceBrowsingState(mDisplayedSpaceId)?.mainScrollPosition
                    } else if (config.rememberLastDirectory) {
                        config.lastMainScrollPosition
                    } else {
                        null
                    }
                }
            }
            mSpacesDrawerHelper?.refresh()
        }
        if (intent.getBooleanExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER, false)) {
            intent.removeExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER)
            mSpacesDrawerHelper?.playDrawerCloseAnimation()
        }
        config.isThirdPartyIntent = false
        if (!mIsInPickMode && !mIsThirdPartyIntent && !mIsRemovedLockNoticeShowing) {
            mIsRemovedLockNoticeShowing = showRemovedLockNotice(
                onMoved = {
                    refreshItems()
                },
                onDismiss = {
                    mIsRemovedLockNoticeShowing = false
                    resumeAfterRemovedLockNotice()
                },
                onMoveFinished = {
                    mIsRemovedLockNoticeShowing = false
                    resumeAfterRemovedLockNotice()
                },
                onMoveHandedOff = {
                    // VaultActivity now owns the request. Loading resumes here when it returns.
                    mIsRemovedLockNoticeShowing = false
                    mResumeGalleryAfterRemovedLockNotice = false
                }
            )
        }
        mDateFormat = config.dateFormat
        mTimeFormat = getTimeFormat()

        refreshMenuItems()

        if (mStoredAnimateGifs != config.animateGifs) {
            getRecyclerAdapter()?.updateAnimateGifs(config.animateGifs)
        }

        if (mStoredCropThumbnails != config.cropThumbnails) {
            getRecyclerAdapter()?.updateCropThumbnails(config.cropThumbnails)
        }

        if (mStoredScrollHorizontally != config.scrollHorizontally) {
            mLoadedInitialPhotos = false
            mLoadedSpaceMedia = false
            clearDirectoriesAdapter()
            getDirectories()
        }

        if (mStoredTextColor != getProperTextColor()) {
            getRecyclerAdapter()?.updateTextColor(getProperTextColor())
        }

        val primaryColor = getProperPrimaryColor()
        if (mStoredPrimaryColor != primaryColor) {
            getRecyclerAdapter()?.updatePrimaryColor()
        }

        val styleString =
            "${config.folderStyle}${config.showFolderMediaCount}${config.limitFolderTitle}" +
                "${config.viewTypeFolders}${config.directorySorting}"
        if (mStoredStyleString != styleString) {
            setupAdapter(mDirs, forceRecreate = true)
        }

        binding.directoriesFastscroller.updateColors(primaryColor)
        binding.directoriesRefreshLayout.isEnabled =
            config.enablePullToRefresh && !mSpaceSwitchInteractionGuard.isInteractionLocked()
        getRecyclerAdapter()?.apply {
            dateFormat = config.dateFormat
            timeFormat = getTimeFormat()
        }

        binding.directoriesEmptyPlaceholder.setTextColor(getProperTextColor())
        binding.directoriesEmptyPlaceholder2.setTextColor(primaryColor)
        binding.directoriesSwitchSearching.setTextColor(primaryColor)
        binding.directoriesSwitchSearching.underlineText()
        binding.directoriesEmptyPlaceholder2.bringToFront()

        val wasDefaultFolderCheckedBeforeResume = mWasDefaultFolderChecked
        if (!binding.mainMenu.isSearchOpen && !spaceChanged) {
            refreshMenuItems()
            if (mIsRemovedLockNoticeShowing) {
                mResumeGalleryAfterRemovedLockNotice = true
            } else {
                tryLoadGallery()
            }
        }

        if (wasDefaultFolderCheckedBeforeResume && !spaceChanged) {
            saveMainActivityBrowsingState()
        }

        if (!mIsInPickMode && config.searchAllFilesByDefault) {
            binding.mainMenu.updateHintText(getString(org.fossify.commons.R.string.search_files))
        } else {
            binding.mainMenu.updateHintText(getString(org.fossify.commons.R.string.search_folders))
        }
    }

    override fun onPause() {
        super.onPause()
        if (!mIsThirdPartyIntent && !mIsInPickMode && mWasDefaultFolderChecked && !mReloadDirsOnResume) {
            saveMainActivityScrollState()
        }
        binding.directoriesRefreshLayout.isRefreshing = false
        synchronized(mDirsFetchLock) {
            mIsGettingDirs = false
        }
        storeStateVariables()
        mLastMediaHandler.removeCallbacksAndMessages(null)
    }

    override fun onStop() {
        mScreenTransition.cancel()
        super.onStop()

        if (mSnapDrawerClosedOnStop) {
            mSnapDrawerClosedOnStop = false
            mSpacesDrawerHelper?.closeDrawer(animate = false)
        }

        if (mShouldRefreshDirsOnStop) {
            mShouldRefreshDirsOnStop = false
            setupLayoutManager()
            setupAdapter(mDirs, forceRecreate = true)
        }

        if (mIsInPickMode) {
            mTempShowHiddenHandler.removeCallbacksAndMessages(null)
            return
        }

        if (config.temporarilyShowHidden || config.tempSkipDeleteConfirmation || config.temporarilyShowExcluded) {
            mTempShowHiddenHandler.postDelayed({
                config.temporarilyShowHidden = false
                config.temporarilyShowExcluded = false
                config.tempSkipDeleteConfirmation = false
                config.tempSkipRecycleBin = false
            }, SHOW_TEMP_HIDDEN_DURATION)
        } else {
            mTempShowHiddenHandler.removeCallbacksAndMessages(null)
        }
    }

    override fun onDestroy() {
        mSpaceSwitchTransition.cancel()
        super.onDestroy()
        if (!isChangingConfigurations) {
            if (mIsInPickMode) {
                restoreOriginalActiveSpace()
                mLastMediaFetcher?.shouldStop = true
                mTempShowHiddenHandler.removeCallbacksAndMessages(null)
                return
            }
            config.temporarilyShowHidden = false
            config.temporarilyShowExcluded = false
            config.tempSkipDeleteConfirmation = false
            config.tempSkipRecycleBin = false
            mTempShowHiddenHandler.removeCallbacksAndMessages(null)
            removeTempFolder()
            unregisterFileUpdateListener()

            if (!config.showAll) {
                mLastMediaFetcher?.shouldStop = true
                GalleryDatabase.destroyInstance()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SAVED_CURRENT_PATH_PREFIX, mCurrentPathPrefix)
        outState.putStringArrayList(SAVED_OPENED_SUBFOLDERS, mOpenedSubfolders)
        outState.putBoolean(SAVED_WAS_DEFAULT_FOLDER_CHECKED, mWasDefaultFolderChecked)
        outState.putString(SAVED_DISPLAYED_SPACE_ID, mDisplayedSpaceId)
        outState.putBoolean(SAVED_RELOAD_DIRS_ON_RESUME, mReloadDirsOnResume)
        outState.putBoolean(SAVED_MEDIA_LAUNCHED_IN_SHOW_ALL, mMediaLaunchedInShowAll)
        outState.putString(SAVED_MEDIA_LAUNCH_SPACE_ID, mMediaLaunchSpaceId)
        outState.putBoolean(SAVED_OWNS_PICK_DESTINATION_RECOVERY_STATE, mOwnsPickDestinationRecoveryState)
        if (mIsPickSourceIntent) {
            outState.putStringArrayList(SAVED_PICKED_SOURCE_PATHS, ArrayList(mPickedSourcePaths))
        }
        mOriginalActiveSpaceId?.let {
            outState.putString(SAVED_ORIGINAL_ACTIVE_SPACE_ID, it)
        }
        val scrollToSave = mPendingMainScrollRestore ?: if (!mReloadDirsOnResume) {
            currentMainScrollPosition()
        } else {
            null
        }
        scrollToSave?.let { scroll ->
            outState.putInt(SAVED_PENDING_MAIN_SCROLL_POSITION, scroll.position)
            outState.putInt(SAVED_PENDING_MAIN_SCROLL_OFFSET, scroll.offset)
        }
    }

    override fun onBackPressedCompat(): Boolean {
        if (mSpacesDrawerHelper?.handleBackPressed() == true) {
            return true
        }
        if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            return true
        }
        if (mCurrentPathPrefix.isNotEmpty() || mOpenedSubfolders.size > 1) {
            mScreenTransition.play(isClosing = true, backgroundColor = getProperBackgroundColor()) {
                if (mOpenedSubfolders.size > 1) {
                    mOpenedSubfolders.removeAt(mOpenedSubfolders.lastIndex)
                    mCurrentPathPrefix = mOpenedSubfolders.last()
                } else {
                    mOpenedSubfolders = arrayListOf("")
                    mCurrentPathPrefix = ""
                }
                mPendingMainScrollRestore = null
                updateDestinationUi()
                saveMainActivityBrowsingState(mainScrollPosition = null)
                setupAdapter(mDirs)
            }
            return true
        }
        if (mIsInPickMode) {
            restoreOriginalActiveSpace()
            return false
        }
        appLockManager.lock()
        return false
    }

    private fun handleOpenSubfoldersResult(resultData: Intent) {
        mShouldRefreshDirsOnStop = false
        if (mIsPickSourceIntent) {
            updatePickedSourcePathsFromIntent(resultData)
        }
        val pathToOpen = resultData.getStringExtra(DIRECTORY_PATH).orEmpty()
        // the media screen can switch spaces in place, the returned folder belongs to the space active now
        val targetSpaceId = config.getActiveSpace()?.id.orEmpty()
        if (mDisplayedSpaceId != targetSpaceId) {
            showSubfolderOfSpace(targetSpaceId, pathToOpen)
            return
        }

        if (pathToOpen.isNotEmpty() && config.getSpaceGroupDirectSubfolders()) {
            if (!mCurrentPathPrefix.equals(pathToOpen, ignoreCase = true)) {
                mCurrentPathPrefix = pathToOpen
                if (!mOpenedSubfolders.lastOrNull().equals(pathToOpen, ignoreCase = true)) {
                    mOpenedSubfolders.add(pathToOpen)
                }
                mPendingMainScrollRestore = null
                saveMainActivityBrowsingState()
                setupAdapter(mDirs, forceRecreate = true)
            }
        }
    }

    // only prepares the state, onResume runs right after the result and loads the folders of the new space
    private fun showSubfolderOfSpace(spaceId: String, pathToOpen: String) {
        if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
        }
        invalidateDirectoryFetch()

        mDisplayedSpaceId = spaceId
        val savedSubfolders = if (config.rememberSpaceDirectory) {
            config.getSpaceBrowsingState(spaceId)?.openedSubfolders.orEmpty()
        } else {
            emptyList()
        }
        mOpenedSubfolders = validateSubfoldersForSpace(savedSubfolders, config.getActiveSpace())
        if (
            pathToOpen.isNotEmpty() &&
            config.getSpaceGroupDirectSubfolders() &&
            !mOpenedSubfolders.last().equals(pathToOpen, ignoreCase = true)
        ) {
            mOpenedSubfolders.add(pathToOpen)
        }
        mCurrentPathPrefix = mOpenedSubfolders.last()

        // nothing from the previous space may be shown or captured as the scroll position of this one
        mDirs = ArrayList()
        mDirsIgnoringSearch = ArrayList()
        clearDirectoriesAdapter()
        mPendingMainScrollRestore = null
        mReloadDirsOnResume = true
        saveMainActivityBrowsingState(mainScrollPosition = null)
    }

    private fun handlePickMediaResult(resultData: Intent) {
        if (mIsPickSourceIntent) {
            finishWithPickedMedia(resultData)
            return
        }

        val resultIntent = Intent()
        var resultUri: Uri? = null
        if (mIsThirdPartyIntent) {
            when {
                intent.extras?.containsKey(MediaStore.EXTRA_OUTPUT) == true
                        && intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0 -> {
                    resultUri = fillExtraOutput(resultData)
                }

                resultData.extras?.containsKey(PICKED_PATHS) == true -> {
                    fillPickedPaths(resultData, resultIntent)
                }

                else -> fillIntentPath(resultData, resultIntent)
            }
        }

        if (resultUri != null) {
            resultIntent.data = resultUri
            resultIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun refreshMenuItems() {
        val activeSpace = config.getActiveSpace()
        if (!mIsThirdPartyIntent && !mIsInPickMode) {
            binding.mainMenu.requireToolbar().menu.apply {
                findItem(R.id.column_count).isVisible = config.viewTypeFolders == VIEW_TYPE_GRID
                findItem(R.id.set_as_default_folder).isVisible = config.defaultFolder.isNotEmpty()
                findItem(R.id.open_vault)?.isVisible = !mIsInPickMode && !mIsPickImageIntent && !mIsPickVideoIntent && !mIsGetImageContentIntent
                findItem(R.id.open_recycle_bin).isVisible =
                    config.useRecycleBin && !config.showRecycleBinAtFolders
                findItem(R.id.add_folder_to_space)?.isVisible = activeSpace != null
                findItem(R.id.add_photos_to_space)?.isVisible = activeSpace != null
                findItem(R.id.remove_folder_from_space)?.isVisible =
                    activeSpace != null && activeSpace.folders.isNotEmpty()
            }
        }

        binding.mainMenu.requireToolbar().menu.apply {
            if (mIsThirdPartyIntent || mIsInPickMode) {
                findItem(R.id.show_all)?.isVisible = mIsThirdPartyIntent
                findItem(R.id.other_folder)?.isVisible = mIsPickDestinationIntent
            }
            findItem(R.id.temporarily_show_hidden).isVisible = !config.shouldShowHidden
            findItem(R.id.stop_showing_hidden).isVisible =
                (!isRPlus() || isExternalStorageManager()) && config.temporarilyShowHidden

            findItem(R.id.temporarily_show_excluded).isVisible = !config.temporarilyShowExcluded
            findItem(R.id.stop_showing_excluded).isVisible = config.temporarilyShowExcluded
        }
    }

    private fun setupOptionsMenu() {
        val menuId = if (mIsThirdPartyIntent || mIsInPickMode) {
            R.menu.menu_main_intent
        } else {
            R.menu.menu_main
        }

        binding.mainMenu.requireToolbar().inflateMenu(menuId)
        binding.mainMenu.setupMenu()

        binding.mainMenu.onSearchOpenListener = {
            mSpacesDrawerHelper?.setSearchLocked(true)
            if (!mIsInPickMode && config.searchAllFilesByDefault) {
                launchSearchActivity()
            }
        }

        binding.mainMenu.onSearchClosedListener = {
            mSpacesDrawerHelper?.setSearchLocked(false)
        }

        binding.mainMenu.onSearchTextChangedListener = { text ->
            setupAdapter(mDirsIgnoringSearch, text)
            binding.directoriesRefreshLayout.isEnabled =
                text.isEmpty() && config.enablePullToRefresh && !mSpaceSwitchInteractionGuard.isInteractionLocked()
            binding.directoriesSwitchSearching.beVisibleIf(!mIsInPickMode && text.isNotEmpty())
        }

        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.sort -> showSortingDialog()
                R.id.filter -> showFilterMediaDialog()
                R.id.open_spaces -> mSpacesDrawerHelper?.openDrawer()
                R.id.other_folder -> showOtherFolderPicker()
                R.id.add_folder_to_space -> addFolderToActiveSpace()
                R.id.add_photos_to_space -> addPhotosToActiveSpace()
                R.id.remove_folder_from_space -> showRemoveFoldersFromSpaceDialog()
                R.id.show_all -> showAllMedia()
                R.id.change_view_type -> changeViewType()
                R.id.temporarily_show_hidden -> tryToggleTemporarilyShowHidden()
                R.id.stop_showing_hidden -> tryToggleTemporarilyShowHidden()
                R.id.temporarily_show_excluded -> tryToggleTemporarilyShowExcluded()
                R.id.stop_showing_excluded -> tryToggleTemporarilyShowExcluded()
                R.id.create_new_folder -> createNewFolder()
                R.id.open_recycle_bin -> openRecycleBin()
                R.id.open_vault -> startActivity(Intent(this, VaultActivity::class.java))
                R.id.column_count -> changeColumnCount()
                R.id.set_as_default_folder -> setAsDefaultFolder()
                R.id.settings -> launchSettings()
                R.id.about -> launchAbout()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
        mSelectionHeaderMorphHelper?.updateColors()
        mSpacesDrawerHelper?.updateColors()
        mSelectionActionBarHelper?.updateColors()
        if (mIsInPickMode) {
            val primaryColor = getProperPrimaryColor()
            val contrastColor = primaryColor.getContrastColor()
            val textColor = getProperTextColor()
            val backgroundColor = getProperBackgroundColor()
            val bannerSurfaceColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.08f)
            val bannerStrokeColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.24f)
            val dockSurfaceColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.08f)
            val cancelSurfaceColor = ColorUtils.blendARGB(dockSurfaceColor, textColor, 0.07f)
            binding.destinationHeaderHolder.setCardBackgroundColor(bannerSurfaceColor)
            binding.destinationHeaderHolder.strokeColor = bannerStrokeColor
            binding.destinationIcon.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(primaryColor.adjustAlpha(0.16f))
            }
            binding.destinationIcon.imageTintList = ColorStateList.valueOf(primaryColor)
            binding.destinationTitle.setTextColor(textColor)
            binding.destinationCurrentPath.setTextColor(textColor)
            binding.destinationFabHolder.setCardBackgroundColor(dockSurfaceColor)
            binding.destinationFabHolder.strokeColor = textColor.adjustAlpha(0.14f)
            binding.destinationCancelFab.backgroundTintList = ColorStateList.valueOf(cancelSurfaceColor)
            binding.destinationCancelFab.setTextColor(textColor)
            binding.destinationCancelFab.iconTint = ColorStateList.valueOf(textColor)
            binding.destinationCancelFab.rippleColor = ColorStateList.valueOf(textColor.adjustAlpha(0.16f))
            binding.destinationConfirmFab.backgroundTintList = ColorStateList.valueOf(primaryColor)
            binding.destinationConfirmFab.setTextColor(contrastColor)
            binding.destinationConfirmFab.iconTint = ColorStateList.valueOf(contrastColor)
            binding.destinationConfirmFab.rippleColor = ColorStateList.valueOf(contrastColor.adjustAlpha(0.20f))
        }
    }

    private fun getRecyclerAdapter() = binding.directoriesGrid.adapter as? DirectoryAdapter

    private fun clearDirectoriesAdapter() {
        getRecyclerAdapter()?.finishActMode()
        binding.directoriesGrid.adapter = null
    }

    private fun storeStateVariables() {
        mStoredTextColor = getProperTextColor()
        mStoredPrimaryColor = getProperPrimaryColor()
        config.apply {
            mStoredAnimateGifs = animateGifs
            mStoredCropThumbnails = cropThumbnails
            mStoredScrollHorizontally = scrollHorizontally
            mStoredStyleString = "$folderStyle$showFolderMediaCount$limitFolderTitle" +
                "$viewTypeFolders$directorySorting"
        }
    }

    private fun startNewPhotoFetcher() {
        val photoFetcher = NewPhotoFetcher()
        if (!photoFetcher.isScheduled(applicationContext)) {
            photoFetcher.scheduleJob(applicationContext)
        }
    }

    private fun removeTempFolder() {
        if (config.deleteNewEmptyFoldersOnExit) {
            val foldersToCheck = LinkedHashSet<String>()
            if (config.tempFolderPath.isNotEmpty()) {
                foldersToCheck.add(config.tempFolderPath)
            }
            foldersToCheck.addAll(config.appCreatedFolders)

            foldersToCheck.forEach { deleteFolderIfEmpty(it) }

            // the folders that are not empty are regular folders now
            config.removeAppCreatedFolders(foldersToCheck)
        }

        config.tempFolderPath = ""
    }

    private fun deleteFolderIfEmpty(path: String) {
        val folder = File(path)
        if (getDoesFilePathExist(folder.absolutePath) && folder.isDirectory) {
            if (
                folder.getProperSize(true) == 0L
                && folder.getFileCount(true) == 0
                && folder.list()?.isEmpty() == true
            ) {
                toast(
                    String.format(
                        getString(org.fossify.commons.R.string.deleting_folder),
                        path
                    ), Toast.LENGTH_LONG
                )
                tryDeleteFileDirItem(folder.toFileDirItem(applicationContext), true, true) { wasSuccess ->
                    if (wasSuccess) {
                        ensureBackgroundThread {
                            if (config.removeDeletedFoldersFromSpaces(listOf(path))) {
                                runOnUiThread {
                                    // this can also run while the activity is being destroyed
                                    if (!isDestroyed && !isFinishing) {
                                        onSpaceFoldersChanged()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun checkOTGPath() {
        ensureBackgroundThread {
            if (!config.wasOTGHandled && hasPermission(getPermissionToRequest()) && hasOTGConnected() && config.OTGPath.isEmpty()) {
                getStorageDirectories().firstOrNull {
                    it.trimEnd('/') != internalStoragePath
                            && it.trimEnd('/') != sdCardPath
                }?.apply {
                    config.wasOTGHandled = true
                    val otgPath = trimEnd('/')
                    config.OTGPath = otgPath
                    config.addIncludedFolder(otgPath)
                }
            }
        }
    }

    private fun checkDefaultSpamFolders() {
        if (!config.spamFoldersChecked) {
            val spamFolders = arrayListOf(
                "/storage/emulated/0/Android/data/com.facebook.orca/files/stickers"
            )

            val otgPath = config.OTGPath
            spamFolders.forEach {
                if (getDoesFilePathExist(it, otgPath)) {
                    config.addExcludedFolder(it)
                }
            }
            config.spamFoldersChecked = true
        }
    }

    private fun resumeAfterRemovedLockNotice() {
        if (!mResumeGalleryAfterRemovedLockNotice) {
            return
        }
        mResumeGalleryAfterRemovedLockNotice = false
        if (isFinishing || isDestroyed || binding.mainMenu.isSearchOpen) {
            return
        }
        refreshMenuItems()
        tryLoadGallery()
    }

    private fun tryLoadGallery() {
        // avoid calling anything right after granting the permission, it will be called from onResume()
        val wasMissingPermission =
            config.appRunCount == 1 && !hasAllPermissions(getPermissionsToRequest())
        handleMediaPermissions {
            if (wasMissingPermission) {
                return@handleMediaPermissions
            }

            if (!mWasDefaultFolderChecked) {
                if (!mIsThirdPartyIntent && !mIsInPickMode) {
                    if (config.rememberLastDirectory) {
                        restoreSubfolderState()
                        mPendingMainScrollRestore = config.lastMainScrollPosition
                        if (!config.showAll) {
                            openLastOpenedDirectory()
                        }
                    } else if (!intent.hasExtra(SPACE_PARENT_SUBFOLDERS) && config.isHomeSpaceActive()) {
                        openDefaultFolder()
                    }
                }
                mWasDefaultFolderChecked = true
            }

            checkOTGPath()
            checkDefaultSpamFolders()

            if (config.showAll && !mIsInPickMode) {
                showAllMedia()
            } else {
                getDirectories()
            }

            setupLayoutManager()
        }
    }

    private fun captureDirectoryFetchIdentity(
        generation: Long = mSpaceFetchGeneration.incrementAndGet()
    ): DirectoryFetchIdentity {
        val activeSpace = config.getActiveSpace()
        return DirectoryFetchIdentity(
            generation = generation,
            spaceId = activeSpace?.id.orEmpty(),
            spaceFolders = activeSpace?.folders?.toList(),
            spaceExcludedFolders = activeSpace?.excludedFolders?.toList(),
            spaceFiles = activeSpace?.files?.toList(),
            spaceExcludedFiles = activeSpace?.excludedFiles?.toList(),
            shouldShowHidden = config.shouldShowHidden,
            filterMedia = config.filterMedia
        )
    }

    private fun invalidateDirectoryFetch() {
        synchronized(mDirsFetchLock) {
            mSpaceFetchGeneration.incrementAndGet()
            mShouldStopFetching = true
            mLastMediaFetcher?.shouldStop = true
            mSpaceMediaTask?.stopFetching()
            mSpaceMediaTask = null
            mFolderMediaTask?.stopFetching()
            mFolderMediaTask = null
            mIsGettingDirs = false
        }
    }

    private fun matchesSpaceSnapshot(
        activeSpace: Space?,
        fetchIdentity: DirectoryFetchIdentity
    ): Boolean {
        return activeSpace?.id.orEmpty() == fetchIdentity.spaceId &&
            activeSpace?.folders == fetchIdentity.spaceFolders &&
            activeSpace?.excludedFolders == fetchIdentity.spaceExcludedFolders &&
            activeSpace?.files == fetchIdentity.spaceFiles &&
            activeSpace?.excludedFiles == fetchIdentity.spaceExcludedFiles &&
            config.shouldShowHidden == fetchIdentity.shouldShowHidden &&
            config.filterMedia == fetchIdentity.filterMedia
    }

    private fun isCurrentDirectoryFetchLocked(fetchGeneration: Long): Boolean {
        return fetchGeneration == mSpaceFetchGeneration.get() && !isDestroyed && !isFinishing
    }

    private fun isCurrentDirectoryFetch(fetchGeneration: Long): Boolean {
        return synchronized(mDirsFetchLock) {
            isCurrentDirectoryFetchLocked(fetchGeneration)
        }
    }

    private fun shouldContinueDirectoryFetch(fetchIdentity: DirectoryFetchIdentity): Boolean {
        return synchronized(mDirsFetchLock) {
            !mShouldStopFetching &&
                isCurrentDirectoryFetchLocked(fetchIdentity.generation) &&
                config.getActiveSpace()?.id.orEmpty() == fetchIdentity.spaceId
        }
    }

    private fun getDirectories() {
        val fetchGeneration: Long
        synchronized(mDirsFetchLock) {
            if (mIsGettingDirs) {
                return
            }

            mShouldStopFetching = true
            mIsGettingDirs = true
            fetchGeneration = mSpaceFetchGeneration.incrementAndGet()
        }

        val respectActiveSpace = true
        val fetchIdentity = captureDirectoryFetchIdentity(fetchGeneration)
        val getImages = mIsPickImageIntent || mIsGetImageContentIntent
        val getVideos = mIsPickVideoIntent || mIsGetVideoContentIntent

        // empty folders are of no use when another app is picking media
        val includeEmptyFolders = !mIsThirdPartyIntent
        getCachedDirectories(
            getVideosOnly = getVideos && !getImages,
            getImagesOnly = getImages && !getVideos,
            respectActiveSpace = respectActiveSpace,
            includeEmptyFolders = includeEmptyFolders
        ) {
            gotDirectories(
                addTempFolderIfNeeded(
                    dirs = it,
                    respectActiveSpace = respectActiveSpace,
                    includeCreatedFolders = includeEmptyFolders,
                    includePendingEmptyFolders = includeEmptyFolders
                ),
                fetchIdentity
            )
        }
    }

    private fun launchSearchActivity() {
        hideKeyboard()
        Intent(this, SearchActivity::class.java).apply {
            startActivity(this)
        }

        binding.mainMenu.postDelayed({
            binding.mainMenu.closeSearch()
        }, 500)
    }

    private fun showSortingDialog() {
        ChangeSortingDialog(this, true, false) {
            clearDirectoriesAdapter()
            if (config.directorySorting and SORT_BY_DATE_MODIFIED != 0 || config.directorySorting and SORT_BY_DATE_TAKEN != 0) {
                getDirectories()
            } else {
                val fetchIdentity = captureDirectoryFetchIdentity()
                ensureBackgroundThread {
                    gotDirectories(getCurrentlyDisplayedDirs(), fetchIdentity)
                }
            }

            getRecyclerAdapter()?.directorySorting = config.directorySorting
        }
    }

    private fun showFilterMediaDialog() {
        FilterMediaDialog(this) {
            clearFolderMedia()
            invalidateDirectoryFetch()
            binding.directoriesRefreshLayout.isRefreshing = true
            clearDirectoriesAdapter()
            getDirectories()
        }
    }

    private fun showAllMedia() {
        config.showAll = true
        Intent(this, MediaActivity::class.java).apply {
            putExtra(DIRECTORY, "")
            putExtra(SHOW_ALL, true)

            if (mIsThirdPartyIntent) {
                handleMediaIntent(this)
            } else {
                hideKeyboard()
                startActivity(this)
                finish()
            }
        }
    }

    private fun changeViewType() {
        val currentPath = mCurrentPathPrefix
        val spaceId = config.getActiveSpace()?.id.orEmpty()
        ChangeViewTypeDialog(this, true, currentPath, spaceId, allowIncludeSubfolders = !mIsInPickMode) {
            if (!mIsInPickMode && currentPath.isNotEmpty() && config.getFolderIncludeSubfolders(currentPath) && currentPath != config.tempFolderPath) {
                if (mOpenedSubfolders.size > 1) {
                    mOpenedSubfolders.removeAt(mOpenedSubfolders.lastIndex)
                }
                mCurrentPathPrefix = mOpenedSubfolders.last()
                mShouldRefreshDirsOnStop = true
                mIsGridBehindNavigation = true
                itemClicked(currentPath)
            } else {
                refreshMenuItems()
                setupLayoutManager()
                clearDirectoriesAdapter()
                if (!config.getSpaceGroupDirectSubfolders(spaceId) && mCurrentPathPrefix.isNotEmpty()) {
                    mOpenedSubfolders = arrayListOf("")
                    mCurrentPathPrefix = ""
                    mPendingMainScrollRestore = null
                    saveMainActivityBrowsingState()
                    updateDestinationUi()
                    setupAdapter(mDirs)
                } else {
                    updateDestinationUi()
                    setupAdapter(getRecyclerAdapter()?.dirs ?: mDirs)
                }
            }
        }
    }

    private fun tryToggleTemporarilyShowHidden() {
        if (config.temporarilyShowHidden) {
            toggleTemporarilyShowHidden(false)
        } else {
            if (isRPlus() && !isExternalStorageManager()) {
                GrantAllFilesDialog(this)
            } else {
                handleHiddenFolderPasswordProtection {
                    toggleTemporarilyShowHidden(true)
                }
            }
        }
    }

    private fun toggleTemporarilyShowHidden(show: Boolean) {
        mLoadedInitialPhotos = false
        mLoadedSpaceMedia = false
        config.temporarilyShowHidden = show
        clearFolderMedia()
        invalidateDirectoryFetch()
        clearDirectoriesAdapter()
        getDirectories()
        refreshMenuItems()
    }

    private fun tryToggleTemporarilyShowExcluded() {
        if (config.temporarilyShowExcluded) {
            toggleTemporarilyShowExcluded(false)
        } else {
            handleExcludedFolderPasswordProtection {
                toggleTemporarilyShowExcluded(true)
            }
        }
    }

    private fun toggleTemporarilyShowExcluded(show: Boolean) {
        mLoadedInitialPhotos = false
        mLoadedSpaceMedia = false
        config.temporarilyShowExcluded = show
        clearDirectoriesAdapter()
        getDirectories()
        refreshMenuItems()
    }

    override fun deleteFolders(
        folders: ArrayList<File>,
        spaceMedia: List<Medium>,
        originatingSpaceId: String?,
        showHidden: Boolean
    ) {
        val storageRoots = getStorageRoots(this)
        val safeFolders = folders.filterTo(ArrayList()) {
            it.isDirectory && !isProtectedSystemPath(it.absolutePath, storageRoots, this)
        }

        deleteSafeFolders(safeFolders, spaceMedia, originatingSpaceId, showHidden)
    }

    // what moving these folders to the recycle bin takes, collected the same way the deletion does it. Anything
    // else inside them is deleted permanently
    override fun scanRecycleBinMove(folders: List<File>, showHidden: Boolean): Set<String> {
        val fileDirItems = folders.map { FileDirItem(it.absolutePath, it.name, true) }
        return collectFolderMediaItems(
            fileDirItems, emptyList(), includeAllMedia = false, showHidden = showHidden
        ).mapTo(HashSet()) { it.path }
    }

    private fun deleteSafeFolders(
        safeFolders: ArrayList<File>,
        spaceMedia: List<Medium>,
        originatingSpaceId: String?,
        showHidden: Boolean
    ) {
        val fileDirItems = safeFolders
            .mapTo(ArrayList(safeFolders.size)) { FileDirItem(it.absolutePath, it.name, true) }

        val totalEntries = fileDirItems.size + spaceMedia.size
        if (totalEntries == 0) {
            return
        }

        val useRecycleBin = config.useRecycleBin && !config.tempSkipRecycleBin
        val needsOverlay = fileDirItems.isNotEmpty() || isBulkOperation(spaceMedia.map { it.path })
        val busy = if (needsOverlay) {
            val message = if (useRecycleBin) R.string.busy_moving_to_bin else R.string.busy_deleting
            BusyOverlay(this, message).apply { show() }
        } else {
            val baseString = if (useRecycleBin) {
                org.fossify.commons.R.plurals.moving_items_into_bin
            } else {
                org.fossify.commons.R.plurals.deleting_items
            }
            toast(resources.getQuantityString(baseString, totalEntries, totalEntries))
            null
        }

        // on Android 11+ without all-files access only the contained media can be removed, not the folders
        val canRemoveFolders = !isRPlus() || isExternalStorageManager()
        if (useRecycleBin) {
            ensureBackgroundThread {
                // only the visible media is binned, everything else is deleted permanently with its folder
                val portraitCoverPaths = HashSet<String>()
                val itemsToDelete = collectFolderMediaItems(
                    fileDirItems, spaceMedia, includeAllMedia = false,
                    showHidden = showHidden, portraitCoverPaths = portraitCoverPaths
                )
                markPortraitCovers(portraitCoverPaths)
                val pathsToDelete = ArrayList<String>(itemsToDelete.size)
                itemsToDelete.mapTo(pathsToDelete) { it.path }

                ensureSpaceMediaInDB(spaceMedia)
                checkRecycleBinAccepts(
                    paths = pathsToDelete,
                    onCheckFailed = {
                        busy?.dismiss()
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    },
                    onNameClash = { busy?.dismiss() }
                ) {
                    val renamedPaths = ArrayList<String>()
                    movePathsInRecycleBin(pathsToDelete, tryMove = true, movedByRename = renamedPaths) { wasSuccess ->
                        if (wasSuccess) {
                            // only copied files still have a source, a file now at a renamed path is a different one
                            val renamed = renamedPaths.toHashSet()
                            val remainingItems = itemsToDelete.filterTo(ArrayList()) { it.path !in renamed }
                            deleteFilteredFileDirItems(
                                remainingItems, safeFolders, spaceMedia, originatingSpaceId, true,
                                removeFolders = canRemoveFolders,
                                sourcePaths = itemsToDelete.map { it.path },
                                busy = busy
                            )
                        } else {
                            // nothing is deleted after a failed transfer. Rolled back copies and untouched files keep
                            // their Space references, only the files that were really moved to the bin leave the Space
                            val movedPaths = renamedPaths.toHashSet()
                            val movedSpacePaths = spaceMedia.map { it.path }.filter { it in movedPaths }
                            ensureBackgroundThread {
                                if (movedSpacePaths.isNotEmpty()) {
                                    originatingSpaceId?.let { spaceId ->
                                        config.removeFilesFromSpace(spaceId, movedSpacePaths)
                                    }
                                }

                                runOnUiThread {
                                    busy?.dismiss()
                                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                                    if (movedSpacePaths.isNotEmpty()) {
                                        onSpaceFoldersChanged()
                                    } else {
                                        refreshItems()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (isRPlus() && !isExternalStorageManager()) {
            ensureBackgroundThread {
                val itemsToDelete = collectFolderMediaItems(
                    fileDirItems, spaceMedia, includeAllMedia = true, showHidden = showHidden
                )
                runOnUiThread {
                    deleteFilteredFileDirItems(
                        itemsToDelete, safeFolders, spaceMedia, originatingSpaceId, false,
                        removeFolders = false,
                        busy = busy
                    )
                }
            }
        } else {
            val folderPaths = safeFolders.map { file -> file.absolutePath }
            val externalSpaceMedia = spaceMedia
                .filter { medium -> !medium.path.isPathInSpace(folderPaths) }
                .mapTo(ArrayList()) { medium -> medium.toFileDirItem() }
            deleteFilteredFileDirItems(
                externalSpaceMedia, safeFolders, spaceMedia, originatingSpaceId, false,
                removeFolders = true,
                busy = busy
            )
        }
    }

    private fun collectFolderMediaItems(
        fileDirItems: List<FileDirItem>,
        spaceMedia: List<Medium>,
        includeAllMedia: Boolean,
        showHidden: Boolean,
        portraitCoverPaths: MutableSet<String> = HashSet()
    ): ArrayList<FileDirItem> {
        val itemsToDelete = ArrayList<FileDirItem>()
        val seenPaths = HashSet<String>()
        val filter = config.filterMedia
        // with includeAllMedia every media file is already a candidate and nothing is deleted recursively
        val showPortraits = !includeAllMedia && filter and TYPE_PORTRAITS != 0
        // the same visibility the gallery uses, a subfolder with a .nomedia file hides its media and its own subfolders.
        // Deleting through scoped storage (includeAllMedia) is not limited to what the gallery shows.
        val hidesNoMediaFolders = !includeAllMedia && !showHidden
        val noMediaFolders = if (hidesNoMediaFolders) {
            getNoMediaFoldersSync().mapTo(HashSet()) { it.lowercase() }
        } else {
            emptySet<String>()
        }
        val includedFolders = config.includedFolders
        val canCheckNoMediaFiles = !isRPlus() || isExternalStorageManager()
        val rootPaths = fileDirItems.filter { it.isDirectory }.mapTo(HashSet()) { File(it.path).path }
        // the selected folders were chosen on purpose, only what is inside them can be hidden
        val isHiddenByNoMedia = { dir: File ->
            hidesNoMediaFolders &&
                dir.path !in rootPaths &&
                includedFolders.none { it.equals(dir.absolutePath, ignoreCase = true) } &&
                (dir.absolutePath.lowercase() in noMediaFolders || (canCheckNoMediaFiles && File(dir, NOMEDIA).exists()))
        }

        val queue = ArrayDeque<File>()
        fileDirItems
            .filter { it.isDirectory }
            .map { File(it.path) }
            .distinctBy { it.path }
            .forEach { queue.addLast(it) }

        while (queue.isNotEmpty()) {
            val dir = queue.removeFirst()
            if (isHiddenByNoMedia(dir)) {
                continue
            }

            val files = dir.listFiles() ?: continue

            // MediaFetcher shows a portrait folder through its cover, whatever the type filter says. A visible portrait
            // is binned as a whole, and when its cover can't be binned it is treated like any other folder.
            val portraitCover = if (
                showPortraits && dir.name.startsWith("img_", true)
            ) {
                files.firstOrNull { it.name.contains("cover", true) } ?: files.firstOrNull()
            } else {
                null
            }
            val isVisiblePortrait = portraitCover != null &&
                portraitCover.isFile && portraitCover.absolutePath.isMediaFile() &&
                (showHidden || !portraitCover.name.startsWith('.'))
            if (portraitCover != null && isVisiblePortrait) {
                portraitCoverPaths.add(portraitCover.absolutePath)
            }

            files.forEach { file ->
                if (!includeAllMedia && !showHidden && file.name.startsWith('.')) {
                    return@forEach
                }

                if (file.isDirectory) {
                    if (!Files.isSymbolicLink(file.toPath())) {
                        queue.addLast(file)
                    }
                } else if (file.absolutePath.isMediaFile()) {
                    val matchesFilter = includeAllMedia || isVisiblePortrait || (
                        (file.isImageFast() && filter and TYPE_IMAGES != 0) ||
                            (file.isVideoFast() && filter and TYPE_VIDEOS != 0) ||
                            (file.isGif() && filter and TYPE_GIFS != 0) ||
                            (file.isRawFast() && filter and TYPE_RAWS != 0) ||
                            (file.isSvg() && filter and TYPE_SVGS != 0)
                        )
                    if (matchesFilter) {
                        val item = file.toFileDirItem(applicationContext)
                        if (seenPaths.add(item.path)) {
                            itemsToDelete.add(item)
                        }
                    }
                }
            }
        }

        spaceMedia.forEach { medium ->
            if (seenPaths.add(medium.path)) {
                itemsToDelete.add(medium.toFileDirItem())
            }
        }
        return itemsToDelete
    }

    // The bin lists a file by the type that was saved with it, so a visible portrait cover has to be saved as a portrait
    // before it is binned. Otherwise it is hidden from the bin when only Portraits is enabled.
    private fun markPortraitCovers(paths: Collection<String>) {
        paths.forEach { path ->
            try {
                val existing = mediaDB.getMediaFromFullPaths(listOf(path)).firstOrNull()
                if (existing == null) {
                    val file = File(path)
                    if (file.exists()) {
                        val medium = createMediumFromPath(path, file.lastModified(), file.lastModified())
                        medium.type = TYPE_PORTRAITS
                        mediaDB.insert(medium)
                    }
                } else if (existing.type != TYPE_PORTRAITS) {
                    mediaDB.updateType(path, TYPE_PORTRAITS)
                }
            } catch (ignored: Exception) {
            }
        }
    }

    private fun ensureSpaceMediaInDB(spaceMedia: List<Medium>) {
        if (spaceMedia.isEmpty()) return

        val existingDbPaths = HashSet<String>(spaceMedia.size)
        spaceMedia.map { it.path }.distinct().chunked(900).forEach { chunk ->
            try {
                mediaDB.getMediaFromFullPaths(chunk).forEach { medium ->
                    existingDbPaths.add(medium.path.lowercase())
                }
            } catch (ignored: Exception) {
            }
        }

        val missingMedia = spaceMedia.filter { medium ->
            existingDbPaths.add(medium.path.lowercase())
        }
        if (missingMedia.isNotEmpty()) {
            try {
                mediaDB.insertAll(missingMedia)
            } catch (ignored: Exception) {
            }
        }
    }

    // the folders created from the app are tracked to keep them listed while they are empty, that has to end once
    // they are deleted, together with the ones inside them
    private fun forgetDeletedCreatedFolders(deletedPaths: Collection<String>) {
        if (deletedPaths.isEmpty()) {
            return
        }

        val isDeleted = { path: String ->
            deletedPaths.any { path.equals(it, true) || path.startsWith("${it.trimEnd('/')}/", true) }
        }

        val tempFolderPath = config.tempFolderPath
        if (tempFolderPath.isNotEmpty() && isDeleted(tempFolderPath)) {
            config.tempFolderPath = ""
        }

        config.removeAppCreatedFolders(config.appCreatedFolders.filter(isDeleted))
    }

    private fun deleteFilteredFileDirItems(
        fileDirItems: ArrayList<FileDirItem>,
        folders: ArrayList<File>,
        spaceMedia: List<Medium> = emptyList(),
        originatingSpaceId: String? = config.getActiveSpace()?.id,
        useRecycleBin: Boolean = config.useRecycleBin && !config.tempSkipRecycleBin,
        removeFolders: Boolean,
        // every path that was emptied by this deletion, including the ones moved away by a rename
        sourcePaths: Collection<String> = fileDirItems.map { it.path },
        busy: BusyOverlay? = null
    ) {
        val otgPath = config.OTGPath
        var hadDeleteFailure = false
        // subfolders can be removed even when the selected folder stays, so their references are cleared too
        val removedSubfolders = ArrayList<String>()
        val finishDeleteFolders = {
            ensureBackgroundThread {
                if (useRecycleBin) {
                    revertRecycleBinCopies(fileDirItems.map { it.path })
                }

                val deletedFolderPaths = folders
                    .map { it.absolutePath }
                    .filter { !getDoesFilePathExist(it, otgPath) }
                    .plus(removedSubfolders)
                    .distinct()

                deletedFolderPaths.forEach { path ->
                    directoryDB.deleteDirPath(path)
                    // the folder is gone, so are its live rows. Recycle bin records are not matched by this query
                    val normalized = path.trimEnd('/')
                    val escaped = normalized
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                    mediaDB.deleteMediaInDirectory(normalized, "$escaped/%")
                }

                // a parent that was only listed through its subfolders has to stay once all of them are gone
                keepEmptiedParentFolders(deletedFolderPaths)
                forgetDeletedCreatedFolders(deletedFolderPaths)

                if (!removeFolders && !useRecycleBin) {
                    fileDirItems
                        .filter { !getDoesFilePathExist(it.path, otgPath) }
                        .forEach { mediaDB.deleteMediumPath(it.path) }
                }

                val removedFromSpaces = if (deletedFolderPaths.isNotEmpty()) {
                    config.removeDeletedFoldersFromSpaces(deletedFolderPaths)
                } else {
                    false
                }

                val deletedSpaceMediaPaths = spaceMedia.map { it.path }.filter {
                    !getDoesFilePathExist(it, otgPath)
                }

                if (deletedSpaceMediaPaths.isNotEmpty()) {
                    originatingSpaceId?.let { spaceId ->
                        config.removeFilesFromSpace(spaceId, deletedSpaceMediaPaths)
                    }
                    if (!useRecycleBin) {
                        deletedSpaceMediaPaths.forEach {
                            mediaDB.deleteMediumPath(it)
                        }
                    }
                }

                runOnUiThread {
                    busy?.dismiss()
                    if (hadDeleteFailure) {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    }
                    getRecyclerAdapter()?.finishActMode()
                    if (deletedSpaceMediaPaths.isNotEmpty() || removedFromSpaces) {
                        onSpaceFoldersChanged()
                    } else {
                        refreshItems()
                    }
                }
            }
        }

        val deleteTargetFolders = {
            val foldersToDelete = if (removeFolders) {
                folders
                    .filter { it.isDirectory }
                    .mapTo(ArrayList()) { it.toFileDirItem(this) }
            } else {
                emptyList<FileDirItem>()
            }

            if (foldersToDelete.isNotEmpty()) {
                ensureBackgroundThread {
                    // a file that is at one of the emptied paths now is a replacement, not what was deleted, so the
                    // recursive stage keeps it. Folders that end up without any file are still removed.
                    val protectedPaths = sourcePaths.filterTo(HashSet()) { getDoesFilePathExist(it, otgPath) }
                    runOnUiThread {
                        deleteFoldersSequentially(
                            foldersToDelete, protectedPaths, removedSubfolders,
                            emptiedPaths = sourcePaths.toSet(), busy = busy
                        ) { wasSuccess ->
                            if (!wasSuccess) {
                                hadDeleteFailure = true
                            }
                            finishDeleteFolders()
                        }
                    }
                }
            } else {
                finishDeleteFolders()
            }
        }

        if (fileDirItems.isNotEmpty()) {
            deleteFilesBehindOverlay(fileDirItems, busy) { wasSuccess ->
                ensureBackgroundThread {
                    // success can be reported when only some files were deleted, so each path is verified
                    if (wasSuccess && fileDirItems.none { getDoesFilePathExist(it.path, otgPath) }) {
                        runOnUiThread { deleteTargetFolders() }
                    } else {
                        // deletion failed or was declined: do not empty the folders recursively, only prune
                        // the ones that hold no files (when the policy allows removing folders at all) and
                        // report the incomplete operation
                        hadDeleteFailure = true
                        if (!useRecycleBin) {
                            fileDirItems
                                .filter { !getDoesFilePathExist(it.path, otgPath) }
                                .forEach { mediaDB.deleteMediumPath(it.path) }
                        }
                        if (removeFolders) {
                            folders.forEach { deleteEmptyFolderTree(it, removedSubfolders) }
                        }
                        runOnUiThread { finishDeleteFolders() }
                    }
                }
            }
        } else {
            deleteTargetFolders()
        }
    }

    // Commons' deleteFiles never calls back when a permission prompt is declined, so the prompts are gone through here
    // with the overlay out of the way, and it only comes back once they were granted
    private fun deleteFilesBehindOverlay(
        files: List<FileDirItem>,
        busy: BusyOverlay?,
        callback: (wasSuccess: Boolean) -> Unit
    ) {
        val path = files.first().path
        val asksForSaf = handleSAFDialog(path) { safGranted ->
            if (!safGranted) {
                return@handleSAFDialog
            }

            val asksForSdk30 = checkManageMediaOrHandleSAFDialogSdk30(path) { granted ->
                if (granted) {
                    busy?.show()
                    deleteFiles(files, callback = callback)
                }
            }
            if (asksForSdk30) {
                busy?.pause()
            }
        }
        if (asksForSaf) {
            busy?.pause()
        }
    }

    private fun deleteFoldersSequentially(
        folders: List<FileDirItem>,
        keptPaths: Set<String>,
        removedSubfolders: MutableList<String>,
        index: Int = 0,
        anyFailed: Boolean = false,
        // paths that this deletion emptied, a file found at one of them is a replacement and is never deleted
        emptiedPaths: Set<String> = emptySet(),
        busy: BusyOverlay? = null,
        callback: (allOk: Boolean) -> Unit
    ) {
        if (index >= folders.size) {
            callback(!anyFailed)
            return
        }

        val folder = folders[index]
        val onFolderDone = { ok: Boolean ->
            deleteFoldersSequentially(
                folders, keptPaths, removedSubfolders, index + 1, anyFailed || !ok, emptiedPaths, busy, callback
            )
        }
        val keepsReplacement = keptPaths.any { it.startsWith(folder.path.trimEnd('/') + "/") }

        ensureBackgroundThread {
            // Commons' deleteFileBg never calls back when it removes a non-empty folder through its
            // own deleteRecursively, so the chain (space cleanup, DB cleanup, refresh) would never
            // continue. Empty the folder here first (without following symlinks) so that a plain
            // File.delete() on the empty directory is enough. The tryDeleteFileDirItem fallback
            // below reports every outcome, so onFolderDone always runs.
            var deleted = false
            var onlyKeptSubtreesLeft = false
            var keptReplacement = false
            if (!isPathOnOTG(folder.path) && !isRestrictedSAFOnlyRoot(folder.path)) {
                val dir = File(folder.path)
                if (!Files.isSymbolicLink(dir.toPath())) {
                    keptReplacement = deleteFolderContents(dir, keptPaths, emptiedPaths, removedSubfolders)
                }
                deleted = dir.delete()
                // a file can appear at an emptied path after the walk above, and the recursive fallback would delete
                // it. The folder is looked at again here, so such a replacement is kept like the ones found earlier
                if (!deleted && !keptReplacement && !Files.isSymbolicLink(dir.toPath())) {
                    keptReplacement = holdsEmptiedFile(dir, emptiedPaths)
                }
                onlyKeptSubtreesLeft = !deleted && (keepsReplacement || keptReplacement) &&
                    holdsOnlyKeptSubtrees(dir, keptPaths + emptiedPaths)
            }

            runOnUiThread {
                if (deleted) {
                    onFolderDone(true)
                } else if (keepsReplacement || keptReplacement) {
                    // a replacement stays on purpose, but anything else that could not be
                    // deleted is a failure. The recursive fallback below must be skipped, it would delete them too
                    onFolderDone(onlyKeptSubtreesLeft)
                } else {
                    // a kept path, or a file at an emptied path, is never deleted by the recursive fallback
                    val isProtected = { file: File ->
                        keptPaths.contains(file.absolutePath) ||
                            (!file.isDirectory && emptiedPaths.contains(file.absolutePath))
                    }
                    tryDeleteFileDirItem(
                        fileDirItem = folder,
                        allowDeleteFolder = true,
                        deleteFromDatabase = false,
                        isProtected = isProtected,
                        busy = busy
                    ) { ok ->
                        if (ok) {
                            onFolderDone(true)
                        } else {
                            // what stays on purpose is not a failure, anything else that is left is
                            ensureBackgroundThread {
                                val onlyKeptLeft = holdsOnlyKeptSubtrees(File(folder.path), keptPaths + emptiedPaths)
                                runOnUiThread { onFolderDone(onlyKeptLeft) }
                            }
                        }
                    }
                }
            }
        }
    }

    // true when everything left inside the folder belongs to a kept subtree or only leads to one
    private fun holdsOnlyKeptSubtrees(dir: File, keptPaths: Set<String>): Boolean {
        val children = dir.listFiles() ?: return false
        return children.isNotEmpty() && children.all { child ->
            keptPaths.contains(child.absolutePath) ||
                (
                    child.isDirectory &&
                        !Files.isSymbolicLink(child.toPath()) &&
                        keptPaths.any { it.startsWith(child.absolutePath + "/") } &&
                        holdsOnlyKeptSubtrees(child, keptPaths)
                    )
        }
    }

    // only removes directories that end up without any file, anything else is left untouched
    private fun deleteEmptyFolderTree(dir: File, removedSubfolders: MutableList<String>) {
        if (isPathOnOTG(dir.path) ||
            isRestrictedSAFOnlyRoot(dir.path) ||
            Files.isSymbolicLink(dir.toPath())
        ) {
            return
        }

        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                deleteEmptyFolderTree(child, removedSubfolders)
            }
        }
        if (dir.delete()) {
            removedSubfolders.add(dir.absolutePath)
        }
    }

    // true when a file is at one of the emptied paths, so it is not what was deleted but a replacement
    private fun holdsEmptiedFile(dir: File, emptiedPaths: Set<String>): Boolean {
        if (emptiedPaths.isEmpty()) {
            return false
        }

        val children = dir.listFiles() ?: return false
        return children.any { child ->
            if (child.isDirectory) {
                !Files.isSymbolicLink(child.toPath()) && holdsEmptiedFile(child, emptiedPaths)
            } else {
                emptiedPaths.contains(child.absolutePath)
            }
        }
    }

    // returns true when a replacement was found at an emptied path and left in place. That is checked right before
    // each delete, so a file that appeared after the deletion started is kept as well.
    private fun deleteFolderContents(
        dir: File,
        keptPaths: Set<String>,
        emptiedPaths: Set<String>,
        removedSubfolders: MutableList<String>
    ): Boolean {
        var keptReplacement = false
        val children = dir.listFiles() ?: return false
        for (child in children) {
            if (keptPaths.contains(child.absolutePath)) {
                continue
            }

            if (!child.isDirectory && emptiedPaths.contains(child.absolutePath)) {
                keptReplacement = true
                continue
            }

            val isSubfolder = child.isDirectory && !Files.isSymbolicLink(child.toPath())
            if (isSubfolder && deleteFolderContents(child, keptPaths, emptiedPaths, removedSubfolders)) {
                keptReplacement = true
            }
            if (child.delete()) {
                deleteFromMediaStore(child.absolutePath)
                if (isSubfolder) {
                    removedSubfolders.add(child.absolutePath)
                } else {
                    // only the live row is at this path, a recycle bin record is stored under its own one
                    deleteMediumWithPath(child.absolutePath)
                }
            }
        }
        return keptReplacement
    }

    private fun setupLayoutManager() {
        if (config.viewTypeFolders == VIEW_TYPE_GRID) {
            setupGridLayoutManager()
        } else {
            setupListLayoutManager()
        }

        (binding.directoriesRefreshLayout.layoutParams as RelativeLayout.LayoutParams)
            .addRule(RelativeLayout.BELOW, R.id.directories_switch_searching)
    }

    private fun setupGridLayoutManager() {
        val layoutManager = binding.directoriesGrid.layoutManager as MyGridLayoutManager
        if (config.scrollHorizontally) {
            layoutManager.orientation = RecyclerView.HORIZONTAL
            binding.directoriesRefreshLayout.layoutParams =
                RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
        } else {
            layoutManager.orientation = RecyclerView.VERTICAL
            binding.directoriesRefreshLayout.layoutParams =
                RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
        }

        layoutManager.spanCount = config.dirColumnCnt
    }

    private fun setupListLayoutManager() {
        val layoutManager = binding.directoriesGrid.layoutManager as MyGridLayoutManager
        layoutManager.spanCount = 1
        layoutManager.orientation = RecyclerView.VERTICAL
        binding.directoriesRefreshLayout.layoutParams = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        mZoomListener = null
    }

    private fun initZoomListener() {
        if (config.viewTypeFolders == VIEW_TYPE_GRID) {
            val layoutManager = binding.directoriesGrid.layoutManager as MyGridLayoutManager
            mZoomListener = object : MyRecyclerView.MyZoomListener {
                override fun zoomIn() {
                    if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                        return
                    }

                    if (layoutManager.spanCount > 1) {
                        reduceColumnCount()
                        getRecyclerAdapter()?.finishActMode()
                    }
                }

                override fun zoomOut() {
                    if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                        return
                    }

                    if (layoutManager.spanCount < MAX_COLUMN_COUNT) {
                        increaseColumnCount()
                        getRecyclerAdapter()?.finishActMode()
                    }
                }
            }
        } else {
            mZoomListener = null
        }
    }

    private fun createNewFolder() {
        if (mCurrentPathPrefix.isNotEmpty()) {
            CreateNewFolderDialog(this, mCurrentPathPrefix) { newFolderPath ->
                onNewFolderCreated(newFolderPath)
            }
        } else {
            FilePickerDialog(this, internalStoragePath, false, config.shouldShowHidden, false, true) { parentPath ->
                CreateNewFolderDialog(this, parentPath) { newFolderPath ->
                    onNewFolderCreated(newFolderPath)
                }
            }
        }
    }

    private fun onNewFolderCreated(newFolderPath: String) {
        config.tempFolderPath = newFolderPath
        config.addAppCreatedFolder(newFolderPath)

        // a folder created outside of the active space would stay hidden, so add it to the space.
        // folders created inside an already included folder are part of the space, nothing to add
        val activeSpace = config.getActiveSpace()
        if (activeSpace != null && config.addFolderToSpace(activeSpace.id, newFolderPath)) {
            mSpacesDrawerHelper?.refresh()
            refreshMenuItems()
        }

        val fetchIdentity = captureDirectoryFetchIdentity()
        val respectActiveSpace = true
        val baseDirs = synchronized(mDirsFetchLock) {
            if (mDirs.isNotEmpty()) {
                ArrayList(mDirs)
            } else {
                getCurrentlyDisplayedDirs()
            }
        }
        ensureBackgroundThread {
            gotDirectories(
                addTempFolderIfNeeded(baseDirs, respectActiveSpace = respectActiveSpace),
                fetchIdentity
            )
        }
    }

    private fun changeColumnCount() {
        val items = ArrayList<RadioItem>()
        for (i in 1..MAX_COLUMN_COUNT) {
            items.add(
                RadioItem(
                    id = i,
                    title = resources.getQuantityString(
                        org.fossify.commons.R.plurals.column_counts, i, i
                    )
                )
            )
        }

        val currentColumnCount =
            (binding.directoriesGrid.layoutManager as MyGridLayoutManager).spanCount
        RadioGroupDialog(this, items, currentColumnCount) {
            val newColumnCount = it as Int
            if (currentColumnCount != newColumnCount) {
                config.dirColumnCnt = newColumnCount
                columnCountChanged()
            }
        }
    }

    private fun increaseColumnCount() {
        config.dirColumnCnt += 1
        columnCountChanged()
    }

    private fun reduceColumnCount() {
        config.dirColumnCnt -= 1
        columnCountChanged()
    }

    private fun columnCountChanged() {
        (binding.directoriesGrid.layoutManager as MyGridLayoutManager).spanCount =
            config.dirColumnCnt
        refreshMenuItems()
        getRecyclerAdapter()?.apply {
            notifyItemRangeChanged(0, dirs.size)
        }
    }

    private fun isPickImageIntent(intent: Intent): Boolean {
        return isPickIntent(intent) && (hasImageContentData(intent) || isImageType(intent))
    }

    private fun isPickVideoIntent(intent: Intent): Boolean {
        return isPickIntent(intent) && (hasVideoContentData(intent) || isVideoType(intent))
    }

    private fun isPickIntent(intent: Intent): Boolean {
        return intent.action == Intent.ACTION_PICK
    }

    private fun isGetContentIntent(intent: Intent): Boolean {
        return intent.action == Intent.ACTION_GET_CONTENT && intent.type != null
    }

    private fun anyExtraMimeTypeStartingWith(intent: Intent, mimeTypePrefix: String): Boolean {
        return intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            ?.any { it.startsWith(mimeTypePrefix) } == true
    }

    private fun isGetImageContentIntent(intent: Intent): Boolean {
        return isGetContentIntent(intent)
                && (intent.type!!.startsWith("image/")
                || intent.type == Images.Media.CONTENT_TYPE
                || anyExtraMimeTypeStartingWith(intent, "image/"))
    }

    private fun isGetVideoContentIntent(intent: Intent): Boolean {
        return isGetContentIntent(intent)
                && (intent.type!!.startsWith("video/")
                || intent.type == Video.Media.CONTENT_TYPE
                || anyExtraMimeTypeStartingWith(intent, "video/"))
    }

    private fun isGetAnyContentIntent(intent: Intent): Boolean {
        return isGetContentIntent(intent) && intent.type == "*/*"
    }

    private fun isSetWallpaperIntent(intent: Intent?): Boolean {
        return intent?.action == Intent.ACTION_SET_WALLPAPER
    }

    private fun hasImageContentData(intent: Intent): Boolean {
        return intent.data == Images.Media.EXTERNAL_CONTENT_URI
                || intent.data == Images.Media.INTERNAL_CONTENT_URI
    }

    private fun hasVideoContentData(intent: Intent): Boolean {
        return intent.data == Video.Media.EXTERNAL_CONTENT_URI
                || intent.data == Video.Media.INTERNAL_CONTENT_URI
    }

    private fun isImageType(intent: Intent): Boolean {
        return (intent.type?.startsWith("image/") == true
                || intent.type == Images.Media.CONTENT_TYPE)
    }

    private fun isVideoType(intent: Intent): Boolean {
        return (intent.type?.startsWith("video/") == true
                || intent.type == Video.Media.CONTENT_TYPE)
    }

    private fun fillExtraOutput(resultData: Intent): Uri? {
        val file = File(resultData.data!!.path!!)
        var inputStream: InputStream? = null
        var outputStream: OutputStream? = null
        try {
            val output = IntentCompat.getParcelableExtra(intent, MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
            inputStream = FileInputStream(file)
            outputStream = contentResolver.openOutputStream(output)
            inputStream.copyTo(outputStream!!)
        } catch (e: SecurityException) {
            showErrorToast(e)
        } catch (ignored: FileNotFoundException) {
            return getFilePublicUri(file, BuildConfig.APPLICATION_ID)
        } finally {
            inputStream?.close()
            outputStream?.close()
        }

        return null
    }

    private fun fillPickedPaths(resultData: Intent, resultIntent: Intent) {
        val paths = resultData.extras!!.getStringArrayList(PICKED_PATHS)
        val uris = paths!!
            .map { getFilePublicUri(File(it), BuildConfig.APPLICATION_ID) } as ArrayList
        val clipData = ClipData(
            "Attachment",
            arrayOf("image/*", "video/*"),
            ClipData.Item(uris.removeAt(0))
        )

        uris.forEach {
            clipData.addItem(ClipData.Item(it))
        }

        resultIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        resultIntent.clipData = clipData
    }

    private fun fillIntentPath(resultData: Intent, resultIntent: Intent) {
        val data = resultData.data
        val path = if (data.toString().startsWith("/")) data.toString() else data!!.path
        val uri = getFilePublicUri(File(path!!), BuildConfig.APPLICATION_ID)
        val type = path.getMimeType()
        resultIntent.setDataAndTypeAndNormalize(uri, type)
        resultIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun itemClicked(path: String) {
        saveMainActivityScrollState()
        Intent(this, MediaActivity::class.java).apply {
            putExtra(DIRECTORY, path)
            handleMediaIntent(this)
        }
    }

    private fun handleMediaIntent(intent: Intent, options: ActivityOptionsCompat? = null) {
        hideKeyboard()
        mMediaLaunchedInShowAll = config.showAll
        mMediaLaunchSpaceId = config.activeSpaceId
        intent.apply {
            putExtra(RESPECT_ACTIVE_SPACE, true)
            putStringArrayListExtra(SPACE_PARENT_SUBFOLDERS, ArrayList(mOpenedSubfolders))
            if (mIsPickSourceIntent) {
                putExtra(IS_PICK_SOURCE_INTENT, true)
                putExtra(PICK_SOURCE_TARGET_PATH, mPickSourceTargetPath)
                putStringArrayListExtra(PICKED_PATHS, ArrayList(mPickedSourcePaths))
            }
            if (mIsSetWallpaperIntent) {
                putExtra(SET_WALLPAPER_INTENT, true)
                pickWallpaperLauncher.launch(this, options)
            } else {
                putExtra(GET_IMAGE_INTENT, mIsPickImageIntent || mIsGetImageContentIntent)
                putExtra(GET_VIDEO_INTENT, mIsPickVideoIntent || mIsGetVideoContentIntent)
                putExtra(GET_ANY_INTENT, mIsGetAnyContentIntent)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, mAllowPickingMultiple)
                pickMediaLauncher.launch(this, options)
            }
        }
    }

    private fun gotDirectories(
        newDirs: ArrayList<Directory>,
        fetchIdentity: DirectoryFetchIdentity
    ) {
        val currentSpace = config.getActiveSpace()
        if (!matchesSpaceSnapshot(currentSpace, fetchIdentity)) {
            return
        }
        val respectActiveSpace = true
        val activeSpace = if (respectActiveSpace) currentSpace else null

        synchronized(mDirsFetchLock) {
            if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                return
            }

            mIsGettingDirs = false
            mShouldStopFetching = false
        }

        if (activeSpace != null && !activeSpace.hasContent()) {
            synchronized(mDirsFetchLock) {
                if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                    return
                }

                mDirs = ArrayList()
                mDirsIgnoringSearch = ArrayList()
                mSpaceMedia = ArrayList()
                mSpaceMediaCacheKey = null
                mLoadedSpaceMedia = true
                mLoadedInitialPhotos = true
            }
            runOnUiThread {
                if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                    return@runOnUiThread
                }

                binding.directoriesRefreshLayout.isRefreshing = false
                checkPlaceholderVisibility(ArrayList())
                setupAdapter(ArrayList(), fetchGeneration = fetchIdentity.generation)
            }
            return
        }

        val hasSpaceFiles = activeSpace != null && !activeSpace.files.isNullOrEmpty()
        if (hasSpaceFiles) {
            mLoadedSpaceMedia = false
        } else {
            mSpaceMedia = ArrayList()
            mSpaceMediaCacheKey = null
            mLoadedSpaceMedia = true
        }

        if (activeSpace != null && activeSpace.folders.isEmpty()) {
            synchronized(mDirsFetchLock) {
                if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                    return
                }

                mDirs = ArrayList()
                mDirsIgnoringSearch = ArrayList()
                mLoadedInitialPhotos = true
            }
            if (hasSpaceFiles) {
                fetchSpaceMedia(fetchIdentity)
            }
            runOnUiThread {
                if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                    return@runOnUiThread
                }

                binding.directoriesRefreshLayout.isRefreshing = false
                checkPlaceholderVisibility(ArrayList())
                setupAdapter(ArrayList(), fetchGeneration = fetchIdentity.generation)
            }
            return
        }

        // if hidden item showing is disabled but all Favorite items are hidden, hide the Favorites folder
        if (!config.shouldShowHidden) {
            val favoritesFolder = newDirs.firstOrNull { it.areFavorites() }
            if (
                favoritesFolder != null
                && favoritesFolder.tmb.getFilenameFromPath().startsWith('.')
            ) {
                newDirs.remove(favoritesFolder)
            }
        }

        val dirs = getSortedDirectories(newDirs)
        synchronized(mDirsFetchLock) {
            if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                return
            }

            mDirs = ArrayList(dirs)
        }
        if (hasSpaceFiles) {
            fetchSpaceMedia(fetchIdentity)
        }
        runOnUiThread {
            if (isCurrentDirectoryFetch(fetchIdentity.generation) && shouldShowFolderMediaLoose()) {
                fetchFolderMedia(mCurrentPathPrefix)
            }
        }

        var isPlaceholderVisible = dirs.isEmpty()

        val getImages = mIsPickImageIntent || mIsGetImageContentIntent
        val getVideos = mIsPickVideoIntent || mIsGetVideoContentIntent
        val getImagesOnly = getImages && !getVideos
        val getVideosOnly = getVideos && !getImages
        if (!mIsInPickMode) {
            mIncludeSubfoldersCovers.loadCached(dirs, getImagesOnly, getVideosOnly)
        }

        runOnUiThread {
            if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                return@runOnUiThread
            }

            checkPlaceholderVisibility(dirs)
            setupAdapter(
                dirs = ArrayList(dirs),
                fetchGeneration = fetchIdentity.generation
            )
        }

        // cached folders have been loaded, recheck folders one by one starting with the first displayed
        val mediaFetcher = synchronized(mDirsFetchLock) {
            if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                return
            }

            mLastMediaFetcher?.shouldStop = true
            MediaFetcher(applicationContext).also {
                mLastMediaFetcher = it
            }
        }
        val favoritePaths = getFavoritePaths()
        val hiddenString = getString(R.string.hidden)
        val albumCovers = config.parseAlbumCovers()
        val includedFolders = config.includedFolders
        val noMediaFolders = getNoMediaFoldersSync()
        val tempFolderPath = config.tempFolderPath
        val createdFolders = config.appCreatedFolders
        val getProperFileSize = config.directorySorting and SORT_BY_SIZE != 0
        val dirPathsToRemove = ArrayList<String>()
        val dirPathsToHide = ArrayList<String>()
        val lastModifieds = mediaFetcher.getLastModifieds()
        val dateTakens = mediaFetcher.getDateTakens()

        if (
            activeSpace == null
            && config.showRecycleBinAtFolders
            && !config.showRecycleBinLast
            && !dirs.map { it.path }.contains(RECYCLE_BIN)
        ) {
            try {
                if (mediaDB.getDeletedMediaCount() > 0) {
                    val recycleBin = Directory().apply {
                        path = RECYCLE_BIN
                        name = getString(org.fossify.commons.R.string.recycle_bin)
                        location = LOCATION_INTERNAL
                    }

                    dirs.add(0, recycleBin)
                }
            } catch (ignored: Exception) {
            }
        }

        if (activeSpace == null && dirs.map { it.path }.contains(FAVORITES)) {
            if (mediaDB.getFavoritesCount() > 0) {
                val favorites = Directory().apply {
                    path = FAVORITES
                    name = getString(org.fossify.commons.R.string.favorites)
                    location = LOCATION_INTERNAL
                }

                dirs.add(0, favorites)
            }
        }

        // fetch files from MediaStore only, unless the app has the MANAGE_EXTERNAL_STORAGE permission on Android 11+
        val android11Files = mediaFetcher.getAndroid11FolderMedia(
            isPickImage = getImagesOnly,
            isPickVideo = getVideosOnly,
            favoritePaths = favoritePaths,
            getFavoritePathsOnly = false,
            getProperDateTaken = true,
            dateTakens = dateTakens
        )
        val spaceMatcher = activeSpace?.let { SpacePathMatcher(it) }
        // the media fetched here gets cached and shown in albums, fill in the durations MediaStore already knows
        val videoDurations = if (config.showThumbnailVideoDuration) mediaFetcher.getAllVideoDurations() else emptyMap()
        try {
            for (directory in dirs) {
                if (!shouldContinueDirectoryFetch(fetchIdentity)) {
                    return
                }

                val sorting = config.getFolderSorting(directory.path)
                val grouping = config.getFolderGrouping(directory.path)
                val getProperDateTaken = config.directorySorting and SORT_BY_DATE_TAKEN != 0
                        || sorting and SORT_BY_DATE_TAKEN != 0
                        || grouping and GROUP_BY_DATE_TAKEN_DAILY != 0
                        || grouping and GROUP_BY_DATE_TAKEN_MONTHLY != 0

                val getProperLastModified =
                    config.directorySorting and SORT_BY_DATE_MODIFIED != 0
                            || sorting and SORT_BY_DATE_MODIFIED != 0
                            || grouping and GROUP_BY_LAST_MODIFIED_DAILY != 0
                            || grouping and GROUP_BY_LAST_MODIFIED_MONTHLY != 0

                val curMedia = mediaFetcher.getFilesFrom(
                    curPath = directory.path,
                    isPickImage = getImagesOnly,
                    isPickVideo = getVideosOnly,
                    getProperDateTaken = getProperDateTaken,
                    getProperLastModified = getProperLastModified,
                    getProperFileSize = getProperFileSize || sorting and SORT_BY_SIZE != 0,
                    favoritePaths = favoritePaths,
                    getVideoDurations = false,
                    lastModifieds = lastModifieds,
                    dateTakens = dateTakens,
                    android11Files = android11Files,
                    videoDurations = videoDurations
                )

                if (!shouldContinueDirectoryFetch(fetchIdentity)) {
                    return
                }

                val visibleMedia = filterMediaBySpace(curMedia, spaceMatcher)
                val isFilteredBySpace = activeSpace != null && visibleMedia.size != curMedia.size
                val newDir = if (visibleMedia.isNotEmpty()) {
                    createDirectoryFromMedia(
                        path = directory.path,
                        curMedia = visibleMedia,
                        albumCovers = albumCovers,
                        hiddenString = hiddenString,
                        includedFolders = includedFolders,
                        getProperFileSize = getProperFileSize,
                        noMediaFolders = noMediaFolders
                    )
                } else if (shouldKeepEmptyDirectory(directory, dirs, curMedia, tempFolderPath, createdFolders)) {
                    // the folder has no media files, but it has to stay in the list
                    directory.copy(
                        tmb = "",
                        mediaCnt = 0,
                        size = 0L,
                        types = 0,
                        subfoldersCount = 0,
                        subfoldersMediaCount = 0
                    )
                } else {
                    if (isFilteredBySpace) {
                        dirPathsToHide.add(directory.path)
                    } else {
                        dirPathsToRemove.add(directory.path)
                    }
                    directory
                }

                // we are looping through the already displayed folders looking for changes, do not do anything if nothing changed
                if (directory.copy(subfoldersCount = 0, subfoldersMediaCount = 0) == newDir) {
                    continue
                }

                // a cached folder has a database id and a freshly built one does not, so the check above lets every
                // cached folder through. It is still saved below, redrawing the grid for each one is what stutters
                val previousDir = directory.copy(subfoldersCount = 0, subfoldersMediaCount = 0)
                directory.apply {
                    tmb = newDir.tmb
                    name = newDir.name
                    mediaCnt = newDir.mediaCnt
                    modified = newDir.modified
                    taken = newDir.taken
                    this@apply.size = newDir.size
                    types = newDir.types
                    sortValue = getDirectorySortingValue(visibleMedia, path, name, size, mediaCnt)
                }

                if (directory.copy(subfoldersCount = 0, subfoldersMediaCount = 0) != previousDir) {
                    setupAdapter(dirs, fetchGeneration = fetchIdentity.generation)
                }

                // a folder created from the app is a regular folder once it has media files
                val createdFolderPaths = createdFolders.filter { it.equals(directory.path, true) }
                if (visibleMedia.isNotEmpty() && createdFolderPaths.isNotEmpty()) {
                    config.removeAppCreatedFolders(createdFolderPaths)
                }

                // update directories and media files in the local db, delete invalid items. Intentionally creating a new thread
                if (!isFilteredBySpace) {
                    if (visibleMedia.isNotEmpty() && (createdFolderPaths.isNotEmpty() || previousDir.mediaCnt == 0)) {
                        try {
                            directoryDB.insert(directory)
                        } catch (ignored: Exception) {
                        }
                    } else {
                        updateDBDirectory(directory)
                    }
                }
                if (!directory.isRecycleBin() && !directory.areFavorites()) {
                    Thread {
                        try {
                            mediaDB.insertAll(curMedia)
                        } catch (ignored: Exception) {
                        }
                    }.start()
                }

                if (!directory.isRecycleBin()) {
                    getCachedMedia(directory.path, getVideosOnly, getImagesOnly, respectActiveSpace = false) { cachedMedia ->
                        val mediaToDelete = ArrayList<Medium>()
                        cachedMedia.forEach { item ->
                            if (!curMedia.contains(item)) {
                                val medium = item as? Medium
                                val path = medium?.path
                                if (path != null) {
                                    mediaToDelete.add(medium)
                                }
                            }
                        }
                        mediaDB.deleteMedia(*mediaToDelete.toTypedArray())
                    }
                }
            }

            if (!shouldContinueDirectoryFetch(fetchIdentity)) {
                return
            }

            if (dirPathsToRemove.isNotEmpty() || dirPathsToHide.isNotEmpty()) {
                val dirsToRemove = dirs.filter { dirPathsToRemove.contains(it.path) }
                dirsToRemove.forEach {
                    directoryDB.deleteDirPath(it.path)
                }
                val removedCreatedFolders = createdFolders.filter { created ->
                    dirPathsToRemove.any { it.equals(created, true) }
                }
                if (removedCreatedFolders.isNotEmpty()) {
                    config.removeAppCreatedFolders(removedCreatedFolders)
                }
                if (tempFolderPath.isNotEmpty() && dirPathsToRemove.any { it.equals(tempFolderPath, true) }) {
                    config.tempFolderPath = ""
                }
                val dirsToHide = dirs.filter { dirPathsToHide.contains(it.path) }
                dirs.removeAll((dirsToRemove + dirsToHide).toSet())
                setupAdapter(dirs, fetchGeneration = fetchIdentity.generation)
            }
        } catch (ignored: Exception) {
        }

        if (!shouldContinueDirectoryFetch(fetchIdentity)) {
            return
        }

        val foldersToScan = mediaFetcher.getFoldersToScan(respectActiveSpace = respectActiveSpace)
        if (activeSpace == null) {
            foldersToScan.remove(FAVORITES)
            foldersToScan.add(0, FAVORITES)
            if (config.showRecycleBinAtFolders) {
                if (foldersToScan.contains(RECYCLE_BIN)) {
                    foldersToScan.remove(RECYCLE_BIN)
                    foldersToScan.add(0, RECYCLE_BIN)
                } else {
                    foldersToScan.add(0, RECYCLE_BIN)
                }
            } else {
                foldersToScan.remove(RECYCLE_BIN)
            }
        }

        dirs.filterNot { it.path == RECYCLE_BIN || it.path == FAVORITES }.forEach {
            foldersToScan.remove(it.path)
        }

        // check the remaining folders which were not cached at all yet
        for (folder in foldersToScan) {
            if (!shouldContinueDirectoryFetch(fetchIdentity)) {
                return
            }

            val sorting = config.getFolderSorting(folder)
            val grouping = config.getFolderGrouping(folder)
            val getProperDateTaken = config.directorySorting and SORT_BY_DATE_TAKEN != 0
                    || sorting and SORT_BY_DATE_TAKEN != 0
                    || grouping and GROUP_BY_DATE_TAKEN_DAILY != 0
                    || grouping and GROUP_BY_DATE_TAKEN_MONTHLY != 0

            val getProperLastModified = config.directorySorting and SORT_BY_DATE_MODIFIED != 0
                    || sorting and SORT_BY_DATE_MODIFIED != 0
                    || grouping and GROUP_BY_LAST_MODIFIED_DAILY != 0
                    || grouping and GROUP_BY_LAST_MODIFIED_MONTHLY != 0

            val newMedia = mediaFetcher.getFilesFrom(
                curPath = folder,
                isPickImage = getImagesOnly,
                isPickVideo = getVideosOnly,
                getProperDateTaken = getProperDateTaken,
                getProperLastModified = getProperLastModified,
                getProperFileSize = getProperFileSize || sorting and SORT_BY_SIZE != 0,
                favoritePaths = favoritePaths,
                getVideoDurations = false,
                lastModifieds = lastModifieds,
                dateTakens = dateTakens,
                android11Files = android11Files,
                videoDurations = videoDurations
            )

            if (!shouldContinueDirectoryFetch(fetchIdentity)) {
                return
            }

            if (newMedia.isEmpty()) {
                continue
            }

            val visibleMedia = filterMediaBySpace(newMedia, spaceMatcher)
            if (visibleMedia.isEmpty()) {
                if (folder != RECYCLE_BIN && folder != FAVORITES) {
                    Thread {
                        try {
                            mediaDB.insertAll(newMedia)
                        } catch (ignored: Exception) {
                        }
                    }.start()
                }
            } else {
                if (isPlaceholderVisible) {
                    isPlaceholderVisible = false
                    runOnUiThread {
                        if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                            return@runOnUiThread
                        }

                        binding.directoriesEmptyPlaceholder.beGone()
                        binding.directoriesEmptyPlaceholder2.beGone()
                        binding.directoriesFastscroller.beVisible()
                    }
                }

                val isFilteredBySpace = activeSpace != null && visibleMedia.size != newMedia.size
                val newDir = createDirectoryFromMedia(
                    path = folder,
                    curMedia = visibleMedia,
                    albumCovers = albumCovers,
                    hiddenString = hiddenString,
                    includedFolders = includedFolders,
                    getProperFileSize = getProperFileSize,
                    noMediaFolders = noMediaFolders
                )
                dirs.add(newDir)
                setupAdapter(dirs, fetchGeneration = fetchIdentity.generation)

                // make sure to create a new thread for these operations, dont just use the common bg thread
                Thread {
                    try {
                        if (!isFilteredBySpace) {
                            directoryDB.insert(newDir)
                        }
                        if (folder != RECYCLE_BIN && folder != FAVORITES) {
                            mediaDB.insertAll(newMedia)
                        }
                    } catch (ignored: Exception) {
                    }
                }.start()
            }
        }

        synchronized(mDirsFetchLock) {
            if (mShouldStopFetching || !isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                return
            }

            mLoadedInitialPhotos = true
        }
        if (config.appRunCount > 1) {
            checkLastMediaChanged()
        }

        if (!mIsInPickMode) {
            mIncludeSubfoldersCovers.refresh(dirs, getImagesOnly, getVideosOnly) {
                shouldContinueDirectoryFetch(fetchIdentity)
            }
        }

        val validatedDirs = ArrayList(dirs)
        runOnUiThread {
            if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                return@runOnUiThread
            }

            binding.directoriesRefreshLayout.isRefreshing = false
            checkPlaceholderVisibility(validatedDirs)
            setupAdapter(validatedDirs, fetchGeneration = fetchIdentity.generation)
        }

        checkInvalidDirectories(dirs, fetchIdentity.generation)
        if (!shouldContinueDirectoryFetch(fetchIdentity)) {
            return
        }

        if (activeSpace != null && !mIsThirdPartyIntent) {
            listEmptySpaceFoldersAfterCleanup(dirs, fetchIdentity.generation)
        }

        fallbackFromEmptySubfolderIfNeeded(dirs, activeSpace, fetchIdentity.generation)

        if (activeSpace == null && dirs.size > 50) {
            excludeSpamFolders()
        }

        val excludedFolders = config.excludedFolders
        val everShownFolders = config.everShownFolders.toMutableSet() as HashSet<String>

        // do not add excluded folders and their subfolders at everShownFolders
        dirs.filter { dir ->
            return@filter !excludedFolders.any { dir.path.startsWith(it) }
        }.mapTo(everShownFolders) { it.path }

        try {
            // scan the internal storage from time to time for new folders
            if (config.appRunCount == 1 || config.appRunCount % 30 == 0) {
                everShownFolders.addAll(getFoldersWithMedia(config.internalStoragePath))
            }

            // catch some extreme exceptions like too many everShownFolders for storing, shouldnt really happen
            config.everShownFolders = everShownFolders
        } catch (e: Exception) {
            config.everShownFolders = HashSet()
        }

        synchronized(mDirsFetchLock) {
            if (mShouldStopFetching || !isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                return
            }

            mDirs = ArrayList(dirs)
        }
    }

    // a stale cached subfolder hides an empty folder of the space, so look again once the list has been validated
    private fun listEmptySpaceFoldersAfterCleanup(dirs: ArrayList<Directory>, fetchGeneration: Long) {
        val updatedDirs = addTempFolderIfNeeded(dirs, respectActiveSpace = true)
        if (updatedDirs.size == dirs.size) {
            return
        }

        dirs.addAll(0, updatedDirs.take(updatedDirs.size - dirs.size))
        val dirsToShow = ArrayList(dirs)
        runOnUiThread {
            if (isCurrentDirectoryFetch(fetchGeneration)) {
                checkPlaceholderVisibility(dirsToShow)
                setupAdapter(dirsToShow, fetchGeneration = fetchGeneration)
            }
        }
    }

    private fun filterMediaBySpace(
        media: ArrayList<Medium>,
        matcher: SpacePathMatcher?
    ): ArrayList<Medium> {
        if (matcher == null) {
            return media
        }

        return media.filterTo(ArrayList(media.size)) { medium ->
            val parentPath = medium.parentPath.ifEmpty { medium.path.getParentPath() }
            matcher.containsFolder(parentPath) && !matcher.isFileExcluded(medium.path)
        }
    }

    private fun setAsDefaultFolder() {
        config.defaultFolder = ""
        refreshMenuItems()
    }

    private fun openDefaultFolder() {
        if (config.defaultFolder.isEmpty()) {
            return
        }

        val defaultDir = File(config.defaultFolder)

        if ((!defaultDir.exists() || !defaultDir.isDirectory) && (config.defaultFolder != RECYCLE_BIN && config.defaultFolder != FAVORITES)) {
            config.defaultFolder = ""
            return
        }

        Intent(this, MediaActivity::class.java).apply {
            putExtra(DIRECTORY, config.defaultFolder)
            handleMediaIntent(this)
        }
    }

    private fun saveMainActivityBrowsingState(
        mainScrollPosition: ScrollPositionState? = currentMainScrollPosition()
    ) {
        if (mIsThirdPartyIntent || mIsInPickMode) {
            return
        }
        if (config.rememberLastDirectory) {
            config.lastOpenedDirectory = ""
            config.lastDirectoryScrollPosition = null
            config.saveLastOpenedSubfolders(mOpenedSubfolders)
            config.lastMainScrollPosition = mainScrollPosition
        }
        if (config.rememberSpaceDirectory && isExistingSpaceId(mDisplayedSpaceId)) {
            config.saveSpaceBrowsingState(
                spaceId = mDisplayedSpaceId,
                openedDirectory = "",
                openedSubfolders = mOpenedSubfolders,
                mainScrollPosition = mainScrollPosition
            )
        }
    }

    private fun saveMainActivityScrollState() {
        if (mIsThirdPartyIntent || mIsInPickMode || mReloadDirsOnResume) {
            return
        }
        val currentScroll = currentMainScrollPosition()
        if (config.rememberLastDirectory) {
            config.lastMainScrollPosition = currentScroll
        }
        if (config.rememberSpaceDirectory && isExistingSpaceId(mDisplayedSpaceId)) {
            config.saveSpaceMainScrollPosition(mDisplayedSpaceId, currentScroll, mOpenedSubfolders)
        }
    }

    private fun currentMainScrollPosition(): ScrollPositionState? {
        // until the replacement folders arrive, the grid still holds the position of what was shown before
        val isGridStale = mIsGridBehindNavigation ||
            mReloadDirsOnResume ||
            mSpaceSwitchInteractionGuard.isInteractionLocked()
        return mPendingMainScrollRestore
            ?: if (isGridStale) null else binding.directoriesGrid.captureScrollPosition()
    }

    private fun restoreSubfolderState() {
        val activeSpace = config.getActiveSpace()
        val savedSubfolders = config.getLastOpenedSubfolders()
        val validSubfolders = validateSubfoldersForSpace(savedSubfolders, activeSpace)
        mOpenedSubfolders = validSubfolders
        mCurrentPathPrefix = validSubfolders.last()
        if (validSubfolders != savedSubfolders) {
            config.saveLastOpenedSubfolders(validSubfolders)
        }
    }

    private fun openLastOpenedDirectory() {
        val lastDir = config.lastOpenedDirectory
        if (lastDir.isEmpty()) {
            return
        }

        if (!isDirectoryValidForSpace(lastDir, config.getActiveSpace())) {
            config.lastOpenedDirectory = ""
            config.lastDirectoryScrollPosition = null
            return
        }

        Intent(this, MediaActivity::class.java).apply {
            putExtra(DIRECTORY, lastDir)
            putScrollPositionExtra(config.lastDirectoryScrollPosition)
            handleMediaIntent(this)
        }
    }

    // the folder grid with the loose media is only there to browse subfolders, and it uses the bigger folder tiles.
    // Once the last subfolder is gone (deleted, moved) the folder is a regular one again, so it is opened in the
    // regular media view, the same one that is used for any folder without subfolders
    private fun openMediaViewIfWithoutSubfolders(dirs: ArrayList<Directory>, fetchGeneration: Long) {
        val path = mCurrentPathPrefix
        if (
            path.isEmpty() ||
            !isCurrentDirectoryFetch(fetchGeneration) ||
            mIsThirdPartyIntent ||
            binding.mainMenu.isSearchOpen ||
            isFinishing ||
            isDestroyed ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            !shouldShowFolderMediaLoose(path)
        ) {
            return
        }

        // a folder that is not listed itself is handled by the fallback to the parent folder
        if (dirs.none { it.path.equals(path, true) } || dirs.any { it.path.startsWith("$path/", true) }) {
            return
        }

        if (mOpenedSubfolders.size > 1) {
            mOpenedSubfolders.removeAt(mOpenedSubfolders.lastIndex)
            mCurrentPathPrefix = mOpenedSubfolders.last()
        } else {
            mOpenedSubfolders = arrayListOf("")
            mCurrentPathPrefix = ""
        }
        // only the navigation state goes back to the parent, the adapter is left alone on purpose: repainting it now
        // would flash the parent folder list before the media view opens on top. It is repainted once this screen is
        // fully covered, so it is already the parent folder list when coming back
        mPendingMainScrollRestore = null
        mShouldRefreshDirsOnStop = true
        mIsGridBehindNavigation = true
        saveMainActivityBrowsingState()
        itemClicked(path)
    }

    private fun fallbackFromEmptySubfolderIfNeeded(
        dirs: ArrayList<Directory>,
        activeSpace: Space?,
        fetchGeneration: Long
    ) {
        if (mCurrentPathPrefix.isEmpty() || dirs.isEmpty()) {
            return
        }

        runOnUiThread {
            if (!isCurrentDirectoryFetch(fetchGeneration) ||
                mCurrentPathPrefix.isEmpty() ||
                dirs.isEmpty()
            ) {
                return@runOnUiThread
            }

            var changed = false
            while (
                mCurrentPathPrefix.isNotEmpty() &&
                getDirsToShow(
                    dirs = dirs,
                    allDirs = dirs,
                    currentPathPrefix = mCurrentPathPrefix,
                    activeSpace = activeSpace
                ).isEmpty()
            ) {
                if (mOpenedSubfolders.size > 1) {
                    mOpenedSubfolders.removeAt(mOpenedSubfolders.lastIndex)
                    mCurrentPathPrefix = mOpenedSubfolders.last()
                } else {
                    mOpenedSubfolders = arrayListOf("")
                    mCurrentPathPrefix = ""
                }
                changed = true
            }

            if (changed) {
                mPendingMainScrollRestore = null
                updateDestinationUi()
                saveMainActivityBrowsingState()
                setupAdapter(dirs, fetchGeneration = fetchGeneration)
            }

            openMediaViewIfWithoutSubfolders(dirs, fetchGeneration)
        }
    }

    // inside an album that has subalbums, the media placed directly in that album are listed as loose items
    // next to its subalbums, not as an extra album tile with the same name as the album we are already in
    private fun shouldShowFolderMediaLoose(
        pathPrefix: String = mCurrentPathPrefix,
        activeSpace: Space? = config.getActiveSpace()
    ): Boolean {
        // multi-pick requests keep the tile to open MediaActivity, since DirectoryAdapter lacks selection confirmation
        return !mIsInPickMode &&
            !mAllowPickingMultiple &&
            pathPrefix.isNotEmpty() &&
            config.getSpaceGroupDirectSubfolders(activeSpace) &&
            !config.getFolderIncludeSubfolders(pathPrefix)
    }

    private fun getFolderMediaKey(path: String, activeSpace: Space?): String {
        val excludedFilesKey = activeSpace?.excludedFiles?.joinToString("\u0000").orEmpty()
        return "${activeSpace?.id.orEmpty()}|${config.shouldShowHidden}|${config.filterMedia}|$path|$excludedFilesKey"
    }

    private fun getFolderMediaToShow(path: String, activeSpace: Space?): ArrayList<Medium> {
        return if (mFolderMediaKey == getFolderMediaKey(path, activeSpace)) {
            ArrayList(mFolderMedia)
        } else {
            ArrayList()
        }
    }

    private fun clearFolderMedia() {
        mFolderMediaFetchToken.incrementAndGet()
        mFolderMediaTask?.stopFetching()
        mFolderMediaTask = null
        mFolderMedia = ArrayList()
        mFolderMediaKey = ""
        mFolderMediaRequestedKey = ""
    }

    private fun fetchFolderMedia(path: String) {
        val token = mFolderMediaFetchToken.incrementAndGet()
        mFolderMediaTask?.stopFetching()
        mFolderMediaTask = null

        val getImages = mIsPickImageIntent || mIsGetImageContentIntent
        val getVideos = mIsPickVideoIntent || mIsGetVideoContentIntent
        val getImagesOnly = getImages && !getVideos
        val getVideosOnly = getVideos && !getImages
        val activeSpace = config.getActiveSpace()
        val requestedKey = getFolderMediaKey(path, activeSpace)
        mFolderMediaRequestedKey = requestedKey

        fun applyFolderMedia(items: Collection<Any>) {
            val currentSpace = config.getActiveSpace()
            if (
                isDestroyed ||
                token != mFolderMediaFetchToken.get() ||
                mCurrentPathPrefix != path ||
                !shouldShowFolderMediaLoose(path, currentSpace) ||
                requestedKey != getFolderMediaKey(path, currentSpace)
            ) {
                return
            }

            mFolderMedia = items.filterIsInstance<Medium>().toCollection(ArrayList())
            mFolderMediaKey = requestedKey
            setupAdapter(ArrayList(mDirs))
        }

        getCachedMedia(
            path = path,
            getVideosOnly = getVideosOnly,
            getImagesOnly = getImagesOnly,
            respectActiveSpace = true
        ) { cachedItems ->
            runOnUiThread {
                if (isDestroyed || token != mFolderMediaFetchToken.get()) {
                    return@runOnUiThread
                }

                applyFolderMedia(cachedItems)
                mFolderMediaTask = GetMediaAsynctask(
                    context = applicationContext,
                    mPath = path,
                    isPickImage = getImagesOnly,
                    isPickVideo = getVideosOnly,
                    showAll = false,
                    respectActiveSpace = true
                ) { freshItems ->
                    applyFolderMedia(freshItems)
                }.also { it.execute() }
            }
        }
    }

    private fun getSpaceMediaToShow(
        activeSpace: Space?,
        currentPathPrefix: String = mCurrentPathPrefix
    ): ArrayList<Medium> {
        return if (activeSpace != null && currentPathPrefix.isEmpty()) {
            synchronized(mDirsFetchLock) {
                ArrayList(mSpaceMedia)
            }
        } else {
            ArrayList()
        }
    }

    private fun openMedium(medium: Medium) {
        val path = medium.path
        if (!path.isVideoFast()) {
            openMediumInViewPager(path)
            return
        }

        when (config.videoPlayerType) {
            VIDEO_PLAYER_SYSTEM -> {
                MediaThumbnailBoundsRegistry.register(this, binding.directoriesGrid)
                openPath(
                    path = path,
                    forceChooser = false,
                    extras = hashMapOf(org.fossify.commons.helpers.IS_FROM_GALLERY to true)
                )
            }
            VIDEO_PLAYER_APP -> if (config.gestureVideoPlayer) {
                MediaThumbnailBoundsRegistry.register(this, binding.directoriesGrid)
                launchGesturePlayer(path, thumbnailPath = path)
            } else {
                openMediumInViewPager(path)
            }
            else -> openMediumInViewPager(path)
        }
    }

    private fun openMediumInViewPager(path: String) {
        MediaThumbnailBoundsRegistry.register(this, binding.directoriesGrid)
        Intent(this, ViewPagerActivity::class.java).apply {
            putExtra(PATH, path)
            putExtra(DIRECTORY_PATH, mCurrentPathPrefix.ifEmpty { SPACE_FILES })
            putExtra(SHOW_ALL, false)
            putExtra(org.fossify.commons.helpers.IS_FROM_GALLERY, true)
            startActivity(this)
        }
    }

    private fun checkPlaceholderVisibility(
        dirs: ArrayList<Directory>,
        spaceMediaToShow: List<Medium>? = null
    ) {
        val activeSpace = config.getActiveSpace()
        val resolvedSpaceMedia = spaceMediaToShow ?: if (shouldShowFolderMediaLoose(mCurrentPathPrefix, activeSpace)) {
            getFolderMediaToShow(mCurrentPathPrefix, activeSpace)
        } else {
            getSpaceMediaToShow(activeSpace)
        }
        val isEmpty = dirs.isEmpty() && resolvedSpaceMedia.isEmpty()
        binding.directoriesEmptyPlaceholder.beVisibleIf(isEmpty && mLoadedInitialPhotos)
        binding.directoriesEmptyPlaceholder2.beVisibleIf(isEmpty && mLoadedInitialPhotos)

        if (binding.mainMenu.isSearchOpen) {
            binding.directoriesEmptyPlaceholder.text =
                getString(org.fossify.commons.R.string.no_items_found)
            binding.directoriesEmptyPlaceholder2.beGone()
        } else if (activeSpace != null && !activeSpace.hasContent()) {
            binding.directoriesEmptyPlaceholder.text = getString(R.string.space_empty_placeholder)
            binding.directoriesEmptyPlaceholder2.text = getString(R.string.select_folders)
            binding.directoriesEmptyPlaceholder2.setOnClickListener {
                addFolderToActiveSpace()
            }
        } else if (isEmpty && config.filterMedia == getDefaultFileFilter()) {
            if (isRPlus() && !isExternalStorageManager()) {
                binding.directoriesEmptyPlaceholder.text =
                    getString(org.fossify.commons.R.string.no_items_found)
                binding.directoriesEmptyPlaceholder2.beGone()
            } else {
                binding.directoriesEmptyPlaceholder.text = getString(R.string.no_media_add_included)
                binding.directoriesEmptyPlaceholder2.text = getString(R.string.add_folder)
            }

            binding.directoriesEmptyPlaceholder2.setOnClickListener {
                if (activeSpace != null) {
                    addFolderToActiveSpace()
                } else {
                    showAddIncludedFolderDialog {
                        refreshItems()
                    }
                }
            }
        } else {
            binding.directoriesEmptyPlaceholder.text = getString(R.string.no_media_with_filters)
            binding.directoriesEmptyPlaceholder2.text =
                getString(R.string.change_filters_underlined)

            binding.directoriesEmptyPlaceholder2.setOnClickListener {
                showFilterMediaDialog()
            }
        }

        binding.directoriesEmptyPlaceholder2.underlineText()
        binding.directoriesFastscroller.beVisibleIf(binding.directoriesEmptyPlaceholder.isGone())
    }

    private fun isCurrentAdapterTarget(
        fetchGeneration: Long?,
        targetPathPrefix: String,
        targetNavigationGeneration: Long
    ): Boolean {
        return (fetchGeneration == null || isCurrentDirectoryFetch(fetchGeneration)) &&
            mCurrentPathPrefix == targetPathPrefix &&
            mNavigationGeneration.get() == targetNavigationGeneration
    }

    private fun setupAdapter(
        dirs: ArrayList<Directory>,
        textToSearch: String = binding.mainMenu.getCurrentQuery(),
        forceRecreate: Boolean = false,
        fetchGeneration: Long? = null
    ) {
        val targetPathPrefix = mCurrentPathPrefix
        val targetNavigationGeneration = mNavigationGeneration.get()
        val currAdapter = binding.directoriesGrid.adapter
        val distinctDirs = dirs
            .filter { !mIsInPickMode || (!it.isRecycleBin() && !it.areFavorites()) }
            .distinctBy { it.path.getDistinctPath() }
            .toMutableList() as ArrayList<Directory>

        val activeSpace = config.getActiveSpace()
        val isGroupDirectSubfolders = config.getSpaceGroupDirectSubfolders(activeSpace)
        val sortedDirs = getSortedDirectories(distinctDirs)
        val showFolderMedia = shouldShowFolderMediaLoose(targetPathPrefix, activeSpace)
        var dirsToShow = ArrayList(getDirsToShow(
            dirs = sortedDirs,
            allDirs = mDirs,
            currentPathPrefix = targetPathPrefix,
            activeSpace = activeSpace,
            includeCurrentFolder = !showFolderMedia && !mIsPickDestinationIntent
        ))
        // in pick mode these albums are browsed by subfolder, so their cover stays as it is
        if (!mIsInPickMode) {
            dirsToShow = mIncludeSubfoldersCovers.applyTo(dirsToShow)
        }
        var spaceMediaToShow = when {
            mIsPickDestinationIntent -> ArrayList()
            showFolderMedia -> getFolderMediaToShow(targetPathPrefix, activeSpace)
            else -> getSpaceMediaToShow(activeSpace, targetPathPrefix)
        }

        if (showFolderMedia) {
            val folderMediaKey = getFolderMediaKey(targetPathPrefix, activeSpace)
            if (mFolderMediaKey != folderMediaKey && mFolderMediaRequestedKey != folderMediaKey) {
                fetchFolderMedia(targetPathPrefix)
            }
        } else if (mFolderMediaKey.isNotEmpty() || mFolderMediaRequestedKey.isNotEmpty()) {
            clearFolderMedia()
        }

        if (currAdapter == null || forceRecreate) {
            if (!isCurrentAdapterTarget(fetchGeneration, targetPathPrefix, targetNavigationGeneration)) {
                return
            }

            initZoomListener()
            DirectoryAdapter(
                this,
                dirsToShow,
                this,
                binding.directoriesGrid,
                isPickIntent(intent) || isGetAnyContentIntent(intent) || mIsInPickMode,
                binding.directoriesRefreshLayout,
                spaceMediaToShow,
                isGroupDirectSubfolders
            ) {
                if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                    return@DirectoryAdapter
                }
                if (mIsPickDestinationIntent) {
                    val clickedDir = it as? Directory ?: return@DirectoryAdapter
                    val path = clickedDir.path
                    if (clickedDir.subfoldersCount == 0 || !config.getSpaceGroupDirectSubfolders()) {
                        confirmDestination(path)
                    } else {
                        mScreenTransition.play(isClosing = false, backgroundColor = getProperBackgroundColor()) {
                            mCurrentPathPrefix = path
                            mOpenedSubfolders.add(path)
                            mPendingMainScrollRestore = null
                            updateDestinationUi()
                            setupAdapter(mDirs, "")
                        }
                    }
                    return@DirectoryAdapter
                }
                if (it is Medium) {
                    if (mIsPickSourceIntent) {
                        togglePickedSourcePath(it.path)
                    } else if (mIsPickImageIntent || mIsGetImageContentIntent || mIsPickVideoIntent || mIsGetVideoContentIntent || isGetAnyContentIntent(intent)) {
                        handlePickMediaResult(Intent().apply { data = Uri.fromFile(File(it.path)) })
                    } else {
                        openMedium(it)
                    }
                    return@DirectoryAdapter
                }
                val clickedDir = it as Directory
                val path = clickedDir.path
                if ((!mIsInPickMode && config.getFolderIncludeSubfolders(path)) || clickedDir.subfoldersCount == 0 || !config.getSpaceGroupDirectSubfolders(config.getActiveSpace())) {
                    itemClicked(path)
                } else {
                    mScreenTransition.play(isClosing = false, backgroundColor = getProperBackgroundColor()) {
                        mCurrentPathPrefix = path
                        mOpenedSubfolders.add(path)
                        mPendingMainScrollRestore = null
                        saveMainActivityBrowsingState()
                        setupAdapter(mDirs, "")
                    }
                }
            }.apply {
                if (mIsPickSourceIntent) {
                    isPickSourceMode = true
                    updatePickedSourcePaths(mPickedSourcePaths)
                }
                setupZoomListener(mZoomListener)
                onSelectionActionStateChanged = { state ->
                    mSelectionActionBarHelper?.updateState(state)
                }
                runOnUiThread {
                    if (!isCurrentAdapterTarget(fetchGeneration, targetPathPrefix, targetNavigationGeneration)) {
                        return@runOnUiThread
                    }

                    mDirsIgnoringSearch = dirs
                    getRecyclerAdapter()?.finishActMode()
                    binding.directoriesGrid.adapter = this
                    mIsGridBehindNavigation = false
                    setupScrollDirection()
                    restoreMainScrollIfPending(textToSearch)
                    if (fetchGeneration != null) {
                        mSpaceSwitchInteractionGuard.unlock(
                            binding.mainMenu.getCurrentQuery().isEmpty() && config.enablePullToRefresh
                        )
                        mSpaceSwitchTransition.play()
                    }

                    if (config.viewTypeFolders == VIEW_TYPE_LIST && areSystemAnimationsEnabled) {
                        binding.directoriesGrid.scheduleLayoutAnimation()
                    }
                }
            }
        } else {
            runOnUiThread {
                if (!isCurrentAdapterTarget(fetchGeneration, targetPathPrefix, targetNavigationGeneration)) {
                    return@runOnUiThread
                }
                if (fetchGeneration != null) {
                    mDirsIgnoringSearch = dirs
                }

                if (textToSearch.isNotEmpty()) {
                    dirsToShow = dirsToShow
                        .filter { it.name.contains(textToSearch, true) }
                        .sortedBy { !it.name.startsWith(textToSearch, true) }
                        .toMutableList() as ArrayList
                    spaceMediaToShow = spaceMediaToShow
                        .filter { it.name.contains(textToSearch, true) }
                        .sortedBy { !it.name.startsWith(textToSearch, true) }
                        .toMutableList() as ArrayList
                }
                checkPlaceholderVisibility(dirsToShow, spaceMediaToShow)

                (binding.directoriesGrid.adapter as? DirectoryAdapter)?.apply {
                    if (mIsPickSourceIntent) {
                        isPickSourceMode = true
                    }
                    updateData(
                        dirsToShow,
                        spaceMediaToShow,
                        isGroupDirectSubfolders
                    )
                    if (mIsPickSourceIntent) {
                        updatePickedSourcePaths(mPickedSourcePaths)
                    }
                    mIsGridBehindNavigation = false
                }
                restoreMainScrollIfPending(textToSearch)
                if (fetchGeneration != null) {
                    mSpaceSwitchInteractionGuard.unlock(
                        binding.mainMenu.getCurrentQuery().isEmpty() && config.enablePullToRefresh
                    )
                    mSpaceSwitchTransition.play()
                }
            }
        }

        // recyclerview sometimes becomes empty at init/update, triggering an invisible refresh like this seems to work fine
        binding.directoriesGrid.postDelayed({
            binding.directoriesGrid.scrollBy(0, 0)
        }, 500)
    }

    private fun restoreMainScrollIfPending(textToSearch: String) {
        val pending = mPendingMainScrollRestore
        if (pending == null) {
            if (mResetMainScrollOnNextUpdate && textToSearch.isEmpty()) {
                mResetMainScrollOnNextUpdate = false
                binding.directoriesGrid.scrollToPosition(0)
            }
            return
        }
        mResetMainScrollOnNextUpdate = false
        val displayedItemCount = binding.directoriesGrid.adapter?.itemCount ?: 0
        if (displayedItemCount == 0 || textToSearch.isNotEmpty()) {
            return
        }
        binding.directoriesGrid.restoreScrollPosition(pending)
        if ((mLoadedInitialPhotos && mLoadedSpaceMedia) || displayedItemCount > pending.position) {
            mPendingMainScrollRestore = null
        }
    }

    private fun setupScrollDirection() {
        val scrollHorizontally =
            config.scrollHorizontally && config.viewTypeFolders == VIEW_TYPE_GRID
        binding.directoriesFastscroller.setScrollVertically(!scrollHorizontally)
    }

    private fun shouldKeepEmptyDirectory(
        directory: Directory,
        dirs: List<Directory>,
        curMedia: List<Medium>,
        tempFolderPath: String,
        createdFolders: Set<String>
    ): Boolean {
        if (mIsThirdPartyIntent) {
            return false
        }

        val path = directory.path
        if (path == RECYCLE_BIN || path == FAVORITES) {
            return false
        }

        if (path == tempFolderPath || createdFolders.any { it.equals(path, true) }) {
            // a media filename alone is not enough, the file can still be pending if the scan could not load it
            return getDoesFilePathExist(path, config.OTGPath) &&
                (curMedia.isEmpty() || isFolderWithoutMediaFiles(path, fallback = true))
        }

        // the files can be missing because of the active space or media filters, that does not make the folder empty
        val keepsEmptyFolder = config.keepEmptyFolders || isFolderAddedToActiveSpace(path)
        if (!keepsEmptyFolder || curMedia.isNotEmpty() || config.filterMedia == 0) {
            return false
        }

        if (!getDoesFilePathExist(path, config.OTGPath)) {
            return false
        }

        // if the folder cannot be listed, trust the media types it had the last time
        val hadMediaOfShownTypes = directory.types == 0 || directory.types and config.filterMedia != 0
        if (!isFolderWithoutMediaFiles(path, fallback = hadMediaOfShownTypes)) {
            return false
        }

        // without grouping, a folder with media only in its subfolders is not listed as an empty folder of its own
        if (config.keepEmptyFolders || config.getSpaceGroupDirectSubfolders(config.getActiveSpace())) {
            return true
        }

        val subfolderMedia = hasMediaInSubfolders(path, config.shouldShowHidden)
        if (subfolderMedia == null && isPathOnOTG(path)) {
            // an unknown OTG subtree is not taken as empty, same as in fresh discovery
            return false
        }

        // if a non-OTG subtree cannot be read, only the media known from the listed folders can be taken into account
        val hasSubfolderMedia = subfolderMedia
            ?: dirs.any { it.mediaCnt > 0 && it.path.startsWith("$path/", true) }
        return !hasSubfolderMedia
    }

    private fun checkInvalidDirectories(
        dirs: ArrayList<Directory>,
        fetchGeneration: Long? = null
    ) {
        val invalidDirs = ArrayList<Directory>()
        val otgPath = config.OTGPath
        dirs.filter { !it.areFavorites() && !it.isRecycleBin() }.forEach {
            if (!getDoesFilePathExist(it.path, otgPath)) {
                invalidDirs.add(it)
            } else if (!shouldKeepFolderWithoutMedia(it.path) && (!isRPlus() || isExternalStorageManager())) {
                // avoid calling file.list() or listfiles() on Android 11+, it became way too slow
                val children = if (isPathOnOTG(it.path)) {
                    getOTGFolderChildrenNames(it.path)
                } else {
                    File(it.path).list()?.asList()
                }

                val hasMediaFile = children?.any { child ->
                    child != null && (
                            child.isMediaFile()
                                    || (child.startsWith("img_", true)
                                    && File(child).isDirectory)
                            )
                } == true

                if (!hasMediaFile) {
                    invalidDirs.add(it)
                }
            }
        }

        if (getFavoritePaths().isEmpty()) {
            val favoritesFolder = dirs.firstOrNull { it.areFavorites() }
            if (favoritesFolder != null) {
                invalidDirs.add(favoritesFolder)
            }
        }

        if (config.useRecycleBin) {
            try {
                val binFolder = dirs.firstOrNull { it.path == RECYCLE_BIN }
                if (binFolder != null && mediaDB.getDeletedMedia().isEmpty()) {
                    invalidDirs.add(binFolder)
                }
            } catch (ignored: Exception) {
            }
        }

        if (invalidDirs.isNotEmpty()) {
            if (fetchGeneration != null && !isCurrentDirectoryFetch(fetchGeneration)) {
                return
            }

            dirs.removeAll(invalidDirs.toSet())
            setupAdapter(dirs, fetchGeneration = fetchGeneration)
            invalidDirs.forEach {
                try {
                    directoryDB.deleteDirPath(it.path)
                } catch (ignored: Exception) {
                }
            }
        }
    }

    private fun getCurrentlyDisplayedDirs() =
        mIncludeSubfoldersCovers.removeFrom(getRecyclerAdapter()?.dirs ?: ArrayList())

    private fun setupLatestMediaId() {
        ensureBackgroundThread {
            if (hasPermission(PERMISSION_READ_STORAGE)) {
                mLatestMediaId = getLatestMediaId()
                mLatestMediaDateId = getLatestMediaByDateId()
            }
        }
    }

    private fun checkLastMediaChanged() {
        if (isDestroyed) {
            return
        }

        mLastMediaHandler.postDelayed({
            ensureBackgroundThread {
                val mediaId = getLatestMediaId()
                val mediaDateId = getLatestMediaByDateId()
                if (mLatestMediaId != mediaId || mLatestMediaDateId != mediaDateId) {
                    mLatestMediaId = mediaId
                    mLatestMediaDateId = mediaDateId
                    runOnUiThread {
                        getDirectories()
                    }
                } else {
                    mLastMediaHandler.removeCallbacksAndMessages(null)
                    checkLastMediaChanged()
                }
            }
        }, LAST_MEDIA_CHECK_PERIOD)
    }

    private fun checkRecycleBinItems() {
        if (config.useRecycleBin && config.lastBinCheck < System.currentTimeMillis() - DAY_SECONDS * 1000) {
            config.lastBinCheck = System.currentTimeMillis()
            Handler(Looper.getMainLooper()).postDelayed({
                ensureBackgroundThread {
                    try {
                        val filesToDelete = mediaDB.getOldRecycleBinItems(
                            System.currentTimeMillis() - MONTH_MILLISECONDS
                        )
                        filesToDelete.forEach {
                            if (File(it.path.replaceFirst(RECYCLE_BIN, recycleBinPath)).delete()) {
                                mediaDB.deleteMediumPath(it.path)
                            }
                        }
                    } catch (e: Exception) {
                    }
                }
            }, 3000L)
        }
    }

    // exclude probably unwanted folders, for example facebook stickers are split between hundreds of separate folders like
    // /storage/emulated/0/Android/data/com.facebook.orca/files/stickers/175139712676531/209575122566323
    // /storage/emulated/0/Android/data/com.facebook.orca/files/stickers/497837993632037/499671223448714
    private fun excludeSpamFolders() {
        ensureBackgroundThread {
            try {
                val internalPath = internalStoragePath
                val checkedPaths = ArrayList<String>()
                val oftenRepeatedPaths = ArrayList<String>()
                val paths = mDirs
                    .map { it.path.removePrefix(internalPath) }
                    .toMutableList() as ArrayList<String>
                paths.forEach { path ->
                    val parts = path.split("/")
                    var currentString = ""
                    for (part in parts) {
                        currentString += "$part/"

                        if (!checkedPaths.contains(currentString)) {
                            val cnt = paths.count { it.startsWith(currentString) }
                            if (cnt > 50 && currentString.startsWith("/Android/data", true)) {
                                oftenRepeatedPaths.add(currentString)
                            }
                        }

                        checkedPaths.add(currentString)
                    }
                }

                val substringToRemove = oftenRepeatedPaths.filter { path ->
                    path == "/" || oftenRepeatedPaths.any { other -> other != path && other.startsWith(path) }
                }

                oftenRepeatedPaths.removeAll(substringToRemove.toSet())
                val otgPath = config.OTGPath
                oftenRepeatedPaths.forEach {
                    val file = File("$internalPath/$it")
                    if (getDoesFilePathExist(file.absolutePath, otgPath)) {
                        config.addExcludedFolder(file.absolutePath)
                    }
                }
            } catch (e: Exception) {
            }
        }
    }

    private fun getFoldersWithMedia(path: String): HashSet<String> {
        val folders = HashSet<String>()
        try {
            val files = File(path).listFiles()
            if (files != null) {
                files.sortBy { !it.isDirectory }
                for (file in files) {
                    if (file.isDirectory && !file.startsWith("${config.internalStoragePath}/Android")) {
                        folders.addAll(getFoldersWithMedia(file.absolutePath))
                    } else if (file.isFile && file.isMediaFile()) {
                        folders.add(file.parent ?: "")
                        break
                    }
                }
            }
        } catch (ignored: Exception) {
        }

        return folders
    }

    override fun refreshItems() {
        // a transfer can report back after its activity is gone
        if (isFinishing || isDestroyed) {
            return
        }

        mSpacesDrawerHelper?.refresh()
        getDirectories()
    }

    override fun onCopyMoveCompleted(
        fileDirItems: ArrayList<FileDirItem>,
        destinationPath: String,
        isCopyOperation: Boolean,
        movedPaths: Map<String, String>?
    ) {
        super.onCopyMoveCompleted(fileDirItems, destinationPath, isCopyOperation, movedPaths)
        refreshItems()
    }

    override fun recheckPinnedFolders() {
        val sourceDirs = synchronized(mDirsFetchLock) {
            when {
                mDirs.isNotEmpty() -> ArrayList(mDirs)
                mDirsIgnoringSearch.isNotEmpty() -> ArrayList(mDirsIgnoringSearch)
                else -> ArrayList(getCurrentlyDisplayedDirs())
            }
        }
        val reordered = movePinnedDirectoriesToFront(getSortedDirectories(sourceDirs))
        setupAdapter(reordered)
    }

    override fun updateDirectories(directories: ArrayList<Directory>) {
        val storedDirs = mIncludeSubfoldersCovers.removeFrom(directories)
        ensureBackgroundThread {
            storeDirectoryItems(storedDirs)
            removeInvalidDBDirectories()
        }
    }

    override fun onFolderHidden(path: String) {
        mIncludeSubfoldersCovers.removeCoversInside(path)
        // a running fetch still lists the hidden folders and would bring them back
        invalidateDirectoryFetch()

        val prefix = "${path.trimEnd('/')}/"
        val includedFolders = config.includedFolders
        val remainingDirs = synchronized(mDirsFetchLock) {
            // the folders behind the grid have to be updated too, grouping and navigation are built from them
            val dirs = ArrayList(mDirsIgnoringSearch.ifEmpty { mDirs })
            dirs.removeAll { dir ->
                val isInside = dir.path.equals(path, true) || dir.path.startsWith(prefix, true)
                isInside && !includedFolders.contains(dir.path)
            }
            mDirs = dirs
            mDirsIgnoringSearch = dirs
            dirs
        }
        setupAdapter(remainingDirs)

        // finds the new covers of the albums, and finishes the fetch that may have been stopped above
        val fetchIdentity = captureDirectoryFetchIdentity()
        val dirsToValidate = ArrayList(remainingDirs)
        ensureBackgroundThread {
            gotDirectories(dirsToValidate, fetchIdentity)
        }
    }

    override fun onSpaceFoldersChanged() {
        val activeSpace = config.getActiveSpace()
        if (mCurrentPathPrefix.isNotEmpty() &&
            (activeSpace == null || !mCurrentPathPrefix.isPathInSpace(activeSpace))
        ) {
            mCurrentPathPrefix = ""
            mOpenedSubfolders = arrayListOf("")
            saveMainActivityBrowsingState()
        }
        invalidateDirectoryFetch()
        synchronized(mDirsFetchLock) {
            mDirs = ArrayList()
            mDirsIgnoringSearch = ArrayList()
            mSpaceMedia = ArrayList()
            mSpaceMediaCacheKey = null
        }
        mSpacesDrawerHelper?.refresh()
        refreshMenuItems()
        mLoadedInitialPhotos = false
        mLoadedSpaceMedia = false
        clearDirectoriesAdapter()
        getDirectories()
    }

    override fun onFoldersAddedToSpace(spaceId: String, addedPaths: List<String>) {
        mSpacesDrawerHelper?.refresh()
        if (spaceId == config.activeSpaceId) {
            onSpaceFoldersChanged()
        }
    }

    private fun checkWhatsNewDialog() {
        arrayListOf<Release>().apply {
            checkWhatsNew(this, BuildConfig.VERSION_CODE)
        }
    }

    private fun setupSpacesDrawer() {
        mSpacesDrawerHelper = SpacesDrawerHelper(
            activity = this,
            drawerLayout = binding.mainDrawerLayout,
            drawerBinding = binding.spacesDrawer,
            isLocked = false,
            onReturnToSpaceRoot = { returnToSpaceRoot() },
            onSwitchToSpace = { spaceId ->
                switchToSpace(
                    spaceId = spaceId,
                    savePreviousState = !(mIsThirdPartyIntent || mIsInPickMode)
                )
            }
        )
    }

    private fun setupDestinationUi() {
        if (!mIsInPickMode) {
            binding.destinationHeaderHolder.beGone()
            binding.destinationFabHolder.beGone()
            return
        }

        if (mIsPickSourceIntent) {
            binding.destinationIcon.setImageResource(R.drawable.ic_plus_vector)
            binding.destinationTitle.setText(R.string.pick_source_title)
            binding.destinationCurrentPath.text =
                getString(R.string.pick_source_into_folder, humanizePath(mPickSourceTargetPath))
        } else {
            binding.destinationIcon.setImageResource(
                if (mIsCopyOperation) {
                    org.fossify.commons.R.drawable.ic_copy_vector
                } else {
                    org.fossify.commons.R.drawable.ic_move_vector
                }
            )
            binding.destinationTitle.setText(
                if (mIsCopyOperation) R.string.copy_to_destination else R.string.move_to_destination
            )
        }
        binding.destinationHeaderHolder.beVisible()
        binding.destinationFabHolder.beVisible()

        val baseMargin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        ViewCompat.setOnApplyWindowInsetsListener(binding.destinationFabHolder) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                lp.bottomMargin = baseMargin + bars.bottom
                lp.marginEnd = baseMargin + bars.right
                view.layoutParams = lp
            }
            insets
        }

        binding.destinationCancelFab.apply {
            setText(org.fossify.commons.R.string.cancel)
            setIconResource(org.fossify.commons.R.drawable.ic_cross_vector)
            setOnClickListener {
                cancelDestinationPicking()
            }
        }

        binding.destinationConfirmFab.apply {
            if (mIsPickSourceIntent) {
                setOnClickListener {
                    if (mPickedSourcePaths.isNotEmpty()) {
                        finishWithPickedMedia(ArrayList(mPickedSourcePaths))
                    }
                }
                updatePickSourceConfirm()
                beVisible()
            } else {
                text = getString(
                    if (mIsCopyOperation) R.string.copy_here else R.string.move_here
                )
                setOnClickListener {
                    if (mCurrentPathPrefix.isNotEmpty()) {
                        confirmDestination(mCurrentPathPrefix)
                    } else {
                        config.getActiveSpace()?.let { finishWithSpaceDestination(it.id) }
                    }
                }
            }
        }
        updateDestinationUi()
        updateMenuColors()
    }

    private fun updateDestinationUi() {
        if (!mIsPickDestinationIntent) {
            return
        }
        val activeSpace = config.getActiveSpace()
        val hasCurrentPath = mCurrentPathPrefix.isNotEmpty()
        val canConfirmHere = hasCurrentPath || activeSpace != null
        binding.destinationCurrentPath.text = when {
            hasCurrentPath -> humanizePath(mCurrentPathPrefix)
            activeSpace != null -> activeSpace.name
            else -> getString(R.string.choose_destination_folder)
        }
        binding.destinationConfirmFab.beVisibleIf(canConfirmHere)
    }

    private fun confirmDestination(path: String) {
        if (path.trimEnd('/') == mDestinationSourcePath.trimEnd('/')) {
            toast(org.fossify.commons.R.string.source_and_destination_same)
            return
        }
        if (isRestrictedWithSAFSdk30(path) && !isInDownloadDir(path)) {
            toast(org.fossify.commons.R.string.system_folder_copy_restriction, Toast.LENGTH_LONG)
            return
        }
        finishWithDestination(path)
    }

    private fun togglePickedSourcePath(path: String) {
        if (!mPickedSourcePaths.remove(path)) {
            mPickedSourcePaths.add(path)
        }
        (binding.directoriesGrid.adapter as? DirectoryAdapter)?.updatePickedSourcePaths(mPickedSourcePaths)
        updatePickSourceConfirm()
    }

    private fun updatePickedSourcePathsFromIntent(data: Intent) {
        val paths = data.getStringArrayListExtra(PICKED_PATHS) ?: return
        mPickedSourcePaths.clear()
        mPickedSourcePaths.addAll(paths)
        (binding.directoriesGrid.adapter as? DirectoryAdapter)?.updatePickedSourcePaths(mPickedSourcePaths)
        updatePickSourceConfirm()
    }

    private fun updatePickSourceConfirm() {
        if (!mIsPickSourceIntent) {
            return
        }
        val count = mPickedSourcePaths.size
        binding.destinationConfirmFab.apply {
            text = if (count > 0) {
                "${getString(org.fossify.commons.R.string.ok)} ($count)"
            } else {
                getString(org.fossify.commons.R.string.ok)
            }
            isEnabled = count > 0
            alpha = if (isEnabled) 1f else 0.5f
        }
    }

    private fun finishWithPickedMedia(resultData: Intent) {
        val paths = resultData.getStringArrayListExtra(PICKED_PATHS).orEmpty()
        finishWithPickedMedia(paths)
    }

    private fun finishWithPickedMedia(paths: List<String>) {
        if (paths.isEmpty()) {
            return
        }

        restoreOriginalActiveSpace()
        Intent().apply {
            putStringArrayListExtra(PICKED_PATHS, ArrayList(paths))
            setResult(RESULT_OK, this)
        }
        finish()
    }

    private fun cancelDestinationPicking() {
        restoreOriginalActiveSpace()
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun finishWithDestination(path: String) {
        restoreOriginalActiveSpace()
        Intent().apply {
            putExtra(PICKED_DESTINATION_PATH, path)
            setResult(RESULT_OK, this)
        }
        finish()
    }

    private fun finishWithSpaceDestination(spaceId: String) {
        restoreOriginalActiveSpace()
        Intent().apply {
            putExtra(PICKED_DESTINATION_SPACE_ID, spaceId)
            setResult(RESULT_OK, this)
        }
        finish()
    }

    private fun restoreOriginalActiveSpace() {
        val originalSpaceId = mOriginalActiveSpaceId
            ?: (if (mOwnsPickDestinationRecoveryState) config.getPickDestinationOriginalActiveSpaceId() else null)
            ?: return
        val targetSpaceId = if (originalSpaceId.isEmpty() || config.getSpaces().any { it.id == originalSpaceId }) {
            originalSpaceId
        } else {
            ""
        }
        if (config.activeSpaceId != targetSpaceId) {
            config.activeSpaceId = targetSpaceId
        }
        mOriginalActiveSpaceId = null
        if (mOwnsPickDestinationRecoveryState) {
            config.clearPickDestinationOriginalActiveSpaceId()
            mOwnsPickDestinationRecoveryState = false
        }
    }

    private fun showOtherFolderPicker() {
        hideKeyboard()
        FilePickerDialog(
            this,
            getDefaultCopyDestinationPath(config.shouldShowHidden, mDestinationSourcePath),
            false,
            config.shouldShowHidden,
            true,
            true
        ) { path ->
            config.lastCopyPath = path
            confirmDestination(path)
        }
    }

    private fun shouldFinishOnCanceledMedia(): Boolean {
        return mMediaLaunchedInShowAll
            && !mIsInPickMode
            && config.activeSpaceId == mMediaLaunchSpaceId
            && config.showAll
    }

    private fun returnToSpaceRoot(): Boolean {
        if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
        }
        if (mCurrentPathPrefix.isNotEmpty() || mOpenedSubfolders.size > 1) {
            mOpenedSubfolders = arrayListOf("")
            mCurrentPathPrefix = ""
            mNavigationGeneration.incrementAndGet()
            mPendingMainScrollRestore = null
            updateDestinationUi()
            setupAdapter(mDirs, forceRecreate = true)
            saveMainActivityBrowsingState()
        }
        return false
    }

    private fun switchToSpace(spaceId: String, savePreviousState: Boolean = true): Boolean {
        if (savePreviousState) {
            saveCurrentSpaceStateBeforeSwitch(targetSpaceId = spaceId)
        }

        config.activeSpaceId = spaceId
        mDisplayedSpaceId = spaceId

        if (config.showAll && !mIsInPickMode) {
            // "Show all folders content" is stored per space, so a space left in it opens in it again.
            // The grid still shows the previous space, so onPause must not save its scroll and subfolders as this space's
            mReloadDirsOnResume = true
            mSpacesDrawerHelper?.refresh()
            showAllMedia()
            return true
        }

        var directoryToOpen = ""
        var directoryScrollToOpen: ScrollPositionState? = null
        if (config.rememberSpaceDirectory && !mIsInPickMode) {
            val targetSpace = config.getActiveSpace()
            val savedState = config.getSpaceBrowsingState(spaceId)
            val savedSubfolders = savedState?.openedSubfolders ?: emptyList()
            val validSubfolders = validateSubfoldersForSpace(
                savedSubfolders,
                targetSpace
            )
            mOpenedSubfolders = validSubfolders
            mCurrentPathPrefix = validSubfolders.last()
            mPendingMainScrollRestore = if (validSubfolders.size < savedSubfolders.size) {
                null
            } else {
                savedState?.mainScrollPosition
            }

            val savedDir = savedState?.openedDirectory.orEmpty()
            if (isDirectoryValidForSpace(savedDir, targetSpace)) {
                directoryToOpen = savedDir
                directoryScrollToOpen = savedState?.directoryScrollPosition
            } else if (savedDir.isNotEmpty()) {
                config.clearSpaceOpenedDirectory(spaceId)
            }

            if (config.rememberLastDirectory) {
                config.lastOpenedDirectory = directoryToOpen
                config.saveLastOpenedSubfolders(validSubfolders)
                config.lastMainScrollPosition = savedState?.mainScrollPosition
                config.lastDirectoryScrollPosition = directoryScrollToOpen
            }
        } else {
            mCurrentPathPrefix = ""
            mOpenedSubfolders = arrayListOf("")
            mPendingMainScrollRestore = null
            // the grid is not locked yet, but it still shows the space that was left
            saveMainActivityBrowsingState(mainScrollPosition = null)
        }

        if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
        }

        invalidateDirectoryFetch()

        if (directoryToOpen.isNotEmpty() && !mIsThirdPartyIntent && !mIsInPickMode) {
            mReloadDirsOnResume = true
            mSnapDrawerClosedOnStop = true
            mSpacesDrawerHelper?.refresh()
            refreshMenuItems()
            openSpaceDirectory(directoryToOpen, directoryScrollToOpen)
            return true
        }

        mReloadDirsOnResume = false
        mLoadedInitialPhotos = false
        mLoadedSpaceMedia = false
        mDirs = ArrayList()
        mDirsIgnoringSearch = ArrayList()
        // keep the current adapter visible until the new space's cached folders arrive so the default background does not flash
        mSpaceSwitchInteractionGuard.lock()
        mSpaceSwitchTransition.prepare(getProperBackgroundColor())
        getRecyclerAdapter()?.finishActMode()
        mResetMainScrollOnNextUpdate = mPendingMainScrollRestore == null

        mSpacesDrawerHelper?.refresh()
        refreshMenuItems()
        updateDestinationUi()
        getDirectories()
        return false
    }

    private fun saveCurrentSpaceStateBeforeSwitch(targetSpaceId: String) {
        val previousSpaceId = mDisplayedSpaceId
        if (!config.rememberSpaceDirectory || previousSpaceId == targetSpaceId || !isExistingSpaceId(previousSpaceId)) {
            return
        }
        config.saveSpaceBrowsingState(
            spaceId = previousSpaceId,
            openedDirectory = "",
            openedSubfolders = mOpenedSubfolders,
            mainScrollPosition = currentMainScrollPosition()
        )
    }

    private fun openSpaceDirectory(path: String, scrollPosition: ScrollPositionState?) {
        Intent(this, MediaActivity::class.java).apply {
            putExtra(DIRECTORY, path)
            putExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER, true)
            putScrollPositionExtra(scrollPosition)
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            handleMediaIntent(this, ActivityOptionsCompat.makeCustomAnimation(this@MainActivity, 0, 0))
        }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            suppressNextTransition()
        }
    }

    private fun addFolderToActiveSpace() {
        openSpaceContentPicker(allowFolderSelection = true, titleResId = R.string.select_folders)
    }

    private fun addPhotosToActiveSpace() {
        openSpaceContentPicker(allowFolderSelection = false, titleResId = R.string.add_photos_to_space)
    }

    private fun openSpaceContentPicker(allowFolderSelection: Boolean, titleResId: Int) {
        val activeSpace = config.getActiveSpace() ?: return
        MultiFolderPickerDialog(
            activity = this,
            initialPath = internalStoragePath,
            existingFolders = activeSpace.folders,
            existingExcludedFolders = activeSpace.excludedFolders.orEmpty(),
            existingFiles = activeSpace.files.orEmpty(),
            existingExcludedFiles = activeSpace.excludedFiles.orEmpty(),
            showHidden = config.shouldShowHidden,
            canAddShowHiddenButton = true,
            allowFolderSelection = allowFolderSelection,
            titleResId = titleResId
        ) { selectedFolders, selectedFiles ->
            val addedFolders = if (selectedFolders.isNotEmpty()) {
                config.addFoldersToSpace(activeSpace.id, selectedFolders)
            } else {
                emptyList()
            }
            val addedFiles = if (selectedFiles.isNotEmpty()) {
                config.addFilesToSpace(activeSpace.id, selectedFiles)
            } else {
                emptyList()
            }
            val addedPaths = addedFolders + addedFiles
            if (addedPaths.isNotEmpty()) {
                onSpaceFoldersChanged()
                ensureBackgroundThread {
                    addedPaths.forEach { path ->
                        scanPathRecursively(path)
                    }
                }
            }
        }
    }

    // clears stale media left over from a previously active space or visibility change, while keeping it for a refresh of the same space and visibility
    private fun ensureSpaceMediaBelongsTo(fetchIdentity: DirectoryFetchIdentity) {
        val targetKey = fetchIdentity.spaceMediaKey()
        synchronized(mDirsFetchLock) {
            if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) return
            if (mSpaceMediaCacheKey != targetKey) {
                mSpaceMedia = ArrayList()
                mSpaceMediaCacheKey = targetKey
            }
        }
    }

    private fun fetchSpaceMedia(fetchIdentity: DirectoryFetchIdentity) {
        ensureSpaceMediaBelongsTo(fetchIdentity)
        val getImages = mIsPickImageIntent || mIsGetImageContentIntent
        val getVideos = mIsPickVideoIntent || mIsGetVideoContentIntent
        val getImagesOnly = getImages && !getVideos
        val getVideosOnly = getVideos && !getImages

        getCachedMedia(
            path = SPACE_FILES,
            getVideosOnly = getVideosOnly,
            getImagesOnly = getImagesOnly,
            respectActiveSpace = true
        ) { cachedItems ->
            val currentSpace = config.getActiveSpace()
            if (!isCurrentDirectoryFetch(fetchIdentity.generation) || !matchesSpaceSnapshot(currentSpace, fetchIdentity)) {
                return@getCachedMedia
            }
            val cachedMedia = cachedItems.filterIsInstance<Medium>().toCollection(ArrayList())
            val applied = synchronized(mDirsFetchLock) {
                if (isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                    mSpaceMedia = cachedMedia
                    mSpaceMediaCacheKey = fetchIdentity.spaceMediaKey()
                    true
                } else {
                    false
                }
            }
            if (applied) {
                runOnUiThread {
                    val dirsSnapshot = synchronized(mDirsFetchLock) {
                        if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                            return@runOnUiThread
                        }
                        ArrayList(mDirs)
                    }
                    checkPlaceholderVisibility(dirsSnapshot)
                    setupAdapter(dirsSnapshot, fetchGeneration = fetchIdentity.generation)
                }
            }

            runOnUiThread {
                if (!isCurrentDirectoryFetch(fetchIdentity.generation)) {
                    return@runOnUiThread
                }
                mSpaceMediaTask?.stopFetching()
                mSpaceMediaTask = GetMediaAsynctask(
                    context = applicationContext,
                    mPath = SPACE_FILES,
                    isPickImage = getImagesOnly,
                    isPickVideo = getVideosOnly,
                    showAll = false,
                    respectActiveSpace = true
                ) { freshItems ->
                    val latestSpace = config.getActiveSpace()
                    if (!matchesSpaceSnapshot(latestSpace, fetchIdentity)) {
                        return@GetMediaAsynctask
                    }
                    val dirsSnapshot = synchronized(mDirsFetchLock) {
                        if (!isCurrentDirectoryFetchLocked(fetchIdentity.generation)) {
                            return@GetMediaAsynctask
                        }
                        mSpaceMedia = freshItems.filterIsInstance<Medium>().toCollection(ArrayList())
                        mSpaceMediaCacheKey = fetchIdentity.spaceMediaKey()
                        mLoadedSpaceMedia = true
                        ArrayList(mDirs)
                    }
                    checkPlaceholderVisibility(dirsSnapshot)
                    setupAdapter(dirsSnapshot, fetchGeneration = fetchIdentity.generation)
                }.also { it.execute() }
            }
        }
    }

    private fun showRemoveFoldersFromSpaceDialog() {
        val activeSpace = config.getActiveSpace() ?: return
        ManageSpaceFoldersDialog(
            activity = this,
            space = activeSpace,
            initialPath = mCurrentPathPrefix
        ) { foldersToRemove ->
            config.removeFoldersFromSpace(activeSpace.id, foldersToRemove)
            onSpaceFoldersChanged()
        }
    }
}
