package org.fossify.gallery.extensions

import android.app.Activity
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Images
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowInsets
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.squareup.picasso.Picasso
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.SecurityDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.extensions.getCurrentFormattedDateTime
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.helpers.*
import org.fossify.commons.models.FAQItem
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.BuildConfig
import org.fossify.gallery.R
import org.fossify.gallery.activities.MediaActivity
import org.fossify.gallery.activities.AboutActivity
import org.fossify.gallery.activities.SettingsActivity
import org.fossify.gallery.activities.SimpleActivity
import org.fossify.gallery.activities.VideoPlayerActivity
import org.fossify.gallery.dialogs.AllFilesPermissionDialog
import org.fossify.gallery.dialogs.BusyOverlay
import org.fossify.gallery.dialogs.PickDirectoryDialog
import org.fossify.gallery.dialogs.ResizeMultipleImagesDialog
import org.fossify.gallery.dialogs.ResizeWithPathDialog
import org.fossify.gallery.dialogs.isBulkOperation
import org.fossify.gallery.helpers.DIRECTORY
import org.fossify.gallery.helpers.PATH
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.TEMP_FOLDER_NAME
import org.fossify.gallery.models.DateTaken
import java.io.*
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.net.toUri

fun Activity.sharePath(path: String) {
    sharePathIntent(path, BuildConfig.APPLICATION_ID)
}

fun Activity.sharePaths(paths: ArrayList<String>) {
    sharePathsIntent(paths, BuildConfig.APPLICATION_ID)
}

fun Activity.shareMediumPath(path: String) {
    sharePath(path)
}

fun Activity.shareMediaPaths(paths: ArrayList<String>) {
    sharePaths(paths)
}

fun Activity.setAs(path: String) {
    setAsIntent(path, BuildConfig.APPLICATION_ID)
}

fun Activity.openPath(path: String, forceChooser: Boolean, extras: HashMap<String, Boolean> = HashMap()) {
    openPathIntent(path, forceChooser, BuildConfig.APPLICATION_ID, extras = extras)
}

fun Activity.launchGesturePlayer(
    path: String,
    extras: HashMap<String, Boolean> = HashMap(),
    thumbnailPath: String? = null
) {
    ensureBackgroundThread {
        val newUri = getFinalUriFromPath(path, BuildConfig.APPLICATION_ID)
        if (newUri == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return@ensureBackgroundThread
        }

        val mimeType = getUriMimeType(path, newUri)
        runOnUiThread {
            Intent(applicationContext, VideoPlayerActivity::class.java).apply {
                setDataAndType(newUri, mimeType)
                if (!thumbnailPath.isNullOrEmpty()) {
                    putExtra(PATH, thumbnailPath)
                }
                for ((key, value) in extras) putExtra(key, value)
                startActivity(this)
            }
        }
    }
}

fun Activity.openEditor(path: String, forceChooser: Boolean = false) {
    val newPath = path.removePrefix("file://")
    openEditorIntent(newPath, forceChooser, BuildConfig.APPLICATION_ID)
}

fun Activity.launchCamera() {
    val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
    launchActivityIntent(intent)
}

fun SimpleActivity.launchSettings() {
    hideKeyboard()
    startActivity(Intent(applicationContext, SettingsActivity::class.java))
}

fun SimpleActivity.launchAbout() {
    val licenses = LICENSE_GLIDE or LICENSE_CROPPER or LICENSE_RTL or LICENSE_SUBSAMPLING or LICENSE_PATTERN or LICENSE_REPRINT or LICENSE_GIF_DRAWABLE or
        LICENSE_PICASSO or LICENSE_EXOPLAYER or LICENSE_SANSELAN or LICENSE_FILTERS or LICENSE_GESTURE_VIEWS or LICENSE_APNG

    val faqItems = arrayListOf(
        FAQItem(R.string.faq_3_title, R.string.faq_3_text),
        FAQItem(R.string.faq_12_title, R.string.faq_12_text),
        FAQItem(R.string.faq_7_title, R.string.faq_7_text),
        FAQItem(R.string.faq_14_title, R.string.faq_14_text),
        FAQItem(R.string.faq_1_title, R.string.faq_1_text),
        FAQItem(org.fossify.commons.R.string.faq_5_title_commons, org.fossify.commons.R.string.faq_5_text_commons),
        FAQItem(R.string.faq_5_title, R.string.faq_5_text),
        FAQItem(R.string.faq_4_title, R.string.faq_4_text),
        FAQItem(R.string.faq_6_title, R.string.faq_6_text),
        FAQItem(R.string.faq_8_title, R.string.faq_8_text),
        FAQItem(R.string.faq_10_title, R.string.faq_10_text),
        FAQItem(R.string.faq_11_title, R.string.faq_11_text),
        FAQItem(R.string.faq_13_title, R.string.faq_13_text),
        FAQItem(R.string.faq_15_title, R.string.faq_15_text),
        FAQItem(R.string.faq_2_title, R.string.faq_2_text),
        FAQItem(R.string.faq_18_title, R.string.faq_18_text),
        FAQItem(org.fossify.commons.R.string.faq_9_title_commons, org.fossify.commons.R.string.faq_9_text_commons),
    )

    if (isRPlus() && !isExternalStorageManager()) {
        faqItems.add(0, FAQItem(R.string.faq_16_title, "${getString(R.string.faq_16_text)} ${getString(R.string.faq_16_text_extra)}"))
        faqItems.add(1, FAQItem(R.string.faq_17_title, R.string.faq_17_text))
        faqItems.removeIf { it.text == R.string.faq_7_text }
        faqItems.removeIf { it.text == R.string.faq_14_text }
        faqItems.removeIf { it.text == R.string.faq_8_text }
    }

    Intent(applicationContext, AboutActivity::class.java).apply {
        putExtra(APP_ICON_IDS, getAppIconIDs())
        putExtra(APP_LAUNCHER_NAME, getAppLauncherName())
        putExtra(APP_LICENSES, licenses)
        putExtra(APP_FAQ, faqItems)
        startActivity(this)
    }
}

fun BaseSimpleActivity.handleMediaManagementPrompt(callback: () -> Unit) {
    if (canManageMedia() || isExternalStorageManager()) {
        callback()
    } else if (isRPlus() && resources.getBoolean(R.bool.require_all_files_access) && !config.avoidShowingAllFilesPrompt) {
        if (Environment.isExternalStorageManager()) {
            callback()
        } else {
            var messagePrompt = getString(org.fossify.commons.R.string.access_storage_prompt)
            messagePrompt += if (isSPlus()) {
                "\n\n${getString(R.string.media_management_alternative)}"
            } else {
                "\n\n${getString(R.string.alternative_media_access)}"
            }

            AllFilesPermissionDialog(this, messagePrompt, callback = { success ->
                if (success) {
                    launchGrantAllFilesIntent()
                }
            }, neutralPressed = {
                if (isSPlus()) {
                    launchMediaManagementIntent(callback)
                } else {
                    config.avoidShowingAllFilesPrompt = true
                }
            })
        }
    } else {
        callback()
    }
}

fun BaseSimpleActivity.launchGrantAllFilesIntent() {
    try {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
        intent.addCategory("android.intent.category.DEFAULT")
        intent.data = "package:$packageName".toUri()
        startActivity(intent)
    } catch (e: Exception) {
        val intent = Intent()
        intent.action = Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
        try {
            startActivity(intent)
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }
}

fun AppCompatActivity.showSystemUI() {
    window.showBars()
}

fun AppCompatActivity.hideSystemUI() {
    window.hideBars(transient = false)
}

fun BaseSimpleActivity.addNoMedia(path: String, callback: () -> Unit) {
    val file = File(path, NOMEDIA)
    if (getDoesFilePathExist(file.absolutePath)) {
        callback()
        return
    }

    if (needsStupidWritePermissions(path)) {
        handleSAFDialog(file.absolutePath) {
            if (!it) {
                return@handleSAFDialog
            }

            val fileDocument = getDocumentFile(path)
            if (fileDocument?.exists() == true && fileDocument.isDirectory) {
                fileDocument.createFile("", NOMEDIA)
                addNoMediaIntoMediaStore(file.absolutePath)
                callback()
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
                callback()
            }
        }
    } else {
        try {
            if (file.createNewFile()) {
                ensureBackgroundThread {
                    addNoMediaIntoMediaStore(file.absolutePath)
                }
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        } catch (e: Exception) {
            showErrorToast(e)
        }
        callback()
    }
}

fun BaseSimpleActivity.addNoMediaIntoMediaStore(path: String) {
    try {
        val content = ContentValues().apply {
            put(MediaStore.Files.FileColumns.TITLE, NOMEDIA)
            put(MediaStore.Files.FileColumns.DATA, path)
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE_NONE)
        }
        contentResolver.insert(MediaStore.Files.getContentUri("external"), content)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun BaseSimpleActivity.removeNoMedia(path: String, callback: (() -> Unit)? = null) {
    val file = File(path, NOMEDIA)
    if (!getDoesFilePathExist(file.absolutePath)) {
        callback?.invoke()
        return
    }

    tryDeleteFileDirItem(file.toFileDirItem(applicationContext), false, false) {
        callback?.invoke()
        deleteFromMediaStore(file.absolutePath) { needsRescan ->
            if (needsRescan) {
                rescanAndDeletePath(path) {
                    rescanFolderMedia(path)
                }
            } else {
                rescanFolderMedia(path)
            }
        }
    }
}

fun BaseSimpleActivity.toggleFileVisibility(oldPath: String, hide: Boolean, callback: ((newPath: String) -> Unit)? = null) {
    val path = oldPath.getParentPath()
    var filename = oldPath.getFilenameFromPath()
    if ((hide && filename.startsWith('.')) || (!hide && !filename.startsWith('.'))) {
        callback?.invoke(oldPath)
        return
    }

    filename = if (hide) {
        ".${filename.trimStart('.')}"
    } else {
        filename.substring(1, filename.length)
    }

    val newPath = "$path/$filename"
    renameFile(oldPath, newPath, false) { success, useAndroid30Way ->
        runOnUiThread {
            callback?.invoke(newPath)
        }

        ensureBackgroundThread {
            updateDBMediaPath(oldPath, newPath)
            if (success) {
                config.renamePathInSpaces(oldPath, newPath)
            }
        }
    }
}

fun BaseSimpleActivity.performCopyMoveTo(
    fileDirItems: ArrayList<FileDirItem>,
    destination: String,
    isCopyOperation: Boolean,
    includesAlbums: Boolean = false,
    keepDeferredSpaceCleanup: Boolean = false,
    callback: (destinationPath: String, movedPaths: Map<String, String>?) -> Unit
) {
    if (fileDirItems.isEmpty()) {
        toast(org.fossify.commons.R.string.unknown_error_occurred)
        return
    }

    val normalizedDestination = destination.trimEnd('/')
    val itemsToTransfer = fileDirItems.filterTo(ArrayList()) {
        it.getParentPath().trimEnd('/') != normalizedDestination
    }
    if (itemsToTransfer.isEmpty()) {
        toast(org.fossify.commons.R.string.source_and_destination_same)
        return
    }

    if (this is SimpleActivity && !keepDeferredSpaceCleanup) {
        clearDeferredMovedFilesSpaceCleanup()
        // a new transfer can't be started under an open dialog, whatever is left of one never got its answer
        forgetDeletionDialog()
    }

    val source = itemsToTransfer[0].getParentPath()
    handleSAFDialog(source) { granted ->
        if (!granted) {
            return@handleSAFDialog
        }

        val sourcePath = source.trimEnd('/')
        // moves always take the overlay path, Commons doesn't say which files it moved
        if (!isCopyOperation || includesAlbums || isBulkOperation(itemsToTransfer.map { it.path })) {
            copyMoveFilesWithOverlay(itemsToTransfer, sourcePath, destination, isCopyOperation, callback)
        } else {
            val showHidden = config.shouldShowHidden
            copyMoveFilesTo(itemsToTransfer, sourcePath, destination, isCopyOperation, true, showHidden) { destinationPath ->
                callback(destinationPath, null)
            }
        }
    }
}

fun BaseSimpleActivity.removeMovedFilesFromSpace(
    spaceId: String?,
    spaceMediaPaths: Collection<String>,
    isCopyOperation: Boolean,
    destinationPath: String? = null,
    movedPaths: Map<String, String>? = null
) {
    if (isCopyOperation || spaceId.isNullOrEmpty() || spaceMediaPaths.isEmpty()) {
        return
    }

    val normalizedDestination = destinationPath?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    fun expectedPathOf(sourcePath: String) = expectedPathAfterMove(sourcePath, normalizedDestination, movedPaths)

    val (movedSpaceMediaPaths, remainingSpaceMediaPaths) = spaceMediaPaths.partition { sourcePath ->
        val sourceMissing = !getDoesFilePathExist(sourcePath, config.OTGPath)
        val destinationExists = expectedPathOf(sourcePath)?.let { getDoesFilePathExist(it, config.OTGPath) } ?: true
        sourceMissing && destinationExists
    }
    if (movedSpaceMediaPaths.isNotEmpty()) {
        config.removeFilesFromSpace(spaceId, movedSpaceMediaPaths)
    }
    if (this is SimpleActivity && remainingSpaceMediaPaths.isNotEmpty() && isRPlus()) {
        deferMovedFilesSpaceCleanup(spaceId, remainingSpaceMediaPaths.associateWith(::expectedPathOf))
    }
}

fun BaseSimpleActivity.tryCopyMoveFilesTo(
    fileDirItems: ArrayList<FileDirItem>,
    isCopyOperation: Boolean,
    originatingSpaceId: String? = null,
    originatingSpaceMediaPaths: Collection<String> = emptyList(),
    originatingSpaceFolders: Collection<String> = emptyList(),
    includesAlbums: Boolean = false,
    onSpaceDestination: ((spaceId: String) -> Unit)? = null,
    callback: (destinationPath: String, movedPaths: Map<String, String>?) -> Unit
) {
    val canPickSpaceRootOnly = this is SimpleActivity && originatingSpaceFolders.isNotEmpty()
    if (fileDirItems.isEmpty() && !canPickSpaceRootOnly) {
        toast(org.fossify.commons.R.string.unknown_error_occurred)
        return
    }

    val source = fileDirItems.firstOrNull()?.getParentPath().orEmpty()
    val handleDestination: (String) -> Unit = { destination ->
        if (fileDirItems.isEmpty() && originatingSpaceFolders.isNotEmpty()) {
            toast(if (isCopyOperation) R.string.no_direct_files_to_copy else R.string.no_direct_files_to_move)
        } else {
            performCopyMoveTo(fileDirItems, destination, isCopyOperation, includesAlbums) { destinationPath, movedPaths ->
                removeMovedFilesFromSpace(
                    originatingSpaceId, originatingSpaceMediaPaths, isCopyOperation, destinationPath, movedPaths
                )
                callback(destinationPath, movedPaths)
            }
        }
    }

    if (this is SimpleActivity) {
        pickCopyMoveDestination(
            fileDirItems = fileDirItems,
            isCopyOperation = isCopyOperation,
            originatingSpaceId = originatingSpaceId,
            originatingSpaceMediaPaths = originatingSpaceMediaPaths,
            originatingSpaceFolders = originatingSpaceFolders,
            onSpaceDestination = onSpaceDestination,
            callback = handleDestination
        )
    } else {
        PickDirectoryDialog(this, source, true, false, true, false, handleDestination)
    }
}

// isProtected marks files that must survive a folder delete, it is asked right before each local delete. It only covers
// plain local folders: OTG, SAF and old SD card folders are still deleted by Commons, which can't be told about it.
fun BaseSimpleActivity.tryDeleteFileDirItem(
    fileDirItem: FileDirItem, allowDeleteFolder: Boolean = false, deleteFromDatabase: Boolean,
    isProtected: ((File) -> Boolean)? = null,
    busy: BusyOverlay? = null,
    callback: ((wasSuccess: Boolean) -> Unit)? = null
) {
    // Commons' deleteFile stays silent after a successful recursive folder delete and when a SAF
    // permission dialog is declined, so callers chaining work on the callback would stall. Report
    // every terminal outcome here, exactly once.
    val reported = AtomicBoolean(false)
    val report = { success: Boolean, dropFromDatabase: Boolean ->
        if (reported.compareAndSet(false, true)) {
            ensureBackgroundThread {
                if (dropFromDatabase) {
                    deleteDBPath(fileDirItem.path)
                }
                runOnUiThread {
                    callback?.invoke(success)
                }
            }
        }
    }

    ensureBackgroundThread {
        val path = fileDirItem.path
        val delegateToCommons = {
            deleteFile(fileDirItem, allowDeleteFolder, isDeletingMultipleFiles = false) {
                report(it, deleteFromDatabase)
            }
        }

        val dir = File(path)
        val isPlainFolder = allowDeleteFolder &&
            !isPathOnOTG(path) &&
            !isRestrictedSAFOnlyRoot(path) &&
            dir.isDirectory &&
            !Files.isSymbolicLink(dir.toPath())

        if (!isPlainFolder) {
            delegateToCommons()
            return@ensureBackgroundThread
        }

        // Commons would run the same recursive delete itself and then never call back
        if (deleteDirectoryTree(dir, isProtected)) {
            report(true, deleteFromDatabase)
            return@ensureBackgroundThread
        }

        // what is left is protected, and the fallbacks below delete recursively, so they would take it too
        if (isProtected != null && dir.holdsProtected(isProtected)) {
            report(false, false)
            return@ensureBackgroundThread
        }

        // Still there: Commons falls back to SAF, where a declined permission dialog is not reported
        val onPermission = { granted: Boolean ->
            busy?.show()
            if (granted) {
                delegateToCommons()
            } else {
                report(false, false)
            }
        }
        when {
            needsStupidWritePermissions(path) -> if (handleSAFDialog(path, onPermission)) busy?.pause()
            isAccessibleWithSAFSdk30(path) && !canManageMedia() -> {
                if (handleSAFDialogSdk30(path, callback = onPermission)) busy?.pause()
            }
            // a plain local folder that the delete above could not remove has nothing left that Commons could do
            isProtected != null -> report(false, false)
            else -> delegateToCommons()
        }
    }
}

private fun File.holdsProtected(isProtected: (File) -> Boolean): Boolean {
    val children = listFiles() ?: return false
    return children.any { child ->
        isProtected(child) ||
            (child.isDirectory && !Files.isSymbolicLink(child.toPath()) && child.holdsProtected(isProtected))
    }
}

// deletes the folder and everything below it without following symlinks
private fun BaseSimpleActivity.deleteDirectoryTree(dir: File, isProtected: ((File) -> Boolean)? = null): Boolean {
    if (dir.isDirectory && !Files.isSymbolicLink(dir.toPath())) {
        dir.listFiles()?.forEach { child ->
            // asked right before the delete, so a file that appeared after the walk started is kept as well
            if (isProtected?.invoke(child) != true) {
                deleteDirectoryTree(child, isProtected)
            }
        }
    }

    val deleted = dir.delete()
    if (deleted) {
        deleteFromMediaStore(dir.absolutePath)
    }
    return deleted
}

fun BaseSimpleActivity.movePathsInRecycleBin(
    paths: ArrayList<String>,
    tryMove: Boolean = false,
    movedByRename: MutableList<String> = ArrayList(),
    callback: ((wasSuccess: Boolean) -> Unit)?
) {
    ensureBackgroundThread {
        var pathsCnt = paths.size
        val otgPath = config.OTGPath
        // binned by copying, so the source is still there until the caller removes it
        val copied = ArrayList<String>()

        for (source in paths) {
            // only a copy made by this call may be rolled back, never one that an earlier call left behind
            recycleBinCopies.remove(source)
            unverifiableBinCopies.remove(source)
            reusedBinEntries.remove(source)
            if (otgPath.isNotEmpty() && source.startsWith(otgPath)) {
                var inputStream: InputStream? = null
                var out: OutputStream? = null
                var staging: File? = null
                try {
                    val binFile = File("$recycleBinPath/$source")
                    val fileDocument = getSomeDocumentFile(source)!!
                    val sourceSize = fileDocument.getItemSize(true)
                    val openSource = { applicationContext.contentResolver.openInputStream(fileDocument.uri)!! }
                    if (isRefusedByRecycleBin(source)) {
                        continue
                    }

                    // an entry that is still here passed the check as identical, so it is reused and not ours to undo
                    val reusedEntry = binFile.exists()
                    // read before the record is replaced, a failed delete of the source puts it back
                    val priorRecord = if (reusedEntry) mediaDB.getDeletedMediaFromFullPath("$RECYCLE_BIN$source") else null

                    if (reusedEntry) {
                        // the payload is already in the bin, so it is kept as it is and nothing is copied over it
                        copied.add(source)
                        // without a record the file couldn't be restored, so the source must not be removed
                        if (mediaDB.updateDeleted("$RECYCLE_BIN$source", System.currentTimeMillis(), source) > 0) {
                            pathsCnt--
                            reusedBinEntries[source] = ReusedBinEntry(priorRecord)
                        }
                    } else {
                        staging = File.createTempFile("transfer", null, recycleBin)
                        inputStream = openSource()
                        out = staging.outputStream()

                        var copiedSize = 0L
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var bytes = inputStream.read(buffer)
                        while (bytes >= 0) {
                            out.write(buffer, 0, bytes)
                            copiedSize += bytes
                            bytes = inputStream.read(buffer)
                        }

                        out.flush()
                        binFile.parentFile?.mkdirs()

                        if (sourceSize == copiedSize && staging.renameTo(binFile)) {
                            copied.add(source)
                            rememberRecycleBinCopy(source, binFile)
                            // without a record the file couldn't be restored, so the source must not be removed
                            if (mediaDB.updateDeleted("$RECYCLE_BIN$source", System.currentTimeMillis(), source) > 0) {
                                pathsCnt--
                            }
                        }
                    }
                } catch (e: Exception) {
                    showErrorToast(e)
                    revertRecycleBinCopies(copied)
                    runOnUiThread {
                        callback?.invoke(false)
                    }
                    return@ensureBackgroundThread
                } finally {
                    inputStream?.close()
                    out?.close()
                    staging?.delete()
                }
            } else {
                val file = File(source)
                val internalFile = File(recycleBinPath, source)
                val lastModified = file.lastModified()
                try {
                    // checked before anything is written, so the earlier file and its record stay as they are
                    if (isRefusedByRecycleBin(source)) {
                        continue
                    }

                    // the bin lists its files from the database, so the record has to exist before the move
                    val medium = findOrCreateMedium(source)
                    if (medium == null) {
                        continue
                    }

                    // an identical entry is already in the bin (checked above), so it is reused: its payload is left
                    // untouched and the source stays in place, which means it can never be undone as our own copy
                    val reusedEntry = file.exists() && internalFile.exists()
                    // read before the record is replaced, a failed delete of the source puts it back
                    val priorRecord = if (reusedEntry) mediaDB.getDeletedMediaFromFullPath("$RECYCLE_BIN$source") else null

                    var renamed = false
                    val moved = when {
                        reusedEntry -> true
                        tryMove -> {
                            internalFile.parentFile?.mkdirs()
                            if (file.renameTo(internalFile)) {
                                renamed = true
                                true
                            } else {
                                file.copyThroughStaging(internalFile, recycleBin)
                            }
                        }

                        else -> file.copyThroughStaging(internalFile, recycleBin)
                    }

                    if (moved && commitRecycleBinMove(source, medium, file, internalFile, renamed, reusedEntry)) {
                        pathsCnt--
                        if (renamed) {
                            movedByRename.add(source)
                        } else {
                            copied.add(source)
                        }

                        if (!reusedEntry && config.keepLastModified && lastModified != 0L) {
                            internalFile.setLastModified(lastModified)
                        }

                        if (reusedEntry) {
                            reusedBinEntries[source] = ReusedBinEntry(priorRecord)
                        } else if (!renamed) {
                            rememberRecycleBinCopy(source, internalFile)
                        }
                    }
                } catch (e: Exception) {
                    showErrorToast(e)
                    revertRecycleBinCopies(copied)
                    runOnUiThread {
                        callback?.invoke(false)
                    }
                    return@ensureBackgroundThread
                }
            }
        }

        // callers remove no source after a failure
        if (pathsCnt != 0) {
            revertRecycleBinCopies(copied)
        }

        if (movedByRename.isNotEmpty()) {
            rescanPaths(movedByRename) {
                runOnUiThread {
                    callback?.invoke(pathsCnt == 0)
                }
            }
        } else {
            runOnUiThread {
                callback?.invoke(pathsCnt == 0)
            }
        }
    }
}

// Undoes the bin copy and its record for every source that is still there. Sources that are gone keep both,
// they are what the file gets restored from. onDone runs when every rollback went through, otherwise onFailed
// gets the sources that could not be rolled back. Nothing retries them: their bin entry stays a valid, restorable
// one, and the next move of the same source starts from scratch.
fun BaseSimpleActivity.revertRecycleBinCopies(
    paths: List<String>,
    onFailed: (failedPaths: List<String>) -> Unit = {},
    onDone: () -> Unit = {}
) {
    ensureBackgroundThread {
        val failed = ArrayList<String>()
        paths.forEach { source ->
            try {
                val binFile = File(recycleBinPath, source)
                val sourceRemains = getDoesFilePathExist(source, config.OTGPath)
                if (!sourceRemains) {
                    recycleBinCopies.remove(source)
                    unverifiableBinCopies.remove(source)
                    reusedBinEntries.remove(source)
                    return@forEach
                }

                // a reused entry keeps its payload, only the record this operation replaced is put back
                val reusedEntry = reusedBinEntries[source]
                if (reusedEntry != null) {
                    mediaDB.updateDeleted(source, 0, "$RECYCLE_BIN$source")
                    reusedEntry.priorRecord?.let { mediaDB.insert(it) }
                    reusedBinEntries.remove(source, reusedEntry)
                    return@forEach
                }

                // only the copy made by this operation is undone, a bin file that isn't it is an earlier deletion
                val ownCopy = recycleBinCopies[source]
                // the copy was made by this operation but its identity couldn't be read, so it can't be told from an
                // earlier deletion: both it and its record are kept and the rollback is reported as incomplete
                val binCopyPresent = ownCopy != null && binFile.exists()
                // read once, so the check and the rollback act on the same answer
                val binIdentity = if (binCopyPresent) binFile.copyIdentity() else null
                val unverifiable = unverifiableBinCopies.remove(source) || (binCopyPresent && binIdentity == null)
                if (unverifiable) {
                    failed.add(source)
                    return@forEach
                }

                if (binCopyPresent && binIdentity == ownCopy) {
                    val binPath = "$RECYCLE_BIN$source"
                    mediaDB.updateDeleted(source, 0, binPath)
                    if (binFile.delete() || !binFile.exists()) {
                        recycleBinCopies.remove(source, ownCopy)
                    } else {
                        // the copy is still there, so its record goes back to the bin to keep it restorable. It stays
                        // registered as ours only until the next move of this source clears it, nothing retries it
                        mediaDB.updateDeleted(binPath, System.currentTimeMillis(), source)
                        failed.add(source)
                    }
                } else if (binCopyPresent) {
                    // the bin file isn't the copy this operation made, so it is left untouched. Only the record goes
                    // back to the source, and the rollback is reported as incomplete
                    mediaDB.updateDeleted(source, 0, "$RECYCLE_BIN$source")
                    failed.add(source)
                }
            } catch (e: Exception) {
                // the copy and its record are kept when in doubt
                showErrorToast(e)
                failed.add(source)
            }
        }
        runOnUiThread {
            if (failed.isEmpty()) {
                onDone()
            } else {
                onFailed(failed)
            }
        }
    }
}

// for screens that drop files from view right away, they have to ask before doing that. A check that can't be done
// is neither a clash nor an accept: onCheckFailed runs and onAccepted doesn't, so nothing is dropped and the
// person can try again.
fun BaseSimpleActivity.checkRecycleBinAccepts(
    paths: List<String>,
    onCheckFailed: () -> Unit = { toast(org.fossify.commons.R.string.unknown_error_occurred) },
    onNameClash: () -> Unit = {},
    onAccepted: () -> Unit
) {
    ensureBackgroundThread {
        var refusedPath: String? = null
        var checkFailed = false
        try {
            refusedPath = paths.firstOrNull { isRefusedByRecycleBin(it) }
        } catch (e: Exception) {
            checkFailed = true
        }

        val clashingPath = refusedPath
        when {
            checkFailed -> runOnUiThread { onCheckFailed() }
            clashingPath != null -> runOnUiThread {
                onNameClash()
                showRecycleBinNameClashDialog(clashingPath.getFilenameFromPath())
            }
            else -> runOnUiThread { onAccepted() }
        }
    }
}

private fun BaseSimpleActivity.showRecycleBinNameClashDialog(filename: String) {
    ConfirmationDialog(
        activity = this,
        message = getString(R.string.recycle_bin_name_clash, filename),
        positive = org.fossify.commons.R.string.ok,
        negative = 0
    ) {}
}

// Identifies the bin file a move created, so a rollback can tell it from an earlier deletion of the same path
// without comparing contents with a source that may have changed in the meantime.
private data class RecycleBinCopy(val fileKey: Any?, val length: Long, val lastModified: Long)

private val recycleBinCopies = ConcurrentHashMap<String, RecycleBinCopy>()

// Sources whose bin copy was made by a move but whose identity couldn't be captured afterwards.
private val unverifiableBinCopies: MutableSet<String> = ConcurrentHashMap.newKeySet()

// An identical entry that was already in the bin and got reused by a move. Its payload is never touched, so only
// the record needs undoing: priorRecord is what the move replaced, or null if the payload had no record.
private data class ReusedBinEntry(val priorRecord: org.fossify.gallery.models.Medium?)

private val reusedBinEntries = ConcurrentHashMap<String, ReusedBinEntry>()

private fun File.copyIdentity(): RecycleBinCopy? {
    return try {
        val attributes = Files.readAttributes(toPath(), BasicFileAttributes::class.java)
        RecycleBinCopy(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime().toMillis())
    } catch (e: Exception) {
        null
    }
}

private fun rememberRecycleBinCopy(source: String, binFile: File) {
    val identity = binFile.copyIdentity()
    if (identity != null) {
        recycleBinCopies[source] = identity
        unverifiableBinCopies.remove(source)
    } else {
        recycleBinCopies.remove(source)
        unverifiableBinCopies.add(source)
    }
}

private fun BaseSimpleActivity.isRefusedByRecycleBin(source: String): Boolean {
    val binFile = File(recycleBinPath, source)
    if (!binFile.exists()) {
        return false
    }

    val otgPath = config.OTGPath
    return if (otgPath.isNotEmpty() && source.startsWith(otgPath)) {
        val document = getSomeDocumentFile(source) ?: return false
        binFile.holdsOtherContent(document.getItemSize(true)) { contentResolver.openInputStream(document.uri)!! }
    } else {
        val file = File(source)
        file.exists() && binFile.holdsOtherContent(file.length()) { file.inputStream() }
    }
}

// The bin path is also the restore path, so the bin can only keep one file per original path.
// An identical file may take its place, which keeps retrying a partly failed move possible.
private fun File.holdsOtherContent(sourceSize: Long, openSource: () -> InputStream): Boolean {
    if (length() != sourceSize) {
        return true
    }

    DataInputStream(openSource()).use { source ->
        inputStream().use { binned ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = binned.read(buffer)
            while (count >= 0) {
                val expected = ByteArray(count).also { source.readFully(it) }
                if (!buffer.copyOf(count).contentEquals(expected)) {
                    return true
                }
                count = binned.read(buffer)
            }
        }
    }
    return false
}

// a failed or interrupted copy must not stay under the bin path, it would block that path from then on
private fun File.copyThroughStaging(target: File, stagingDir: File): Boolean {
    val staging = File.createTempFile("transfer", null, stagingDir)
    return try {
        copyTo(staging, overwrite = true)
        target.parentFile?.mkdirs()
        staging.renameTo(target)
    } finally {
        staging.delete()
    }
}

private fun BaseSimpleActivity.findOrCreateMedium(path: String): org.fossify.gallery.models.Medium? {
    return try {
        val existing = mediaDB.getMediaFromFullPaths(listOf(path)).firstOrNull()
        val file = File(path)
        if (existing != null || !file.exists()) {
            existing
        } else {
            createMediumFromPath(path, file.lastModified(), file.lastModified()).also { mediaDB.insert(it) }
        }
    } catch (e: Exception) {
        null
    }
}

// A file only counts as binned once its record is marked as deleted. If that fails the move is undone,
// or, when the file can't be put back, a deleted record is written so it can still be restored.
private fun BaseSimpleActivity.commitRecycleBinMove(
    source: String,
    medium: org.fossify.gallery.models.Medium,
    file: File,
    internalFile: File,
    renamed: Boolean,
    reusedEntry: Boolean
): Boolean {
    val binPath = "$RECYCLE_BIN$source"
    val deletedTS = System.currentTimeMillis()
    val recorded = try {
        mediaDB.updateDeleted(binPath, deletedTS, source) > 0
    } catch (e: Exception) {
        false
    }
    if (recorded) {
        return true
    }

    val sourceIntact = try {
        if (renamed) {
            file.parentFile?.mkdirs()
            internalFile.renameTo(file) || (internalFile.copyRecursively(file, true) && internalFile.deleteRecursively())
        } else {
            // only a copy was made, the source is still in place; a reused entry was there before this move
            if (!reusedEntry) {
                internalFile.deleteRecursively()
            }
            true
        }
    } catch (e: Exception) {
        !renamed
    }
    if (sourceIntact) {
        return false
    }

    return try {
        mediaDB.insert(medium.copy(id = null, path = binPath, deletedTS = deletedTS))
        true
    } catch (e: Exception) {
        false
    }
}

fun BaseSimpleActivity.restoreRecycleBinPath(path: String, callback: () -> Unit) {
    restoreRecycleBinPaths(arrayListOf(path), callback)
}

fun BaseSimpleActivity.restoreRecycleBinPaths(paths: ArrayList<String>, callback: () -> Unit) {
    ensureBackgroundThread {
        val newPaths = ArrayList<String>()
        var shownRestoringToPictures = false
        for (source in paths) {
            var destination = source.removePrefix(recycleBinPath)

            val destinationParent = destination.getParentPath()
            if (isRestrictedWithSAFSdk30(destinationParent) && !isInDownloadDir(destinationParent)) {
                // if the file is not writeable on SDK30+, change it to Pictures
                val picturesDirectory = getPicturesDirectoryPath(destination)
                destination = File(picturesDirectory, destination.getFilenameFromPath()).path
                if (!shownRestoringToPictures) {
                    toast(getString(R.string.restore_to_path, humanizePath(picturesDirectory)))
                    shownRestoringToPictures = true
                }
            }

            val lastModified = File(source).lastModified()

            val isShowingSAF = handleSAFDialog(destination) {}
            if (isShowingSAF) {
                return@ensureBackgroundThread
            }

            val isShowingSAFSdk30 = handleSAFDialogSdk30(destination) {}
            if (isShowingSAFSdk30) {
                return@ensureBackgroundThread
            }

            if (getDoesFilePathExist(destination)) {
                val newFile = getAlternativeFile(File(destination))
                destination = newFile.path
            }

            var inputStream: InputStream? = null
            var out: OutputStream? = null
            try {
                out = getFileOutputStreamSync(destination, source.getMimeType())
                inputStream = getFileInputStreamSync(source)

                var copiedSize = 0L
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var bytes = inputStream!!.read(buffer)
                while (bytes >= 0) {
                    out!!.write(buffer, 0, bytes)
                    copiedSize += bytes
                    bytes = inputStream.read(buffer)
                }

                out?.flush()

                if (File(source).length() == copiedSize) {
                    mediaDB.updateDeleted(destination.removePrefix(recycleBinPath), 0, "$RECYCLE_BIN${source.removePrefix(recycleBinPath)}")
                }
                newPaths.add(destination)

                if (config.keepLastModified && lastModified != 0L) {
                    File(destination).setLastModified(lastModified)
                }
            } catch (e: Exception) {
                showErrorToast(e)
            } finally {
                inputStream?.close()
                out?.close()
            }
        }

        runOnUiThread {
            callback()
        }

        rescanPaths(newPaths) {
            fixDateTaken(newPaths, false)
        }
    }
}

fun BaseSimpleActivity.emptyTheRecycleBin(callback: ((success: Boolean) -> Unit)? = null) {
    ensureBackgroundThread {
        val success = try {
            // deleteRecursively reports most failures through its result instead of throwing
            val allDeleted = recycleBin.deleteRecursively()
            if (allDeleted) {
                mediaDB.clearRecycleBin()
                directoryDB.deleteRecycleBin()
            }
            allDeleted
        } catch (e: Exception) {
            false
        }

        if (success) {
            toast(org.fossify.commons.R.string.recycle_bin_emptied)
        } else {
            // forget only the files that are already gone, the remaining ones can still be restored
            getUpdatedDeletedMedia().filterNot { File(it.path).exists() }.forEach { deleteDBPath(it.path) }
            toast(org.fossify.commons.R.string.unknown_error_occurred)
        }
        callback?.invoke(success)
    }
}

fun BaseSimpleActivity.emptyAndDisableTheRecycleBin(callback: (success: Boolean) -> Unit) {
    ensureBackgroundThread {
        emptyTheRecycleBin { success ->
            if (success) {
                config.useRecycleBin = false
            }
            callback(success)
        }
    }
}

fun BaseSimpleActivity.showRecycleBinEmptyingDialog(callback: () -> Unit) {
    ConfirmationDialog(
        this,
        "",
        org.fossify.commons.R.string.empty_recycle_bin_confirmation,
        org.fossify.commons.R.string.yes,
        org.fossify.commons.R.string.no
    ) {
        callback()
    }
}

fun BaseSimpleActivity.showRestoreConfirmationDialog(count: Int, callback: () -> Unit) {
    ConfirmationDialog(
        activity = this,
        message = resources.getQuantityString(R.plurals.restore_confirmation, count, count),
        positive = org.fossify.commons.R.string.yes,
        negative = org.fossify.commons.R.string.no
    ) {
        callback()
    }
}

fun Activity.getRealDisplaySize(): Point {
    return if (isRPlus()) {
        val bounds = windowManager.currentWindowMetrics.bounds
        Point(bounds.width(), bounds.height())
    } else {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        Point(metrics.widthPixels, metrics.heightPixels)
    }
}

fun Activity.hasNavBar(): Boolean {
    return if (isRPlus()) {
        val navBarInsets = windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
        navBarInsets.bottom > 0 || navBarInsets.left > 0 || navBarInsets.right > 0
    } else {
        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay

        val realDisplayMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(realDisplayMetrics)

        val displayMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getMetrics(displayMetrics)

        (realDisplayMetrics.widthPixels - displayMetrics.widthPixels > 0) || (realDisplayMetrics.heightPixels - displayMetrics.heightPixels > 0)
    }
}

fun AppCompatActivity.fixDateTaken(
    paths: ArrayList<String>,
    showToasts: Boolean,
    hasRescanned: Boolean = false,
    callback: (() -> Unit)? = null
) {
    val batchSize = 50
    if (showToasts && !hasRescanned) {
        toast(R.string.fixing)
    }

    val pathsToRescan = ArrayList<String>()
    try {
        var didUpdateFile = false
        val operations = ArrayList<ContentProviderOperation>()

        ensureBackgroundThread {
            val dateTakens = ArrayList<DateTaken>()

            for (path in paths) {
                try {
                    val dateTime: String = ExifInterface(path).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?: ExifInterface(path).getAttribute(ExifInterface.TAG_DATETIME) ?: continue

                    // some formats contain a "T" in the middle, some don't
                    // sample dates: 2015-07-26T14:55:23, 2018:09:05 15:09:05
                    val t = if (dateTime.substring(10, 11) == "T") "\'T\'" else " "
                    val separator = dateTime.substring(4, 5)
                    val format = "yyyy${separator}MM${separator}dd${t}kk:mm:ss"
                    val formatter = SimpleDateFormat(format, Locale.getDefault())
                    val timestamp = formatter.parse(dateTime)?.time ?: continue

                    val uri = getFileUri(path)
                    ContentProviderOperation.newUpdate(uri).apply {
                        val selection = "${Images.Media.DATA} = ?"
                        val selectionArgs = arrayOf(path)
                        withSelection(selection, selectionArgs)
                        withValue(Images.Media.DATE_TAKEN, timestamp)
                        operations.add(build())
                    }

                    if (operations.size % batchSize == 0) {
                        contentResolver.applyBatch(MediaStore.AUTHORITY, operations)
                        operations.clear()
                    }

                    mediaDB.updateFavoriteDateTaken(path, timestamp)
                    didUpdateFile = true

                    val dateTaken = DateTaken(
                        null,
                        path,
                        path.getFilenameFromPath(),
                        path.getParentPath(),
                        timestamp,
                        (System.currentTimeMillis() / 1000).toInt(),
                        File(path).lastModified()
                    )
                    dateTakens.add(dateTaken)
                    if (!hasRescanned && getFileDateTaken(path) == 0L) {
                        pathsToRescan.add(path)
                    }
                } catch (e: Exception) {
                    continue
                }
            }

            if (!didUpdateFile) {
                if (showToasts) {
                    toast(R.string.no_date_takens_found)
                }

                runOnUiThread {
                    callback?.invoke()
                }
                return@ensureBackgroundThread
            }

            val resultSize = contentResolver.applyBatch(MediaStore.AUTHORITY, operations).size
            if (resultSize == 0) {
                didUpdateFile = false
            }

            if (hasRescanned || pathsToRescan.isEmpty()) {
                if (dateTakens.isNotEmpty()) {
                    dateTakensDB.insertAll(dateTakens)
                }

                runOnUiThread {
                    if (showToasts) {
                        toast(if (didUpdateFile) R.string.dates_fixed_successfully else org.fossify.commons.R.string.unknown_error_occurred)
                    }

                    callback?.invoke()
                }
            } else {
                rescanPaths(pathsToRescan) {
                    fixDateTaken(paths, showToasts, true, callback)
                }
            }
        }
    } catch (e: Exception) {
        if (showToasts) {
            showErrorToast(e)
        }
    }
}

fun BaseSimpleActivity.saveRotatedImageToFile(oldPath: String, newPath: String, degrees: Int, showToasts: Boolean, callback: () -> Unit) {
    var newDegrees = degrees
    if (newDegrees < 0) {
        newDegrees += 360
    }

    if (oldPath == newPath && oldPath.isJpg()) {
        if (tryRotateByExif(oldPath, newDegrees, showToasts, callback)) {
            return
        }
    }

    val tmpPath = "$recycleBinPath/.tmp_${newPath.getFilenameFromPath()}"
    val tmpFileDirItem = FileDirItem(tmpPath, tmpPath.getFilenameFromPath())
    try {
        getFileOutputStream(tmpFileDirItem) {
            if (it == null) {
                if (showToasts) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                }
                return@getFileOutputStream
            }

            val oldLastModified = File(oldPath).lastModified()
            if (oldPath.isJpg()) {
                copyFile(oldPath, tmpPath)
                saveExifRotation(ExifInterface(tmpPath), newDegrees)
            } else {
                val inputstream = getFileInputStreamSync(oldPath)
                val bitmap = BitmapFactory.decodeStream(inputstream)
                saveFile(tmpPath, bitmap, it as FileOutputStream, newDegrees)
            }

            copyFile(tmpPath, newPath)
            rescanPaths(arrayListOf(newPath))
            fileRotatedSuccessfully(newPath, oldLastModified)

            it.flush()
            it.close()
            callback.invoke()
        }
    } catch (e: OutOfMemoryError) {
        if (showToasts) {
            toast(org.fossify.commons.R.string.out_of_memory_error)
        }
    } catch (e: Exception) {
        if (showToasts) {
            showErrorToast(e)
        }
    } finally {
        tryDeleteFileDirItem(tmpFileDirItem, false, true)
    }
}

fun Activity.tryRotateByExif(path: String, degrees: Int, showToasts: Boolean, callback: () -> Unit): Boolean {
    return try {
        val file = File(path)
        val oldLastModified = file.lastModified()
        if (saveImageRotation(path, degrees)) {
            fileRotatedSuccessfully(path, oldLastModified)
            callback.invoke()
            if (showToasts) {
                toast(org.fossify.commons.R.string.file_saved)
            }
            true
        } else {
            false
        }
    } catch (e: Exception) {
        // lets not show IOExceptions, rotating is saved just fine even with them
        if (showToasts && e !is IOException) {
            showErrorToast(e)
        }
        false
    }
}

fun Activity.fileRotatedSuccessfully(path: String, lastModified: Long) {
    if (config.keepLastModified && lastModified != 0L) {
        File(path).setLastModified(lastModified)
        updateLastModified(path, lastModified)
    }

    Picasso.get().invalidate(path.getFileKey(lastModified))
    // we cannot refresh a specific image in Glide Cache, so just clear it all
    val glide = Glide.get(applicationContext)
    glide.clearDiskCache()
    runOnUiThread {
        glide.clearMemory()
    }
}

fun BaseSimpleActivity.copyFile(source: String, destination: String) {
    var inputStream: InputStream? = null
    var out: OutputStream? = null
    try {
        out = getFileOutputStreamSync(destination, source.getMimeType())
        inputStream = getFileInputStreamSync(source)
        inputStream!!.copyTo(out!!)
    } catch (e: Exception) {
        showErrorToast(e)
    } finally {
        inputStream?.close()
        out?.close()
    }
}

fun BaseSimpleActivity.ensureWriteAccess(path: String, callback: () -> Unit) {
    when {
        isRestrictedSAFOnlyRoot(path) -> {
            handleAndroidSAFDialog(path) {
                if (!it) {
                    return@handleAndroidSAFDialog
                }
                callback.invoke()
            }
        }

        needsStupidWritePermissions(path) -> {
            handleSAFDialog(path) {
                if (!it) {
                    return@handleSAFDialog
                }
                callback()
            }
        }

        isAccessibleWithSAFSdk30(path) -> {
            handleSAFDialogSdk30(path) {
                if (!it) {
                    return@handleSAFDialogSdk30
                }
                callback()
            }
        }

        else -> {
            callback()
        }
    }
}

fun BaseSimpleActivity.launchResizeMultipleImagesDialog(paths: List<String>, callback: (() -> Unit)? = null) {
    ensureBackgroundThread {
        val imagePaths = mutableListOf<String>()
        val imageSizes = mutableListOf<Point>()
        for (path in paths) {
            val size = path.getImageResolution(this)
            if (size != null) {
                imagePaths.add(path)
                imageSizes.add(size)
            }
        }

        runOnUiThread {
            ResizeMultipleImagesDialog(this, imagePaths, imageSizes) {
                callback?.invoke()
            }
        }
    }
}

fun BaseSimpleActivity.launchResizeImageDialog(path: String, callback: (() -> Unit)? = null) {
    val originalSize = path.getImageResolution(this) ?: return
    ResizeWithPathDialog(this, originalSize, path) { newSize, newPath ->
        ensureBackgroundThread {
            val file = File(newPath)
            val pathLastModifiedMap = mapOf(file.absolutePath to file.lastModified())
            try {
                resizeImage(path, newPath, newSize) { success ->
                    if (success) {
                        toast(org.fossify.commons.R.string.file_saved)

                        val paths = arrayListOf(file.absolutePath)
                        rescanPathsAndUpdateLastModified(paths, pathLastModifiedMap) {
                            runOnUiThread {
                                callback?.invoke()
                            }
                        }
                    } else {
                        toast(R.string.image_editing_failed)
                    }
                }
            } catch (e: OutOfMemoryError) {
                toast(org.fossify.commons.R.string.out_of_memory_error)
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }
}

fun BaseSimpleActivity.resizeImage(oldPath: String, newPath: String, size: Point, callback: (success: Boolean) -> Unit) {
    var oldExif: ExifInterface?
    val inputStream = contentResolver.openInputStream(Uri.fromFile(File(oldPath)))
    oldExif = ExifInterface(inputStream!!)

    val newBitmap = Glide.with(applicationContext).asBitmap().load(oldPath).submit(size.x, size.y).get()

    val newFile = File(newPath)
    val newFileDirItem = FileDirItem(newPath, newPath.getFilenameFromPath())
    getFileOutputStream(newFileDirItem, true) { out ->
        if (out != null) {
            out.use {
                try {
                    newBitmap.compress(newFile.absolutePath.getCompressionFormat(), 90, out)

                    val newExif = ExifInterface(newFile.absolutePath)
                    oldExif.copyNonDimensionAttributesTo(newExif)
                } catch (ignored: Exception) {
                }

                callback(true)
            }
        } else {
            callback(false)
        }
    }
}

fun BaseSimpleActivity.rescanPathsAndUpdateLastModified(paths: ArrayList<String>, pathLastModifiedMap: Map<String, Long>, callback: () -> Unit) {
    fixDateTaken(paths, false)
    for (path in paths) {
        val file = File(path)
        val lastModified = pathLastModifiedMap[path]
        if (config.keepLastModified && lastModified != null && lastModified != 0L) {
            File(file.absolutePath).setLastModified(lastModified)
            updateLastModified(file.absolutePath, lastModified)
        }
    }
    rescanPaths(paths, callback)
}

fun saveFile(path: String, bitmap: Bitmap, out: FileOutputStream, degrees: Int) {
    val matrix = Matrix()
    matrix.postRotate(degrees.toFloat())
    val bmp = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    bmp.compress(path.getCompressionFormat(), 90, out)
}

fun Activity.getShortcutImage(tmb: String, drawable: Drawable, callback: () -> Unit) {
    ensureBackgroundThread {
        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .skipMemoryCache(true)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .fitCenter()

        val size = resources.getDimension(org.fossify.commons.R.dimen.shortcut_size).toInt()
        val builder = Glide.with(applicationContext)
            .asDrawable()
            .load(tmb)
            .apply(options)
            .centerCrop()
            .submit(size, size)

        try {
            (drawable as LayerDrawable).setDrawableByLayerId(R.id.shortcut_image, builder.get())
        } catch (e: Exception) {
        }

        runOnUiThread {
            callback()
        }
    }
}

fun Activity.showFileOnMap(path: String) {
    val exif = try {
        if (path.startsWith("content://")) {
            ExifInterface(contentResolver.openInputStream(path.toUri())!!)
        } else {
            ExifInterface(path)
        }
    } catch (e: Exception) {
        showErrorToast(e)
        return
    }

    val latLon = exif.latLong
    if (latLon != null) {
        showLocationOnMap("${latLon[0]}, ${latLon[1]}")
    } else {
        toast(R.string.unknown_location)
    }
}

fun Activity.handleExcludedFolderPasswordProtection(callback: () -> Unit) {
    if (config.isExcludedPasswordProtectionOn) {
        SecurityDialog(this, config.excludedPasswordHash, config.excludedProtectionType) { _, _, success ->
            if (success) {
                callback()
            }
        }
    } else {
        callback()
    }
}

fun Activity.openRecycleBin() {
    Intent(this, MediaActivity::class.java).apply {
        putExtra(DIRECTORY, RECYCLE_BIN)
        startActivity(this)
    }
}

fun BaseSimpleActivity.writeBitmapToCache(
    source: Uri,
    bitmap: Bitmap,
    callback: (path: String?) -> Unit
) {
    val bytes = ByteArrayOutputStream()
    bitmap.compress(CompressFormat.PNG, 0, bytes)

    val folder = File(cacheDir, TEMP_FOLDER_NAME)
    if (!folder.exists()) {
        if (!folder.mkdir()) {
            callback(null)
            return
        }
    }

    val filename = applicationContext.getFilenameFromContentUri(source)
        ?: "tmp-${System.currentTimeMillis()}.jpg"
    val newPath = "$folder/$filename"
    val fileDirItem = FileDirItem(newPath, filename)
    getFileOutputStream(fileDirItem, true) {
        if (it != null) {
            try {
                it.write(bytes.toByteArray())
                callback(newPath)
            } catch (_: Exception) {
                callback(null)
            } finally {
                it.close()
            }
        } else {
            callback(null)
        }
    }
}

fun BaseSimpleActivity.ensureWritablePath(
    targetPath: String,
    confirmOverwrite: Boolean = true,
    onCancel: (() -> Unit)? = null,
    callback: (String) -> Unit,
) {
    fun proceedAfterGrants() {
        handleSAFDialogSdk30(targetPath) { granted ->
            if (!granted) {
                onCancel?.invoke()
                return@handleSAFDialogSdk30
            }
            callback(targetPath)
        }
    }

    fun requestGrantsThenProceed() {
        if (isRPlus() && !isExternalStorageManager()) {
            val fileDirItem = arrayListOf(File(targetPath).toFileDirItem(this))
            val fileUris = getFileUrisFromFileDirItems(fileDirItem)
            updateSDK30Uris(fileUris) { success ->
                if (success) proceedAfterGrants() else onCancel?.invoke()
            }
        } else {
            proceedAfterGrants()
        }
    }

    if (confirmOverwrite && getDoesFilePathExist(targetPath)) {
        val title = String.format(
            getString(org.fossify.commons.R.string.file_already_exists_overwrite),
            targetPath.getFilenameFromPath()
        )
        ConfirmationDialog(this, title) {
            requestGrantsThenProceed()
        }
    } else {
        requestGrantsThenProceed()
    }
}

fun Activity.proposeNewFilePath(uri: Uri): Pair<String, Boolean> {
    var newPath = applicationContext.getRealPathFromURI(uri) ?: ""
    if (newPath.startsWith("/mnt/")) {
        newPath = ""
    }

    var shouldAppendFilename = true
    if (newPath.isEmpty()) {
        val filename = applicationContext.getFilenameFromContentUri(uri) ?: ""
        if (filename.isNotEmpty()) {
            val path = if (intent.extras?.containsKey(REAL_FILE_PATH) == true) {
                intent.getStringExtra(REAL_FILE_PATH)?.getParentPath()
            } else {
                internalStoragePath
            }
            newPath = "$path/$filename"
            shouldAppendFilename = false
        }
    }

    if (newPath.isEmpty()) {
        newPath = "$internalStoragePath/${getCurrentFormattedDateTime()}.${
            uri.toString().getFilenameExtension()
        }"
        shouldAppendFilename = false
    }

    return Pair(newPath, shouldAppendFilename)
}

@Suppress("DEPRECATION")
fun Activity.suppressNextTransition(isClose: Boolean = false) {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val type = if (isClose) Activity.OVERRIDE_TRANSITION_CLOSE else Activity.OVERRIDE_TRANSITION_OPEN
        overrideActivityTransition(type, 0, 0)
    } else {
        overridePendingTransition(0, 0)
    }
}

@Suppress("DEPRECATION")
fun Activity.finishWithoutTransition() {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        finish()
    } else {
        finish()
        overridePendingTransition(0, 0)
    }
}

fun Activity.noAnimationBundle(): android.os.Bundle {
    return android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
}

// null skips the destination check: Commons already verified the copy it saved under an unknown name
private fun expectedPathAfterMove(sourcePath: String, destination: String?, movedPaths: Map<String, String>?): String? {
    if (movedPaths is MovedPaths && sourcePath in movedPaths.unnamedSources) {
        return null
    }
    return movedPaths?.get(sourcePath) ?: destination?.let { "$it/${sourcePath.getFilenameFromPath()}" }
}
