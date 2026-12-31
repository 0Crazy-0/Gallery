package org.fossify.gallery.adapters

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.allViews
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.qtalk.recyclerviewfastscroller.RecyclerViewFastScroller
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.dialogs.PropertiesDialog
import org.fossify.commons.dialogs.RenameItemDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFormattedDuration
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.handleDeletePasswordProtection
import org.fossify.commons.extensions.hasOTGConnected
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isAStorageRootFolder
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isRestrictedWithSAFSdk30
import org.fossify.commons.extensions.needsStupidWritePermissions
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.helpers.sumByLong
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.views.MyRecyclerView
import org.fossify.gallery.R
import org.fossify.gallery.activities.ViewPagerActivity
import org.fossify.gallery.databinding.PhotoItemGridBinding
import org.fossify.gallery.databinding.PhotoItemListBinding
import org.fossify.gallery.databinding.ThumbnailSectionBinding
import org.fossify.gallery.databinding.VideoItemGridBinding
import org.fossify.gallery.databinding.VideoItemListBinding
import org.fossify.gallery.dialogs.DeleteWithRememberDialog
import org.fossify.gallery.dialogs.SelectSpaceDialog
import org.fossify.gallery.extensions.checkRecycleBinAccepts
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.fixDateTaken
import org.fossify.gallery.extensions.getShortcutImage
import org.fossify.gallery.extensions.handleMediaManagementPrompt
import org.fossify.gallery.extensions.isFileInSpace
import org.fossify.gallery.extensions.launchResizeImageDialog
import org.fossify.gallery.extensions.launchResizeMultipleImagesDialog
import org.fossify.gallery.extensions.loadImage
import org.fossify.gallery.extensions.openEditor
import org.fossify.gallery.extensions.openPath
import org.fossify.gallery.extensions.rescanFolderMedia
import org.fossify.gallery.extensions.restoreRecycleBinPaths
import org.fossify.gallery.extensions.saveRotatedImageToFile
import org.fossify.gallery.extensions.setAs
import org.fossify.gallery.extensions.shareMediaPaths
import org.fossify.gallery.extensions.shareMediumPath
import org.fossify.gallery.extensions.showRestoreConfirmationDialog
import org.fossify.gallery.extensions.toggleFileVisibility
import org.fossify.gallery.extensions.tryCopyMoveFilesTo
import org.fossify.gallery.extensions.updateDBMediaPath
import org.fossify.gallery.extensions.updateFavorite
import org.fossify.gallery.helpers.MediaLongPressPreviewHelper
import org.fossify.gallery.helpers.PATH
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.ROUNDED_CORNERS_BIG
import org.fossify.gallery.helpers.ROUNDED_CORNERS_NONE
import org.fossify.gallery.helpers.ROUNDED_CORNERS_SMALL
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.SHOW_FAVORITES
import org.fossify.gallery.helpers.SHOW_RECYCLE_BIN
import org.fossify.gallery.helpers.SelectionAction
import org.fossify.gallery.helpers.SelectionActionState
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.interfaces.MediaOperationsListener
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ThumbnailItem
import org.fossify.gallery.models.ThumbnailSection
import org.fossify.gallery.vault.VaultImageRef
import org.fossify.gallery.vault.VaultThumbnailLoader
import org.fossify.gallery.vault.VaultTransferHelper

class MediaAdapter(
    activity: BaseSimpleActivity,
    var media: ArrayList<ThumbnailItem>,
    val listener: MediaOperationsListener?,
    val isAGetIntent: Boolean,
    val allowMultiplePicks: Boolean,
    val path: String,
    recyclerView: MyRecyclerView,
    val isPickSourceMode: Boolean = false,
    val isVaultMode: Boolean = false,
    var vaultThumbnails: Map<String, VaultImageRef> = emptyMap(),
    var vaultActionCallback: ((Int, List<String>) -> Unit)? = null,
    var vaultSelectionActionCallback: ((SelectionAction, List<String>) -> Unit)? = null,
    var onSelectionActionStateChanged: ((SelectionActionState) -> Unit)? = null,
    itemClick: (Any) -> Unit
) : MyRecyclerViewAdapter(activity, recyclerView, itemClick),
    RecyclerViewFastScroller.OnPopupTextUpdate {

    companion object {
        private const val ITEM_SECTION = 0
        private const val ITEM_MEDIUM_VIDEO_PORTRAIT = 1
        private const val ITEM_MEDIUM_PHOTO = 2
        private const val PAYLOAD_VIDEO_DURATION = "payload_video_duration"
    }

    private val config = activity.config
    // vault screens have their own keys, the "show all" mode of the gallery does not apply to them
    private val settingsPath = if (config.showAll && !isVaultMode) SHOW_ALL else path
    private val viewType = config.getFolderViewType(settingsPath)
    private val isListViewType = viewType == VIEW_TYPE_LIST
    private var rotatedImagePaths = ArrayList<String>()
    private val hasOTGConnected = activity.hasOTGConnected()

    private var scrollHorizontally = config.scrollHorizontally
    private var animateGifs = config.animateGifs
    private var cropThumbnails = config.cropThumbnails
    private var displayFilenames = config.displayFileNames
    private var showFileTypes = config.showThumbnailFileTypes

    var sorting = config.getFolderSorting(settingsPath)
    var dateFormat = config.dateFormat
    var timeFormat = activity.getTimeFormat()

    private var pickedSourcePaths: Set<String> = emptySet()
    private val previewHelper = MediaLongPressPreviewHelper(activity)

    init {
        setupDragListener(true)
    }

    override fun getActionMenuId() = if (isVaultMode) R.menu.cab_vault else R.menu.cab_media

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = if (viewType == ITEM_SECTION) {
            ThumbnailSectionBinding.inflate(layoutInflater, parent, false)
        } else {
            if (isListViewType) {
                if (viewType == ITEM_MEDIUM_PHOTO) {
                    PhotoItemListBinding.inflate(layoutInflater, parent, false)
                } else {
                    VideoItemListBinding.inflate(layoutInflater, parent, false)
                }
            } else {
                if (viewType == ITEM_MEDIUM_PHOTO) {
                    PhotoItemGridBinding.inflate(layoutInflater, parent, false)
                } else {
                    VideoItemGridBinding.inflate(layoutInflater, parent, false)
                }
            }
        }
        return createViewHolder(binding.root)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_VIDEO_DURATION }) {
            val medium = media.getOrNull(position) as? Medium
            if (medium != null) {
                bindItem(holder.itemView, medium).apply {
                    val showVideoDuration = medium.isVideo() && config.showThumbnailVideoDuration
                    if (showVideoDuration) {
                        videoDuration?.text = medium.videoDuration.getFormattedDuration()
                    }
                    videoDuration?.beVisibleIf(showVideoDuration)
                }
                return
            }
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val tmbItem = media.getOrNull(position) ?: return
        val allowLongPress = (!isAGetIntent || allowMultiplePicks) && !isPickSourceMode && tmbItem is Medium
        holder.bindView(tmbItem, tmbItem is Medium, allowLongPress) { itemView, adapterPosition ->
            if (tmbItem is Medium) {
                setupThumbnail(itemView, tmbItem)
            } else {
                setupSection(itemView, tmbItem as ThumbnailSection)
            }
        }
        previewHelper.attachItemListeners(
            holder = holder,
            recyclerView = recyclerView,
            allowLongPress = allowLongPress,
            isPreviewAllowed = { actModeCallback.isSelectable },
            mediumAt = { pos -> media.getOrNull(pos) as? Medium },
            hasOTGConnected = hasOTGConnected,
            isVaultMode = isVaultMode,
            isListViewType = isListViewType,
            vaultThumbnails = { vaultThumbnails },
            animateGifs = { animateGifs },
            skipMemoryCache = { path -> rotatedImagePaths.contains(path) }
        )
        bindViewHolder(holder)
    }

    override fun getItemCount() = media.size

    override fun getItemViewType(position: Int): Int {
        val tmbItem = media[position]
        return when {
            tmbItem is ThumbnailSection -> ITEM_SECTION
            (tmbItem as Medium).isVideo() || tmbItem.isPortrait() -> ITEM_MEDIUM_VIDEO_PORTRAIT
            else -> ITEM_MEDIUM_PHOTO
        }
    }

    override fun prepareActionMode(menu: Menu) {
        if (isVaultMode) {
            val selectedItems = getSelectedItems()
            val isOneItemSelected = selectedItems.size == 1
            val firstItem = selectedItems.firstOrNull()
            menu.findItem(R.id.cab_rename)?.isVisible = isOneItemSelected
            menu.findItem(R.id.cab_edit)?.isVisible = isOneItemSelected && firstItem != null && firstItem.type != TYPE_SVGS && firstItem.type != TYPE_VIDEOS
            menu.findItem(R.id.cab_open_with)?.isVisible = isOneItemSelected
            menu.findItem(R.id.cab_set_as)?.isVisible = isOneItemSelected && firstItem != null && firstItem.type != TYPE_VIDEOS
            menu.findItem(R.id.cab_pin)?.isVisible = false
            menu.findItem(R.id.cab_unpin)?.isVisible = false
            menu.findItem(R.id.cab_move_to_top)?.isVisible = false
            menu.findItem(R.id.cab_move_to_bottom)?.isVisible = false
            menu.findItem(R.id.cab_change_order)?.isVisible = false
            menu.findItem(R.id.cab_change_cover_image)?.isVisible = false
            val showBar = selectedItems.isNotEmpty() && !isPickSourceMode
            onSelectionActionStateChanged?.invoke(
                SelectionActionState(
                    isVisible = showBar,
                    showShare = showBar,
                    showCopy = showBar,
                    showMove = showBar,
                    showDelete = showBar,
                )
            )
            return
        }
        val selectedItems = getSelectedItems()
        if (selectedItems.isEmpty()) {
            onSelectionActionStateChanged?.invoke(SelectionActionState.Hidden)
            return
        }

        val isOneItemSelected = isOneItemSelected()
        val selectedPaths = selectedItems.map { it.path } as ArrayList<String>
        val isInRecycleBin = selectedItems.firstOrNull()?.getIsInRecycleBin() == true
        val activeSpace = config.getActiveSpace()
        menu.apply {
            findItem(R.id.cab_rename).isVisible = isOneItemSelected && !isInRecycleBin
            findItem(R.id.cab_add_to_favorites).isVisible = !isInRecycleBin
            findItem(R.id.cab_fix_date_taken).isVisible = !isInRecycleBin
            findItem(R.id.cab_move_to_vault)?.isVisible = !isAGetIntent && !isInRecycleBin
            findItem(R.id.cab_open_with).isVisible = isOneItemSelected
            findItem(R.id.cab_edit).isVisible = isOneItemSelected
            findItem(R.id.cab_set_as).isVisible = isOneItemSelected
            findItem(R.id.cab_resize).isVisible = canResize(selectedItems)
            findItem(R.id.cab_confirm_selection).isVisible = isAGetIntent && allowMultiplePicks && selectedKeys.isNotEmpty()
            findItem(R.id.cab_restore_recycle_bin_files).isVisible = selectedPaths.all { it.startsWith(activity.recycleBinPath) }
            findItem(R.id.cab_create_shortcut).isVisible = isOneItemSelected
            findItem(R.id.cab_add_to_space)?.isVisible = !isAGetIntent && !isInRecycleBin && config.getSpaces().isNotEmpty()
            findItem(R.id.cab_remove_from_space)?.isVisible =
                !isAGetIntent && !isInRecycleBin && activeSpace != null && selectedPaths.any { it.isFileInSpace(activeSpace) }

            checkHideBtnVisibility(this, selectedItems)
            checkFavoriteBtnVisibility(this, selectedItems)
        }
        val showBar = !isPickSourceMode
        onSelectionActionStateChanged?.invoke(
            SelectionActionState(
                isVisible = showBar,
                showShare = showBar,
                showCopy = showBar,
                showMove = showBar && !isInRecycleBin,
                showDelete = showBar,
            )
        )
    }

    fun performSelectionAction(action: SelectionAction) {
        if (selectedKeys.isEmpty()) {
            return
        }

        if (isVaultMode) {
            vaultSelectionActionCallback?.invoke(action, getSelectedItems().map { it.path })
            return
        }

        when (action) {
            SelectionAction.SHARE -> shareMedia()
            SelectionAction.COPY -> checkMediaManagementAndCopy(true)
            SelectionAction.MOVE -> moveFilesTo()
            SelectionAction.DELETE -> checkDeleteConfirmation()
            SelectionAction.ADD_TO_SPACE, SelectionAction.REMOVE_FROM_SPACE -> Unit
        }
    }

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) {
            return
        }

        if (isVaultMode) {
            if (id == R.id.cab_select_all) {
                selectAll()
            } else {
                vaultActionCallback?.invoke(id, getSelectedItems().map { it.path })
            }
            return
        }

        when (id) {
            R.id.cab_confirm_selection -> confirmSelection()
            R.id.cab_properties -> showProperties()
            R.id.cab_rename -> checkMediaManagementAndRename()
            R.id.cab_edit -> editFile()
            R.id.cab_hide -> toggleFileVisibility(true)
            R.id.cab_unhide -> toggleFileVisibility(false)
            R.id.cab_add_to_favorites -> toggleFavorites(true)
            R.id.cab_remove_from_favorites -> toggleFavorites(false)
            R.id.cab_restore_recycle_bin_files -> restoreFiles()
            R.id.cab_rotate_right -> rotateSelection(90)
            R.id.cab_rotate_left -> rotateSelection(270)
            R.id.cab_rotate_one_eighty -> rotateSelection(180)
            R.id.cab_move_to_vault -> moveSelectedToVault()
            R.id.cab_create_shortcut -> createShortcut()
            R.id.cab_select_all -> selectAll()
            R.id.cab_open_with -> openPath()
            R.id.cab_fix_date_taken -> fixDateTaken()
            R.id.cab_set_as -> setAs()
            R.id.cab_resize -> resize()
            R.id.cab_add_to_space -> addSelectedFilesToSpace()
            R.id.cab_remove_from_space -> removeSelectedFilesFromSpace()
        }
    }

    private fun addSelectedFilesToSpace() {
        val selectedPaths = getSelectedItems().map { it.path }
        val spaces = config.getSpaces()
        if (selectedPaths.isEmpty() || spaces.isEmpty()) {
            return
        }

        SelectSpaceDialog(activity, spaces, selectedPaths, isFilesSelection = true) { selectedSpace ->
            val addedPaths = config.addFilesToSpace(selectedSpace.id, selectedPaths)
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
    }

    private fun moveSelectedToVault() {
        val selectedPaths = getSelectedItems().map { it.path }
        finishActMode()
        if (selectedPaths.isNotEmpty()) {
            activity.handleDeletePasswordProtection {
                VaultTransferHelper.moveFilesToVault(activity, selectedPaths) {
                    listener?.refreshItems()
                }
            }
        }
    }

    private fun removeSelectedFilesFromSpace() {
        val activeSpace = config.getActiveSpace() ?: return
        val selectedPaths = getSelectedItems().map { it.path }
        if (selectedPaths.isEmpty()) {
            return
        }

        config.removeFilesFromSpace(activeSpace.id, selectedPaths)
        finishActMode()
        listener?.refreshItems()
    }

    override fun getSelectableItemCount() = media.filterIsInstance<Medium>().size

    override fun getIsItemSelectable(position: Int) = !isASectionTitle(position)

    override fun getItemSelectionKey(position: Int) = (media.getOrNull(position) as? Medium)?.path?.hashCode()

    override fun getItemKeyPosition(key: Int) = media.indexOfFirst { (it as? Medium)?.path?.hashCode() == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {
        previewHelper.release()
        onSelectionActionStateChanged?.invoke(SelectionActionState.Hidden)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        previewHelper.release()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    fun updatePickedSourcePaths(paths: Set<String>) {
        pickedSourcePaths = HashSet(paths)
        notifyDataSetChanged()
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed) {
            val itemView = holder.itemView
            itemView.alpha = 1f
            val tmb = itemView.allViews.firstOrNull { it.id == R.id.medium_thumbnail }
            if (tmb != null) {
                tmb.alpha = 1f
                Glide.with(activity).clear(tmb)
            }
        }
    }

    fun isASectionTitle(position: Int) = media.getOrNull(position) is ThumbnailSection

    private fun checkHideBtnVisibility(menu: Menu, selectedItems: ArrayList<Medium>) {
        val isInRecycleBin = selectedItems.firstOrNull()?.getIsInRecycleBin() == true
        menu.findItem(R.id.cab_hide).isVisible = (!isRPlus() || isExternalStorageManager()) && !isInRecycleBin && selectedItems.any { !it.isHidden() }
        menu.findItem(R.id.cab_unhide).isVisible = (!isRPlus() || isExternalStorageManager()) && !isInRecycleBin && selectedItems.any { it.isHidden() }
    }

    private fun checkFavoriteBtnVisibility(menu: Menu, selectedItems: ArrayList<Medium>) {
        menu.findItem(R.id.cab_add_to_favorites).isVisible = selectedItems.none { it.getIsInRecycleBin() } && selectedItems.any { !it.isFavorite }
        menu.findItem(R.id.cab_remove_from_favorites).isVisible = selectedItems.none { it.getIsInRecycleBin() } && selectedItems.any { it.isFavorite }
    }

    private fun confirmSelection() {
        listener?.selectedPaths(getSelectedPaths())
    }

    private fun showProperties() {
        if (selectedKeys.size <= 1) {
            val path = getFirstSelectedItemPath() ?: return
            PropertiesDialog(activity, path, config.shouldShowHidden)
        } else {
            val paths = getSelectedPaths()
            PropertiesDialog(activity, paths, config.shouldShowHidden)
        }
    }

    private fun checkMediaManagementAndRename() {
        activity.handleMediaManagementPrompt {
            renameFile()
        }
    }

    private fun renameFile() {
        if (selectedKeys.size != 1) {
            return
        }

        val firstPath = getFirstSelectedItemPath() ?: return

        val isSDOrOtgRootFolder = activity.isAStorageRootFolder(firstPath.getParentPath()) && !firstPath.startsWith(activity.internalStoragePath)
        if (isRPlus() && isSDOrOtgRootFolder && !isExternalStorageManager()) {
            activity.toast(org.fossify.commons.R.string.rename_in_sd_card_system_restriction, Toast.LENGTH_LONG)
            finishActMode()
            return
        }

        RenameItemDialog(activity, firstPath) {
            ensureBackgroundThread {
                activity.updateDBMediaPath(firstPath, it)
                config.renamePathInSpaces(firstPath, it)

                activity.runOnUiThread {
                    listener?.refreshItems()
                    finishActMode()
                }
            }
        }
    }

    private fun editFile() {
        val path = getFirstSelectedItemPath() ?: return
        activity.openEditor(path)
    }

    private fun openPath() {
        val path = getFirstSelectedItemPath() ?: return
        activity.openPath(path, true)
    }

    private fun setAs() {
        val path = getFirstSelectedItemPath() ?: return
        activity.setAs(path)
    }

    private fun resize() {
        val paths = getSelectedItems().filter { it.isImage() }.map { it.path }
        if (isOneItemSelected()) {
            val path = paths.first()
            activity.launchResizeImageDialog(path) {
                finishActMode()
                listener?.refreshItems()
            }
        } else {
            activity.launchResizeMultipleImagesDialog(paths) {
                finishActMode()
                listener?.refreshItems()
            }
        }
    }

    private fun canResize(selectedItems: ArrayList<Medium>): Boolean {
        val selectionContainsImages = selectedItems.any { it.isImage() }
        if (!selectionContainsImages) {
            return false
        }

        val parentPath = selectedItems.first { it.isImage() }.parentPath
        val isCommonParent = selectedItems.all { parentPath == it.parentPath }
        val isRestrictedDir = activity.isRestrictedWithSAFSdk30(parentPath)
        return isExternalStorageManager() || (isCommonParent && !isRestrictedDir)
    }

    private fun toggleFileVisibility(hide: Boolean) {
        ensureBackgroundThread {
            getSelectedItems().forEach {
                activity.toggleFileVisibility(it.path, hide)
            }
            activity.runOnUiThread {
                listener?.refreshItems()
                finishActMode()
            }
        }
    }

    private fun toggleFavorites(add: Boolean) {
        ensureBackgroundThread {
            getSelectedItems().forEach {
                it.isFavorite = add
                activity.updateFavorite(it.path, add)
            }
            activity.runOnUiThread {
                listener?.refreshItems()
                finishActMode()
            }
        }
    }

    private fun restoreFiles() {
        val paths = getSelectedPaths()
        if (paths.size > 1) {
            activity.showRestoreConfirmationDialog(paths.size) {
                doRestoreFiles(paths)
            }
        } else {
            doRestoreFiles(paths)
        }
    }

    private fun doRestoreFiles(paths: ArrayList<String>) {
        activity.restoreRecycleBinPaths(paths) {
            listener?.refreshItems()
            finishActMode()
        }
    }

    private fun shareMedia() {
        if (selectedKeys.size == 1 && selectedKeys.first() != -1) {
            activity.shareMediumPath(getSelectedItems().first().path)
        } else if (selectedKeys.size > 1) {
            activity.shareMediaPaths(getSelectedPaths())
        }
    }

    private fun handleRotate(paths: List<String>, degrees: Int) {
        var fileCnt = paths.size
        rotatedImagePaths.clear()
        activity.toast(org.fossify.commons.R.string.saving)
        ensureBackgroundThread {
            paths.forEach {
                rotatedImagePaths.add(it)
                activity.saveRotatedImageToFile(it, it, degrees, true) {
                    fileCnt--
                    if (fileCnt == 0) {
                        activity.runOnUiThread {
                            listener?.refreshItems()
                            finishActMode()
                        }
                    }
                }
            }
        }
    }

    private fun rotateSelection(degrees: Int) {
        val paths = getSelectedPaths().filter { it.isImageFast() }

        if (paths.any { activity.needsStupidWritePermissions(it) }) {
            activity.handleSAFDialog(paths.first { activity.needsStupidWritePermissions(it) }) {
                if (it) {
                    handleRotate(paths, degrees)
                }
            }
        } else {
            handleRotate(paths, degrees)
        }
    }

    private fun moveFilesTo() {
        activity.handleDeletePasswordProtection {
            checkMediaManagementAndCopy(false)
        }
    }

    private fun checkMediaManagementAndCopy(isCopyOperation: Boolean) {
        activity.handleMediaManagementPrompt {
            copyMoveTo(isCopyOperation)
        }
    }

    private fun copyMoveTo(isCopyOperation: Boolean) {
        val paths = getSelectedPaths()

        val recycleBinPath = activity.recycleBinPath
        val fileDirItems = paths.asSequence().filter { isCopyOperation || !it.startsWith(recycleBinPath) }.map {
            FileDirItem(it, it.getFilenameFromPath())
        }.toMutableList() as ArrayList

        if (!isCopyOperation && paths.any { it.startsWith(recycleBinPath) }) {
            activity.toast(org.fossify.commons.R.string.moving_recycle_bin_items_disabled, Toast.LENGTH_LONG)
        }

        if (fileDirItems.isEmpty()) {
            return
        }

        activity.tryCopyMoveFilesTo(
            fileDirItems = fileDirItems,
            isCopyOperation = isCopyOperation,
            originatingSpaceId = config.getActiveSpace()?.id,
            originatingSpaceMediaPaths = paths,
            onSpaceDestination = {
                if (!isCopyOperation) {
                    listener?.refreshItems()
                }
                finishActMode()
            }
        ) { destinationPath, movedPaths ->
            config.tempFolderPath = ""
            activity.applicationContext.rescanFolderMedia(destinationPath)
            activity.applicationContext.rescanFolderMedia(fileDirItems.first().getParentPath())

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

            if (!isCopyOperation) {
                listener?.refreshItems()
            }
            finishActMode()
        }
    }

    private fun createShortcut() {
        val manager = activity.getSystemService(ShortcutManager::class.java)
        if (manager.isRequestPinShortcutSupported) {
            val path = getSelectedPaths().first()
            val drawable = AppCompatResources.getDrawable(activity, R.drawable.shortcut_image)!!.mutate()
            activity.getShortcutImage(path, drawable) {
                val intent = Intent(activity, ViewPagerActivity::class.java).apply {
                    putExtra(PATH, path)
                    putExtra(SHOW_ALL, config.showAll)
                    putExtra(SHOW_FAVORITES, path == FAVORITES)
                    putExtra(SHOW_RECYCLE_BIN, path == RECYCLE_BIN)
                    action = Intent.ACTION_VIEW
                    flags = flags or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }

                val shortcut = ShortcutInfo.Builder(activity, path)
                    .setShortLabel(path.getFilenameFromPath())
                    .setIcon(Icon.createWithBitmap(drawable.convertToBitmap()))
                    .setIntent(intent)
                    .build()

                manager.requestPinShortcut(shortcut, null)
            }
        }
    }

    private fun fixDateTaken() {
        ensureBackgroundThread {
            activity.fixDateTaken(getSelectedPaths(), true) {
                listener?.refreshItems()
                finishActMode()
            }
        }
    }

    private fun checkDeleteConfirmation() {
        activity.handleMediaManagementPrompt {
            if (config.isDeletePasswordProtectionOn) {
                activity.handleDeletePasswordProtection {
                    deleteFiles(config.tempSkipRecycleBin)
                }
            } else if (config.tempSkipDeleteConfirmation || config.skipDeleteConfirmation) {
                deleteFiles(config.tempSkipRecycleBin)
            } else {
                askConfirmDelete()
            }
        }
    }

    private fun askConfirmDelete() {
        val itemsCnt = selectedKeys.size
        val selectedMedia = getSelectedItems()
        val firstPath = selectedMedia.first().path
        val fileDirItem = selectedMedia.first().toFileDirItem()
        val size = fileDirItem.getProperSize(activity, countHidden = true).formatSize()
        val itemsAndSize = if (itemsCnt == 1) {
            fileDirItem.mediaStoreId = selectedMedia.first().mediaStoreId
            "\"${firstPath.getFilenameFromPath()}\" ($size)"
        } else {
            val fileDirItems = ArrayList<FileDirItem>(selectedMedia.size)
            selectedMedia.forEach { medium ->
                val curFileDirItem = medium.toFileDirItem()
                fileDirItems.add(curFileDirItem)
            }
            val fileSize = fileDirItems.sumByLong { it.getProperSize(activity, countHidden = true) }.formatSize()
            val deleteItemsString = resources.getQuantityString(org.fossify.commons.R.plurals.delete_items, itemsCnt, itemsCnt)
            "$deleteItemsString ($fileSize)"
        }

        val isRecycleBin = firstPath.startsWith(activity.recycleBinPath)
        val baseString =
            if (config.useRecycleBin && !config.tempSkipRecycleBin && !isRecycleBin) org.fossify.commons.R.string.move_to_recycle_bin_confirmation else org.fossify.commons.R.string.deletion_confirmation
        val question = String.format(resources.getString(baseString), itemsAndSize)
        val showSkipRecycleBinOption = config.useRecycleBin && !isRecycleBin

        DeleteWithRememberDialog(activity, question, showSkipRecycleBinOption) { remember, skipRecycleBin ->
            config.tempSkipDeleteConfirmation = remember

            if (remember) {
                config.tempSkipRecycleBin = skipRecycleBin
            }

            deleteFiles(skipRecycleBin)
        }
    }

    private fun deleteFiles(skipRecycleBin: Boolean) {
        if (selectedKeys.isEmpty()) {
            return
        }

        val selectedItems = getSelectedItems()
        val selectedPaths = selectedItems.map { it.path } as ArrayList<String>
        val safPath = selectedPaths.firstOrNull { activity.needsStupidWritePermissions(it) } ?: getFirstSelectedItemPath() ?: return
        activity.handleSAFDialog(safPath) { safGranted ->
            if (!safGranted) {
                return@handleSAFDialog
            }

            val sdk30SAFPath = selectedPaths.firstOrNull { activity.isAccessibleWithSAFSdk30(it) } ?: getFirstSelectedItemPath() ?: return@handleSAFDialog
            activity.checkManageMediaOrHandleSAFDialogSdk30(sdk30SAFPath) { granted ->
                if (!granted) {
                    return@checkManageMediaOrHandleSAFDialogSdk30
                }

                val fileDirItems = ArrayList<FileDirItem>(selectedKeys.size)
                val removeMedia = ArrayList<Medium>(selectedKeys.size)
                val requestedKeys = HashSet(selectedKeys)

                selectedItems.forEach { medium ->
                    fileDirItems.add(medium.toFileDirItem())
                    removeMedia.add(medium)
                }

                val removeFromView = {
                    // the grid can change while the recycle bin is checked, so the positions come from the list as it is now
                    val removedPaths = removeMedia.mapTo(HashSet()) { it.path }
                    val positions = media.withIndex()
                        .filter { (it.value as? Medium)?.path in removedPaths }
                        .map { it.index }
                        .sortedDescending()
                    media.removeAll { (it as? Medium)?.path in removedPaths }
                    listener?.tryDeleteFiles(fileDirItems, skipRecycleBin)
                    listener?.updateMediaGridDecoration(media)
                    positions.forEach { notifyItemRemoved(it) }

                    // a selection that was started after the request is not part of it and stays
                    selectedKeys.removeAll(requestedKeys)
                    if (selectedKeys.isEmpty()) {
                        finishActMode()
                    } else {
                        refreshActionMode()
                    }
                }

                val movesToBin = config.useRecycleBin && !skipRecycleBin &&
                    !selectedPaths.first().startsWith(activity.recycleBinPath)
                if (movesToBin) {
                    activity.checkRecycleBinAccepts(selectedPaths) { removeFromView() }
                } else {
                    removeFromView()
                }
            }
        }
    }

    // the base class only updates its title when the selection is toggled, so it is refreshed here after the
    // selection was changed from the outside. The title view is the custom view the base class puts on the mode
    private fun refreshActionMode() {
        val mode = actMode ?: return
        val selectableCount = getSelectableItemCount()
        (mode.customView as? TextView)?.text = activity.getString(
            R.string.selected_items_counter,
            minOf(selectedKeys.size, selectableCount),
            selectableCount
        )
        mode.invalidate()
    }

    private fun getSelectedItems() = selectedKeys.mapNotNull { getItemWithKey(it) } as ArrayList<Medium>

    private fun getSelectedPaths() = getSelectedItems().map { it.path } as ArrayList<String>

    private fun getFirstSelectedItemPath() = getItemWithKey(selectedKeys.first())?.path

    private fun getItemWithKey(key: Int): Medium? = media.firstOrNull { (it as? Medium)?.path?.hashCode() == key } as? Medium

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    fun updateMedia(newMedia: ArrayList<ThumbnailItem>) {
        val oldMedia = media
        val thumbnailItems = ArrayList(newMedia)
        if (oldMedia.size != thumbnailItems.size) {
            media = thumbnailItems
            notifyDataSetChanged()
            finishActMode()
            return
        }

        val durationOnlyIndices = ArrayList<Int>()
        val otherChangedIndices = ArrayList<Int>()
        for (i in thumbnailItems.indices) {
            val oldItem = oldMedia[i]
            val newItem = thumbnailItems[i]
            when {
                oldItem is Medium && newItem is Medium -> {
                    if (oldItem.hasDurationOnlyChangeComparedTo(newItem)) {
                        durationOnlyIndices.add(i)
                    } else if (oldItem.hasVisualChangeComparedTo(newItem)) {
                        otherChangedIndices.add(i)
                    }
                }
                oldItem != newItem -> otherChangedIndices.add(i)
            }
        }

        media = thumbnailItems
        if (durationOnlyIndices.isEmpty() && otherChangedIndices.isEmpty()) {
            return
        }

        // If paths changed order/membership or many non-duration items changed, fall back to a full refresh.
        val structuralChange = otherChangedIndices.any { idx ->
            val oldItem = oldMedia[idx]
            val newItem = thumbnailItems[idx]
            oldItem.javaClass != newItem.javaClass || (oldItem is Medium && newItem is Medium && oldItem.path != newItem.path)
        }
        if (structuralChange || otherChangedIndices.size > thumbnailItems.size / 2) {
            notifyDataSetChanged()
            finishActMode()
        } else {
            otherChangedIndices.forEach { notifyItemChanged(it) }
            durationOnlyIndices.forEach { notifyItemChanged(it, PAYLOAD_VIDEO_DURATION) }
        }
    }

    fun updateDisplayFilenames(displayFilenames: Boolean) {
        this.displayFilenames = displayFilenames
        notifyDataSetChanged()
    }

    fun updateAnimateGifs(animateGifs: Boolean) {
        this.animateGifs = animateGifs
        notifyDataSetChanged()
    }

    fun updateCropThumbnails(cropThumbnails: Boolean) {
        this.cropThumbnails = cropThumbnails
        notifyDataSetChanged()
    }

    fun updateShowFileTypes(showFileTypes: Boolean) {
        this.showFileTypes = showFileTypes
        notifyItemRangeChanged(0, itemCount)
    }

    private fun setupThumbnail(view: View, medium: Medium) {
        val isSelected = if (isPickSourceMode) {
            pickedSourcePaths.contains(medium.path)
        } else {
            selectedKeys.contains(medium.path.hashCode())
        }
        bindItem(view, medium).apply {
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
                playPortraitOutline?.beVisibleIf(showFileTypes)
            }

            if (showFileTypes && (medium.isGIF() || medium.isRaw() || medium.isSVG())) {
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

            mediumName.beVisibleIf(displayFilenames || isListViewType)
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
                    skipMemoryCacheAtPaths = rotatedImagePaths,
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

    private fun setupSection(view: View, section: ThumbnailSection) {
        ThumbnailSectionBinding.bind(view).apply {
            thumbnailSection.text = section.title
            thumbnailSection.setTextColor(textColor)
        }
    }

    override fun onChange(position: Int): String {
        var realIndex = position
        if (isASectionTitle(position)) {
            realIndex++
        }

        return (media[realIndex] as? Medium)?.getBubbleText(sorting, activity, dateFormat, timeFormat) ?: ""
    }

    private fun bindItem(view: View, medium: Medium): MediaItemBinding {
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
}
