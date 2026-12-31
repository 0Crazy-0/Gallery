package org.fossify.gallery.activities

import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore.Images
import android.provider.MediaStore.Video
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isPiePlus
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.R
import org.fossify.gallery.dialogs.StoragePermissionRequiredDialog
import org.fossify.gallery.extensions.MovedPaths
import org.fossify.gallery.extensions.addPathToDB
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.fixDateTaken
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.performCopyMoveTo
import org.fossify.gallery.extensions.removeMovedFilesFromSpace
import org.fossify.gallery.extensions.rescanFolderMedia
import org.fossify.gallery.extensions.updateDBMediaPath
import org.fossify.gallery.extensions.updateDirectoryPath
import org.fossify.gallery.helpers.DESTINATION_SOURCE_PATH
import org.fossify.gallery.helpers.IS_COPY_OPERATION
import org.fossify.gallery.helpers.IS_PICK_DESTINATION_INTENT
import org.fossify.gallery.helpers.PICKED_DESTINATION_PATH
import org.fossify.gallery.helpers.PICKED_DESTINATION_SPACE_ID
import org.fossify.gallery.helpers.SelectionHeaderMorphHelper
import org.fossify.gallery.helpers.getPermissionsToRequest

open class SimpleActivity : BaseSimpleActivity() {

    companion object {
        private const val SAVED_PENDING_COPY_MOVE_PATHS = "saved_pending_copy_move_paths"
        private const val SAVED_PENDING_COPY_MOVE_IS_COPY = "saved_pending_copy_move_is_copy"
        private const val SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_ID = "saved_pending_copy_move_originating_space_id"
        private const val SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_MEDIA_PATHS =
            "saved_pending_copy_move_originating_space_media_paths"
        private const val SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_FOLDERS =
            "saved_pending_copy_move_originating_space_folders"
        private const val SAVED_PENDING_SPACE_MOVE_CLEANUP_BY_SPACE = "saved_pending_space_move_cleanup_by_space"
        // Matches BaseSimpleActivity.DELETE_FILE_SDK_30_HANDLER used by deleteSDK30Uris.
        private const val DELETE_FILE_SDK_30_REQUEST_CODE = 300
        // Old path to new path of moved files whose original isn't confirmed as gone, main thread only. Kept here to
        // survive recreation: a big move would be too large for the saved instance state.
        private val pendingMovedPathUpdates = LinkedHashMap<String, PendingPathUpdate>()

        // Android's delete dialog: whether one is open, which originals a move left waiting on it and what has to wait
        // until it's answered. Commons holds a single callback for it, so batches never open a second one on top.
        private var isDeletionDialogOpen = false
        private var originalsInDeletionDialog = emptySet<String>()
        private var afterDeletionDialog: ((SimpleActivity) -> Unit)? = null
    }

    // deliberately not a data class: a later move between the same two paths must not equal this one
    private class PendingPathUpdate(val newPath: String)

    // set while the callback of a transfer that never reported back runs
    var isTransferInterrupted = false

    private var selectionHeaderMorphHelper: SelectionHeaderMorphHelper? = null

    protected fun attachSelectionHeaderMorphHelper(helper: SelectionHeaderMorphHelper) {
        selectionHeaderMorphHelper = helper
    }

    protected open fun onSelectionActionModeStarted(mode: ActionMode) {}

    protected open fun onSelectionActionModeFinished(mode: ActionMode) {}

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        val helper = selectionHeaderMorphHelper
        if (helper != null && callback != null) {
            return helper.startActionMode(wrapSelectionActionModeCallback(callback))
        }
        return super.startActionMode(callback)
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        val helper = selectionHeaderMorphHelper
        if (helper != null && callback != null && type == ActionMode.TYPE_PRIMARY) {
            return helper.startActionMode(wrapSelectionActionModeCallback(callback))
        }
        return super.startActionMode(callback, type)
    }

    private fun wrapSelectionActionModeCallback(callback: ActionMode.Callback): ActionMode.Callback {
        return object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = callback.onCreateActionMode(mode, menu)
                if (created) {
                    onSelectionActionModeStarted(mode)
                }
                return created
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                return callback.onPrepareActionMode(mode, menu)
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                return callback.onActionItemClicked(mode, item)
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                try {
                    callback.onDestroyActionMode(mode)
                } finally {
                    onSelectionActionModeFinished(mode)
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        selectionHeaderMorphHelper?.dismissOverflowPopup()
    }

    override fun onDestroy() {
        selectionHeaderMorphHelper?.hideImmediately()
        selectionHeaderMorphHelper = null
        super.onDestroy()
    }

    private var dialog: AlertDialog? = null
    private var pendingCopyMoveDestinationCallback: ((String) -> Unit)? = null
    private var pendingCopyMoveSpaceCallback: ((String) -> Unit)? = null
    private var pendingCopyMovePaths: ArrayList<String>? = null
    private var pendingCopyMoveIsCopy = false
    private var pendingCopyMoveOriginatingSpaceId: String? = null
    private var pendingCopyMoveOriginatingSpaceMediaPaths: ArrayList<String>? = null
    private var pendingCopyMoveOriginatingSpaceFolders: ArrayList<String>? = null
    // space id to (source path to expected destination path, null if the destination is unknown)
    private val pendingSpaceMoveCleanupBySpace = LinkedHashMap<String, LinkedHashMap<String, String?>>()
    private val copyMoveDestinationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingCopyMoveDestinationCallback
        val spaceCallback = pendingCopyMoveSpaceCallback
        val pendingPaths = pendingCopyMovePaths
        val isCopyOperation = pendingCopyMoveIsCopy
        val originatingSpaceId = pendingCopyMoveOriginatingSpaceId
        val originatingSpaceMediaPaths = pendingCopyMoveOriginatingSpaceMediaPaths
        val originatingSpaceFolders = pendingCopyMoveOriginatingSpaceFolders
        pendingCopyMoveDestinationCallback = null
        pendingCopyMoveSpaceCallback = null
        pendingCopyMovePaths = null
        pendingCopyMoveIsCopy = false
        pendingCopyMoveOriginatingSpaceId = null
        pendingCopyMoveOriginatingSpaceMediaPaths = null
        pendingCopyMoveOriginatingSpaceFolders = null

        if (result.resultCode == RESULT_OK) {
            val destinationSpaceId = result.data?.getStringExtra(PICKED_DESTINATION_SPACE_ID).orEmpty()
            val destination = result.data?.getStringExtra(PICKED_DESTINATION_PATH).orEmpty()
            if (destinationSpaceId.isNotEmpty()) {
                handleSpaceRootCopyMove(
                    targetSpaceId = destinationSpaceId,
                    pendingPaths = pendingPaths.orEmpty(),
                    isCopyOperation = isCopyOperation,
                    originatingSpaceId = originatingSpaceId,
                    originatingSpaceMediaPaths = originatingSpaceMediaPaths.orEmpty(),
                    originatingSpaceFolders = originatingSpaceFolders.orEmpty(),
                    spaceCallback = spaceCallback
                )
            } else if (destination.isNotEmpty()) {
                if (callback != null) {
                    callback.invoke(destination)
                } else if (!pendingPaths.isNullOrEmpty()) {
                    val fileDirItems = pendingPaths.mapTo(ArrayList()) {
                        FileDirItem(it, it.getFilenameFromPath())
                    }
                    performCopyMoveTo(fileDirItems, destination, isCopyOperation) { destinationPath, movedPaths ->
                        removeMovedFilesFromSpace(
                            originatingSpaceId,
                            originatingSpaceMediaPaths.orEmpty(),
                            isCopyOperation,
                            destinationPath,
                            movedPaths
                        )
                        onCopyMoveCompleted(fileDirItems, destinationPath, isCopyOperation, movedPaths)
                    }
                } else if (!originatingSpaceFolders.isNullOrEmpty()) {
                    toast(if (isCopyOperation) R.string.no_direct_files_to_copy else R.string.no_direct_files_to_move)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(R.style.AppTheme_WindowAnimation)
        pendingCopyMovePaths = savedInstanceState?.getStringArrayList(SAVED_PENDING_COPY_MOVE_PATHS)
        pendingCopyMoveIsCopy = savedInstanceState?.getBoolean(SAVED_PENDING_COPY_MOVE_IS_COPY, false) ?: false
        pendingCopyMoveOriginatingSpaceId = savedInstanceState?.getString(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_ID)
        pendingCopyMoveOriginatingSpaceMediaPaths =
            savedInstanceState?.getStringArrayList(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_MEDIA_PATHS)
        pendingCopyMoveOriginatingSpaceFolders =
            savedInstanceState?.getStringArrayList(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_FOLDERS)
        savedInstanceState?.getBundle(SAVED_PENDING_SPACE_MOVE_CLEANUP_BY_SPACE)?.let { cleanupBundle ->
            for (spaceId in cleanupBundle.keySet()) {
                val pathsBundle = cleanupBundle.getBundle(spaceId) ?: continue
                pendingSpaceMoveCleanupBySpace[spaceId] =
                    pathsBundle.keySet().associateWithTo(LinkedHashMap()) { pathsBundle.getString(it) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingCopyMovePaths?.let { paths ->
            outState.putStringArrayList(SAVED_PENDING_COPY_MOVE_PATHS, paths)
            outState.putBoolean(SAVED_PENDING_COPY_MOVE_IS_COPY, pendingCopyMoveIsCopy)
            pendingCopyMoveOriginatingSpaceId?.let {
                outState.putString(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_ID, it)
            }
            pendingCopyMoveOriginatingSpaceMediaPaths?.let {
                outState.putStringArrayList(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_MEDIA_PATHS, it)
            }
            pendingCopyMoveOriginatingSpaceFolders?.let {
                outState.putStringArrayList(SAVED_PENDING_COPY_MOVE_ORIGINATING_SPACE_FOLDERS, it)
            }
        }
        if (pendingSpaceMoveCleanupBySpace.isNotEmpty()) {
            val cleanupBundle = Bundle()
            pendingSpaceMoveCleanupBySpace.forEach { (spaceId, expectedPaths) ->
                val pathsBundle = Bundle()
                expectedPaths.forEach { (sourcePath, expectedPath) ->
                    pathsBundle.putString(sourcePath, expectedPath)
                }
                cleanupBundle.putBundle(spaceId, pathsBundle)
            }
            outState.putBundle(SAVED_PENDING_SPACE_MOVE_CLEANUP_BY_SPACE, cleanupBundle)
        }
    }

    // Commons opens the delete dialog through here, super throws if it can't so nothing waits for a missing dialog
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startIntentSenderForResult(
        intent: IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int
    ) {
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags)
        if (requestCode == DELETE_FILE_SDK_30_REQUEST_CODE) {
            forgetDeletionDialog()
            isDeletionDialogOpen = true
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        if (requestCode == DELETE_FILE_SDK_30_REQUEST_CODE) {
            // the originals of a denied move stay, so deleting them some other day must not apply its updates
            if (resultCode != RESULT_OK) {
                pendingMovedPathUpdates.keys.removeAll(originalsInDeletionDialog)
            }
            val next = afterDeletionDialog
            forgetDeletionDialog()
            applyFinishedPathUpdates()

            val pendingBySpace = pendingSpaceMoveCleanupBySpace.mapValues { LinkedHashMap(it.value) }
            clearDeferredMovedFilesSpaceCleanup()
            if (resultCode == RESULT_OK && pendingBySpace.isNotEmpty()) {
                val existsCache = HashMap<String, Boolean>()
                val exists = { path: String ->
                    existsCache.getOrPut(path) { getDoesFilePathExist(path, config.OTGPath) }
                }
                pendingBySpace.forEach { (spaceId, expectedPaths) ->
                    val movedPaths = expectedPaths.filter { (sourcePath, expectedPath) ->
                        !exists(sourcePath) && (expectedPath == null || exists(expectedPath))
                    }.keys
                    if (movedPaths.isNotEmpty()) {
                        config.removeFilesFromSpace(spaceId, movedPaths)
                    }
                }
            }
            next?.invoke(this)
        }
    }

    fun trackDeletionDialog(originals: Set<String>) {
        if (isDeletionDialogOpen) {
            originalsInDeletionDialog = originals
        }
    }

    // the action gets the activity that is alive by then, the one that asked for it may have been recreated
    fun runAfterDeletionDialog(action: (SimpleActivity) -> Unit) {
        if (isDeletionDialogOpen) {
            afterDeletionDialog = action
        } else {
            action(this)
        }
    }

    fun forgetDeletionDialog() {
        isDeletionDialogOpen = false
        originalsInDeletionDialog = emptySet()
        afterDeletionDialog = null
    }

    fun deferMovedFilesSpaceCleanup(spaceId: String, expectedPathsBySource: Map<String, String?>) {
        if (spaceId.isEmpty() || expectedPathsBySource.isEmpty()) {
            return
        }
        val expectedPaths = pendingSpaceMoveCleanupBySpace.getOrPut(spaceId) { LinkedHashMap() }
        expectedPaths.putAll(expectedPathsBySource)
    }

    fun clearDeferredMovedFilesSpaceCleanup() {
        pendingSpaceMoveCleanupBySpace.clear()
    }

    // Favorites and cached rows only follow a file once its original is gone, Android may still be asking to delete it
    fun updateMovedMediaPaths(movedPaths: MovedPaths) {
        dropSupersededPathUpdates(movedPaths.keys + movedPaths.unnamedSources, movedPaths.values)
        movedPaths.forEach { (oldPath, newPath) -> pendingMovedPathUpdates[oldPath] = PendingPathUpdate(newPath) }
        applyFinishedPathUpdates()
    }

    // a newer move supersedes what was pending for the same original, or for a file it has now replaced
    fun dropSupersededPathUpdates(sources: Collection<String>, destinations: Collection<String>) {
        val written = destinations.toHashSet()
        pendingMovedPathUpdates.keys.removeAll(sources.toHashSet() + written)
        pendingMovedPathUpdates.values.removeAll { it.newPath in written }
    }

    fun pickCopyMoveDestination(
        fileDirItems: ArrayList<FileDirItem>,
        isCopyOperation: Boolean,
        originatingSpaceId: String? = null,
        originatingSpaceMediaPaths: Collection<String> = emptyList(),
        originatingSpaceFolders: Collection<String> = emptyList(),
        onSpaceDestination: ((spaceId: String) -> Unit)? = null,
        callback: (destinationPath: String) -> Unit
    ) {
        val sourcePath = fileDirItems.firstOrNull()?.getParentPath().orEmpty()
        pendingCopyMoveDestinationCallback = callback
        pendingCopyMoveSpaceCallback = onSpaceDestination
        pendingCopyMovePaths = fileDirItems.mapTo(ArrayList()) { it.path }
        pendingCopyMoveIsCopy = isCopyOperation
        pendingCopyMoveOriginatingSpaceId = originatingSpaceId
        pendingCopyMoveOriginatingSpaceMediaPaths = ArrayList(originatingSpaceMediaPaths)
        pendingCopyMoveOriginatingSpaceFolders = ArrayList(originatingSpaceFolders)
        Intent(this, MainActivity::class.java).apply {
            putExtra(IS_PICK_DESTINATION_INTENT, true)
            putExtra(DESTINATION_SOURCE_PATH, sourcePath)
            putExtra(IS_COPY_OPERATION, isCopyOperation)
            copyMoveDestinationLauncher.launch(this)
        }
    }

    private fun handleSpaceRootCopyMove(
        targetSpaceId: String,
        pendingPaths: List<String>,
        isCopyOperation: Boolean,
        originatingSpaceId: String?,
        originatingSpaceMediaPaths: Collection<String>,
        originatingSpaceFolders: Collection<String>,
        spaceCallback: ((String) -> Unit)?
    ) {
        val spaces = config.getSpaces()
        val targetSpace = spaces.firstOrNull { it.id == targetSpaceId }
        if (targetSpace == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val sameDestinationToast = if (isCopyOperation) {
            R.string.space_folder_already_added
        } else {
            org.fossify.commons.R.string.source_and_destination_same
        }

        if (!originatingSpaceId.isNullOrEmpty() && originatingSpaceId == targetSpace.id) {
            toast(sameDestinationToast)
            spaceCallback?.invoke(targetSpace.id)
            return
        }

        val originSpace = if (!isCopyOperation && !originatingSpaceId.isNullOrEmpty()) {
            spaces.firstOrNull { it.id == originatingSpaceId }
        } else {
            null
        }
        val selectedFiles = if (originatingSpaceFolders.isNotEmpty()) {
            originatingSpaceMediaPaths
        } else {
            originatingSpaceMediaPaths.ifEmpty { pendingPaths }
        }
        var addedFolders = emptyList<String>()
        var addedFiles = emptyList<String>()
        var removedAny = false

        if (originatingSpaceFolders.isNotEmpty()) {
            addedFolders = config.addFoldersToSpace(targetSpace.id, originatingSpaceFolders)
            if (originSpace != null) {
                val updatedSpaces = config.getSpaces()
                val updatedTargetSpace = updatedSpaces.firstOrNull { it.id == targetSpace.id }
                val confirmedFolders = if (updatedTargetSpace != null) {
                    originatingSpaceFolders.filter { it.isPathInSpace(updatedTargetSpace) }
                } else {
                    emptyList()
                }
                if (confirmedFolders.isNotEmpty()) {
                    val hadFoldersInOrigin = confirmedFolders.any { it.isPathInSpace(originSpace) }
                    config.removeFoldersFromSpace(originSpace.id, confirmedFolders)
                    val explicitFilesInMovedFolders = updatedSpaces
                        .firstOrNull { it.id == originSpace.id }
                        ?.files
                        .orEmpty()
                        .filter { it.isPathInSpace(confirmedFolders) }
                    val removedExplicitFiles = explicitFilesInMovedFolders.isNotEmpty() &&
                        config.removeFilesFromSpace(originSpace.id, explicitFilesInMovedFolders, excludeIfInFolder = false)
                    if (hadFoldersInOrigin || removedExplicitFiles) {
                        removedAny = true
                    }
                }
            }
        }
        if (selectedFiles.isNotEmpty()) {
            addedFiles = config.addFilesToSpace(targetSpace.id, selectedFiles)
            if (originSpace != null &&
                config.removeFilesFromSpace(originSpace.id, selectedFiles, excludeIfInFolder = true)
            ) {
                removedAny = true
            }
        }

        val didChangeMembership = addedFolders.isNotEmpty() || addedFiles.isNotEmpty() || removedAny
        when {
            addedFolders.isNotEmpty() && addedFiles.isEmpty() -> {
                toast(
                    resources.getQuantityString(
                        R.plurals.space_folders_added,
                        addedFolders.size,
                        addedFolders.size,
                        targetSpace.name
                    )
                )
            }
            addedFiles.isNotEmpty() -> {
                toast(
                    resources.getQuantityString(
                        R.plurals.space_files_added,
                        addedFiles.size,
                        addedFiles.size,
                        targetSpace.name
                    )
                )
            }
            removedAny -> toast(org.fossify.commons.R.string.moving_success)
            else -> toast(sameDestinationToast)
        }

        spaceCallback?.invoke(targetSpace.id)
        if (didChangeMembership) {
            onSpaceCopyMoveCompleted(targetSpace.id, isCopyOperation)
        }
    }

    protected open fun onSpaceCopyMoveCompleted(
        destinationSpaceId: String,
        isCopyOperation: Boolean
    ) {
    }

    protected open fun isViewingPath(path: String): Boolean = false

    protected open fun onCopyMoveCompleted(
        fileDirItems: ArrayList<FileDirItem>,
        destinationPath: String,
        isCopyOperation: Boolean,
        movedPaths: Map<String, String>? = null
    ) {
        config.tempFolderPath = ""
        if (!isViewingPath(destinationPath)) {
            applicationContext.rescanFolderMedia(destinationPath)
        }
        fileDirItems.firstOrNull()?.getParentPath()?.let { sourcePath ->
            if (isCopyOperation || !isViewingPath(sourcePath)) {
                applicationContext.rescanFolderMedia(sourcePath)
            }
        }

        val newPaths = if (movedPaths != null) {
            ArrayList(movedPaths.values)
        } else {
            fileDirItems.mapTo(ArrayList()) { "$destinationPath/${it.name}" }
        }
        if (newPaths.isNotEmpty()) {
            rescanPaths(newPaths) {
                fixDateTaken(newPaths, false)
            }
        }
    }

    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            if (uri != null) {
                val path = getRealPathFromURI(uri)
                if (path != null) {
                    updateDirectoryPath(path.getParentPath())
                    addPathToDB(path)
                }
            }
        }
    }

    override fun getAppIconIDs() = arrayListOf(
        R.mipmap.ic_launcher_red,
        R.mipmap.ic_launcher_pink,
        R.mipmap.ic_launcher_purple,
        R.mipmap.ic_launcher_deep_purple,
        R.mipmap.ic_launcher_indigo,
        R.mipmap.ic_launcher_blue,
        R.mipmap.ic_launcher_light_blue,
        R.mipmap.ic_launcher_cyan,
        R.mipmap.ic_launcher_teal,
        R.mipmap.ic_launcher,
        R.mipmap.ic_launcher_light_green,
        R.mipmap.ic_launcher_lime,
        R.mipmap.ic_launcher_yellow,
        R.mipmap.ic_launcher_amber,
        R.mipmap.ic_launcher_orange,
        R.mipmap.ic_launcher_deep_orange,
        R.mipmap.ic_launcher_brown,
        R.mipmap.ic_launcher_blue_grey,
        R.mipmap.ic_launcher_grey_black
    )

    override fun getAppLauncherName() = getString(R.string.app_launcher_name)

    override fun getRepositoryName() = "Gallery"

    protected fun checkNotchSupport() {
        if (isPiePlus()) {
            val cutoutMode = when {
                config.showNotch -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                else -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }

            window.attributes.layoutInDisplayCutoutMode = cutoutMode
            if (config.showNotch) {
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            }
        }
    }

    protected fun registerFileUpdateListener() {
        try {
            contentResolver.registerContentObserver(Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        } catch (ignored: Exception) {
        }
    }

    protected fun unregisterFileUpdateListener() {
        try {
            contentResolver.unregisterContentObserver(observer)
        } catch (ignored: Exception) {
        }
    }

    protected fun showAddIncludedFolderDialog(callback: () -> Unit) {
        FilePickerDialog(this, config.lastFilepickerPath, false, config.shouldShowHidden, false, true) {
            config.lastFilepickerPath = it
            config.addIncludedFolder(it)
            callback()
            ensureBackgroundThread {
                scanPathRecursively(it)
            }
        }
    }

    protected fun requestMediaPermissions(enableRationale: Boolean = false, onGranted: () -> Unit) {
        when {
            hasAllPermissions(getPermissionsToRequest()) -> onGranted()
            config.showPermissionRationale -> {
                if (enableRationale) {
                    showPermissionRationale()
                } else {
                    onPermissionDenied()
                }
            }

            else -> {
                handlePartialMediaPermissions(getPermissionsToRequest(), force = true) { granted ->
                    if (granted) {
                        onGranted()
                    } else {
                        config.showPermissionRationale = true
                        showPermissionRationale()
                    }
                }
            }
        }
    }

    private fun showPermissionRationale() {
        dialog?.dismiss()
        StoragePermissionRequiredDialog(
            activity = this,
            onOkay = ::openDeviceSettings,
            onCancel = ::onPermissionDenied
        ) { dialog ->
            this.dialog = dialog
        }
    }

    private fun onPermissionDenied() {
        toast(org.fossify.commons.R.string.no_storage_permissions)
        finish()
    }

    private fun applyFinishedPathUpdates() {
        if (pendingMovedPathUpdates.isEmpty()) {
            return
        }

        val candidates = LinkedHashMap(pendingMovedPathUpdates)
        ensureBackgroundThread {
            val finished = candidates.filter { (oldPath, update) ->
                !getDoesFilePathExist(oldPath, config.OTGPath) && getDoesFilePathExist(update.newPath, config.OTGPath)
            }
            finished.forEach { (oldPath, update) ->
                applicationContext.updateDBMediaPath(oldPath, update.newPath)
            }
            runOnUiThread {
                // only the exact updates applied here, a newer move of the same file may have queued meanwhile
                finished.forEach { (oldPath, update) -> pendingMovedPathUpdates.remove(oldPath, update) }
            }
        }
    }
}
