package org.fossify.gallery.vault

import android.app.Activity
import android.content.Intent
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.activities.VaultActivity
import org.fossify.gallery.dialogs.BusyOverlay
import java.io.File

/** What a move into the vault managed to take: the [folders] that were gone through, and the files still outside. */
internal class VaultMoveSummary(private val folders: List<String>, private val leftBehind: List<String>) {
    /** Whether [path] was part of the move and none of its photos or videos failed to go. */
    fun hasMoved(path: String): Boolean {
        return folders.any { path == it || path.startsWith("$it/") } && leftBehind.none { it.startsWith("$path/") }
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
            val plannedFolders = folderPaths.mapNotNull { path ->
                vault.planner.planAlbum(File(path))?.let { File(path).absolutePath to it }
            }
            val folderPlans = plannedFolders.map { it.second }
            val filePlan = if (filePaths.isNotEmpty()) vault.planner.planFiles(filePaths.map(::File)) else null
            val plans = plannedFolders + listOfNotNull(filePlan?.let { null to it })
            val hadUnsupported = folderPlans.size < folderPaths.size || (filePaths.isNotEmpty() && filePlan == null)
            activity.runOnUiThread {
                if (plans.isEmpty()) {
                    activity.toast(R.string.vault_unsupported_location)
                    onFinished()
                    return@runOnUiThread
                }
                val totalFiles = plans.sumOf { it.second.files.size }
                val totalSubfolders = folderPlans.sumOf { it.subfolderCount }
                val totalSkipped = plans.sumOf { it.second.skippedFiles }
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
        plans: List<Pair<String?, VaultImportPlan>>,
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
            val folders = ArrayList<String>()
            val leftBehind = ArrayList<String>()
            for ((folder, plan) in plans) {
                val report = if (depositMode) {
                    vault.deposit.deposit(plan)
                } else {
                    vault.engine.import(plan)
                }
                if (report == null) {
                    activity.runOnUiThread {
                        busy.dismiss()
                        activity.toast(R.string.vault_locked_toast)
                        try {
                            if (completedPlans > 0) {
                                onComplete(VaultMoveSummary(folders, leftBehind))
                            }
                        } finally {
                            onFinished()
                        }
                    }
                    return@ensureBackgroundThread
                }
                moved += report.moved
                failures += report.failures.size
                completedPlans++
                folder?.let(folders::add)
                report.results.filter { it.outcome != VaultOutcome.MOVED }.mapTo(leftBehind) { it.path }
            }

            activity.runOnUiThread {
                busy.dismiss()
                if (failures > 0) {
                    activity.toast(activity.getString(R.string.vault_move_partial, moved, failures))
                } else {
                    activity.toast(activity.resources.getQuantityString(R.plurals.vault_moved_count, moved, moved))
                }
                try {
                    onComplete(VaultMoveSummary(folders, leftBehind))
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
