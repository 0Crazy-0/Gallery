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
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isPathOnSD
import org.fossify.commons.extensions.isRecycleBinPath
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.openNotificationSettings
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.CONFLICT_KEEP_BOTH
import org.fossify.commons.helpers.CONFLICT_SKIP
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.getConflictResolution
import org.fossify.commons.helpers.sumByLong
import org.fossify.commons.interfaces.CopyMoveListener
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.R
import org.fossify.gallery.dialogs.BusyOverlay
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private const val TASK_STATUS_POLL_INTERVAL_MS = 200L

// Commons' copyMoveFilesTo says nothing when a conflict, permission or space prompt ends the transfer, so a blocking
// overlay around it could stay up forever. This takes the same steps and shows it only once files are being written.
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
                        requestWriteAccess(files) { startCopyMoveTask(files, destination, false) }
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
    isCopyOperation: Boolean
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
                val watcher = CopyMoveTaskWatcher(this, overlay)
                val listener = dismissingListener(watcher)
                // the task only holds its listener weakly
                overlay.keepAlive = listener
                overlay.show()
                val task = CopyMoveTask(this, isCopyOperation, true, resolutions, listener, config.shouldShowHidden)
                task.execute(Pair(files, destination))
                watcher.watch(task)
            } else {
                PermissionRequiredDialog(this, org.fossify.commons.R.string.allow_notifications_files, {
                    openNotificationSettings()
                })
            }
        }
    }
}

// Commons 7.1.3 CopyMoveTask is final and its progress timer can call cancel(true) before doInBackground
// returns; AsyncTask then skips onPostExecute and never notifies the listener. Poll until FINISHED so
// the overlay is dismissed and the pending callback is cleared once without advancing multi-batch work.
// If the activity is destroyed while the task is still running, stop polling but leave the listener
// active so a late result from already-moved files still runs persistent bookkeeping.
@Suppress("DEPRECATION")
private class CopyMoveTaskWatcher(
    private val activity: BaseSimpleActivity,
    private val overlay: BusyOverlay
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
                if (activity.isDestroyed) {
                    pollRunnable = null
                    overlay.dismiss()
                    return
                }
                if (task.status == AsyncTask.Status.FINISHED) {
                    complete {
                        activity.copyMoveCallback = null
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            activity.copyMoveListener.copyFailed()
                        }
                    }
                } else {
                    handler.postDelayed(this, TASK_STATUS_POLL_INTERVAL_MS)
                }
            }
        }
        pollRunnable = runnable
        handler.postDelayed(runnable, TASK_STATUS_POLL_INTERVAL_MS)
    }

    fun complete(action: () -> Unit) {
        if (!completed.compareAndSet(false, true)) {
            return
        }
        pollRunnable?.let(handler::removeCallbacks)
        pollRunnable = null
        overlay.dismiss()
        action()
    }
}

private fun BaseSimpleActivity.dismissingListener(
    watcher: CopyMoveTaskWatcher
) = object : CopyMoveListener {
    override fun copySucceeded(
        copyOnly: Boolean,
        copiedAll: Boolean,
        destinationPath: String,
        wasCopyingOneFileOnly: Boolean
    ) {
        watcher.complete {
            copyMoveListener.copySucceeded(copyOnly, copiedAll, destinationPath, wasCopyingOneFileOnly)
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
            for (file in files) {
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
                    deleteFromMediaStore(file.path)
                }
            }

            runOnUiThread {
                overlay.dismiss()
                onMovedPaths(movedPaths)
                copyMoveListener.copySucceeded(false, expected <= moved, destination, moved == 1)
            }
        }
    }
}
