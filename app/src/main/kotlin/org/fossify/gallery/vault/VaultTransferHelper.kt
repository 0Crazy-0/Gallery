package org.fossify.gallery.vault

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.activities.VaultActivity
import org.fossify.gallery.dialogs.BusyOverlay
import java.io.File

/**
 * What a move into the vault managed to take: the folders that were gone through and have nothing left now, and the
 * files still outside.
 */
internal class VaultMoveSummary(
    private val clearedFolders: Set<String>,
    private val leftBehind: List<String>,
    val movedFiles: Set<String> = emptySet()
) {
    /** Whether all of [path] was part of the move and no photo or video of it is left outside. */
    fun hasMoved(path: String): Boolean {
        return path in clearedFolders && leftBehind.none { it.startsWith("$path/") }
    }
}

/** Moves selected folders or media into the vault, confirming counts and non-media skips before importing. */
internal object VaultTransferHelper {

    /**
     * Moves selected folders or media into the vault, confirming counts and non-media skips before importing.
     * [onComplete] runs only after at least one import finishes, even if not everything could be moved, so anything
     * that depends on that has to be checked against its [VaultMoveSummary]. On the other hand, [onFinished] runs when
     * every outcome of the request is
     * settled, including failures, cancelled confirmations and empty plans. Returns true when the request was handed
     * off to [VaultActivity] and will finish there instead.
     */
    fun moveToVault(
        activity: Activity,
        folderPaths: List<String>,
        filePaths: List<String>,
        clearLegacyLocks: Boolean = false,
        onFinished: () -> Unit = {},
        onComplete: (VaultMoveSummary) -> Unit = {}
    ): Boolean {
        if (folderPaths.isEmpty() && filePaths.isEmpty()) {
            onFinished()
            return false
        }
        val vault = Vault.getInstance(activity)
        val depositMode = !vault.session.isUnlocked
        if (depositMode && (!vault.exists || !vault.canDepositWhileLocked)) {
            activity.startActivity(
                Intent(activity, VaultActivity::class.java).apply {
                    if (folderPaths.isNotEmpty()) {
                        putStringArrayListExtra(VaultActivity.EXTRA_IMPORT_FOLDERS, ArrayList(folderPaths))
                    }
                    if (filePaths.isNotEmpty()) {
                        putStringArrayListExtra(VaultActivity.EXTRA_IMPORT_FILES, ArrayList(filePaths))
                    }
                    if (clearLegacyLocks) {
                        putExtra(VaultActivity.EXTRA_CLEAR_LEGACY_LOCKS, true)
                    }
                }
            )
            return true
        }

        ensureBackgroundThread {
            if (depositMode && (!vault.hasReadableKeys || !vault.canDepositWhileLocked)) {
                activity.runOnUiThread {
                    activity.toast(R.string.vault_unavailable)
                    onFinished()
                }
                return@ensureBackgroundThread
            }
            val folderPlans = folderPaths.mapNotNull { vault.planner.planAlbum(File(it)) }
            val filePlan = if (filePaths.isNotEmpty()) vault.planner.planFiles(filePaths.map(::File)) else null
            val plans = folderPlans + listOfNotNull(filePlan)
            val hadUnsupported = folderPlans.size < folderPaths.size || (filePaths.isNotEmpty() && filePlan == null)
            activity.runOnUiThread {
                if (plans.isEmpty()) {
                    activity.toast(R.string.vault_unsupported_location)
                    onFinished()
                    return@runOnUiThread
                }
                val totalFiles = plans.sumOf { it.files.size }
                val totalSubfolders = folderPlans.sumOf { it.subfolderCount }
                val totalSkipped = plans.sumOf { it.skippedFiles }
                if (totalFiles == 0) {
                    activity.toast(if (hadUnsupported) R.string.vault_unsupported_location else R.string.vault_nothing_to_move)
                    onFinished()
                    return@runOnUiThread
                }
                if (hadUnsupported) {
                    activity.toast(R.string.vault_unsupported_location)
                }

                val label = if (folderPlans.isNotEmpty() && (filePlan == null || filePlan.files.isEmpty())) {
                    if (folderPaths.size == 1) File(folderPaths.first()).name else "${folderPaths.size}"
                } else {
                    null
                }
                val message = buildImportMessage(
                    activity = activity,
                    label = label,
                    subfolders = totalSubfolders,
                    files = totalFiles,
                    skipped = totalSkipped
                )

                VaultDialogs.showImportConfirmationDialog(
                    activity = activity,
                    title = activity.getString(R.string.move_to_vault),
                    message = message,
                    onConfirm = { runImports(activity, plans, depositMode, onComplete, onFinished) },
                    onCancel = onFinished
                )
            }
        }
        return false
    }

    fun moveFoldersToVault(
        activity: Activity,
        folderPaths: List<String>,
        clearLegacyLocks: Boolean = false,
        onFinished: () -> Unit = {},
        onComplete: (VaultMoveSummary) -> Unit = {}
    ): Boolean = moveToVault(activity, folderPaths, emptyList(), clearLegacyLocks, onFinished, onComplete)

    fun moveFilesToVault(
        activity: Activity,
        filePaths: List<String>,
        onFinished: () -> Unit = {},
        onComplete: (VaultMoveSummary) -> Unit = {}
    ): Boolean = moveToVault(activity, emptyList(), filePaths, onFinished = onFinished, onComplete = onComplete)

    private fun runImports(
        activity: Activity,
        plans: List<VaultImportPlan>,
        depositMode: Boolean,
        onComplete: (VaultMoveSummary) -> Unit,
        onFinished: () -> Unit
    ) {
        val vault = Vault.getInstance(activity)
        val busy = BusyOverlay(activity, R.string.vault_moving)
        busy.show()
        ensureBackgroundThread {
            var moved = 0
            var failures = 0
            var completedPlans = 0
            val readFolders = HashSet<String>()
            val leftBehind = ArrayList<String>()
            val movedFiles = HashSet<String>()
            val renamed = ArrayList<String>()
            for (plan in plans) {
                val report = if (depositMode) {
                    if (!vault.hasReadableKeys || !vault.canDepositWhileLocked) {
                        activity.runOnUiThread {
                            busy.dismiss()
                            activity.toast(R.string.vault_unavailable)
                            if (completedPlans > 0) {
                                tellRenamed(activity, renamed) {
                                    complete(activity, readFolders, leftBehind, movedFiles, onComplete, onFinished)
                                }
                            } else {
                                onFinished()
                            }
                        }
                        return@ensureBackgroundThread
                    }
                    vault.deposit.deposit(plan)
                } else {
                    vault.engine.import(plan)
                }
                if (report == null) {
                    activity.runOnUiThread {
                        busy.dismiss()
                        activity.toast(R.string.vault_locked_toast)
                        if (completedPlans > 0) {
                            tellRenamed(activity, renamed) {
                                complete(activity, readFolders, leftBehind, movedFiles, onComplete, onFinished)
                            }
                        } else {
                            onFinished()
                        }
                    }
                    return@ensureBackgroundThread
                }
                moved += report.moved
                failures += report.failures.size
                completedPlans++
                readFolders.addAll(plan.readFolders)
                renamed.addAll(report.renamed)
                for (result in report.results) {
                    if (result.outcome == VaultOutcome.MOVED) {
                        movedFiles.add(result.path)
                    } else {
                        leftBehind.add(result.path)
                    }
                }
            }

            activity.runOnUiThread {
                busy.dismiss()
                if (failures > 0) {
                    activity.toast(activity.getString(R.string.vault_move_partial, moved, failures))
                } else {
                    activity.toast(activity.resources.getQuantityString(R.plurals.vault_moved_count, moved, moved))
                }
                tellRenamed(activity, renamed) {
                    complete(activity, readFolders, leftBehind, movedFiles, onComplete, onFinished)
                }
            }
        }
    }

    /**
     * Says where the files are that could not be moved and were left under another name. [then] runs once that has
     * been read, as what follows may close the screen.
     */
    private fun tellRenamed(activity: Activity, renamed: List<String>, then: () -> Unit) {
        if (renamed.isEmpty()) {
            then()
            return
        }

        val message = activity.getString(R.string.vault_move_renamed_message, renamed.joinToString("\n"))
        if (activity.isFinishing || activity.isDestroyed) {
            activity.toast(message, Toast.LENGTH_LONG)
            then()
        } else {
            val title = activity.getString(R.string.vault_move_renamed_title)
            VaultDialogs.showMessageDialog(activity, title, message, then)
        }
    }

    /** Looks at the folders again, right before whatever depends on them having been emptied. */
    private fun complete(
        activity: Activity,
        readFolders: Set<String>,
        leftBehind: List<String>,
        movedFiles: Set<String>,
        onComplete: (VaultMoveSummary) -> Unit,
        onFinished: () -> Unit
    ) {
        ensureBackgroundThread {
            val cleared = Vault.getInstance(activity).planner.cleared(readFolders)
            activity.runOnUiThread {
                try {
                    onComplete(VaultMoveSummary(cleared, leftBehind, movedFiles))
                } finally {
                    onFinished()
                }
            }
        }
    }

    private fun buildImportMessage(
        activity: Activity,
        label: String?,
        subfolders: Int,
        files: Int,
        skipped: Int
    ): String {
        val filesText = activity.resources.getQuantityString(R.plurals.vault_file_count, files, files)
        val base = when {
            label != null && subfolders > 0 -> {
                val subText = activity.resources.getQuantityString(R.plurals.vault_subfolder_count, subfolders, subfolders)
                activity.getString(R.string.vault_confirm_move_album_subfolders, label, subText, filesText)
            }
            label != null -> {
                activity.getString(R.string.vault_confirm_move_album, label, filesText)
            }
            else -> {
                activity.getString(R.string.vault_confirm_move_files, filesText)
            }
        }

        return if (skipped > 0) {
            val skippedText = activity.resources.getQuantityString(R.plurals.vault_skipped_non_media, skipped, skipped)
            "$base\n\n$skippedText"
        } else {
            base
        }
    }
}
