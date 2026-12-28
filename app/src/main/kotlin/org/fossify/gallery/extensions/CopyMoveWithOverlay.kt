package org.fossify.gallery.extensions

import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.util.Pair
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.asynctasks.CopyMoveTask
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.extensions.canManageMedia
import org.fossify.commons.extensions.deleteFromMediaStore
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getAvailableStorageB
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFileUrisFromFileDirItems
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isPathOnSD
import org.fossify.commons.extensions.isRecycleBinPath
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.CONFLICT_KEEP_BOTH
import org.fossify.commons.helpers.CONFLICT_OVERWRITE
import org.fossify.commons.helpers.CONFLICT_SKIP
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.getConflictResolution
import org.fossify.commons.helpers.sumByLong
import org.fossify.commons.interfaces.CopyMoveListener
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.R
import org.fossify.gallery.activities.SimpleActivity
import org.fossify.gallery.dialogs.BusyOverlay
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private const val TASK_STATUS_POLL_INTERVAL_MS = 200L

// Moved files by old and new path. Commons doesn't say which name a Keep Both move ended up with, so those
// sources are listed apart: they were moved, but their new path is unknown.
class MovedPaths(
    knownPaths: Map<String, String>,
    val unnamedSources: Set<String>
) : Map<String, String> by knownPaths

// Commons' copyMoveFilesTo says nothing when a conflict, permission or space prompt ends the transfer, so a blocking
// overlay around it could stay up forever. This takes the same steps and shows it only once files are being written.
// It also moves the Favorites of the files it really moved, so every move has to come through here.
fun BaseSimpleActivity.copyMoveFilesWithOverlay(
    files: ArrayList<FileDirItem>,
    source: String,
    destination: String,
    isCopyOperation: Boolean,
    callback: (destinationPath: String, movedPaths: Map<String, String>?) -> Unit
) {
    if (source == destination) {
        toast(org.fossify.commons.R.string.source_and_destination_same)
        return
    }

    if (!getDoesFilePathExist(destination)) {
        toast(org.fossify.commons.R.string.invalid_destination)
        return
    }

    handleSAFDialog(destination) { safGranted ->
        if (!safGranted) {
            copyMoveListener.copyFailed()
            return@handleSAFDialog
        }

        handleSAFDialogSdk30(destination) { granted ->
            if (!granted) {
                copyMoveListener.copyFailed()
                return@handleSAFDialogSdk30
            }

            var movedPaths: Map<String, String>? = null
            copyMoveCallback = { destinationPath ->
                val result = movedPaths
                movedPaths = null
                callback(destinationPath, result)
            }
            when {
                isCopyOperation -> requestWriteAccess(files) { startCopyMoveTask(files, destination, true) }
                needsFileByFileMove(files, source, destination) -> handleSAFDialog(source) { sourceGranted ->
                    if (sourceGranted) {
                        requestWriteAccess(files) {
                            startCopyMoveTask(files, destination, false) { movedPaths = it }
                        }
                    }
                }

                else -> renameWithOverlay(files, destination) { movedPaths = it }
            }
        }
    }
}

private fun BaseSimpleActivity.needsFileByFileMove(
    files: List<FileDirItem>,
    source: String,
    destination: String
): Boolean {
    return files.first().isDirectory || listOf(source, destination).any {
        isPathOnOTG(it) || isPathOnSD(it) || isRestrictedSAFOnlyRoot(it) || isAccessibleWithSAFSdk30(it)
    }
}

private fun BaseSimpleActivity.requestWriteAccess(files: List<FileDirItem>, onGranted: () -> Unit) {
    if (canManageMedia() && !files.first().isRecycleBinPath(this)) {
        updateSDK30Uris(getFileUrisFromFileDirItems(files)) { granted ->
            if (granted) {
                onGranted()
            }
        }
    } else {
        onGranted()
    }
}

// CopyMoveTask is an AsyncTask, which is deprecated but is what Commons offers for this
@Suppress("DEPRECATION")
private fun BaseSimpleActivity.startCopyMoveTask(
    files: ArrayList<FileDirItem>,
    destination: String,
    isCopyOperation: Boolean,
    onMovedPaths: (Map<String, String>?) -> Unit = {}
) {
    val availableSpace = destination.getAvailableStorageB()
    val sumToCopy = files.sumByLong { it.getProperSize(applicationContext, config.shouldShowHidden) }
    if (availableSpace != -1L && sumToCopy >= availableSpace) {
        val message = getString(org.fossify.commons.R.string.no_space)
        toast(String.format(message, sumToCopy.formatSize(), availableSpace.formatSize()), Toast.LENGTH_LONG)
        return
    }

    checkConflicts(files, destination, 0, LinkedHashMap()) { resolutions ->
        handleNotificationPermission { granted ->
            if (granted) {
                val overlay = BusyOverlay(this, if (isCopyOperation) R.string.busy_copying else R.string.busy_moving)
                val toTransfer = if (isCopyOperation) files else withoutSelfOverwrites(files, destination, resolutions)
                // has to be read before the transfer creates anything in the destination
                val keptBoth = if (isCopyOperation) {
                    emptySet()
                } else {
                    keepBothSources(toTransfer, destination, resolutions)
                }
                lateinit var task: CopyMoveTask
                val watcher = CopyMoveTaskWatcher(this, overlay, destination) {
                    if (!isCopyOperation) {
                        val moved = task.transferredPaths()?.let { transferred ->
                            val (unnamed, named) = toTransfer.filter { it.path in transferred }
                                .partition { it.path in keptBoth }
                            val knownPaths = named.associate { it.path to "$destination/${it.name}" }
                            MovedPaths(knownPaths, unnamed.mapTo(HashSet()) { it.path })
                        }
                        // every activity that moves files is a SimpleActivity
                        moved?.let { (this as? SimpleActivity)?.updateMovedMediaPaths(it) }
                        (this as? SimpleActivity)?.trackDeletionDialog(task.originalsAwaitingDeletion())
                        onMovedPaths(moved)
                    }
                }
                val listener = dismissingListener(watcher, heldBack = toTransfer.size < files.size)
                // the task only holds its listener weakly
                overlay.keepAlive = listener
                overlay.show()
                task = CopyMoveTask(this, isCopyOperation, true, resolutions, listener, config.shouldShowHidden)
                task.execute(Pair(toTransfer, destination))
                watcher.watch(task)
            } else {
                PermissionRequiredDialog(this, org.fossify.commons.R.string.allow_notifications_files, {
                    openNotificationSettings()
                })
            }
        }
    }
}

// Overwrite is answered for what is already in the destination. Two selected files sharing a name would also overwrite
// each other there and a move leaves no original behind, so only the first one goes and the rest stay where they are.
private fun withoutSelfOverwrites(
    files: List<FileDirItem>,
    destination: String,
    resolutions: LinkedHashMap<String, Int>
): ArrayList<FileDirItem> {
    val targets = HashSet<String>()
    return files.filterTo(ArrayList()) {
        val target = "$destination/${it.name}"
        getConflictResolution(resolutions, target) != CONFLICT_OVERWRITE || targets.add(target.lowercase())
    }
}

// Commons doesn't report the new name of a file saved with Keep Both, so its destination path stays unknown
private fun BaseSimpleActivity.keepBothSources(
    files: List<FileDirItem>,
    destination: String,
    resolutions: LinkedHashMap<String, Int>
): Set<String> {
    if (CONFLICT_KEEP_BOTH !in resolutions.values) {
        return emptySet()
    }

    val targets = HashSet<String>()
    return files.filter {
        val target = "$destination/${it.name}"
        // two selected files can share a name, then the second one conflicts with the first
        val isRepeated = !targets.add(target.lowercase())
        getConflictResolution(resolutions, target) == CONFLICT_KEEP_BOTH && (isRepeated || getDoesFilePathExist(target))
    }.mapTo(HashSet()) { it.path }
}

// CopyMoveTask only reports counts, the files it really transferred are in a private field. The ProGuard rules
// keep every org.fossify member, so the field names also hold in release builds. Null means the result is unknown.
private fun CopyMoveTask.transferredPaths(): Set<String>? = privatePaths("mTransferredFiles")

// originals the task couldn't delete itself and asked Android's dialog about
private fun CopyMoveTask.originalsAwaitingDeletion(): Set<String> = privatePaths("mFileDirItemsToDelete").orEmpty()

@Suppress("DEPRECATION")
private fun CopyMoveTask.privatePaths(fieldName: String): Set<String>? = try {
    val field = CopyMoveTask::class.java.getDeclaredField(fieldName)
    field.isAccessible = true
    (field.get(this) as? List<*>)?.filterIsInstance<FileDirItem>()?.mapTo(HashSet()) { it.path }
} catch (ignored: ReflectiveOperationException) {
    null
}

// Commons 7.1.3 CopyMoveTask is final and its progress timer can call cancel(true) before doInBackground
// returns; AsyncTask then skips onPostExecute and never notifies the listener. Poll until FINISHED so
// the overlay is dismissed and the pending callback runs once, so what was transferred is still rescanned and leaves
// its space. isTransferInterrupted is set meanwhile, which keeps that callback from starting further batches.
// onPostExecute also returns early once the activity is gone, so polling goes on after it is destroyed:
// onTaskEnded has to run however the transfer ends, as some files may already have been moved.
@Suppress("DEPRECATION")
private class CopyMoveTaskWatcher(
    private val activity: BaseSimpleActivity,
    private val overlay: BusyOverlay,
    private val destination: String,
    private val onTaskEnded: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val completed = AtomicBoolean(false)
    private var pollRunnable: Runnable? = null

    fun watch(task: CopyMoveTask) {
        val runnable = object : Runnable {
            override fun run() {
                if (completed.get()) {
                    return
                }
                if (task.status == AsyncTask.Status.FINISHED) {
                    complete { finishInterrupted(task) }
                } else {
                    handler.postDelayed(this, TASK_STATUS_POLL_INTERVAL_MS)
                }
            }
        }
        pollRunnable = runnable
        handler.postDelayed(runnable, TASK_STATUS_POLL_INTERVAL_MS)
    }

    private fun finishInterrupted(task: CopyMoveTask) {
        val callback = activity.copyMoveCallback
        activity.copyMoveCallback = null
        if (!activity.isFinishing && !activity.isDestroyed) {
            activity.copyMoveListener.copyFailed()
            askToDeleteOriginals(task)
        }

        // nothing to finish if nothing was transferred, null means that is unknown
        if (task.transferredPaths()?.isEmpty() == true) {
            return
        }

        val simpleActivity = activity as? SimpleActivity
        simpleActivity?.isTransferInterrupted = true
        try {
            callback?.invoke(destination)
        } finally {
            simpleActivity?.isTransferInterrupted = false
        }
    }

    // Does what Commons' private deleteProtectedFiles does, the skipped onPostExecute is what calls it
    private fun askToDeleteOriginals(task: CopyMoveTask) {
        val paths = task.originalsAwaitingDeletion()
        if (paths.isEmpty()) {
            return
        }

        val originals = paths.map { FileDirItem(it, it.getFilenameFromPath()) }
        activity.deleteSDK30Uris(activity.getFileUrisFromFileDirItems(originals)) { success ->
            if (success) {
                paths.forEach { activity.deleteFromMediaStore(it) }
            }
        }
        (activity as? SimpleActivity)?.trackDeletionDialog(paths)
    }

    fun complete(action: () -> Unit) {
        if (!completed.compareAndSet(false, true)) {
            return
        }
        pollRunnable?.let(handler::removeCallbacks)
        pollRunnable = null
        overlay.dismiss()
        onTaskEnded()
        action()
    }
}

private fun BaseSimpleActivity.dismissingListener(
    watcher: CopyMoveTaskWatcher,
    heldBack: Boolean
) = object : CopyMoveListener {
    override fun copySucceeded(
        copyOnly: Boolean,
        copiedAll: Boolean,
        destinationPath: String,
        wasCopyingOneFileOnly: Boolean
    ) {
        watcher.complete {
            // Commons only counts what it was given, the files held back weren't moved
            copyMoveListener.copySucceeded(copyOnly, copiedAll && !heldBack, destinationPath, wasCopyingOneFileOnly)
        }
    }

    override fun copyFailed() {
        watcher.complete {
            copyMoveCallback = null
            copyMoveListener.copyFailed()
        }
    }
}

private fun BaseSimpleActivity.renameWithOverlay(
    files: ArrayList<FileDirItem>,
    destination: String,
    onMovedPaths: (Map<String, String>) -> Unit
) {
    checkConflicts(files, destination, 0, LinkedHashMap()) { resolutions ->
        val overlay = BusyOverlay(this, R.string.busy_moving)
        overlay.show()
        ensureBackgroundThread {
            var expected = files.size
            var moved = 0
            val movedPaths = LinkedHashMap<String, String>()
            for (file in withoutSelfOverwrites(files, destination, resolutions)) {
                var newFile = File(destination, file.name)
                if (newFile.exists()) {
                    when (getConflictResolution(resolutions, newFile.absolutePath)) {
                        CONFLICT_SKIP -> expected--
                        CONFLICT_KEEP_BOTH -> newFile = getAlternativeFile(newFile)
                        else -> newFile.delete()
                    }
                }

                if (!newFile.exists() && File(file.path).renameTo(newFile)) {
                    if (!config.keepLastModified) {
                        newFile.setLastModified(System.currentTimeMillis())
                    }
                    moved++
                    movedPaths[file.path] = newFile.absolutePath
                    applicationContext.updateDBMediaPath(file.path, newFile.absolutePath)
                    deleteFromMediaStore(file.path)
                }
            }

            runOnUiThread {
                overlay.dismiss()
                // these are already in the database, only older updates that are still pending have to go
                (this as? SimpleActivity)?.dropSupersededPathUpdates(movedPaths.keys, movedPaths.values)
                onMovedPaths(movedPaths)
                copyMoveListener.copySucceeded(false, expected <= moved, destination, moved == 1)
            }
        }
    }
}
