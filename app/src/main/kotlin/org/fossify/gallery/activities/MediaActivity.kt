package org.fossify.gallery.activities

import android.app.WallpaperManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.RelativeLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import org.fossify.commons.dialogs.CreateNewFolderDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.deleteFiles
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getIsPathDirectory
import org.fossify.commons.extensions.getLatestMediaByDateId
import org.fossify.commons.extensions.getLatestMediaId
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.handleHiddenFolderPasswordProtection
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isGone
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isVideoFast
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.IS_FROM_GALLERY
import org.fossify.commons.helpers.REQUEST_EDIT_IMAGE
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.models.RadioItem
import org.fossify.commons.views.MyGridLayoutManager
import org.fossify.commons.views.MyRecyclerView
import org.fossify.gallery.R
import org.fossify.gallery.adapters.MediaAdapter
import org.fossify.gallery.asynctasks.GetMediaAsynctask
import org.fossify.gallery.databases.GalleryDatabase
import org.fossify.gallery.databinding.ActivityMediaBinding
import org.fossify.gallery.dialogs.ChangeGroupingDialog
import org.fossify.gallery.dialogs.ChangeSortingDialog
import org.fossify.gallery.dialogs.ChangeViewTypeDialog
import org.fossify.gallery.dialogs.FilterMediaDialog
import org.fossify.gallery.dialogs.GrantAllFilesDialog
import org.fossify.gallery.dialogs.PickSourceActionDialog
import org.fossify.gallery.extensions.captureScrollPosition
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.deleteDBPath
import org.fossify.gallery.extensions.directoryDB
import org.fossify.gallery.extensions.emptyAndDisableTheRecycleBin
import org.fossify.gallery.extensions.emptyTheRecycleBin
import org.fossify.gallery.extensions.favoritesDB
import org.fossify.gallery.extensions.getCachedMedia
import org.fossify.gallery.extensions.getHumanizedFilename
import org.fossify.gallery.extensions.getScrollPositionExtra
import org.fossify.gallery.extensions.isDirectoryValidForSpace
import org.fossify.gallery.extensions.isDownloadsFolder
import org.fossify.gallery.extensions.isExistingSpaceId
import org.fossify.gallery.extensions.launchAbout
import org.fossify.gallery.extensions.launchSettings
import org.fossify.gallery.extensions.launchGesturePlayer
import org.fossify.gallery.extensions.mediaDB
import org.fossify.gallery.extensions.movePathsInRecycleBin
import org.fossify.gallery.extensions.noAnimationBundle
import org.fossify.gallery.extensions.openPath
import org.fossify.gallery.extensions.openRecycleBin
import org.fossify.gallery.extensions.performCopyMoveTo
import org.fossify.gallery.extensions.putScrollPositionExtra
import org.fossify.gallery.extensions.getDistinctPath
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.extensions.removeMovedFilesFromSpace
import org.fossify.gallery.extensions.restoreRecycleBinPaths
import org.fossify.gallery.extensions.restoreScrollPosition
import org.fossify.gallery.extensions.revertRecycleBinCopies
import org.fossify.gallery.extensions.shouldKeepFolderWithoutMedia
import org.fossify.gallery.extensions.showRecycleBinEmptyingDialog
import org.fossify.gallery.extensions.showRestoreConfirmationDialog
import org.fossify.gallery.extensions.suppressNextTransition
import org.fossify.gallery.extensions.tryDeleteFileDirItem
import org.fossify.gallery.extensions.updateWidgets
import org.fossify.gallery.extensions.validateSubfoldersForSpace
import org.fossify.gallery.helpers.ANIMATE_DRAWER_CLOSE_ON_ENTER
import org.fossify.gallery.helpers.MediaThumbnailBoundsRegistry
import org.fossify.gallery.helpers.DIRECTORY
import org.fossify.gallery.helpers.DIRECTORY_PATH
import org.fossify.gallery.helpers.GET_ANY_INTENT
import org.fossify.gallery.helpers.GET_IMAGE_INTENT
import org.fossify.gallery.helpers.GET_VIDEO_INTENT
import org.fossify.gallery.helpers.GridSpacingItemDecoration
import org.fossify.gallery.helpers.IS_IN_RECYCLE_BIN
import org.fossify.gallery.helpers.MAX_COLUMN_COUNT
import org.fossify.gallery.helpers.MediaFetcher
import org.fossify.gallery.helpers.PATH
import org.fossify.gallery.helpers.IS_PICK_SOURCE_INTENT
import org.fossify.gallery.helpers.PICKED_PATHS
import org.fossify.gallery.helpers.PICK_SOURCE_TARGET_PATH
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.RESPECT_ACTIVE_SPACE
import org.fossify.gallery.helpers.RESULT_OPEN_SUBFOLDERS
import org.fossify.gallery.helpers.RESULT_RETURN_TO_SPACE_ROOT
import org.fossify.gallery.helpers.SET_WALLPAPER_INTENT
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.SHOW_FAVORITES
import org.fossify.gallery.helpers.RESULT_PICK_SOURCE_CANCELLED
import org.fossify.gallery.helpers.RESULT_PICK_SOURCE_NAVIGATE_BACK
import org.fossify.gallery.helpers.SAVED_PICKED_SOURCE_PATHS
import org.fossify.gallery.helpers.SHOW_RECYCLE_BIN
import org.fossify.gallery.helpers.SHOW_TEMP_HIDDEN_DURATION
import org.fossify.gallery.helpers.SLIDESHOW_START_ON_ENTER
import org.fossify.gallery.helpers.SPACE_PARENT_SUBFOLDERS
import org.fossify.gallery.helpers.SPACE_SCROLL_OFFSET
import org.fossify.gallery.helpers.SPACE_SCROLL_POSITION
import org.fossify.gallery.helpers.SelectionActionBarHelper
import org.fossify.gallery.helpers.SelectionHeaderMorphHelper
import org.fossify.gallery.helpers.SpaceSwitchInteractionGuard
import org.fossify.gallery.helpers.SpaceSwitchTransition
import org.fossify.gallery.helpers.SpacesDrawerHelper
import org.fossify.gallery.helpers.VIDEO_PLAYER_APP
import org.fossify.gallery.helpers.VIDEO_PLAYER_SYSTEM
import org.fossify.gallery.interfaces.MediaOperationsListener
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ScrollPositionState
import org.fossify.gallery.models.ThumbnailItem
import org.fossify.gallery.models.ThumbnailSection
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class MediaActivity : SimpleActivity(), MediaOperationsListener {
    override var isSearchBarEnabled = true

    private var mPath = ""
    private var mIsGetImageIntent = false
    private var mIsGetVideoIntent = false
    private var mIsGetAnyIntent = false
    private var mRespectActiveSpace = true
    private var mIsGettingMedia = false
    private var mAllowPickingMultiple = false
    private var mIsPickSourceMode = false
    private var mPickSourceTargetPath = ""
    private var mShowAll = false

    // the screen mode this activity was launched in, kept apart from the saved "Show all folders content" preference of the
    // space so that opening a folder, e.g. from a folder picker, never turns into the show all view
    private var mIsShowAllScreen = false
    private var mLoadedInitialPhotos = false
    private var mShowLoadingIndicator = true
    private var mWasFullscreenViewOpen = false
    private var mLastSearchedText = ""
    private var mLatestMediaId = 0L
    private var mLatestMediaDateId = 0L
    private var mLastMediaHandler = Handler(Looper.getMainLooper())
    private var mDebouncedReloadHandler = Handler(Looper.getMainLooper())
    private var mDebouncedReloadRunnable: Runnable? = null
    private var mTempShowHiddenHandler = Handler(Looper.getMainLooper())
    private var mCurrAsyncTask: GetMediaAsynctask? = null
    private val mMediaRequestId = AtomicInteger(0)
    private val mMediaRequestLock = Any()
    private var mZoomListener: MyRecyclerView.MyZoomListener? = null
    private var mDisplayedSpaceId = ""
    private var mParentSubfolders = arrayListOf("")
    private var mPendingScrollRestore: ScrollPositionState? = null
    private var mReplaceAdapterOnNextMedia = false
    private var mResetScrollOnNextMedia = false
    private var mIsInitialMediaFetchComplete = false
    private val mSpaceSwitchTransition by lazy { SpaceSwitchTransition(this, binding.mediaHolder) }
    private val mSpaceSwitchInteractionGuard by lazy {
        SpaceSwitchInteractionGuard(
            recyclerView = binding.mediaGrid,
            refreshLayout = binding.mediaRefreshLayout,
            fastScroller = binding.mediaFastscroller
        )
    }
    private var mSpacesDrawerHelper: SpacesDrawerHelper? = null
    private var mSelectionActionBarHelper: SelectionActionBarHelper? = null
    private var mSelectionHeaderMorphHelper: SelectionHeaderMorphHelper? = null
    private val mPickedSourcePaths = LinkedHashSet<String>()

    private var mStoredAnimateGifs = true
    private var mStoredCropThumbnails = true
    private var mStoredScrollHorizontally = true
    private var mStoredShowFileTypes = true
    private var mStoredRoundedCorners = false
    private var mStoredMarkFavoriteItems = true
    private var mStoredTextColor = 0
    private var mStoredPrimaryColor = 0
    private var mStoredThumbnailSpacing = 0

    private val binding by viewBinding(ActivityMediaBinding::inflate)

    // opens the folder list in "pick media" mode, used to fill an empty folder with media from other folders
    private val pickSourceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        mMedia.clear()
        mLoadedInitialPhotos = false
        binding.mediaGrid.adapter = null
        getMedia()

        if (result.resultCode == RESULT_OK) {
            val paths = result.data?.getStringArrayListExtra(PICKED_PATHS).orEmpty()
            if (paths.isNotEmpty()) {
                askPickedMediaAction(ArrayList(paths))
            }
        }
    }

    companion object {
        private const val LAST_MEDIA_CHECK_PERIOD = 3000L
        private const val SAVED_PATH = "saved_path"
        private const val SAVED_DISPLAYED_SPACE_ID = "saved_displayed_space_id"
        private const val SAVED_PARENT_SUBFOLDERS = "saved_parent_subfolders"
        private const val SAVED_PENDING_SCROLL_POSITION = "saved_pending_scroll_position"
        private const val SAVED_PENDING_SCROLL_OFFSET = "saved_pending_scroll_offset"
        var mMedia = ArrayList<ThumbnailItem>()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            mMedia.clear()
        }

        mDisplayedSpaceId = savedInstanceState?.getString(SAVED_DISPLAYED_SPACE_ID)
            ?: config.getActiveSpace()?.id.orEmpty()
        mParentSubfolders = savedInstanceState?.getStringArrayList(SAVED_PARENT_SUBFOLDERS)
            ?: intent.getStringArrayListExtra(SPACE_PARENT_SUBFOLDERS)
            ?: config.getSpaceBrowsingState(mDisplayedSpaceId)?.openedSubfolders
            ?: arrayListOf("")
        mPendingScrollRestore = if (savedInstanceState?.containsKey(SAVED_PENDING_SCROLL_POSITION) == true) {
            ScrollPositionState(
                position = savedInstanceState.getInt(SAVED_PENDING_SCROLL_POSITION, 0),
                offset = savedInstanceState.getInt(SAVED_PENDING_SCROLL_OFFSET, 0)
            )
        } else {
            intent.getScrollPositionExtra().also {
                intent.removeExtra(SPACE_SCROLL_POSITION)
                intent.removeExtra(SPACE_SCROLL_OFFSET)
            }
        }

        intent.apply {
            mIsShowAllScreen = getBooleanExtra(SHOW_ALL, false)
            mIsGetImageIntent = getBooleanExtra(GET_IMAGE_INTENT, false)
            mIsGetVideoIntent = getBooleanExtra(GET_VIDEO_INTENT, false)
            mIsGetAnyIntent = getBooleanExtra(GET_ANY_INTENT, false)
            mAllowPickingMultiple = getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
            mIsPickSourceMode = getBooleanExtra(IS_PICK_SOURCE_INTENT, false)
            mPickSourceTargetPath = getStringExtra(PICK_SOURCE_TARGET_PATH).orEmpty()
            if (mIsPickSourceMode) {
                val initialPicked = savedInstanceState?.getStringArrayList(SAVED_PICKED_SOURCE_PATHS)
                    ?: getStringArrayListExtra(PICKED_PATHS)
                mPickedSourcePaths.clear()
                if (initialPicked != null) {
                    mPickedSourcePaths.addAll(initialPicked)
                }
            }
            mRespectActiveSpace = getBooleanExtra(
                RESPECT_ACTIVE_SPACE,
                !(mIsGetImageIntent || mIsGetVideoIntent || mIsGetAnyIntent || isSetWallpaperIntent())
            )
        }

        binding.mediaRefreshLayout.setOnRefreshListener { getMedia() }
        binding.mediaGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    mPendingScrollRestore = null
                }
            }
        })
        try {
            mPath = savedInstanceState?.getString(SAVED_PATH)
                ?: intent.getStringExtra(DIRECTORY)
                ?: ""
        } catch (e: Exception) {
            showErrorToast(e)
            finish()
            return
        }

        setupOptionsMenu()
        mSelectionHeaderMorphHelper = SelectionHeaderMorphHelper(this, binding.mediaMenu).also {
            attachSelectionHeaderMorphHelper(it)
        }
        refreshMenuItems()
        setupSpacesDrawer()
        if (intent.getBooleanExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER, false)) {
            intent.removeExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER)
            mShowLoadingIndicator = false
            mSpacesDrawerHelper?.playDrawerCloseAnimation()
        }
        storeStateVariables()
        setupEdgeToEdge(
            padTopSystem = listOf(binding.mediaMenu)
        )

        if (mShowAll) {
            registerFileUpdateListener()
        }

        setupPickSourceUi()
        mSelectionActionBarHelper = SelectionActionBarHelper(
            activity = this,
            binding = binding.selectionActionBarLayout,
            targetRecyclerView = binding.mediaGrid,
            onAction = { action -> getMediaAdapter()?.performSelectionAction(action) }
        )

        binding.mediaEmptyTextPlaceholder2.setOnClickListener {
            showFilterMediaDialog()
        }

        updateWidgets()
    }

    override fun onStart() {
        super.onStart()
        mTempShowHiddenHandler.removeCallbacksAndMessages(null)
    }

    override fun onResume() {
        super.onResume()
        updateMenuColors()
        mSpacesDrawerHelper?.refresh()
        if (mStoredAnimateGifs != config.animateGifs) {
            getMediaAdapter()?.updateAnimateGifs(config.animateGifs)
        }

        if (mStoredCropThumbnails != config.cropThumbnails) {
            getMediaAdapter()?.updateCropThumbnails(config.cropThumbnails)
        }

        if (mStoredScrollHorizontally != config.scrollHorizontally) {
            mLoadedInitialPhotos = false
            binding.mediaGrid.adapter = null
            getMedia()
        }

        if (mStoredShowFileTypes != config.showThumbnailFileTypes) {
            getMediaAdapter()?.updateShowFileTypes(config.showThumbnailFileTypes)
        }

        if (mStoredTextColor != getProperTextColor()) {
            getMediaAdapter()?.updateTextColor(getProperTextColor())
        }

        val primaryColor = getProperPrimaryColor()
        if (mStoredPrimaryColor != primaryColor) {
            getMediaAdapter()?.updatePrimaryColor()
        }

        if (
            mStoredThumbnailSpacing != config.thumbnailSpacing
            || mStoredRoundedCorners != config.fileRoundedCorners
            || mStoredMarkFavoriteItems != config.markFavoriteItems
        ) {
            binding.mediaGrid.adapter = null
            setupAdapter()
        }

        refreshMenuItems()

        binding.mediaFastscroller.updateColors(primaryColor)
        binding.mediaRefreshLayout.isEnabled =
            config.enablePullToRefresh && !mSpaceSwitchInteractionGuard.isInteractionLocked()
        getMediaAdapter()?.apply {
            dateFormat = config.dateFormat
            timeFormat = getTimeFormat()
        }

        binding.loadingIndicator.setIndicatorColor(getProperPrimaryColor())
        binding.mediaEmptyTextPlaceholder.setTextColor(getProperTextColor())
        binding.mediaEmptyTextPlaceholder2.setTextColor(getProperPrimaryColor())
        binding.mediaEmptyTextPlaceholder2.bringToFront()

        // do not refresh Random sorted files after opening a fullscreen image and going Back
        val isRandomSorting = config.getFolderSorting(mPath) and SORT_BY_RANDOM != 0
        if (mMedia.isEmpty() || !isRandomSorting || !mWasFullscreenViewOpen) {
            tryLoadGallery()
        } else {
            saveLastOpenedDirectoryIfNeeded()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!isFinishing && canRememberCurrentDirectory()) {
            saveMediaScrollState()
        }
        mIsGettingMedia = false
        binding.mediaRefreshLayout.isRefreshing = false
        storeStateVariables()
        mLastMediaHandler.removeCallbacksAndMessages(null)
        mDebouncedReloadHandler.removeCallbacksAndMessages(null)
        mDebouncedReloadRunnable = null

        if (mMedia.isNotEmpty()) {
            mCurrAsyncTask?.stopFetching()
        }
    }

    override fun onStop() {
        super.onStop()

        if (config.temporarilyShowHidden || config.tempSkipDeleteConfirmation) {
            mTempShowHiddenHandler.postDelayed({
                config.temporarilyShowHidden = false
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
        if (mIsShowAllScreen && !isChangingConfigurations) {
            config.temporarilyShowHidden = false
            config.tempSkipDeleteConfirmation = false
            config.tempSkipRecycleBin = false
            GalleryDatabase.destroyInstance()
        }

        unregisterFileUpdateListener()
        mTempShowHiddenHandler.removeCallbacksAndMessages(null)
        mDebouncedReloadHandler.removeCallbacksAndMessages(null)
        mDebouncedReloadRunnable = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SAVED_PATH, mPath)
        outState.putString(SAVED_DISPLAYED_SPACE_ID, mDisplayedSpaceId)
        outState.putStringArrayList(SAVED_PARENT_SUBFOLDERS, mParentSubfolders)
        if (mIsPickSourceMode) {
            outState.putStringArrayList(SAVED_PICKED_SOURCE_PATHS, ArrayList(mPickedSourcePaths))
        }
        currentMediaScrollPosition()?.let { scroll ->
            outState.putInt(SAVED_PENDING_SCROLL_POSITION, scroll.position)
            outState.putInt(SAVED_PENDING_SCROLL_OFFSET, scroll.offset)
        }
    }

    override fun onBackPressedCompat(): Boolean {
        if (mSpacesDrawerHelper?.handleBackPressed() == true) {
            return true
        }
        if (binding.mediaMenu.isSearchOpen) {
            binding.mediaMenu.closeSearch()
            return true
        }
        if (mIsPickSourceMode) {
            setPickSourceNavigationResult()
            return false
        }
        if (mIsShowAllScreen) {
            appLockManager.lock()
        } else {
            clearLastOpenedDirectoryIfNeeded()
        }
        return false
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        if (requestCode == REQUEST_EDIT_IMAGE) {
            if (resultCode == RESULT_OK && resultData != null) {
                mMedia.clear()
                refreshItems()
            }
        }
        super.onActivityResult(requestCode, resultCode, resultData)
    }

    private fun refreshMenuItems() {
        val isDefaultFolder = config.defaultFolder.isNotEmpty()
                && File(config.defaultFolder).compareTo(File(mPath)) == 0
        val spaceId = if (mRespectActiveSpace) mDisplayedSpaceId else ""

        binding.mediaMenu.requireToolbar().menu.apply {
            findItem(R.id.group).isVisible = !config.scrollHorizontally

            findItem(R.id.empty_recycle_bin).isVisible = mPath == RECYCLE_BIN
            findItem(R.id.empty_disable_recycle_bin).isVisible = mPath == RECYCLE_BIN
            findItem(R.id.restore_all_files).isVisible = mPath == RECYCLE_BIN

            findItem(R.id.select_all)?.isVisible = mIsPickSourceMode
            findItem(R.id.folder_view).isVisible = mShowAll
            findItem(R.id.open_spaces)?.isVisible = mRespectActiveSpace
            findItem(R.id.about).isVisible = mShowAll
            findItem(R.id.create_new_folder).isVisible =
                !mShowAll && !mIsPickSourceMode && mPath != RECYCLE_BIN && mPath != FAVORITES &&
                    config.getSpaceGroupDirectSubfolders(spaceId)
            findItem(R.id.open_recycle_bin).isVisible = config.useRecycleBin && mPath != RECYCLE_BIN
            findItem(R.id.open_vault)?.isVisible =
                !mIsGetImageIntent && !mIsGetVideoIntent && !mIsGetAnyIntent && !mIsPickSourceMode && mPath != RECYCLE_BIN

            findItem(R.id.temporarily_show_hidden).isVisible = !config.shouldShowHidden
            findItem(R.id.stop_showing_hidden).isVisible =
                (!isRPlus() || isExternalStorageManager()) && config.temporarilyShowHidden

            findItem(R.id.set_as_default_folder).isVisible = !isDefaultFolder
            findItem(R.id.unset_as_default_folder).isVisible = isDefaultFolder

            val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
            findItem(R.id.column_count).isVisible = viewType == VIEW_TYPE_GRID
            findItem(R.id.toggle_filename).isVisible = viewType == VIEW_TYPE_GRID
        }
    }

    private fun setupOptionsMenu() {
        binding.mediaMenu.requireToolbar().inflateMenu(R.menu.menu_media)
        binding.mediaMenu.setupMenu()

        binding.mediaMenu.onSearchOpenListener = {
            mSpacesDrawerHelper?.setSearchLocked(true)
        }

        binding.mediaMenu.onSearchClosedListener = {
            mSpacesDrawerHelper?.setSearchLocked(false)
        }

        binding.mediaMenu.onSearchTextChangedListener = { text ->
            mLastSearchedText = text
            searchQueryChanged(text)
            binding.mediaRefreshLayout.isEnabled =
                text.isEmpty() && config.enablePullToRefresh && !mSpaceSwitchInteractionGuard.isInteractionLocked()
        }

        binding.mediaMenu.requireToolbar().setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.select_all -> toggleSelectAllForPickSource()
                R.id.sort -> showSortingDialog()
                R.id.filter -> showFilterMediaDialog()
                R.id.empty_recycle_bin -> emptyRecycleBin()
                R.id.empty_disable_recycle_bin -> emptyAndDisableRecycleBin()
                R.id.restore_all_files -> restoreAllFiles()
                R.id.open_spaces -> mSpacesDrawerHelper?.openDrawer()
                R.id.toggle_filename -> toggleFilenameVisibility()
                R.id.folder_view -> switchToFolderView()
                R.id.change_view_type -> changeViewType()
                R.id.group -> showGroupByDialog()
                R.id.create_new_folder -> createNewFolder()
                R.id.open_recycle_bin -> openRecycleBin()
                R.id.open_vault -> startActivity(Intent(this, VaultActivity::class.java))
                R.id.temporarily_show_hidden -> tryToggleTemporarilyShowHidden()
                R.id.stop_showing_hidden -> tryToggleTemporarilyShowHidden()
                R.id.column_count -> changeColumnCount()
                R.id.set_as_default_folder -> setAsDefaultFolder()
                R.id.unset_as_default_folder -> unsetAsDefaultFolder()
                R.id.slideshow -> startSlideshow()
                R.id.settings -> launchSettings()
                R.id.about -> launchAbout()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun startSlideshow() {
        if (mMedia.isNotEmpty()) {
            hideKeyboard()
            Intent(this, ViewPagerActivity::class.java).apply {
                val item = mMedia.firstOrNull { it is Medium } as? Medium ?: return
                putExtra(PATH, item.path)
                putExtra(SHOW_ALL, mShowAll)
                putExtra(SLIDESHOW_START_ON_ENTER, true)
                if (!mShowAll && config.getFolderIncludeSubfolders(mPath)) {
                    putExtra(DIRECTORY_PATH, mPath)
                }
                startActivity(this)
            }
        }
    }

    private fun updateMenuColors() {
        binding.mediaMenu.updateColors()
        mSelectionHeaderMorphHelper?.updateColors()
        mSpacesDrawerHelper?.updateColors()
        mSelectionActionBarHelper?.updateColors()
        updatePickSourceColors()
    }

    private fun setupPickSourceUi() {
        val baseMargin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        ViewCompat.setOnApplyWindowInsetsListener(binding.pickSourceFabHolder) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                lp.bottomMargin = baseMargin + bars.bottom
                lp.marginEnd = baseMargin + bars.right
                view.layoutParams = lp
            }
            insets
        }

        binding.pickSourceCancelFab.apply {
            setText(org.fossify.commons.R.string.cancel)
            setIconResource(org.fossify.commons.R.drawable.ic_cross_vector)
            setOnClickListener {
                onPickSourceCancelClicked()
            }
        }
        binding.pickSourceConfirmFab.setOnClickListener {
            onPickSourceConfirmClicked()
        }

        if (mIsPickSourceMode) {
            binding.pickSourceTargetPath.text =
                getString(R.string.pick_source_into_folder, humanizePath(mPickSourceTargetPath))
            binding.pickSourceHeaderHolder.beVisible()
            binding.pickSourceFabHolder.beVisible()
            showPickSourceConfirmAsOk()
            updatePickSourceConfirm(mPickedSourcePaths.size)
        } else {
            binding.pickSourceHeaderHolder.beGone()
            binding.pickSourceFabHolder.beGone()
            binding.pickSourceCancelFab.beGone()
        }
        updatePickSourceColors()
    }

    // same look as the destination picker of MainActivity, so both flows feel the same
    private fun updatePickSourceColors() {
        val primaryColor = getProperPrimaryColor()
        val contrastColor = primaryColor.getContrastColor()
        val textColor = getProperTextColor()
        val backgroundColor = getProperBackgroundColor()
        val bannerSurfaceColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.08f)
        val bannerStrokeColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.24f)
        val dockSurfaceColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.08f)
        val cancelSurfaceColor = ColorUtils.blendARGB(dockSurfaceColor, textColor, 0.07f)
        binding.pickSourceHeaderHolder.setCardBackgroundColor(bannerSurfaceColor)
        binding.pickSourceHeaderHolder.strokeColor = bannerStrokeColor
        binding.pickSourceIcon.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(primaryColor.adjustAlpha(0.16f))
        }
        binding.pickSourceIcon.imageTintList = ColorStateList.valueOf(primaryColor)
        binding.pickSourceTitle.setTextColor(textColor)
        binding.pickSourceTargetPath.setTextColor(textColor)
        binding.pickSourceFabHolder.setCardBackgroundColor(dockSurfaceColor)
        binding.pickSourceFabHolder.strokeColor = textColor.adjustAlpha(0.14f)
        binding.pickSourceCancelFab.backgroundTintList = ColorStateList.valueOf(cancelSurfaceColor)
        binding.pickSourceCancelFab.setTextColor(textColor)
        binding.pickSourceCancelFab.iconTint = ColorStateList.valueOf(textColor)
        binding.pickSourceCancelFab.rippleColor = ColorStateList.valueOf(textColor.adjustAlpha(0.16f))
        binding.pickSourceConfirmFab.backgroundTintList = ColorStateList.valueOf(primaryColor)
        binding.pickSourceConfirmFab.setTextColor(contrastColor)
        binding.pickSourceConfirmFab.iconTint = ColorStateList.valueOf(contrastColor)
        binding.pickSourceConfirmFab.rippleColor = ColorStateList.valueOf(contrastColor.adjustAlpha(0.20f))
    }

    private fun showPickSourceConfirmAsAdd() {
        binding.pickSourceCancelFab.beGone()
        binding.pickSourceConfirmFab.apply {
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.marginStart = 0
                layoutParams = lp
            }
            val pad = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.normal_margin)
            setPaddingRelative(pad, paddingTop, pad, paddingBottom)
            text = ""
            iconPadding = 0
            setIconResource(R.drawable.ic_plus_vector)
            contentDescription = getString(R.string.pick_source_add_media)
            isEnabled = true
            alpha = 1f
        }
    }

    private fun showPickSourceConfirmAsOk() {
        binding.pickSourceCancelFab.beVisible()
        binding.pickSourceConfirmFab.apply {
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.marginStart = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
                layoutParams = lp
            }
            setText(org.fossify.commons.R.string.ok)
            iconPadding = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
            setIconResource(R.drawable.ic_check_vector)
            contentDescription = null
        }
    }

    // "OK" can only be pressed once at least one media is selected
    private fun updatePickSourceConfirm(selectedCount: Int) {
        if (!mIsPickSourceMode) {
            return
        }
        binding.pickSourceConfirmFab.apply {
            text = if (selectedCount > 0) {
                "${getString(org.fossify.commons.R.string.ok)} ($selectedCount)"
            } else {
                getString(org.fossify.commons.R.string.ok)
            }
            isEnabled = selectedCount > 0
            alpha = if (isEnabled) 1f else 0.5f
        }
    }

    /**
     * The "+" and "Cancel" buttons are only shown at an empty folder that stays in the list,
     * there the media of other folders can be copied or moved in.
     */
    private fun updateEmptyFolderActions(isEmptyFolderKept: Boolean) {
        if (mIsPickSourceMode) {
            return
        }

        val shouldShow = isEmptyFolderKept
            && !mShowAll
            && mIsInitialMediaFetchComplete
            && mLastSearchedText.isEmpty()
            && !isPickMediaMode()
        if (shouldShow) {
            showPickSourceConfirmAsAdd()
        }
        binding.pickSourceFabHolder.beVisibleIf(shouldShow)
        if (shouldShow) {
            ViewCompat.requestApplyInsets(binding.pickSourceFabHolder)
        }
    }

    private fun onPickSourceCancelClicked() {
        if (mIsPickSourceMode) {
            hideKeyboard()
            setResult(RESULT_PICK_SOURCE_CANCELLED)
            finish()
        } else {
            // at the empty folder "Cancel" just leaves it, like the back button
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun onPickSourceConfirmClicked() {
        if (mIsPickSourceMode) {
            if (mPickedSourcePaths.isNotEmpty()) {
                selectedPaths(ArrayList(mPickedSourcePaths))
            }
        } else {
            launchPickSource()
        }
    }

    private fun togglePickedSourcePath(path: String) {
        if (!mPickedSourcePaths.remove(path)) {
            mPickedSourcePaths.add(path)
        }
        getMediaAdapter()?.updatePickedSourcePaths(mPickedSourcePaths)
        updatePickSourceConfirm(mPickedSourcePaths.size)
    }

    private fun toggleSelectAllForPickSource() {
        if (!mIsPickSourceMode) {
            return
        }
        val mediaPaths = mMedia.filterIsInstance<Medium>().map { it.path }
        if (mediaPaths.isEmpty()) {
            return
        }
        val allSelected = mediaPaths.all { mPickedSourcePaths.contains(it) }
        if (allSelected) {
            mPickedSourcePaths.removeAll(mediaPaths.toSet())
        } else {
            mPickedSourcePaths.addAll(mediaPaths)
        }
        getMediaAdapter()?.updatePickedSourcePaths(mPickedSourcePaths)
        updatePickSourceConfirm(mPickedSourcePaths.size)
    }

    private fun setPickSourceNavigationResult(resultCode: Int = RESULT_PICK_SOURCE_NAVIGATE_BACK) {
        Intent().apply {
            putStringArrayListExtra(PICKED_PATHS, ArrayList(mPickedSourcePaths))
            setResult(resultCode, this)
        }
    }

    private fun launchPickSource() {
        hideKeyboard()
        Intent(this, MainActivity::class.java).apply {
            putExtra(IS_PICK_SOURCE_INTENT, true)
            putExtra(PICK_SOURCE_TARGET_PATH, mPath)
            pickSourceLauncher.launch(this)
        }
    }

    private fun askPickedMediaAction(paths: ArrayList<String>) {
        PickSourceActionDialog(
            activity = this,
            itemCount = paths.size,
            onAction = { isCopyOperation -> copyMovePickedMedia(paths, isCopyOperation) },
            onCancel = {}
        )
    }

    private fun copyMovePickedMedia(paths: ArrayList<String>, isCopyOperation: Boolean) {
        if (paths.isEmpty()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val normalizedDestination = mPath.trimEnd('/')
        val itemsToTransfer = paths
            .distinct()
            .map { FileDirItem(it, it.getFilenameFromPath()) }
            .filter { it.getParentPath().trimEnd('/') != normalizedDestination }
        if (itemsToTransfer.isEmpty()) {
            toast(org.fossify.commons.R.string.source_and_destination_same)
            return
        }

        val batches = buildPickedMediaTransferBatches(itemsToTransfer)
        val sourceSpaceMemberships = if (isCopyOperation) emptyMap() else getSourceSpaceMemberships(itemsToTransfer)
        transferPickedMediaBatches(batches, 0, isCopyOperation, sourceSpaceMemberships)
    }

    private fun getSourceSpaceMemberships(items: List<FileDirItem>): Map<String, Set<String>> {
        val spaces = config.getSpaces()
        if (spaces.isEmpty()) {
            return emptyMap()
        }

        val memberships = LinkedHashMap<String, Set<String>>()
        spaces.forEach { space ->
            val spaceFiles = space.files
            if (!spaceFiles.isNullOrEmpty()) {
                val spaceFileKeys = spaceFiles.flatMapTo(HashSet()) {
                    listOf(it.normalizeSpacePath().lowercase(), it.getDistinctPath().normalizeSpacePath().lowercase())
                }
                val matchingPaths = items.mapNotNullTo(LinkedHashSet()) { item ->
                    val norm = item.path.normalizeSpacePath().lowercase()
                    val dist = item.path.getDistinctPath().normalizeSpacePath().lowercase()
                    if (norm in spaceFileKeys || dist in spaceFileKeys) item.path else null
                }
                if (matchingPaths.isNotEmpty()) {
                    memberships[space.id] = matchingPaths
                }
            }
        }
        return memberships
    }

    private fun buildPickedMediaTransferBatches(
        items: List<FileDirItem>
    ): List<ArrayList<FileDirItem>> {
        val batches = ArrayList<ArrayList<FileDirItem>>()
        val batchByParent = HashMap<String, ArrayList<FileDirItem>>()
        val seenNamesByParent = HashMap<String, HashSet<String>>()

        for (item in items) {
            val parentPath = item.getParentPath().trimEnd('/')
            val normalizedName = item.name.lowercase()
            val existingBatch = batchByParent[parentPath]
            if (existingBatch != null && seenNamesByParent[parentPath]?.add(normalizedName) == true) {
                existingBatch.add(item)
            } else {
                val newBatch = arrayListOf(item)
                batches.add(newBatch)
                if (existingBatch == null) {
                    batchByParent[parentPath] = newBatch
                    seenNamesByParent[parentPath] = hashSetOf(normalizedName)
                }
            }
        }
        return batches
    }

    private fun transferPickedMediaBatches(
        batches: List<ArrayList<FileDirItem>>,
        index: Int,
        isCopyOperation: Boolean,
        sourceSpaceMemberships: Map<String, Set<String>>
    ) {
        if (index >= batches.size || isFinishing || isDestroyed) {
            return
        }

        val batch = batches[index]
        // later batches must not drop the cleanup still waiting for an earlier batch's delete dialog
        performCopyMoveTo(
            batch, mPath, isCopyOperation, keepDeferredSpaceCleanup = index > 0
        ) { destinationPath, movedPaths ->
            if (!isCopyOperation && sourceSpaceMemberships.isNotEmpty()) {
                val batchPaths = batch.mapTo(HashSet()) { it.path }
                sourceSpaceMemberships.forEach { (spaceId, memberPaths) ->
                    val batchMemberPaths = batchPaths.filter { it in memberPaths }
                    if (batchMemberPaths.isNotEmpty()) {
                        removeMovedFilesFromSpace(
                            spaceId, batchMemberPaths, isCopyOperation, destinationPath, movedPaths
                        )
                    }
                }
            }
            onCopyMoveCompleted(batch, destinationPath, isCopyOperation, movedPaths)

            // refresh again once the new files were scanned, so they show up in this folder for sure
            val newPaths = if (movedPaths != null) {
                ArrayList(movedPaths.values)
            } else {
                batch.mapTo(ArrayList()) { "${destinationPath.trimEnd('/')}/${it.name}" }
            }
            if (newPaths.isNotEmpty()) {
                rescanPaths(newPaths) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            refreshItems()
                        }
                    }
                }
            }

            if (isTransferInterrupted) {
                return@performCopyMoveTo
            }

            // the next batch could open a second delete dialog, so it waits for the answer to this one
            runAfterDeletionDialog { activity ->
                Handler(Looper.getMainLooper()).post {
                    if (activity is MediaActivity && !activity.isFinishing && !activity.isDestroyed) {
                        activity.transferPickedMediaBatches(
                            batches, index + 1, isCopyOperation, sourceSpaceMemberships
                        )
                    }
                }
            }
        }
    }

    private fun setupSpacesDrawer() {
        mSpacesDrawerHelper = SpacesDrawerHelper(
            activity = this,
            drawerLayout = binding.mediaDrawerLayout,
            drawerBinding = binding.spacesDrawer,
            isLocked = !mRespectActiveSpace,
            onReturnToSpaceRoot = { returnToSpaceRoot() },
            onSwitchToSpace = { spaceId -> switchToSpace(spaceId) }
        )
    }

    private fun returnToSpaceRoot(): Boolean {
        if (!mRespectActiveSpace) {
            return false
        }
        if (isPickMediaMode()) {
            config.showAll = false
            hideKeyboard()
            if (mIsPickSourceMode) {
                setPickSourceNavigationResult(RESULT_RETURN_TO_SPACE_ROOT)
            } else {
                setResult(RESULT_RETURN_TO_SPACE_ROOT)
            }
            finish()
            return true
        }
        val spaceId = config.activeSpaceId
        config.showAll = false
        hideKeyboard()
        val rootSubfolders = arrayListOf("")
        if (config.rememberSpaceDirectory && isExistingSpaceId(spaceId)) {
            config.saveSpaceBrowsingState(
                spaceId = spaceId,
                openedDirectory = "",
                openedSubfolders = rootSubfolders,
                mainScrollPosition = null,
                directoryScrollPosition = null
            )
        }
        if (config.rememberLastDirectory) {
            config.lastOpenedDirectory = ""
            config.saveLastOpenedSubfolders(rootSubfolders)
            config.lastMainScrollPosition = null
            config.lastDirectoryScrollPosition = null
        }
        launchSpaceDestination(
            targetDir = "",
            validSubfolders = rootSubfolders,
            targetScroll = null
        )
        return true
    }

    private fun switchToSpace(spaceId: String): Boolean {
        if (isPickMediaMode()) {
            // "Show all folders content" is stored per space, so neither the space being left nor the target one is reset
            config.activeSpaceId = spaceId
            hideKeyboard()
            if (mIsPickSourceMode) {
                setPickSourceNavigationResult()
            }
            finish()
            return true
        }

        saveSpaceStateBeforeSwitch(mDisplayedSpaceId, spaceId)
        config.activeSpaceId = spaceId
        hideKeyboard()

        val switchesShowAllInPlace = canSwitchShowAllInPlace(spaceId)
        if (!config.rememberSpaceDirectory) {
            config.clearLastDirectoryState()
            if (switchesShowAllInPlace) {
                switchToDirectoryInPlace(spaceId, "", arrayListOf(""), null, showAll = true)
                return false
            }

            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                startActivity(this)
            }
            finish()
            return true
        }

        val targetSpace = config.getActiveSpace()
        val savedState = config.getSpaceBrowsingState(spaceId)
        val validSubfolders = validateSubfoldersForSpace(
            savedState?.openedSubfolders ?: emptyList(),
            targetSpace
        )
        // a space left in "Show all folders content" opens through the main screen, which sends it back into that view
        val targetDir = if (config.getSpaceShowAll(targetSpace)) {
            ""
        } else {
            resolveTargetDirectory(spaceId, targetSpace, savedState?.openedDirectory.orEmpty())
        }
        val targetScroll = if (targetDir.isNotEmpty()) savedState?.directoryScrollPosition else null

        if (config.rememberLastDirectory) {
            config.lastOpenedDirectory = targetDir
            config.saveLastOpenedSubfolders(validSubfolders)
            config.lastMainScrollPosition = savedState?.mainScrollPosition
            config.lastDirectoryScrollPosition = targetScroll
        }

        if (switchesShowAllInPlace || targetDir.isNotEmpty() && !isTaskRoot) {
            switchToDirectoryInPlace(spaceId, targetDir, validSubfolders, targetScroll, switchesShowAllInPlace)
            return false
        }

        launchSpaceDestination(targetDir, validSubfolders, targetScroll)
        return true
    }

    // from one "Show all folders content" to another only the media changes, going through the main screen is slow
    private fun canSwitchShowAllInPlace(targetSpaceId: String): Boolean {
        // the main screen also opens the default folder under the view when going back to Home like this
        val opensDefaultFolder = targetSpaceId.isEmpty() && config.defaultFolder.isNotEmpty() &&
            !config.rememberSpaceDirectory && !config.rememberLastDirectory
        return mShowAll && isTaskRoot && !opensDefaultFolder && config.getSpaceShowAll(targetSpaceId)
    }

    private fun switchToDirectoryInPlace(
        spaceId: String,
        targetDir: String,
        validSubfolders: ArrayList<String>,
        targetScroll: ScrollPositionState?,
        showAll: Boolean = false
    ) {
        if (showAll) {
            // leaving a "Show all folders content" screen ends these, keeping the screen must not keep them
            config.temporarilyShowHidden = false
            config.tempSkipDeleteConfirmation = false
            config.tempSkipRecycleBin = false
        } else if (mShowAll) {
            unregisterFileUpdateListener()
        }
        mDisplayedSpaceId = spaceId
        mParentSubfolders = validSubfolders
        mPath = targetDir
        mShowAll = showAll
        mIsShowAllScreen = showAll
        mWasFullscreenViewOpen = false
        mLastSearchedText = ""
        mPendingScrollRestore = targetScroll
        mIsInitialMediaFetchComplete = false
        if (binding.mediaMenu.isSearchOpen) {
            binding.mediaMenu.closeSearch()
        }

        cancelActiveMediaFetch()
        mLastMediaHandler.removeCallbacksAndMessages(null)
        mMedia.clear()
        mLoadedInitialPhotos = false
        mShowLoadingIndicator = false
        binding.mediaRefreshLayout.isRefreshing = false
        mSpaceSwitchInteractionGuard.lock()
        getMediaAdapter()?.finishActMode()
        // keep the current adapter visible until the new space's media arrives, then swap it in a single frame
        mSpaceSwitchTransition.prepare(getProperBackgroundColor())
        mReplaceAdapterOnNextMedia = true
        mResetScrollOnNextMedia = mPendingScrollRestore == null
        binding.mediaEmptyTextPlaceholder.beGone()
        binding.mediaEmptyTextPlaceholder2.beGone()
        binding.loadingIndicator.hide()

        mSpacesDrawerHelper?.refresh()
        refreshMenuItems()
        tryLoadGallery()
    }

    private fun saveSpaceStateBeforeSwitch(previousSpaceId: String, targetSpaceId: String) {
        if (!config.rememberSpaceDirectory || previousSpaceId == targetSpaceId || !isExistingSpaceId(previousSpaceId)) {
            return
        }
        val currentDir = if (canRememberCurrentDirectory()) mPath else ""
        val existing = config.getSpaceBrowsingState(previousSpaceId)
        val currentScroll = if (currentDir.isNotEmpty()) currentMediaScrollPosition() else null
        config.saveSpaceBrowsingState(
            spaceId = previousSpaceId,
            openedDirectory = currentDir,
            openedSubfolders = mParentSubfolders,
            mainScrollPosition = existing?.mainScrollPosition,
            directoryScrollPosition = currentScroll
        )
    }

    private fun resolveTargetDirectory(
        spaceId: String,
        targetSpace: org.fossify.gallery.models.Space?,
        savedDir: String
    ): String {
        if (isDirectoryValidForSpace(savedDir, targetSpace)) {
            return savedDir
        }
        if (savedDir.isNotEmpty()) {
            config.clearSpaceOpenedDirectory(spaceId)
        }
        return ""
    }

    private fun launchSpaceDestination(
        targetDir: String,
        validSubfolders: ArrayList<String>,
        targetScroll: ScrollPositionState?
    ) {
        mSpacesDrawerHelper?.refresh()
        val noAnimOptions = noAnimationBundle()
        if (targetDir.isNotEmpty()) {
            val mediaIntent = Intent(this, MediaActivity::class.java).apply {
                putExtra(DIRECTORY, targetDir)
                putExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER, true)
                putStringArrayListExtra(SPACE_PARENT_SUBFOLDERS, validSubfolders)
                putScrollPositionExtra(targetScroll)
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            if (isTaskRoot) {
                startActivities(arrayOf(createMainSpaceIntent(validSubfolders), mediaIntent), noAnimOptions)
            } else {
                startActivity(mediaIntent, noAnimOptions)
            }
        } else {
            startActivity(createMainSpaceIntent(validSubfolders, animateDrawerClose = true), noAnimOptions)
        }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            suppressNextTransition()
        }
        finish()
        suppressNextTransition(isClose = true)
    }

    private fun canRememberCurrentDirectory(): Boolean {
        val isNormalMedia = !mShowAll && mPath.isNotEmpty()
        return isNormalMedia && mRespectActiveSpace && !isPickMediaMode()
    }

    private fun createMainSpaceIntent(
        validSubfolders: ArrayList<String>,
        animateDrawerClose: Boolean = false
    ): Intent {
        return Intent(this, MainActivity::class.java).apply {
            putStringArrayListExtra(SPACE_PARENT_SUBFOLDERS, validSubfolders)
            if (animateDrawerClose) {
                putExtra(ANIMATE_DRAWER_CLOSE_ON_ENTER, true)
            }
            addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
    }

    private fun storeStateVariables() {
        mStoredTextColor = getProperTextColor()
        mStoredPrimaryColor = getProperPrimaryColor()
        config.apply {
            mStoredAnimateGifs = animateGifs
            mStoredCropThumbnails = cropThumbnails
            mStoredScrollHorizontally = scrollHorizontally
            mStoredShowFileTypes = showThumbnailFileTypes
            mStoredMarkFavoriteItems = markFavoriteItems
            mStoredThumbnailSpacing = thumbnailSpacing
            mStoredRoundedCorners = fileRoundedCorners
            mShowAll = mIsShowAllScreen && mPath != RECYCLE_BIN
        }
    }

    private fun searchQueryChanged(text: String) {
        // the directory can be switched in place while the results are being prepared
        val spaceId = mDisplayedSpaceId
        val path = mPath
        ensureBackgroundThread {
            try {
                val filtered = mMedia.filterIsInstance<Medium>()
                    .filterTo(ArrayList()) { it.name.contains(text, true) }
                filtered.sortBy { !it.name.startsWith(text, true) }
                val grouped = MediaFetcher(applicationContext).groupMedia(
                    media = filtered, path = path
                )
                runOnUiThread {
                    if (spaceId != mDisplayedSpaceId || path != mPath) {
                        return@runOnUiThread
                    }

                    if (grouped.isEmpty()) {
                        binding.mediaEmptyTextPlaceholder.text =
                            getString(org.fossify.commons.R.string.no_items_found)
                        binding.mediaEmptyTextPlaceholder.beVisible()
                        binding.mediaFastscroller.beGone()
                    } else {
                        binding.mediaEmptyTextPlaceholder.beGone()
                        binding.mediaFastscroller.beVisible()
                    }

                    handleGridSpacing(grouped)
                    getMediaAdapter()?.updateMedia(grouped)
                }
            } catch (ignored: Exception) {
            }
        }
    }

    private fun tryLoadGallery() {
        requestMediaPermissions {
            val dirName = when (mPath) {
                FAVORITES -> getString(org.fossify.commons.R.string.favorites)
                RECYCLE_BIN -> getString(org.fossify.commons.R.string.recycle_bin)
                config.OTGPath -> getString(org.fossify.commons.R.string.usb)
                else -> getHumanizedFilename(mPath)
            }

            val searchHint = if (mShowAll) {
                getString(org.fossify.commons.R.string.search_files)
            } else {
                getString(org.fossify.commons.R.string.search_in_placeholder, dirName)
            }

            binding.mediaMenu.updateHintText(searchHint)
            if (!mShowAll) {
                binding.mediaMenu.toggleForceArrowBackIcon(true)
                binding.mediaMenu.onNavigateBackClickListener = {
                    performDefaultBack()
                }
            }

            if (mShowLoadingIndicator) {
                binding.loadingIndicator.show()
                mShowLoadingIndicator = false
            }

            saveLastOpenedDirectoryIfNeeded()
            getMedia()
            setupLayoutManager()
        }
    }

    private fun getMediaAdapter() = binding.mediaGrid.adapter as? MediaAdapter

    private fun setupAdapter(isFromMediaLoad: Boolean = false) {
        if (!mShowAll && isDirEmpty()) {
            if (mReplaceAdapterOnNextMedia && isFromMediaLoad) {
                mReplaceAdapterOnNextMedia = false
                mResetScrollOnNextMedia = false
                binding.mediaGrid.adapter = null
                mSpaceSwitchInteractionGuard.unlock(
                    mLastSearchedText.isEmpty() && config.enablePullToRefresh
                )
                mSpaceSwitchTransition.play()
            }
            return
        }

        val currAdapter = binding.mediaGrid.adapter
        val shouldReplaceAdapter = mReplaceAdapterOnNextMedia && isFromMediaLoad
        if (shouldReplaceAdapter) {
            mReplaceAdapterOnNextMedia = false
        }
        if (currAdapter == null || shouldReplaceAdapter) {
            initZoomListener()
            MediaAdapter(
                activity = this,
                media = ArrayList(mMedia),
                listener = this,
                isAGetIntent = mIsGetImageIntent || mIsGetVideoIntent || mIsGetAnyIntent,
                allowMultiplePicks = mAllowPickingMultiple,
                path = mPath,
                recyclerView = binding.mediaGrid,
                isPickSourceMode = mIsPickSourceMode
            ) {
                if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                    return@MediaAdapter
                }
                if (it is Medium && !isFinishing) {
                    if (mIsPickSourceMode) {
                        togglePickedSourcePath(it.path)
                    } else {
                        itemClicked(it.path)
                    }
                }
            }.apply {
                if (mIsPickSourceMode) {
                    updatePickedSourcePaths(mPickedSourcePaths)
                    updatePickSourceConfirm(mPickedSourcePaths.size)
                }
                setupZoomListener(mZoomListener)
                onSelectionActionStateChanged = { state ->
                    mSelectionActionBarHelper?.updateState(state)
                }
                binding.mediaGrid.adapter = this
            }

            val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
            if (viewType == VIEW_TYPE_LIST && areSystemAnimationsEnabled) {
                binding.mediaGrid.scheduleLayoutAnimation()
            }

            setupLayoutManager()
            handleGridSpacing()
        } else if (mLastSearchedText.isEmpty()) {
            (currAdapter as MediaAdapter).apply {
                updateMedia(mMedia)
                if (mIsPickSourceMode) {
                    updatePickedSourcePaths(mPickedSourcePaths)
                }
            }
            handleGridSpacing()
        } else {
            searchQueryChanged(mLastSearchedText)
        }

        setupScrollDirection()
        restoreMediaScrollIfPending()
        if (shouldReplaceAdapter) {
            mSpaceSwitchInteractionGuard.unlock(
                mLastSearchedText.isEmpty() && config.enablePullToRefresh
            )
            mSpaceSwitchTransition.play()
        }
    }

    private fun restoreMediaScrollIfPending() {
        val pending = mPendingScrollRestore
        if (pending == null) {
            if (mResetScrollOnNextMedia && mLastSearchedText.isEmpty()) {
                mResetScrollOnNextMedia = false
                binding.mediaGrid.scrollToPosition(0)
            }
            return
        }
        mResetScrollOnNextMedia = false
        if (mMedia.isEmpty() || mLastSearchedText.isNotEmpty()) {
            return
        }
        binding.mediaGrid.restoreScrollPosition(pending)
        if (mIsInitialMediaFetchComplete || mMedia.size > pending.position) {
            mPendingScrollRestore = null
        }
    }

    private fun setupScrollDirection() {
        val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
        val scrollHorizontally = config.scrollHorizontally && viewType == VIEW_TYPE_GRID
        binding.mediaFastscroller.setScrollVertically(!scrollHorizontally)
    }

    private fun scheduleDebouncedReload(delayMs: Long = 500L) {
        mDebouncedReloadRunnable?.let(mDebouncedReloadHandler::removeCallbacks)
        val runnable = Runnable {
            mDebouncedReloadRunnable = null
            if (!isFinishing && !isDestroyed) {
                cancelActiveMediaFetch()
                getMedia()
            }
        }
        mDebouncedReloadRunnable = runnable
        mDebouncedReloadHandler.postDelayed(runnable, delayMs)
    }

    private fun checkLastMediaChanged() {
        if (isDestroyed || config.getFolderSorting(mPath) and SORT_BY_RANDOM != 0) {
            return
        }

        mLastMediaHandler.removeCallbacksAndMessages(null)
        mLastMediaHandler.postDelayed({
            ensureBackgroundThread {
                val mediaId = getLatestMediaId()
                val mediaDateId = getLatestMediaByDateId()
                if (mLatestMediaId != mediaId || mLatestMediaDateId != mediaDateId) {
                    mLatestMediaId = mediaId
                    mLatestMediaDateId = mediaDateId
                    runOnUiThread {
                        scheduleDebouncedReload()
                    }
                } else {
                    checkLastMediaChanged()
                }
            }
        }, LAST_MEDIA_CHECK_PERIOD)
    }

    private fun showSortingDialog() {
        ChangeSortingDialog(this, false, true, mPath) {
            mLoadedInitialPhotos = false
            binding.mediaGrid.adapter = null
            getMedia()
        }
    }

    private fun showFilterMediaDialog() {
        FilterMediaDialog(this) {
            mLoadedInitialPhotos = false
            binding.mediaRefreshLayout.isRefreshing = true
            binding.mediaGrid.adapter = null
            getMedia()
        }
    }

    private fun emptyRecycleBin() {
        showRecycleBinEmptyingDialog {
            emptyTheRecycleBin { success ->
                onRecycleBinEmptied(success)
            }
        }
    }

    private fun emptyAndDisableRecycleBin() {
        showRecycleBinEmptyingDialog {
            emptyAndDisableTheRecycleBin { success ->
                onRecycleBinEmptied(success)
            }
        }
    }

    private fun onRecycleBinEmptied(success: Boolean) {
        if (success) {
            clearLastOpenedDirectoryIfNeeded()
            finish()
        } else {
            // part of the bin may be gone already, reload so those files leave the grid
            runOnUiThread {
                // the old grid would stay on screen if the reload finds nothing left
                binding.mediaGrid.adapter = null
                refreshItems()
            }
        }
    }

    private fun restoreAllFiles() {
        val paths = mMedia.filterIsInstance<Medium>().map { it.path } as ArrayList<String>
        showRestoreConfirmationDialog(paths.size) {
            restoreRecycleBinPaths(paths) {
                ensureBackgroundThread {
                    directoryDB.deleteDirPath(RECYCLE_BIN)
                }
                clearLastOpenedDirectoryIfNeeded()
                finish()
            }
        }
    }

    private fun toggleFilenameVisibility() {
        config.displayFileNames = !config.displayFileNames
        getMediaAdapter()?.updateDisplayFilenames(config.displayFileNames)
    }

    private fun switchToFolderView() {
        hideKeyboard()
        config.showAll = false
        if (isPickMediaMode()) {
            if (mIsPickSourceMode) {
                setPickSourceNavigationResult()
            }
            finish()
            return
        }
        config.clearLastDirectoryState()
        if (config.rememberSpaceDirectory) {
            config.clearSpaceOpenedDirectory(mDisplayedSpaceId)
        }
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun changeViewType() {
        val wasIncludeSubfolders = config.getFolderIncludeSubfolders(mPath)
        val spaceId = if (mRespectActiveSpace) mDisplayedSpaceId else ""
        ChangeViewTypeDialog(this, false, mPath, spaceId, allowIncludeSubfolders = !mIsPickSourceMode) {
            val isIncludeSubfolders = config.getFolderIncludeSubfolders(mPath)
            val hasSubdirectories = !mShowAll && !isPathOnOTG(mPath) &&
                (File(mPath).listFiles()?.any { it.isDirectory && !it.name.startsWith(".") } == true)
            if (wasIncludeSubfolders && !isIncludeSubfolders && config.getSpaceGroupDirectSubfolders(spaceId) && hasSubdirectories && !isTaskRoot) {
                clearLastOpenedDirectoryIfNeeded()
                val resultIntent = Intent().putExtra(DIRECTORY_PATH, mPath)
                if (mIsPickSourceMode) {
                    resultIntent.putStringArrayListExtra(PICKED_PATHS, ArrayList(mPickedSourcePaths))
                }
                returnToSubfoldersView(resultIntent)
                return@ChangeViewTypeDialog
            }

            refreshMenuItems()
            setupLayoutManager()
            binding.mediaGrid.adapter = null
            if (wasIncludeSubfolders != isIncludeSubfolders) {
                if (mIsGettingMedia || mCurrAsyncTask != null) {
                    cancelActiveMediaFetch()
                }
                mLoadedInitialPhotos = false
                getMedia()
            } else {
                setupAdapter()
            }
        }
    }

    private fun showGroupByDialog() {
        ChangeGroupingDialog(this, mPath) {
            mLoadedInitialPhotos = false
            binding.mediaGrid.adapter = null
            getMedia()
        }
    }

    private fun deleteDirectoryIfEmpty() {
        if (config.deleteEmptyFolders) {
            val fileDirItem = FileDirItem(mPath, mPath.getFilenameFromPath(), true)
            if (!fileDirItem.isDownloadsFolder() && fileDirItem.isDirectory) {
                ensureBackgroundThread {
                    if (fileDirItem.getProperFileCount(this, true) == 0) {
                        tryDeleteFileDirItem(fileDirItem, true, true) { wasSuccess ->
                            if (wasSuccess) {
                                ensureBackgroundThread {
                                    config.removeDeletedFoldersFromSpaces(listOf(fileDirItem.path))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun cancelActiveMediaFetch() {
        synchronized(mMediaRequestLock) {
            mMediaRequestId.incrementAndGet()
            mCurrAsyncTask?.stopFetching()
            mCurrAsyncTask = null
            mIsGettingMedia = false
        }
    }

    private fun getMedia() {
        val requestId: Int
        val shouldLoadCached: Boolean
        synchronized(mMediaRequestLock) {
            if (mIsGettingMedia) {
                return
            }

            requestId = mMediaRequestId.incrementAndGet()
            mIsGettingMedia = true
            mIsInitialMediaFetchComplete = false
            shouldLoadCached = !mLoadedInitialPhotos
            mLoadedInitialPhotos = true
            if (!shouldLoadCached) {
                startAsyncTask(requestId, knownMedia = ArrayList(mMedia))
                return
            }
        }

        getCachedMedia(
            mPath,
            mIsGetVideoIntent && !mIsGetImageIntent,
            mIsGetImageIntent && !mIsGetVideoIntent,
            respectActiveSpace = mRespectActiveSpace,
            allowIncludeSubfolders = !mIsPickSourceMode,
            fromCachedFolders = mShowAll
        ) {
            val cachedMedia = ArrayList(it)
            synchronized(mMediaRequestLock) {
                if (requestId != mMediaRequestId.get()) {
                    return@getCachedMedia
                }

                if (cachedMedia.isEmpty()) {
                    runOnUiThread {
                        binding.mediaRefreshLayout.isRefreshing = true
                    }
                } else {
                    gotMedia(ArrayList(cachedMedia), true)
                }
                startAsyncTask(requestId, knownMedia = cachedMedia, cleanupCandidates = cachedMedia)
            }
        }
    }

    private fun startAsyncTask(
        requestId: Int,
        knownMedia: List<ThumbnailItem> = emptyList(),
        cleanupCandidates: List<ThumbnailItem> = emptyList()
    ) {
        mCurrAsyncTask?.stopFetching()
        var task: GetMediaAsynctask? = null
        task = GetMediaAsynctask(
            context = applicationContext,
            mPath = mPath,
            isPickImage = mIsGetImageIntent && !mIsGetVideoIntent,
            isPickVideo = mIsGetVideoIntent && !mIsGetImageIntent,
            showAll = mShowAll,
            respectActiveSpace = mRespectActiveSpace,
            allowIncludeSubfolders = !mIsPickSourceMode
        ) { newMedia ->
            ensureBackgroundThread {
                // Solo el chequeo del id y los cambios de estado van dentro del lock
                synchronized(mMediaRequestLock) {
                    if (requestId != mMediaRequestId.get()) {
                        return@ensureBackgroundThread
                    }

                    mCurrAsyncTask = null

                    val preservedMedia = preserveKnownVideoDurations(newMedia, knownMedia)
                    try {
                        gotMedia(preservedMedia, false)
                    } catch (e: Exception) {
                        return@ensureBackgroundThread
                    }
                }

                // La limpieza de caché (trabajo pesado en la base de datos) va fuera del lock
                try {
                    // a file can be left out by the current filters, only a missing one is removed from the cache
                    val newPaths = newMedia.asSequence()
                        .mapNotNull { (it as? Medium)?.path }
                        .toHashSet()
                    cleanupCandidates
                        .asSequence()
                        .mapNotNull { it as? Medium }
                        .filter {
                            !newPaths.contains(it.path) &&
                                task?.isExcludedByActiveSpace(it) != true
                        }
                        .forEach {
                            if (!getDoesFilePathExist(it.path, config.OTGPath)) {
                                mediaDB.deleteMediumPath(it.path)
                            } else if (mPath == FAVORITES && !favoritesDB.isFavorite(it.path)) {
                                // it is not a favorite anymore, only the cached flag is behind
                                mediaDB.updateFavorite(it.path, false)
                            }
                        }
                } catch (e: Exception) {
                }
            }
        }

        mCurrAsyncTask = task
        task.execute()
    }

    private fun isDirEmpty(): Boolean {
        val isEmptyFolderKept = mMedia.isEmpty() && config.filterMedia > 0 && shouldKeepFolderWithoutMedia(mPath)
        updateEmptyFolderActions(isEmptyFolderKept)
        if (isEmptyFolderKept) {
            // this folder has to stay in the list, show it as empty instead of closing and forgetting it
            binding.mediaEmptyTextPlaceholder.setText(org.fossify.commons.R.string.no_items_found)
            binding.mediaEmptyTextPlaceholder.beVisible()
            binding.mediaEmptyTextPlaceholder2.beGone()
            binding.mediaFastscroller.beGone()
            return false
        }

        return if (mMedia.isEmpty() && config.filterMedia > 0) {
            if (mPath != FAVORITES && mPath != RECYCLE_BIN) {
                deleteDirectoryIfEmpty()
                deleteDBDirectory()
            }

            if (mPath == FAVORITES) {
                ensureBackgroundThread {
                    directoryDB.deleteDirPath(FAVORITES)
                }
            }

            if (mPath == RECYCLE_BIN) {
                binding.mediaEmptyTextPlaceholder.setText(org.fossify.commons.R.string.no_items_found)
                binding.mediaEmptyTextPlaceholder.beVisible()
                binding.mediaEmptyTextPlaceholder2.beGone()
            } else {
                finish()
            }

            true
        } else {
            false
        }
    }

    private fun deleteDBDirectory() {
        ensureBackgroundThread {
            try {
                directoryDB.deleteDirPath(mPath)
            } catch (ignored: Exception) {
            }
        }
    }

    private fun createNewFolder() {
        CreateNewFolderDialog(this, mPath) {
            config.tempFolderPath = it
            config.addAppCreatedFolder(it)
            openSubfoldersViewForNewFolder(it)
        }
    }

    // this screen only lists media, so the folder that was just created would stay out of sight until leaving and
    // entering again. While grouping direct subfolders, the folder view is the one that lists it, so go there
    private fun openSubfoldersViewForNewFolder(newFolderPath: String) {
        val spaceId = if (mRespectActiveSpace) mDisplayedSpaceId else ""
        val isHiddenFolder = newFolderPath.getFilenameFromPath().startsWith('.') && !config.shouldShowHidden
        if (
            mShowAll
            || isTaskRoot
            || isHiddenFolder
            || mIsPickSourceMode
            || isThirdPartyPickIntent()
            || config.getFolderIncludeSubfolders(mPath)
            || !config.getSpaceGroupDirectSubfolders(spaceId)
        ) {
            return
        }

        clearLastOpenedDirectoryIfNeeded()
        val resultIntent = Intent().putExtra(DIRECTORY_PATH, mPath)
        returnToSubfoldersView(resultIntent)
    }

    private fun returnToSubfoldersView(resultIntent: Intent) {
        // a screen that was not started for a result, like the one restored after switching spaces from the task root,
        // would have its result dropped, so the folder view has to be told where to go
        if (callingActivity == null) {
            openSubfoldersInMainActivity()
        } else {
            setResult(RESULT_OPEN_SUBFOLDERS, resultIntent)
        }
        finish()
    }

    private fun openSubfoldersInMainActivity() {
        val subfolders = ArrayList(mParentSubfolders)
        if (!subfolders.lastOrNull().equals(mPath, ignoreCase = true)) {
            subfolders.add(mPath)
        }

        // saved too, as the folder view restores the saved state instead of reading the intent when the space changed
        if (mRespectActiveSpace) {
            if (config.rememberLastDirectory) {
                config.saveLastOpenedSubfolders(subfolders)
                config.lastMainScrollPosition = null
            }
            if (config.rememberSpaceDirectory && isExistingSpaceId(mDisplayedSpaceId)) {
                config.saveSpaceBrowsingState(
                    spaceId = mDisplayedSpaceId,
                    openedDirectory = "",
                    openedSubfolders = subfolders
                )
            }
        }

        startActivity(createMainSpaceIntent(subfolders))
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
        config.temporarilyShowHidden = show
        getMedia()
        refreshMenuItems()
    }

    private fun setupLayoutManager() {
        val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
        if (viewType == VIEW_TYPE_GRID) {
            setupGridLayoutManager()
        } else {
            setupListLayoutManager()
        }
    }

    private fun setupGridLayoutManager() {
        val layoutManager = binding.mediaGrid.layoutManager as MyGridLayoutManager
        val refreshLp = binding.mediaRefreshLayout.layoutParams as RelativeLayout.LayoutParams
        if (config.scrollHorizontally) {
            layoutManager.orientation = RecyclerView.HORIZONTAL
            refreshLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            refreshLp.height = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            layoutManager.orientation = RecyclerView.VERTICAL
            refreshLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            refreshLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        binding.mediaRefreshLayout.layoutParams = refreshLp

        layoutManager.spanCount = config.mediaColumnCnt
        val adapter = getMediaAdapter()
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return if (adapter?.isASectionTitle(position) == true) {
                    layoutManager.spanCount
                } else {
                    1
                }
            }
        }
    }

    private fun setupListLayoutManager() {
        val layoutManager = binding.mediaGrid.layoutManager as MyGridLayoutManager
        layoutManager.spanCount = 1
        layoutManager.orientation = RecyclerView.VERTICAL
        val refreshLp = binding.mediaRefreshLayout.layoutParams as RelativeLayout.LayoutParams
        refreshLp.width = ViewGroup.LayoutParams.MATCH_PARENT
        refreshLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.mediaRefreshLayout.layoutParams = refreshLp
        mZoomListener = null
    }

    private fun handleGridSpacing(media: ArrayList<ThumbnailItem> = mMedia) {
        val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
        if (viewType == VIEW_TYPE_GRID) {
            val spanCount = config.mediaColumnCnt
            val spacing = config.thumbnailSpacing
            val useGridPosition = media.firstOrNull() is ThumbnailSection

            var currentGridDecoration: GridSpacingItemDecoration? = null
            if (binding.mediaGrid.itemDecorationCount > 0) {
                currentGridDecoration =
                    binding.mediaGrid.getItemDecorationAt(0) as GridSpacingItemDecoration
                currentGridDecoration.items = media
            }

            val newGridDecoration = GridSpacingItemDecoration(
                spanCount = spanCount,
                spacing = spacing,
                isScrollingHorizontally = config.scrollHorizontally,
                addSideSpacing = config.fileRoundedCorners,
                items = media,
                useGridPosition = useGridPosition
            )
            if (currentGridDecoration.toString() != newGridDecoration.toString()) {
                if (currentGridDecoration != null) {
                    binding.mediaGrid.removeItemDecoration(currentGridDecoration)
                }
                binding.mediaGrid.addItemDecoration(newGridDecoration)
            }
        }
    }

    private fun initZoomListener() {
        val viewType = config.getFolderViewType(if (mShowAll) SHOW_ALL else mPath)
        if (viewType == VIEW_TYPE_GRID) {
            val layoutManager = binding.mediaGrid.layoutManager as MyGridLayoutManager
            mZoomListener = object : MyRecyclerView.MyZoomListener {
                override fun zoomIn() {
                    if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                        return
                    }

                    if (layoutManager.spanCount > 1) {
                        reduceColumnCount()
                        getMediaAdapter()?.finishActMode()
                    }
                }

                override fun zoomOut() {
                    if (mSpaceSwitchInteractionGuard.isInteractionLocked()) {
                        return
                    }

                    if (layoutManager.spanCount < MAX_COLUMN_COUNT) {
                        increaseColumnCount()
                        getMediaAdapter()?.finishActMode()
                    }
                }
            }
        } else {
            mZoomListener = null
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

        val currentColumnCount = (binding.mediaGrid.layoutManager as MyGridLayoutManager).spanCount
        RadioGroupDialog(this, items, currentColumnCount) {
            val newColumnCount = it as Int
            if (currentColumnCount != newColumnCount) {
                config.mediaColumnCnt = newColumnCount
                columnCountChanged()
            }
        }
    }

    private fun increaseColumnCount() {
        config.mediaColumnCnt += 1
        columnCountChanged()
    }

    private fun reduceColumnCount() {
        config.mediaColumnCnt -= 1
        columnCountChanged()
    }

    private fun columnCountChanged() {
        (binding.mediaGrid.layoutManager as MyGridLayoutManager).spanCount = config.mediaColumnCnt
        handleGridSpacing()
        refreshMenuItems()
        getMediaAdapter()?.apply {
            notifyItemRangeChanged(0, media.size)
        }
    }

    private fun isSetWallpaperIntent() = intent.getBooleanExtra(SET_WALLPAPER_INTENT, false)

    private fun itemClicked(path: String) {
        hideKeyboard()
        if (isSetWallpaperIntent()) {
            toast(R.string.setting_wallpaper)

            val wallpaperManager = WallpaperManager.getInstance(applicationContext)
            val wantedWidth = wallpaperManager.desiredMinimumWidth
            val wantedHeight = wallpaperManager.desiredMinimumHeight
            val ratio = wantedWidth.toFloat() / wantedHeight

            val options = RequestOptions()
                .override((wantedWidth * ratio).toInt(), wantedHeight)
                .fitCenter()

            Glide.with(this)
                .asBitmap()
                .load(File(path))
                .apply(options)
                .into(object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(
                        resource: Bitmap,
                        transition: Transition<in Bitmap>?
                    ) {
                        try {
                            wallpaperManager.setBitmap(resource)
                            setResult(RESULT_OK)
                        } catch (ignored: IOException) {
                        }

                        finish()
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {}
                })
        } else if (mIsGetImageIntent || mIsGetVideoIntent || mIsGetAnyIntent) {
            Intent().apply {
                data = path.toUri()
                setResult(RESULT_OK, this)
            }
            finish()
        } else {
            mWasFullscreenViewOpen = true
            if (!path.isVideoFast()) {
                openInViewPager(path)
                return
            }

            when (config.videoPlayerType) {
                VIDEO_PLAYER_SYSTEM -> openSystemDefaultPlayer(path)
                VIDEO_PLAYER_APP -> if (config.gestureVideoPlayer) {
                    MediaThumbnailBoundsRegistry.register(this, binding.mediaGrid)
                    launchGesturePlayer(path, thumbnailPath = path)
                } else {
                    openInViewPager(path)
                }
                else -> openInViewPager(path) // unreachable by design
            }
        }
    }

    private fun openInViewPager(path: String) {
        MediaThumbnailBoundsRegistry.register(this, binding.mediaGrid)
        Intent(this, ViewPagerActivity::class.java).apply {
            putExtra(PATH, path)
            putExtra(SHOW_ALL, mShowAll)
            putExtra(SHOW_FAVORITES, mPath == FAVORITES)
            putExtra(SHOW_RECYCLE_BIN, mPath == RECYCLE_BIN)
            putExtra(IS_FROM_GALLERY, true)
            if (!mShowAll && config.getFolderIncludeSubfolders(mPath)) {
                putExtra(DIRECTORY_PATH, mPath)
            }
            startActivity(this)
        }
    }

    private fun openSystemDefaultPlayer(path: String) {
        MediaThumbnailBoundsRegistry.register(this, binding.mediaGrid)
        openPath(
            path = path,
            forceChooser = false,
            extras = hashMapOf(
                SHOW_FAVORITES to (mPath == FAVORITES),
                IS_FROM_GALLERY to true
            ).apply {
                if (path.startsWith(recycleBinPath)) put(IS_IN_RECYCLE_BIN, true)
            }
        )
    }

    private fun gotMedia(media: ArrayList<ThumbnailItem>, isFromCache: Boolean) {
        mIsGettingMedia = false
        if (!isFromCache) {
            mIsInitialMediaFetchComplete = true
        }
        checkLastMediaChanged()
        mMedia = media

        runOnUiThread {
            binding.loadingIndicator.hide()
            binding.mediaRefreshLayout.isRefreshing = false
            binding.mediaEmptyTextPlaceholder.beVisibleIf(media.isEmpty() && !isFromCache)
            binding.mediaEmptyTextPlaceholder2.beVisibleIf(media.isEmpty() && !isFromCache)

            if (binding.mediaEmptyTextPlaceholder.isVisible()) {
                binding.mediaEmptyTextPlaceholder.text = getString(R.string.no_media_with_filters)
            }
            binding.mediaFastscroller.beVisibleIf(binding.mediaEmptyTextPlaceholder.isGone())
            setupAdapter(isFromMediaLoad = true)
        }

        mLatestMediaId = getLatestMediaId()
        mLatestMediaDateId = getLatestMediaByDateId()
        if (!isFromCache) {
            val mediaToInsert = mMedia
                .filter { it is Medium && it.deletedTS == 0L }.map { it as Medium }
            Thread {
                try {
                    mediaDB.insertAll(mediaToInsert)
                } catch (e: Exception) {
                }
            }.start()
        }
    }

    override fun tryDeleteFiles(fileDirItems: ArrayList<FileDirItem>, skipRecycleBin: Boolean) {
        val filtered = fileDirItems
            .filter { !getIsPathDirectory(it.path) && it.path.isMediaFile() } as ArrayList
        if (filtered.isEmpty()) {
            return
        }

        if (
            config.useRecycleBin
            && !skipRecycleBin
            && !filtered.first().path.startsWith(recycleBinPath)
        ) {
            val movingItems = resources.getQuantityString(
                org.fossify.commons.R.plurals.moving_items_into_bin,
                filtered.size,
                filtered.size
            )
            toast(movingItems)

            movePathsInRecycleBin(filtered.map { it.path } as ArrayList<String>) {
                if (it) {
                    deleteFilteredFiles(filtered, copiedToBin = true)
                } else {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    // the adapter already dropped the items, the files are still there so the grid is loaded again
                    refreshItems()
                }
            }
        } else {
            val deletingItems = resources.getQuantityString(
                org.fossify.commons.R.plurals.deleting_items,
                filtered.size,
                filtered.size
            )
            toast(deletingItems)
            deleteFilteredFiles(filtered)
        }
    }

    private fun deleteFilteredFiles(filtered: ArrayList<FileDirItem>, copiedToBin: Boolean = false) {
        deleteFiles(filtered) { success ->
            // success can be reported when only some files were deleted
            val copiedPaths = if (copiedToBin) filtered.map { it.path } else emptyList()
            // the screen must not refresh or close before the revert is done
            revertRecycleBinCopies(copiedPaths, onFailed = {
                // a file whose rollback failed is still there, the grid has to be loaded again
                toast(org.fossify.commons.R.string.unknown_error_occurred)
                refreshItems()
            }) {
                ensureBackgroundThread {
                    // the result alone can't tell which files are gone, only the files themselves can
                    val otgPath = config.OTGPath
                    val deletedPaths = filtered.map { it.path }.filter { !getDoesFilePathExist(it, otgPath) }.toHashSet()
                    val hasSurvivors = deletedPaths.size < filtered.size

                    val useRecycleBin = config.useRecycleBin
                    deletedPaths.forEach { path ->
                        if (path.startsWith(recycleBinPath) || !useRecycleBin) {
                            deleteDBPath(path)
                        }
                    }

                    runOnUiThread {
                        mMedia.removeAll { item -> (item as? Medium)?.path in deletedPaths }
                        if (!success || hasSurvivors) {
                            toast(org.fossify.commons.R.string.unknown_error_occurred)
                        }

                        if (hasSurvivors) {
                            // the files that are still there were already dropped from the grid
                            refreshItems()
                            return@runOnUiThread
                        }

                        if (mMedia.isEmpty()) {
                            if (shouldKeepFolderWithoutMedia(mPath)) {
                                setupAdapter()
                            } else {
                                deleteDirectoryIfEmpty()
                                deleteDBDirectory()
                                clearLastOpenedDirectoryIfNeeded()
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isThirdPartyPickIntent(): Boolean {
        return mIsGetImageIntent || mIsGetVideoIntent || mIsGetAnyIntent || isSetWallpaperIntent()
    }

    // picking media for another app or for an empty folder, the folder must not be remembered and the spaces only change the shown folders
    private fun isPickMediaMode(): Boolean {
        return isThirdPartyPickIntent() || mIsPickSourceMode
    }

    private fun saveLastOpenedDirectoryIfNeeded() {
        if (!canRememberCurrentDirectory()) {
            return
        }
        val currentScroll = currentMediaScrollPosition()
        if (config.rememberLastDirectory) {
            config.lastOpenedDirectory = mPath
            config.lastDirectoryScrollPosition = currentScroll
        }
        if (config.rememberSpaceDirectory && isExistingSpaceId(mDisplayedSpaceId)) {
            config.saveSpaceOpenedDirectory(
                spaceId = mDisplayedSpaceId,
                openedDirectory = mPath,
                fallbackSubfolders = mParentSubfolders,
                directoryScrollPosition = currentScroll
            )
        }
    }

    private fun saveMediaScrollState() {
        val currentScroll = currentMediaScrollPosition()
        if (config.rememberLastDirectory && config.lastOpenedDirectory == mPath) {
            config.lastDirectoryScrollPosition = currentScroll
        }
        if (config.rememberSpaceDirectory && isExistingSpaceId(mDisplayedSpaceId)) {
            config.saveSpaceDirectoryScrollPosition(mDisplayedSpaceId, currentScroll)
        }
    }

    private fun currentMediaScrollPosition(): ScrollPositionState? {
        // while a space switch waits for its media, the grid still holds the position of the space that was left
        val isGridStale = mSpaceSwitchInteractionGuard.isInteractionLocked()
        return mPendingScrollRestore
            ?: if (isGridStale) null else binding.mediaGrid.captureScrollPosition()
    }

    private fun clearLastOpenedDirectoryIfNeeded() {
        if (!mRespectActiveSpace || isPickMediaMode()) {
            return
        }
        mPendingScrollRestore = null
        if (config.rememberLastDirectory && config.lastOpenedDirectory == mPath) {
            config.lastOpenedDirectory = ""
            config.lastDirectoryScrollPosition = null
        }
        if (config.rememberSpaceDirectory) {
            config.clearSpaceOpenedDirectory(mDisplayedSpaceId, onlyIfMatches = mPath)
        }
    }

    override fun refreshItems() {
        // a transfer can report back after its activity is gone
        if (isFinishing || isDestroyed) {
            return
        }

        mSpacesDrawerHelper?.refresh()
        cancelActiveMediaFetch()
        getMedia()
    }

    private fun preserveKnownVideoDurations(
        newMedia: ArrayList<ThumbnailItem>,
        cachedMedia: List<ThumbnailItem>
    ): ArrayList<ThumbnailItem> {
        val knownDurations = HashMap<String, Medium>()
        cachedMedia.forEach { item ->
            if (item is Medium && item.isVideo() && item.videoDuration > 0) {
                knownDurations[item.path] = item
            }
        }
        if (knownDurations.isEmpty()) {
            return newMedia
        }

        var replacedAny = false
        val result = ArrayList<ThumbnailItem>(newMedia.size)
        for (item in newMedia) {
            if (item is Medium && item.isVideo() && item.videoDuration == 0) {
                val previous = knownDurations[item.path]
                if (previous != null && item.canReuseVideoDurationOf(previous)) {
                    result.add(item.copy(videoDuration = previous.videoDuration))
                    replacedAny = true
                    continue
                }
            }
            result.add(item)
        }
        return if (replacedAny) result else newMedia
    }

    override fun isViewingPath(path: String): Boolean {
        return !mShowAll && path.trimEnd('/') == mPath.trimEnd('/')
    }

    override fun onCopyMoveCompleted(
        fileDirItems: ArrayList<FileDirItem>,
        destinationPath: String,
        isCopyOperation: Boolean,
        movedPaths: Map<String, String>?
    ) {
        super.onCopyMoveCompleted(fileDirItems, destinationPath, isCopyOperation, movedPaths)
        // media copied into this folder, like the ones added to an empty folder, have to show up too
        if (!isCopyOperation || destinationPath.trimEnd('/') == mPath.trimEnd('/')) {
            scheduleDebouncedReload(delayMs = 300L)
        }
    }

    override fun selectedPaths(paths: ArrayList<String>) {
        Intent().apply {
            putExtra(PICKED_PATHS, paths)
            setResult(RESULT_OK, this)
        }
        finish()
    }

    override fun updateMediaGridDecoration(media: ArrayList<ThumbnailItem>) {
        var currentGridPosition = 0
        media.forEach {
            if (it is Medium) {
                it.gridPosition = currentGridPosition++
            } else if (it is ThumbnailSection) {
                currentGridPosition = 0
            }
        }

        if (binding.mediaGrid.itemDecorationCount > 0) {
            val currentGridDecoration =
                binding.mediaGrid.getItemDecorationAt(0) as GridSpacingItemDecoration
            currentGridDecoration.items = media
        }
    }

    private fun setAsDefaultFolder() {
        config.defaultFolder = mPath
        refreshMenuItems()
    }

    private fun unsetAsDefaultFolder() {
        config.defaultFolder = ""
        refreshMenuItems()
    }
}
