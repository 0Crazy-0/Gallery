package org.fossify.gallery.adapters

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.text.TextUtils
import android.util.Log
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.bumptech.glide.Glide
import com.google.gson.Gson
import com.qtalk.recyclerviewfastscroller.RecyclerViewFastScroller
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.PropertiesDialog
import org.fossify.commons.dialogs.RenameItemDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.containsNoMedia
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.doesThisOrParentHaveNoMedia
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFormattedDuration
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.handleDeletePasswordProtection
import org.fossify.commons.extensions.hasOTGConnected
import org.fossify.commons.extensions.isAStorageRootFolder
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isRawFast
import org.fossify.commons.extensions.isSvg
import org.fossify.commons.extensions.isVideoFast
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.needsStupidWritePermissions
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.SORT_BY_CUSTOM
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.interfaces.ItemMoveCallback
import org.fossify.commons.interfaces.ItemTouchHelperContract
import org.fossify.commons.interfaces.StartReorderDragListener
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.views.MyRecyclerView
import org.fossify.gallery.R
import org.fossify.gallery.activities.MediaActivity
import org.fossify.gallery.databinding.DirectoryItemGridRoundedCornersBinding
import org.fossify.gallery.databinding.DirectoryItemGridSquareBinding
import org.fossify.gallery.databinding.DirectoryItemListBinding
import org.fossify.gallery.databinding.PhotoItemGridBinding
import org.fossify.gallery.databinding.PhotoItemListBinding
import org.fossify.gallery.databinding.VideoItemGridBinding
import org.fossify.gallery.databinding.VideoItemListBinding
import org.fossify.gallery.dialogs.ConfirmDeleteFolderDialog
import org.fossify.gallery.dialogs.ConfirmFolderDeletionDetailsDialog
import org.fossify.gallery.dialogs.ExcludeFolderDialog
import org.fossify.gallery.dialogs.PickMediumDialog
import org.fossify.gallery.dialogs.SelectSpaceDialog
import org.fossify.gallery.extensions.addNoMedia
import org.fossify.gallery.extensions.checkAppendingHidden
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.directoryDB
import org.fossify.gallery.extensions.emptyAndDisableTheRecycleBin
import org.fossify.gallery.extensions.emptyTheRecycleBin
import org.fossify.gallery.extensions.favoritesDB
import org.fossify.gallery.extensions.fixDateTaken
import org.fossify.gallery.extensions.getDistinctPath
import org.fossify.gallery.extensions.getShortcutImage
import org.fossify.gallery.extensions.handleMediaManagementPrompt
import org.fossify.gallery.extensions.isThisOrParentFolderHidden
import org.fossify.gallery.extensions.loadImage
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.extensions.mediaDB
import org.fossify.gallery.extensions.removeNoMedia
import org.fossify.gallery.extensions.rescanFolderMedia
import org.fossify.gallery.extensions.shareMediaPaths
import org.fossify.gallery.extensions.shareMediumPath
import org.fossify.gallery.extensions.showRecycleBinEmptyingDialog
import org.fossify.gallery.extensions.tryCopyMoveFilesTo
import org.fossify.gallery.helpers.DIRECTORY
import org.fossify.gallery.helpers.FOLDER_MEDIA_CNT_BRACKETS
import org.fossify.gallery.helpers.FOLDER_MEDIA_CNT_LINE
import org.fossify.gallery.helpers.FOLDER_STYLE_ROUNDED_CORNERS
import org.fossify.gallery.helpers.FOLDER_STYLE_SQUARE
import org.fossify.gallery.helpers.LOCATION_INTERNAL
import org.fossify.gallery.helpers.LOCATION_SD
import org.fossify.gallery.helpers.PATH
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.MediaLongPressPreviewHelper
import org.fossify.gallery.helpers.ROUNDED_CORNERS_BIG
import org.fossify.gallery.helpers.ROUNDED_CORNERS_NONE
import org.fossify.gallery.helpers.ROUNDED_CORNERS_SMALL
import org.fossify.gallery.helpers.SelectionAction
import org.fossify.gallery.helpers.SelectionActionState
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.helpers.findNonMediaFiles
import org.fossify.gallery.helpers.getStorageRoots
import org.fossify.gallery.helpers.inspectFoldersForDeletion
import org.fossify.gallery.helpers.isProtectedSystemPath
import org.fossify.gallery.helpers.leavesFilesOutOfBin
import org.fossify.gallery.interfaces.DirectoryOperationsListener
import org.fossify.gallery.models.AlbumCover
import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import org.fossify.gallery.vault.VaultImageRef
import org.fossify.gallery.vault.VaultThumbnailLoader
import org.fossify.gallery.vault.VaultTransferHelper
import java.io.File
import java.util.Collections

class DirectoryAdapter(
    activity: BaseSimpleActivity,
    var dirs: ArrayList<Directory>,
    val listener: DirectoryOperationsListener?,
    recyclerView: MyRecyclerView,
    val isPickIntent: Boolean,
    val swipeRefreshLayout: SwipeRefreshLayout? = null,
    var spaceMedia: ArrayList<Medium> = ArrayList(),
    private var groupDirectSubfolders: Boolean = activity.config.getSpaceGroupDirectSubfolders(),
    val isVaultMode: Boolean = false,
    var vaultThumbnails: Map<String, VaultImageRef> = emptyMap(),
    var vaultActionCallback: ((Int, List<String>, List<String>) -> Unit)? = null,
    var vaultSelectionActionCallback: ((SelectionAction, List<String>, List<String>) -> Unit)? = null,
    var vaultReorderCallback: ((List<String>) -> Unit)? = null,
    var onSelectionActionStateChanged: ((SelectionActionState) -> Unit)? = null,
    private val vaultPinnedPaths: Set<String> = emptySet(),
    itemClick: (Any) -> Unit
) :
    MyRecyclerViewAdapter(activity, recyclerView, itemClick), ItemTouchHelperContract,
    RecyclerViewFastScroller.OnPopupTextUpdate {

    companion object {
        private const val TAG = "DirectoryAdapter"
        private const val ITEM_DIR = 0
        private const val ITEM_SPACE_MEDIA_PHOTO = 1
        private const val ITEM_SPACE_MEDIA_VIDEO = 2
    }

    private val config = activity.config
    private val isListViewType = config.viewTypeFolders == VIEW_TYPE_LIST
    private var pinnedFolders = if (isVaultMode) vaultPinnedPaths else config.pinnedFolders
    private var scrollHorizontally = config.scrollHorizontally
    private var animateGifs = config.animateGifs
    private var cropThumbnails = config.cropThumbnails
    private var currentDirectoriesHash = dirs.hashCode()
    private val hasOTGConnected = activity.hasOTGConnected()
    private var isDragAndDropping = false
    private var startReorderDragListener: StartReorderDragListener? = null
    var isPickSourceMode = false
    private var pickedSourcePaths: Set<String> = emptySet()
    private val previewHelper = MediaLongPressPreviewHelper(activity)

    // the Space the selection was made in, the active one can change while the selection is still open
    private var selectionSpaceId: String? = null

    private var showMediaCount = config.showFolderMediaCount
    private var folderStyle = config.folderStyle
    private var limitFolderTitle = config.limitFolderTitle
    var directorySorting = config.directorySorting
    var dateFormat = config.dateFormat
    var timeFormat = activity.getTimeFormat()

    init {
        setupDragListener(true)
    }

    override fun getActionMenuId() = if (isVaultMode) R.menu.cab_vault else R.menu.cab_directories

    private fun getSpaceMediaIndex(position: Int): Int = position - dirs.size

    override fun getItemViewType(position: Int): Int {
        if (position < dirs.size) {
            return ITEM_DIR
        }
        val medium = spaceMedia.getOrNull(getSpaceMediaIndex(position))
        return if (medium != null && (medium.isVideo() || medium.isPortrait())) {
            ITEM_SPACE_MEDIA_VIDEO
        } else {
            ITEM_SPACE_MEDIA_PHOTO
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = when (viewType) {
            ITEM_SPACE_MEDIA_PHOTO -> if (isListViewType) {
                PhotoItemListBinding.inflate(layoutInflater, parent, false)
            } else {
                PhotoItemGridBinding.inflate(layoutInflater, parent, false)
            }

            ITEM_SPACE_MEDIA_VIDEO -> if (isListViewType) {
                VideoItemListBinding.inflate(layoutInflater, parent, false)
            } else {
                VideoItemGridBinding.inflate(layoutInflater, parent, false)
            }

            else -> when {
                isListViewType -> DirectoryItemListBinding.inflate(layoutInflater, parent, false)
                folderStyle == FOLDER_STYLE_SQUARE -> DirectoryItemGridSquareBinding.inflate(layoutInflater, parent, false)
                else -> DirectoryItemGridRoundedCornersBinding.inflate(layoutInflater, parent, false)
            }
        }

        return createViewHolder(binding.root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position < dirs.size) {
            val dir = dirs.getOrNull(position) ?: return
            holder.bindView(dir, true, !isPickIntent) { itemView, adapterPosition ->
                setupView(itemView, dir, holder)
            }
            holder.itemView.setOnTouchListener(null)
        } else {
            val medium = spaceMedia.getOrNull(getSpaceMediaIndex(position)) ?: return
            holder.bindView(medium, true, !isPickIntent) { itemView, _ ->
                setupSpaceMedium(itemView, medium)
            }
            previewHelper.attachItemListeners(
                holder = holder,
                recyclerView = recyclerView,
                allowLongPress = !isPickIntent,
                isPreviewAllowed = { actModeCallback.isSelectable && !isDragAndDropping && !isPickSourceMode },
                mediumAt = { pos ->
                    if (pos >= dirs.size) spaceMedia.getOrNull(getSpaceMediaIndex(pos)) else null
                },
                hasOTGConnected = hasOTGConnected,
                isVaultMode = isVaultMode,
                isListViewType = isListViewType,
                vaultThumbnails = { vaultThumbnails },
                animateGifs = { animateGifs }
            )
        }
        bindViewHolder(holder)
    }

    override fun getItemCount(): Int = dirs.size + spaceMedia.size

    override fun prepareActionMode(menu: Menu) {
        if (isVaultMode) {
            val selectedDirs = getSelectedItems()
            val hasDirs = selectedDirs.isNotEmpty()
            val selectedMedia = getSelectedMediaItems()
            val hasMedia = selectedMedia.isNotEmpty()
            val isOneMediaSelected = !hasDirs && selectedMedia.size == 1
            val isOneDirSelected = !hasMedia && selectedDirs.size == 1
            val firstMedia = selectedMedia.firstOrNull()
            menu.findItem(R.id.cab_move_to_top)?.isVisible = hasDirs && !hasMedia && isDragAndDropping
            menu.findItem(R.id.cab_move_to_bottom)?.isVisible = hasDirs && !hasMedia && isDragAndDropping
            menu.findItem(R.id.cab_change_order)?.isVisible = hasDirs && !hasMedia && dirs.size > 1
            menu.findItem(R.id.cab_rename)?.isVisible = isOneMediaSelected || isOneDirSelected
            menu.findItem(R.id.cab_change_cover_image)?.isVisible = isOneDirSelected
            menu.findItem(R.id.cab_edit)?.isVisible = isOneMediaSelected && firstMedia != null && firstMedia.type != TYPE_SVGS && firstMedia.type != TYPE_VIDEOS
            menu.findItem(R.id.cab_open_with)?.isVisible = isOneMediaSelected
            menu.findItem(R.id.cab_set_as)?.isVisible = isOneMediaSelected && firstMedia != null && firstMedia.type != TYPE_VIDEOS
            if (hasDirs && !hasMedia) {
                checkPinBtnVisibility(menu, selectedDirs.mapTo(ArrayList()) { it.path })
            } else {
                menu.findItem(R.id.cab_pin)?.isVisible = false
                menu.findItem(R.id.cab_unpin)?.isVisible = false
            }
            val showBar = (hasDirs || hasMedia) && !isPickIntent && !isDragAndDropping
            onSelectionActionStateChanged?.invoke(
                SelectionActionState(
                    isVisible = showBar,
                    showShare = showBar && !hasDirs && hasMedia,
                    showCopy = showBar,
                    showMove = showBar,
                    showDelete = showBar,
                )
            )
            return
        }
        val selectedDirs = getSelectedItems()
        val selectedMedia = getSelectedMediaItems()
        val selectedPaths = selectedDirs.map { it.path } as ArrayList<String>
        if (selectedDirs.isEmpty() && selectedMedia.isEmpty()) {
            onSelectionActionStateChanged?.invoke(SelectionActionState.Hidden)
            return
        }

        val hasDirs = selectedDirs.isNotEmpty()
        val hasMedia = selectedMedia.isNotEmpty()
        val isOneItemSelected = isOneItemSelected()
        val allMediaInRecycleBin = !hasDirs && selectedMedia.all { it.path.startsWith(activity.recycleBinPath) }
        val isAddToSpaceAllowed =
            !isPickIntent && listener != null && config.getSpaces().isNotEmpty() &&
                ((hasDirs && !hasMedia && getAddableSelectedPaths(selectedPaths).isNotEmpty()) || (!hasDirs && hasMedia))
        // media listed inside an album are not files of the space, so there is nothing to remove for them
        val isRemoveFromSpaceAllowed = !config.isHomeSpaceActive() && listener != null
        val hasRemovableSpaceMedia = if (isRemoveFromSpaceAllowed && !hasDirs && hasMedia) {
            val spaceFiles = config.getActiveSpace()?.files
            if (spaceFiles.isNullOrEmpty()) {
                false
            } else {
                val normalizedSpaceFiles = HashSet<String>(spaceFiles.size)
                val distinctSpaceFiles = HashSet<String>(spaceFiles.size)
                spaceFiles.forEach { filePath ->
                    normalizedSpaceFiles.add(filePath.normalizeSpacePath().lowercase())
                    distinctSpaceFiles.add(filePath.getDistinctPath().normalizeSpacePath().lowercase())
                }
                selectedMedia.any { medium ->
                    val path = medium.path
                    path.isNotEmpty() && (
                        path.normalizeSpacePath().lowercase() in normalizedSpaceFiles ||
                            path.getDistinctPath().normalizeSpacePath().lowercase() in distinctSpaceFiles
                    )
                }
            }
        } else {
            false
        }
        val canRemoveFromSpace = isRemoveFromSpaceAllowed && (hasDirs || hasRemovableSpaceMedia)

        menu.apply {
            findItem(R.id.cab_move_to_top).isVisible = !hasMedia && isDragAndDropping
            findItem(R.id.cab_move_to_bottom).isVisible = !hasMedia && isDragAndDropping

            findItem(R.id.cab_rename).isVisible = !hasMedia && isOneItemSelected && !selectedPaths.contains(FAVORITES) && !selectedPaths.contains(RECYCLE_BIN)
            findItem(R.id.cab_change_cover_image).isVisible = !hasMedia && isOneItemSelected

            findItem(R.id.cab_empty_recycle_bin).isVisible = !hasMedia && isOneItemSelected && selectedPaths.first() == RECYCLE_BIN
            findItem(R.id.cab_empty_disable_recycle_bin).isVisible = !hasMedia && isOneItemSelected && selectedPaths.first() == RECYCLE_BIN

            findItem(R.id.cab_create_shortcut).isVisible = !hasMedia && isOneItemSelected
            findItem(R.id.cab_move_to_vault)?.isVisible = !isPickIntent && !allMediaInRecycleBin
            findItem(R.id.cab_exclude).isVisible = !hasMedia
            findItem(R.id.cab_change_order).isVisible = !hasMedia

            // For albums, add/remove from space live in the bottom pill instead of the overflow menu.
            findItem(R.id.cab_add_to_space)?.isVisible = !hasDirs && isAddToSpaceAllowed
            findItem(R.id.cab_remove_from_space)?.isVisible = !hasDirs && canRemoveFromSpace

            if (hasMedia) {
                findItem(R.id.cab_hide).isVisible = false
                findItem(R.id.cab_unhide).isVisible = false
                findItem(R.id.cab_pin).isVisible = false
                findItem(R.id.cab_unpin).isVisible = false
            } else {
                checkHideBtnVisibility(this, selectedPaths)
                checkPinBtnVisibility(this, selectedPaths)
            }
        }
        val showBar = !isPickIntent && !isDragAndDropping
        onSelectionActionStateChanged?.invoke(
            SelectionActionState(
                isVisible = showBar,
                showAddToSpace = showBar && hasDirs && isAddToSpaceAllowed,
                showShare = showBar && !hasDirs && hasMedia,
                showCopy = showBar,
                showMove = showBar && !allMediaInRecycleBin,
                showDelete = showBar,
                showRemoveFromSpace = showBar && hasDirs && isRemoveFromSpaceAllowed,
            )
        )
    }

    fun performSelectionAction(action: SelectionAction) {
        if (selectedKeys.isEmpty()) {
            return
        }

        if (isVaultMode) {
            val dirPaths = getSelectedItems().map { it.path }
            val mediaPaths = getSelectedMediaItems().map { it.path }
            vaultSelectionActionCallback?.invoke(action, dirPaths, mediaPaths)
            return
        }

        when (action) {
            SelectionAction.ADD_TO_SPACE -> addSelectedFoldersToSpace()
            SelectionAction.SHARE -> shareSelectedMedia()
            SelectionAction.COPY -> copyFilesTo()
            SelectionAction.MOVE -> moveFilesTo()
            SelectionAction.DELETE -> askConfirmDelete()
            SelectionAction.REMOVE_FROM_SPACE -> removeSelectedFoldersFromSpace()
        }
    }

    private fun shareSelectedMedia() {
        if (getSelectedItems().isNotEmpty()) {
            return
        }
        val selectedMedia = getSelectedMediaItems()
        if (selectedMedia.size == 1) {
            activity.shareMediumPath(selectedMedia.first().path)
        } else if (selectedMedia.size > 1) {
            activity.shareMediaPaths(selectedMedia.mapTo(ArrayList()) { it.path })
        }
    }

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) {
            return
        }

        if (isVaultMode) {
            when (id) {
                R.id.cab_select_all -> selectAll()
                R.id.cab_change_order -> changeOrder()
                R.id.cab_move_to_top -> moveSelectedItemsToTop()
                R.id.cab_move_to_bottom -> moveSelectedItemsToBottom()
                else -> {
                    val dirPaths = getSelectedItems().map { it.path }
                    val mediaPaths = getSelectedMediaItems().map { it.path }
                    vaultActionCallback?.invoke(id, dirPaths, mediaPaths)
                }
            }
            return
        }

        when (id) {
            R.id.cab_move_to_top -> moveSelectedItemsToTop()
            R.id.cab_move_to_bottom -> moveSelectedItemsToBottom()
            R.id.cab_properties -> showProperties()
            R.id.cab_rename -> renameDir()
            R.id.cab_pin -> pinFolders(true)
            R.id.cab_unpin -> pinFolders(false)
            R.id.cab_change_order -> changeOrder()
            R.id.cab_empty_recycle_bin -> tryEmptyRecycleBin(true)
            R.id.cab_empty_disable_recycle_bin -> emptyAndDisableRecycleBin()
            R.id.cab_hide -> toggleFoldersVisibility(true)
            R.id.cab_unhide -> toggleFoldersVisibility(false)
            R.id.cab_add_to_space -> addSelectedFoldersToSpace()
            R.id.cab_remove_from_space -> removeSelectedFoldersFromSpace()
            R.id.cab_exclude -> tryExcludeFolder()
            R.id.cab_move_to_vault -> moveSelectedToVault()
            R.id.cab_select_all -> selectAll()
            R.id.cab_create_shortcut -> createShortcut()
            R.id.cab_select_photo -> changeAlbumCover(false)
            R.id.cab_use_default -> changeAlbumCover(true)
        }
    }

    private fun moveSelectedToVault() {
        val dirPaths = getSelectedItems().map { it.path }.filter { it != FAVORITES && it != RECYCLE_BIN }
        val mediaPaths = getSelectedMediaItems().map { it.path }
        finishActMode()
        if (dirPaths.isNotEmpty() || mediaPaths.isNotEmpty()) {
            activity.handleDeletePasswordProtection {
                VaultTransferHelper.moveToVault(activity, dirPaths, mediaPaths) {
                    listener?.refreshItems()
                }
            }
        }
    }

    override fun getSelectableItemCount() = dirs.size + spaceMedia.size

    override fun getIsItemSelectable(position: Int) = true

    override fun getItemSelectionKey(position: Int): Int? {
        if (position < dirs.size) {
            return dirs.getOrNull(position)?.path?.hashCode()
        }
        return spaceMedia.getOrNull(getSpaceMediaIndex(position))?.path?.hashCode()
    }

    override fun getItemKeyPosition(key: Int): Int {
        val dirIndex = dirs.indexOfFirst { it.path.hashCode() == key }
        if (dirIndex != -1) {
            return dirIndex
        }
        val mediaIndex = spaceMedia.indexOfFirst { it.path.hashCode() == key }
        return if (mediaIndex != -1) {
            dirs.size + mediaIndex
        } else {
            -1
        }
    }

    override fun onActionModeCreated() {
        selectionSpaceId = config.getActiveSpace()?.id
    }

    override fun onActionModeDestroyed() {
        if (isDragAndDropping) {
            notifyDataSetChanged()

            val reorderedFoldersList = dirs.map { it.path }
            if (isVaultMode) {
                vaultReorderCallback?.invoke(reorderedFoldersList)
            } else {
                config.customFoldersOrder = TextUtils.join("|||", reorderedFoldersList)
                config.directorySorting = SORT_BY_CUSTOM
            }
        }

        isDragAndDropping = false
        previewHelper.release()
        onSelectionActionStateChanged?.invoke(SelectionActionState.Hidden)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        previewHelper.release()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed) {
            holder.itemView.alpha = 1f
            when (holder.itemViewType) {
                ITEM_DIR -> Glide.with(activity).clear(bindItem(holder.itemView).dirThumbnail)
                ITEM_SPACE_MEDIA_PHOTO -> {
                    val tmb = if (isListViewType) PhotoItemListBinding.bind(holder.itemView).mediumThumbnail else PhotoItemGridBinding.bind(holder.itemView).mediumThumbnail
                    tmb.alpha = 1f
                    Glide.with(activity).clear(tmb)
                }

                ITEM_SPACE_MEDIA_VIDEO -> {
                    val tmb = if (isListViewType) VideoItemListBinding.bind(holder.itemView).mediumThumbnail else VideoItemGridBinding.bind(holder.itemView).mediumThumbnail
                    tmb.alpha = 1f
                    Glide.with(activity).clear(tmb)
                }
            }
        }
    }

    private fun checkHideBtnVisibility(menu: Menu, selectedPaths: ArrayList<String>) {
        menu.findItem(R.id.cab_hide).isVisible =
            (!isRPlus() || isExternalStorageManager()) && selectedPaths.any { !it.doesThisOrParentHaveNoMedia(HashMap(), null) }

        menu.findItem(R.id.cab_unhide).isVisible =
            (!isRPlus() || isExternalStorageManager()) && selectedPaths.any { it.doesThisOrParentHaveNoMedia(HashMap(), null) }
    }

    private fun checkPinBtnVisibility(menu: Menu, selectedPaths: ArrayList<String>) {
        val pinnedFolders = if (isVaultMode) vaultPinnedPaths else config.pinnedFolders
        menu.findItem(R.id.cab_pin).isVisible = selectedPaths.any { !pinnedFolders.contains(it) }
        menu.findItem(R.id.cab_unpin).isVisible = selectedPaths.any { pinnedFolders.contains(it) }
    }

    private fun moveSelectedItemsToTop() {
        val pinnedCount = dirs.count { it.path in pinnedFolders }
        selectedKeys.toMutableList().reversed().forEach { key ->
            val position = dirs.indexOfFirst { it.path.hashCode() == key }
            if (position == -1) {
                return@forEach
            }
            val tempItem = dirs[position]
            val targetIndex = if (tempItem.path !in pinnedFolders) pinnedCount else 0
            dirs.removeAt(position)
            dirs.add(targetIndex, tempItem)
        }

        notifyDataSetChanged()
    }

    private fun moveSelectedItemsToBottom() {
        val pinnedCount = dirs.count { it.path in pinnedFolders }
        selectedKeys.forEach { key ->
            val position = dirs.indexOfFirst { it.path.hashCode() == key }
            if (position == -1) {
                return@forEach
            }
            val tempItem = dirs[position]
            val targetIndex = if (tempItem.path in pinnedFolders) {
                (pinnedCount - 1).coerceAtLeast(0)
            } else {
                dirs.lastIndex
            }
            dirs.removeAt(position)
            dirs.add(targetIndex, tempItem)
        }

        notifyDataSetChanged()
    }

    private fun showProperties() {
        val allSelectedPaths = getAllSelectedPaths()
        if (allSelectedPaths.size <= 1) {
            val path = allSelectedPaths.firstOrNull() ?: return
            if (path != FAVORITES && path != RECYCLE_BIN) {
                PropertiesDialog(activity, path, config.shouldShowHidden)
            }
        } else {
            PropertiesDialog(activity, allSelectedPaths.filter {
                it != FAVORITES && it != RECYCLE_BIN
            }.toMutableList(), config.shouldShowHidden)
        }
    }

    private fun renameDir() {
        if (selectedKeys.size != 1) {
            return
        }

        val firstDir = getFirstSelectedItem() ?: return
        val sourcePath = firstDir.path
        val dir = File(sourcePath)
        if (activity.isAStorageRootFolder(dir.absolutePath)) {
            activity.toast(org.fossify.commons.R.string.rename_folder_root)
            return
        }

        RenameItemDialog(activity, dir.absolutePath) {
            activity.runOnUiThread {
                config.renamePathInSpaces(sourcePath, it)

                // keep tracking the folders created from the app after renaming them
                val oldNormalized = sourcePath.normalizeSpacePath()
                val newNormalized = it.normalizeSpacePath()
                if (oldNormalized.isNotEmpty() && newNormalized.isNotEmpty() && oldNormalized != newNormalized) {
                    val renamedCreatedFolders = mutableListOf<String>()
                    val updatedCreatedFolders = mutableListOf<String>()
                    config.appCreatedFolders.forEach { path ->
                        val normalized = path.normalizeSpacePath()
                        val rewritten = when {
                            normalized.equals(oldNormalized, true) -> newNormalized
                            normalized.startsWith("$oldNormalized/", true) -> newNormalized + normalized.substring(oldNormalized.length)
                            else -> null
                        }
                        if (rewritten != null) {
                            renamedCreatedFolders.add(path)
                            updatedCreatedFolders.add(rewritten)
                        }
                    }
                    if (renamedCreatedFolders.isNotEmpty()) {
                        config.removeAppCreatedFolders(renamedCreatedFolders)
                        updatedCreatedFolders.forEach(config::addAppCreatedFolder)
                    }
                }

                // the cover of an album that includes its subfolders can be deeper than the folder itself
                val moveThumbnail = { thumbnail: String ->
                    when {
                        // a folder without a thumbnail must not get its own path as one
                        thumbnail.isEmpty() -> thumbnail
                        thumbnail.startsWith("$sourcePath/") -> it + thumbnail.substring(sourcePath.length)
                        else -> File(it, thumbnail.getFilenameFromPath()).absolutePath
                    }
                }

                firstDir.apply {
                    path = it
                    name = it.getFilenameFromPath()
                    tmb = moveThumbnail(tmb)
                    storedTmb = storedTmb?.let(moveThumbnail)
                }
                updateDirs(dirs)
                ensureBackgroundThread {
                    try {
                        val thumbnail = firstDir.storedTmb ?: firstDir.tmb
                        activity.directoryDB
                            .updateDirectoryAfterRename(thumbnail, firstDir.name, firstDir.path, sourcePath)
                        listener?.refreshItems()
                    } catch (e: Exception) {
                        activity.showErrorToast(e)
                    }
                }
            }
        }
    }

    private fun toggleFoldersVisibility(hide: Boolean) {
        val selectedPaths = getSelectedPaths()
        if (hide && selectedPaths.contains(RECYCLE_BIN)) {
            config.showRecycleBinAtFolders = false
            if (selectedPaths.size == 1) {
                listener?.refreshItems()
                finishActMode()
            }
        }

        if (hide) {
            if (config.wasHideFolderTooltipShown) {
                hideFolders(selectedPaths)
            } else {
                config.wasHideFolderTooltipShown = true
                ConfirmationDialog(activity, activity.getString(R.string.hide_folder_description)) {
                    hideFolders(selectedPaths)
                }
            }
        } else {
            if (selectedPaths.any { it.isThisOrParentFolderHidden() }) {
                ConfirmationDialog(activity, "", R.string.cant_unhide_folder, org.fossify.commons.R.string.ok, 0) {}
                return
            }

            selectedPaths.filter { it != FAVORITES && it != RECYCLE_BIN }.forEach { path ->
                if (path.containsNoMedia()) {
                    activity.removeNoMedia(path) {
                        if (config.shouldShowHidden) {
                            updateFolderNames()
                        } else {
                            activity.runOnUiThread {
                                listener?.refreshItems()
                                finishActMode()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hideFolders(paths: ArrayList<String>) {
        for (path in paths) {
            hideFolder(path)
        }
    }

    private fun tryEmptyRecycleBin(askConfirmation: Boolean) {
        if (askConfirmation) {
            activity.showRecycleBinEmptyingDialog {
                emptyRecycleBin()
            }
        } else {
            emptyRecycleBin()
        }
    }

    private fun emptyRecycleBin(onDone: ((success: Boolean) -> Unit)? = null) {
        activity.emptyTheRecycleBin { emptied ->
            listener?.refreshItems()
            activity.runOnUiThread { onDone?.invoke(emptied) }
        }
    }

    // runs the actions one after the other, onDone only follows once all of them completed
    private fun runSequentially(actions: List<(() -> Unit) -> Unit>, onDone: () -> Unit, index: Int = 0) {
        if (index >= actions.size) {
            onDone()
            return
        }
        val action = actions[index]
        action { runSequentially(actions, onDone, index + 1) }
    }

    private fun emptyAndDisableRecycleBin() {
        activity.showRecycleBinEmptyingDialog {
            activity.emptyAndDisableTheRecycleBin {
                listener?.refreshItems()
            }
        }
    }

    private fun updateFolderNames() {
        val includedFolders = config.includedFolders
        val hidden = activity.getString(R.string.hidden)
        dirs.forEach {
            it.name = activity.checkAppendingHidden(it.path, hidden, includedFolders, ArrayList())
        }
        listener?.updateDirectories(dirs.toMutableList() as ArrayList)
        activity.runOnUiThread {
            updateDirs(dirs)
        }
    }

    private fun hideFolder(path: String) {
        activity.addNoMedia(path) {
            if (config.shouldShowHidden) {
                updateFolderNames()
            } else {
                val affectedPositions = ArrayList<Int>()
                val includedFolders = config.includedFolders
                val newDirs = dirs.filterIndexed { index, directory ->
                    val removeDir = directory.path.doesThisOrParentHaveNoMedia(HashMap(), null) && !includedFolders.contains(directory.path)
                    if (removeDir) {
                        affectedPositions.add(index)
                    }
                    !removeDir
                } as ArrayList<Directory>

                activity.runOnUiThread {
                    affectedPositions.sortedDescending().forEach {
                        notifyItemRemoved(it)
                    }

                    currentDirectoriesHash = newDirs.hashCode()
                    dirs = newDirs

                    finishActMode()
                    listener?.updateDirectories(newDirs)
                    // adding the .nomedia file can fail, nothing has to be dropped then
                    if (path.doesThisOrParentHaveNoMedia(HashMap(), null)) {
                        listener?.onFolderHidden(path)
                    }
                }
            }
        }
    }

    private fun tryExcludeFolder() {
        val selectedPaths = getSelectedPaths()
        val paths = selectedPaths.filter { it != PATH && it != RECYCLE_BIN && it != FAVORITES }.toSet()
        if (selectedPaths.contains(RECYCLE_BIN)) {
            config.showRecycleBinAtFolders = false
            if (selectedPaths.size == 1) {
                listener?.refreshItems()
                finishActMode()
            }
        }

        if (paths.size == 1) {
            ExcludeFolderDialog(activity, paths.toMutableList()) {
                listener?.refreshItems()
                finishActMode()
            }
        } else if (paths.size > 1) {
            config.addExcludedFolders(paths)
            listener?.refreshItems()
            finishActMode()
        }
    }

    // the temp folder is an empty folder created by the user, it can be added like any other. If it ends up being
    // deleted on exit, removeDeletedFoldersFromSpaces takes it out of the spaces again
    private fun getAddableSelectedPaths(selectedPaths: Collection<String>): List<String> {
        return selectedPaths.filter { it != FAVORITES && it != RECYCLE_BIN }
    }

    private fun addSelectedFoldersToSpace() {
        val selectedMedia = getSelectedMediaItems()
        if (selectedMedia.isNotEmpty() && getSelectedItems().isEmpty()) {
            val selectedMediaPaths = selectedMedia.map { it.path }
            val spaces = config.getSpaces()
            if (selectedMediaPaths.isEmpty() || spaces.isEmpty()) {
                return
            }

            SelectSpaceDialog(activity, spaces, selectedMediaPaths, isFilesSelection = true) { selectedSpace ->
                val addedPaths = config.addFilesToSpace(selectedSpace.id, selectedMediaPaths)
                finishActMode()
                if (addedPaths.isNotEmpty()) {
                    activity.toast(
                        activity.resources.getQuantityString(
                            R.plurals.space_files_added,
                            addedPaths.size,
                            addedPaths.size,
                            selectedSpace.name
                        )
                    )
                } else {
                    activity.toast(R.string.space_folder_already_added)
                }
            }
            return
        }

        val selectedPaths = getAddableSelectedPaths(getSelectedPaths())
        val spaces = config.getSpaces()
        if (selectedPaths.isEmpty() || spaces.isEmpty()) {
            return
        }

        SelectSpaceDialog(activity, spaces, selectedPaths) { selectedSpace ->
            val addedPaths = config.addFoldersToSpace(selectedSpace.id, selectedPaths)
            finishActMode()
            if (addedPaths.isNotEmpty()) {
                listener?.onFoldersAddedToSpace(selectedSpace.id, addedPaths)
                activity.toast(
                    activity.resources.getQuantityString(
                        R.plurals.space_folders_added,
                        addedPaths.size,
                        addedPaths.size,
                        selectedSpace.name
                    )
                )
            } else {
                activity.toast(R.string.space_folder_already_added)
            }
        }
    }

    private fun removeSelectedFoldersFromSpace() {
        val activeSpace = config.getActiveSpace() ?: return
        val selectedFolderPaths = getSelectedPaths()
        val selectedMediaPaths = getSelectedMediaItems().map { it.path }
        if (selectedFolderPaths.isEmpty() && selectedMediaPaths.isEmpty()) {
            return
        }

        if (selectedFolderPaths.isNotEmpty()) {
            config.removeFoldersFromSpace(activeSpace.id, selectedFolderPaths)
        }
        if (selectedMediaPaths.isNotEmpty()) {
            config.removeFilesFromSpace(activeSpace.id, selectedMediaPaths)
        }
        finishActMode()
        listener?.onSpaceFoldersChanged()
    }

    private fun pinFolders(pin: Boolean) {
        if (pin) {
            config.addPinnedFolders(getSelectedPaths().toHashSet())
        } else {
            config.removePinnedFolders(getSelectedPaths().toHashSet())
        }

        currentDirectoriesHash = 0
        pinnedFolders = config.pinnedFolders
        listener?.recheckPinnedFolders()
    }

    private fun changeOrder() {
        isDragAndDropping = true
        notifyDataSetChanged()
        actMode?.invalidate()

        if (startReorderDragListener == null) {
            val callback = object : ItemMoveCallback(this, true) {
                override fun canDropOver(
                    recyclerView: RecyclerView,
                    current: RecyclerView.ViewHolder,
                    target: RecyclerView.ViewHolder
                ): Boolean {
                    return target.bindingAdapterPosition in dirs.indices &&
                        super.canDropOver(recyclerView, current, target)
                }
            }
            val touchHelper = ItemTouchHelper(callback)
            touchHelper.attachToRecyclerView(recyclerView)

            startReorderDragListener = object : StartReorderDragListener {
                override fun requestDrag(viewHolder: RecyclerView.ViewHolder) {
                    touchHelper.startDrag(viewHolder)
                }
            }
        }
    }

    private fun copyFilesTo() {
        startCopyMove(isCopyOperation = true)
    }

    private fun moveFilesTo() {
        activity.handleDeletePasswordProtection {
            startCopyMove(isCopyOperation = false)
        }
    }

    private fun startCopyMove(isCopyOperation: Boolean) {
        val selectedMedia = getSelectedMediaItems()
        val selectedFolders = getSelectedPaths()
        val proceed = {
            copyMoveTo(selectedFolders, selectedMedia, isCopyOperation)
        }
        if (selectedMedia.isNotEmpty()) {
            activity.handleMediaManagementPrompt(proceed)
        } else {
            proceed()
        }
    }

    private fun copyMoveTo(
        selectedFolders: Collection<String>,
        selectedMedia: List<Medium>,
        isCopyOperation: Boolean
    ) {
        val paths = LinkedHashSet<String>()
        val showHidden = config.shouldShowHidden
        val filter = config.filterMedia
        selectedFolders.forEach { folderPath ->
            File(folderPath).listFiles()?.filter { file ->
                !File(file.absolutePath).isDirectory &&
                    file.absolutePath.isMediaFile() && (showHidden || !file.name.startsWith('.')) &&
                    ((file.isImageFast() && filter and TYPE_IMAGES != 0) ||
                        (file.isVideoFast() && filter and TYPE_VIDEOS != 0) ||
                        (file.isGif() && filter and TYPE_GIFS != 0) ||
                        (file.isRawFast() && filter and TYPE_RAWS != 0) ||
                        (file.isSvg() && filter and TYPE_SVGS != 0))
            }?.mapTo(paths) { file -> file.absolutePath }
        }
        selectedMedia.mapTo(paths) { it.path }

        val recycleBinPath = activity.recycleBinPath
        val fileDirItems = paths.asSequence()
            .filter { isCopyOperation || !it.startsWith(recycleBinPath) }
            .map { FileDirItem(it, it.getFilenameFromPath()) }
            .toMutableList() as ArrayList

        if (!isCopyOperation && (paths.any { it.startsWith(recycleBinPath) } || selectedFolders.contains(RECYCLE_BIN))) {
            activity.toast(org.fossify.commons.R.string.moving_recycle_bin_items_disabled, Toast.LENGTH_LONG)
        }

        val transferableFolders = selectedFolders.filter {
            it != RECYCLE_BIN && it != FAVORITES && (isCopyOperation || !it.startsWith(recycleBinPath))
        }
        if (fileDirItems.isEmpty() && transferableFolders.isEmpty()) {
            return
        }

        val activeSpaceId = config.getActiveSpace()?.id
        activity.tryCopyMoveFilesTo(
            fileDirItems,
            isCopyOperation,
            originatingSpaceId = activeSpaceId,
            originatingSpaceMediaPaths = selectedMedia.map { it.path },
            originatingSpaceFolders = transferableFolders,
            includesAlbums = transferableFolders.isNotEmpty(),
            onSpaceDestination = {
                listener?.refreshItems()
                finishActMode()
            }
        ) { destinationPath, movedPaths ->
            config.tempFolderPath = ""
            activity.applicationContext.rescanFolderMedia(destinationPath)
            fileDirItems.map { it.getParentPath() }.distinct().forEach { sourcePath ->
                activity.applicationContext.rescanFolderMedia(sourcePath)
            }

            val newPaths = if (movedPaths != null) {
                ArrayList(movedPaths.values)
            } else {
                fileDirItems.mapTo(ArrayList()) { "$destinationPath/${it.name}" }
            }
            if (newPaths.isNotEmpty()) {
                activity.rescanPaths(newPaths) {
                    activity.fixDateTaken(newPaths, false)
                }
            }

            listener?.refreshItems()
            finishActMode()
        }
    }

    private fun createShortcut() {
        val manager = activity.getSystemService(ShortcutManager::class.java)
        if (manager.isRequestPinShortcutSupported) {
            val dir = getFirstSelectedItem() ?: return
            val path = dir.path
            val drawable = AppCompatResources.getDrawable(activity, R.drawable.shortcut_image)!!.mutate()
            val coverThumbnail = config.parseAlbumCovers().firstOrNull { it.tmb == dir.path }?.tmb ?: dir.tmb
            activity.getShortcutImage(coverThumbnail, drawable) {
                val intent = Intent(activity, MediaActivity::class.java)
                intent.action = Intent.ACTION_VIEW
                intent.flags = intent.flags or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                intent.putExtra(DIRECTORY, path)

                val shortcut = ShortcutInfo.Builder(activity, path)
                    .setShortLabel(dir.name)
                    .setIcon(Icon.createWithBitmap(drawable.convertToBitmap()))
                    .setIntent(intent)
                    .build()

                manager.requestPinShortcut(shortcut, null)
            }
        }
    }

    private fun askConfirmDelete() {
        val selectedDirs = getSelectedItems()
        val selectedMedia = getSelectedMediaItems()
        if (selectedDirs.isEmpty() && selectedMedia.isEmpty()) {
            return
        }

        val storageRoots = getStorageRoots(activity)
        val hasAnyDeletableSelection = selectedMedia.isNotEmpty() || selectedDirs.any {
            it.areFavorites() || it.isRecycleBin() || !isProtectedSystemPath(it.path, storageRoots, activity)
        }
        if (!hasAnyDeletableSelection) {
            activity.toast(R.string.cannot_delete_system_root_folder)
            finishActMode()
            return
        }

        when {
            config.isDeletePasswordProtectionOn -> activity.handleDeletePasswordProtection {
                deleteSelectedItems(selectedDirs, selectedMedia)
            }

            config.skipDeleteConfirmation -> deleteSelectedItems(selectedDirs, selectedMedia)
            else -> showDeleteConfirmationDialog(selectedDirs, selectedMedia)
        }
    }

    private fun showDeleteConfirmationDialog(selectedDirs: List<Directory>, selectedMedia: List<Medium>) {
        val dirsCnt = selectedDirs.size
        val mediaCnt = selectedMedia.size
        if (dirsCnt == 1 && mediaCnt == 0 && selectedDirs.first().isRecycleBin()) {
            ConfirmationDialog(
                activity,
                "",
                org.fossify.commons.R.string.empty_recycle_bin_confirmation,
                org.fossify.commons.R.string.yes,
                org.fossify.commons.R.string.no
            ) {
                deleteSelectedItems(selectedDirs, selectedMedia)
            }
            return
        }

        val itemsCnt = dirsCnt + mediaCnt
        val items = when {
            dirsCnt == 1 && mediaCnt == 0 -> "\"${selectedDirs.first().path.getFilenameFromPath()}\""
            dirsCnt == 0 && mediaCnt == 1 -> "\"${selectedMedia.first().name}\""
            else -> resources.getQuantityString(org.fossify.commons.R.plurals.delete_items, itemsCnt, itemsCnt)
        }

        val isSingleFavorites = dirsCnt == 1 && mediaCnt == 0 && selectedDirs.first().areFavorites()
        val baseString = if (!config.useRecycleBin || config.tempSkipRecycleBin || isSingleFavorites) {
            org.fossify.commons.R.string.deletion_confirmation
        } else {
            org.fossify.commons.R.string.move_to_recycle_bin_confirmation
        }

        val question = String.format(resources.getString(baseString), items)
        val warning = buildDeleteWarning(dirsCnt, mediaCnt)
        ConfirmDeleteFolderDialog(activity, question, warning) {
            deleteSelectedItems(selectedDirs, selectedMedia)
        }
    }

    private fun buildDeleteWarning(dirsCnt: Int, mediaCnt: Int): String {
        return when {
            dirsCnt > 0 && mediaCnt == 0 -> {
                resources.getQuantityString(org.fossify.commons.R.plurals.delete_warning, dirsCnt, dirsCnt)
            }

            dirsCnt == 0 && mediaCnt > 0 -> {
                val mediaText = resources.getQuantityString(R.plurals.space_files_count, mediaCnt, mediaCnt)
                String.format(resources.getString(R.string.delete_warning_items), mediaText)
            }

            else -> {
                val foldersText = resources.getQuantityString(R.plurals.space_folders_count, dirsCnt, dirsCnt)
                val mediaText = resources.getQuantityString(R.plurals.space_files_count, mediaCnt, mediaCnt)
                val mixedItems = String.format(
                    resources.getString(R.string.delete_warning_mixed),
                    foldersText,
                    mediaText
                )
                String.format(resources.getString(R.string.delete_warning_items), mixedItems)
            }
        }
    }

    private fun deleteSelectedItems(selectedDirs: List<Directory>, selectedMedia: List<Medium>) {
        if (selectedDirs.isEmpty() && selectedMedia.isEmpty()) {
            return
        }

        // read before any async step, a new selection would overwrite it
        val originatingSpaceId = selectionSpaceId
        val storageRoots = getStorageRoots(activity)
        val (protectedDirs, deletableDirs) = selectedDirs.partition {
            !it.areFavorites() && !it.isRecycleBin() && isProtectedSystemPath(it.path, storageRoots, activity)
        }
        if (protectedDirs.isNotEmpty()) {
            activity.toast(R.string.cannot_delete_system_root_folder)
        }
        if (deletableDirs.isEmpty() && selectedMedia.isEmpty()) {
            finishActMode()
            return
        }

        val allPaths = ArrayList<String>(deletableDirs.size + selectedMedia.size)
        deletableDirs.mapTo(allPaths) { it.path }
        selectedMedia.mapTo(allPaths) { it.path }

        val safPath = allPaths.firstOrNull { activity.needsStupidWritePermissions(it) }
            ?: allPaths.firstOrNull()
            ?: return
        activity.handleSAFDialog(safPath) { safGranted ->
            if (!safGranted) {
                return@handleSAFDialog
            }

            val sdk30SAFPath = allPaths.firstOrNull { activity.isAccessibleWithSAFSdk30(it) } ?: safPath
            activity.handleSAFDialogSdk30(sdk30SAFPath) { sdk30Granted ->
                if (!sdk30Granted) {
                    return@handleSAFDialogSdk30
                }

                // emptying the recycle bin and clearing favorites can't be undone, so they wait for the
                // folder deletion details dialog when one is shown. They also finish before the folders
                // are deleted, otherwise the bin could be emptied while the folders' media is moved into it
                val specialActions = ArrayList<(() -> Unit) -> Unit>(2)
                val foldersToDelete = ArrayList<File>(deletableDirs.size)
                deletableDirs.forEach {
                    if (it.areFavorites() || it.isRecycleBin()) {
                        if (it.isRecycleBin()) {
                            // a failed cleanup was already reported to the user and must not
                            // hold back the rest of the selection, so the chain goes on either way
                            specialActions.add { onDone -> emptyRecycleBin { _ -> onDone() } }
                        } else {
                            specialActions.add { onDone ->
                                ensureBackgroundThread {
                                    // like the recycle bin, a failed cleanup is reported and must not hold back the
                                    // rest of the selection. Each call is tried on its own and the list is refreshed
                                    // either way, so a partial change shows up
                                    var failed = false
                                    try {
                                        activity.mediaDB.clearFavorites()
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Failed to clear favorites from the media table", e)
                                        failed = true
                                    }
                                    try {
                                        activity.favoritesDB.clearFavorites()
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Failed to clear the favorites table", e)
                                        failed = true
                                    }
                                    listener?.refreshItems()
                                    activity.runOnUiThread {
                                        if (failed) {
                                            activity.toast(org.fossify.commons.R.string.unknown_error_occurred)
                                        }
                                        onDone()
                                    }
                                }
                            }
                        }
                    } else {
                        foldersToDelete.add(File(it.path))
                    }
                }
                fun runSpecialActions(onDone: () -> Unit) = runSequentially(specialActions, onDone)

                if (foldersToDelete.isEmpty() && selectedMedia.isEmpty()) {
                    finishActMode()
                    runSpecialActions {}
                    return@handleSAFDialogSdk30
                }

                val folderFiles = ArrayList(foldersToDelete)
                // read once, so the confirmation and the deletion agree even if the temporary setting expires
                // in between. The adapter's config keeps the value from when it was created, so read a new one
                val showHidden = activity.config.shouldShowHidden
                if (folderFiles.isEmpty()) {
                    finishActMode()
                    runSpecialActions {
                        if (selectedMedia.isNotEmpty()) {
                            listener?.deleteFolders(folderFiles, selectedMedia, originatingSpaceId, showHidden)
                        }
                    }
                    return@handleSAFDialogSdk30
                }

                ensureBackgroundThread {
                    val inspection = inspectFoldersForDeletion(activity, folderFiles, storageRoots)
                    // with the recycle bin on, a flat ordinary folder needs the second confirmation only
                    // when some of its files would be deleted for good instead of being moved there
                    val useRecycleBin = config.useRecycleBin && !config.tempSkipRecycleBin
                    val binnedPaths =
                        if (useRecycleBin) listener?.scanRecycleBinMove(folderFiles, showHidden) else null
                    val needsConfirmation = inspection.requiresSecondConfirmation ||
                        (useRecycleBin && (binnedPaths == null || leavesFilesOutOfBin(folderFiles, binnedPaths)))
                    // only the confirmation dialog lists them, so they are null and not searched for without it
                    val nonMediaFiles = if (needsConfirmation) {
                        findNonMediaFiles(folderFiles)
                    } else {
                        null
                    }
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) {
                            return@runOnUiThread
                        }
                        if (nonMediaFiles != null) {
                            ConfirmFolderDeletionDetailsDialog(
                                activity, inspection, nonMediaFiles, useRecycleBin, showHidden
                            ) {
                                finishActMode()
                                runSpecialActions {
                                    listener?.deleteFolders(
                                        folderFiles, selectedMedia, originatingSpaceId, showHidden
                                    )
                                }
                            }
                        } else {
                            finishActMode()
                            runSpecialActions {
                                listener?.deleteFolders(folderFiles, selectedMedia, originatingSpaceId, showHidden)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun changeAlbumCover(useDefault: Boolean) {
        if (selectedKeys.size != 1)
            return

        val path = getFirstSelectedItemPath() ?: return

        if (useDefault) {
            val albumCovers = getAlbumCoversWithout(path)
            storeCovers(albumCovers)
        } else {
            pickMediumFrom(path, path)
        }
    }

    private fun pickMediumFrom(targetFolder: String, path: String) {
        PickMediumDialog(activity, path) {
            if (File(it).isDirectory) {
                pickMediumFrom(targetFolder, it)
            } else {
                val albumCovers = getAlbumCoversWithout(path)
                val cover = AlbumCover(targetFolder, it)
                albumCovers.add(cover)
                storeCovers(albumCovers)
            }
        }
    }

    private fun getAlbumCoversWithout(path: String) = config.parseAlbumCovers().filterNot { it.path == path } as ArrayList

    private fun storeCovers(albumCovers: ArrayList<AlbumCover>) {
        config.albumCovers = Gson().toJson(albumCovers)
        finishActMode()
        listener?.refreshItems()
    }

    private fun getSelectedItems() = selectedKeys.mapNotNull { getItemWithKey(it) } as ArrayList<Directory>

    private fun getSelectedMediaItems(): ArrayList<Medium> {
        return selectedKeys.mapNotNull { key ->
            spaceMedia.firstOrNull { it.path.hashCode() == key }
        } as ArrayList<Medium>
    }

    private fun getSelectedPaths() = getSelectedItems().map { it.path } as ArrayList<String>

    private fun getAllSelectedPaths(): ArrayList<String> {
        val paths = ArrayList<String>(selectedKeys.size)
        paths.addAll(getSelectedPaths())
        paths.addAll(getSelectedMediaItems().map { it.path })
        return paths
    }

    private fun getFirstSelectedItem() = getItemWithKey(selectedKeys.first())

    private fun getFirstSelectedItemPath() = getFirstSelectedItem()?.path

    private fun getItemWithKey(key: Int): Directory? = dirs.firstOrNull { it.path.hashCode() == key }

    fun updateDirs(newDirs: ArrayList<Directory>) {
        updateData(newDirs, spaceMedia)
    }

    fun updatePickedSourcePaths(paths: Set<String>) {
        pickedSourcePaths = HashSet(paths)
        if (spaceMedia.isNotEmpty()) {
            notifyItemRangeChanged(dirs.size, spaceMedia.size)
        }
    }

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    fun updateData(
        newDirs: ArrayList<Directory>,
        newSpaceMedia: ArrayList<Medium>,
        groupDirectSubfolders: Boolean = this.groupDirectSubfolders
    ) {
        val directories = ArrayList(newDirs)
        val oldMedia = spaceMedia
        val media = ArrayList(newSpaceMedia)
        val directoriesHash = directories.hashCode()
        val dirsChanged = directoriesHash != currentDirectoriesHash || this.groupDirectSubfolders != groupDirectSubfolders

        if (dirsChanged || oldMedia.size != media.size) {
            currentDirectoriesHash = directoriesHash
            this.groupDirectSubfolders = groupDirectSubfolders
            dirs = directories
            spaceMedia = media
            notifyDataSetChanged()
            finishActMode()
            return
        }

        val changedIndices = ArrayList<Int>()
        for (i in media.indices) {
            if (oldMedia[i].hasVisualChangeComparedTo(media[i])) {
                changedIndices.add(i)
            }
        }

        spaceMedia = media
        if (changedIndices.isEmpty()) {
            return
        }

        val structuralChange = changedIndices.any { idx -> oldMedia[idx].path != media[idx].path }
        if (structuralChange || changedIndices.size > media.size / 2) {
            notifyDataSetChanged()
            finishActMode()
        } else {
            changedIndices.forEach { notifyItemChanged(dirs.size + it) }
        }
    }

    fun updateAnimateGifs(animateGifs: Boolean) {
        this.animateGifs = animateGifs
        notifyDataSetChanged()
    }

    fun updateCropThumbnails(cropThumbnails: Boolean) {
        this.cropThumbnails = cropThumbnails
        notifyDataSetChanged()
    }

    private fun setupView(view: View, directory: Directory, holder: ViewHolder) {
        val isSelected = selectedKeys.contains(directory.path.hashCode())
        bindItem(view).apply {
            dirPath?.text = "${directory.path.substringBeforeLast("/")}/"
            val thumbnailType = when {
                directory.tmb.isVideoFast() -> TYPE_VIDEOS
                directory.tmb.isGif() -> TYPE_GIFS
                directory.tmb.isRawFast() -> TYPE_RAWS
                directory.tmb.isSvg() -> TYPE_SVGS
                else -> TYPE_IMAGES
            }

            dirCheck.beVisibleIf(isSelected)
            if (isSelected) {
                dirCheck.background?.applyColorFilter(properPrimaryColor)
                dirCheck.applyColorFilter(contrastColor)
            }

            if (isListViewType) {
                dirHolder.isSelected = isSelected
            }

            if (scrollHorizontally && !isListViewType && folderStyle == FOLDER_STYLE_ROUNDED_CORNERS) {
                (dirThumbnail.layoutParams as RelativeLayout.LayoutParams).addRule(RelativeLayout.ABOVE, dirName.id)

                val photoCntParams = (photoCnt.layoutParams as RelativeLayout.LayoutParams)
                val nameParams = (dirName.layoutParams as RelativeLayout.LayoutParams)
                nameParams.removeRule(RelativeLayout.BELOW)

                if (config.showFolderMediaCount == FOLDER_MEDIA_CNT_LINE) {
                    nameParams.addRule(RelativeLayout.ABOVE, photoCnt.id)
                    nameParams.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM)

                    photoCntParams.removeRule(RelativeLayout.BELOW)
                    photoCntParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                } else {
                    nameParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                }
            }

            val roundedCorners = when {
                isListViewType -> ROUNDED_CORNERS_SMALL
                folderStyle == FOLDER_STYLE_SQUARE -> ROUNDED_CORNERS_NONE
                else -> ROUNDED_CORNERS_BIG
            }

            dirThumbnail.setBackgroundResource(
                when (roundedCorners) {
                    ROUNDED_CORNERS_SMALL -> R.drawable.placeholder_rounded_small
                    ROUNDED_CORNERS_BIG -> R.drawable.placeholder_rounded_big
                    else -> R.drawable.placeholder_square
                }
            )

            if (directory.tmb.isEmpty()) {
                Glide.with(activity).clear(dirThumbnail)
                dirThumbnail.scaleType = ImageView.ScaleType.CENTER
                dirThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_empty_folder_vector))
            } else if (isVaultMode) {
                val ref = vaultThumbnails[directory.tmb]
                if (ref != null) {
                    dirThumbnail.scaleType = ImageView.ScaleType.FIT_CENTER
                    VaultThumbnailLoader.load(
                        context = activity,
                        ref = ref,
                        target = dirThumbnail,
                        cropThumbnails = cropThumbnails,
                        roundCorners = roundedCorners,
                        animateGifs = animateGifs,
                        onError = {
                            dirThumbnail.scaleType = ImageView.ScaleType.CENTER
                            dirThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_vector_warning_colored))
                        }
                    )
                } else {
                    Glide.with(activity).clear(dirThumbnail)
                    dirThumbnail.scaleType = ImageView.ScaleType.CENTER
                    dirThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_empty_folder_vector))
                }
            } else {
                dirThumbnail.scaleType = ImageView.ScaleType.FIT_CENTER
                activity.loadImage(
                    type = thumbnailType,
                    path = directory.tmb,
                    target = dirThumbnail,
                    horizontalScroll = scrollHorizontally,
                    animateGifs = animateGifs,
                    cropThumbnails = cropThumbnails,
                    roundCorners = roundedCorners,
                    signature = directory.getKey(),
                    onError = {
                        dirThumbnail.scaleType = ImageView.ScaleType.CENTER
                        dirThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_vector_warning_colored))
                    }
                )
            }

            dirPin.beVisibleIf(pinnedFolders.contains(directory.path))
            dirLocation.beVisibleIf(directory.location != LOCATION_INTERNAL)
            if (dirLocation.isVisible()) {
                dirLocation.setImageResource(if (directory.location == LOCATION_SD) org.fossify.commons.R.drawable.ic_sd_card_vector else org.fossify.commons.R.drawable.ic_usb_vector)
            }

            photoCnt.text = directory.subfoldersMediaCount.toString()
            photoCnt.beVisibleIf(showMediaCount == FOLDER_MEDIA_CNT_LINE)

            if (limitFolderTitle) {
                dirName.setSingleLine()
                dirName.ellipsize = TextUtils.TruncateAt.MIDDLE
            }

            var nameCount = directory.name
            if (showMediaCount == FOLDER_MEDIA_CNT_BRACKETS) {
                nameCount += " (${directory.subfoldersMediaCount})"
            }

            if (groupDirectSubfolders) {
                if (directory.subfoldersCount > 0) {
                    nameCount += " [${directory.subfoldersCount}]"
                }
            }

            dirName.text = nameCount

            if (isListViewType || folderStyle == FOLDER_STYLE_ROUNDED_CORNERS) {
                photoCnt.setTextColor(textColor)
                dirName.setTextColor(textColor)
                dirLocation.applyColorFilter(textColor)
            }

            if (isListViewType) {
                dirPath?.setTextColor(textColor)
                dirPin.applyColorFilter(textColor)
                dirLocation.applyColorFilter(textColor)
                dirDragHandle.beVisibleIf(isDragAndDropping)
            } else {
                dirDragHandleWrapper?.beVisibleIf(isDragAndDropping)
            }

            if (isDragAndDropping) {
                dirDragHandle.applyColorFilter(textColor)
                dirDragHandle.setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        startReorderDragListener?.requestDrag(holder)
                    }
                    false
                }
            }
        }
    }

    override fun onRowMoved(fromPosition: Int, toPosition: Int) {
        if (fromPosition !in dirs.indices || toPosition !in dirs.indices) {
            return
        }
        if ((dirs[fromPosition].path in pinnedFolders) != (dirs[toPosition].path in pinnedFolders)) {
            return
        }

        if (fromPosition < toPosition) {
            for (i in fromPosition until toPosition) {
                Collections.swap(dirs, i, i + 1)
            }
        } else {
            for (i in fromPosition downTo toPosition + 1) {
                Collections.swap(dirs, i, i - 1)
            }
        }

        notifyItemMoved(fromPosition, toPosition)
    }

    override fun onRowSelected(myViewHolder: ViewHolder?) {
        swipeRefreshLayout?.isEnabled = false
    }

    override fun onRowClear(myViewHolder: ViewHolder?) {
        swipeRefreshLayout?.isEnabled = activity.config.enablePullToRefresh
    }

    override fun onChange(position: Int): String {
        if (position < dirs.size) {
            return dirs.getOrNull(position)?.getBubbleText(directorySorting, activity, dateFormat, timeFormat) ?: ""
        }
        return spaceMedia.getOrNull(getSpaceMediaIndex(position))?.getBubbleText(directorySorting, activity, dateFormat, timeFormat) ?: ""
    }

    private fun setupSpaceMedium(view: View, medium: Medium) {
        val isSelected = if (isPickSourceMode) {
            pickedSourcePaths.contains(medium.path)
        } else {
            selectedKeys.contains(medium.path.hashCode())
        }
        bindMediaItem(view, medium).apply {
            val padding = if (config.thumbnailSpacing <= 1) {
                config.thumbnailSpacing
            } else {
                0
            }
            mediaItemHolder.setPadding(padding, padding, padding, padding)
            favorite.beVisibleIf(medium.isFavorite && config.markFavoriteItems)

            playPortraitOutline?.beVisibleIf(medium.isVideo() || medium.isPortrait())
            if (medium.isVideo()) {
                playPortraitOutline?.setImageResource(
                    if (isListViewType) {
                        org.fossify.commons.R.drawable.ic_play_outline_vector
                    } else {
                        org.fossify.commons.R.drawable.ic_play_vector
                    }
                )
                playPortraitOutline?.beVisible()
            } else if (medium.isPortrait()) {
                playPortraitOutline?.setImageResource(R.drawable.ic_portrait_photo_vector)
                playPortraitOutline?.beVisibleIf(config.showThumbnailFileTypes)
            }

            if (config.showThumbnailFileTypes && (medium.isGIF() || medium.isRaw() || medium.isSVG())) {
                fileType?.setText(
                    when (medium.type) {
                        TYPE_GIFS -> R.string.gif
                        TYPE_RAWS -> R.string.raw
                        else -> R.string.svg
                    }
                )
                fileType?.beVisible()
            } else {
                fileType?.beGone()
            }

            mediumName.beVisibleIf(config.displayFileNames || isListViewType)
            mediumName.text = medium.name
            mediumName.tag = medium.path

            val showVideoDuration = medium.isVideo() && config.showThumbnailVideoDuration
            if (showVideoDuration) {
                videoDuration?.text = medium.videoDuration.getFormattedDuration()
            }
            videoDuration?.beVisibleIf(showVideoDuration)
            if (isListViewType) {
                videoDuration?.setTextColor(textColor)
            }

            mediumCheck.beVisibleIf(isSelected)
            if (isSelected) {
                mediumCheck.background?.applyColorFilter(properPrimaryColor)
                mediumCheck.applyColorFilter(contrastColor)
            }

            if (isListViewType) {
                mediaItemHolder.isSelected = isSelected
            }

            var path = medium.path
            if (hasOTGConnected && root.context.isPathOnOTG(path)) {
                path = path.getOTGPublicPath(root.context)
            }

            val roundedCorners = when {
                isListViewType -> ROUNDED_CORNERS_SMALL
                config.fileRoundedCorners -> ROUNDED_CORNERS_BIG
                else -> ROUNDED_CORNERS_NONE
            }

            mediumThumbnail.setBackgroundResource(
                when (roundedCorners) {
                    ROUNDED_CORNERS_SMALL -> R.drawable.placeholder_rounded_small
                    ROUNDED_CORNERS_BIG -> R.drawable.placeholder_rounded_big
                    else -> R.drawable.placeholder_square
                }
            )

            if (isVaultMode) {
                val ref = vaultThumbnails[path]
                if (ref != null) {
                    VaultThumbnailLoader.load(
                        context = activity,
                        ref = ref,
                        target = mediumThumbnail,
                        cropThumbnails = cropThumbnails,
                        roundCorners = roundedCorners,
                        animateGifs = animateGifs,
                        onError = {
                            mediumThumbnail.scaleType = ImageView.ScaleType.CENTER
                            mediumThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_vector_warning_colored))
                        }
                    )
                }
            } else {
                activity.loadImage(
                    type = medium.type,
                    path = path,
                    target = mediumThumbnail,
                    horizontalScroll = scrollHorizontally,
                    animateGifs = animateGifs,
                    cropThumbnails = cropThumbnails,
                    roundCorners = roundedCorners,
                    signature = medium.getKey(),
                    onError = {
                        mediumThumbnail.scaleType = ImageView.ScaleType.CENTER
                        mediumThumbnail.setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.ic_vector_warning_colored))
                    }
                )
            }

            if (isListViewType) {
                mediumName.setTextColor(textColor)
                playPortraitOutline?.applyColorFilter(textColor)
            }
        }
    }

    private fun bindMediaItem(view: View, medium: Medium): MediaItemBinding {
        return if (isListViewType) {
            if (!medium.isVideo() && !medium.isPortrait()) {
                PhotoItemListBinding.bind(view).toMediaItemBinding()
            } else {
                VideoItemListBinding.bind(view).toMediaItemBinding()
            }
        } else {
            if (!medium.isVideo() && !medium.isPortrait()) {
                PhotoItemGridBinding.bind(view).toMediaItemBinding()
            } else {
                VideoItemGridBinding.bind(view).toMediaItemBinding()
            }
        }
    }

    private fun bindItem(view: View): DirectoryItemBinding {
        return when {
            isListViewType -> DirectoryItemListBinding.bind(view).toItemBinding()
            folderStyle == FOLDER_STYLE_SQUARE -> DirectoryItemGridSquareBinding.bind(view).toItemBinding()
            else -> DirectoryItemGridRoundedCornersBinding.bind(view).toItemBinding()
        }
    }
}
