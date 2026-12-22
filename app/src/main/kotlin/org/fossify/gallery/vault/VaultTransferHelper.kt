package org.fossify.gallery.vault

import android.app.Activity
import android.content.Intent
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.activities.VaultActivity
import java.io.File

/** Moves selected folders or media into the vault, confirming counts and non-media skips before importing. */
internal object VaultTransferHelper {

    fun moveFoldersToVault(
        activity: Activity,
        folderPaths: List<String>,
        onComplete: () -> Unit = {}
    ) {
        if (folderPaths.isEmpty()) {
            return
        }
        val vault = Vault.getInstance(activity)
        if (!vault.session.isUnlocked) {
            activity.startActivity(
                Intent(activity, VaultActivity::class.java).apply {
                    putStringArrayListExtra(VaultActivity.EXTRA_IMPORT_FOLDERS, ArrayList(folderPaths))
                }
            )
            return
        }

        ensureBackgroundThread {
            val plans = folderPaths.mapNotNull { vault.planner.planAlbum(File(it)) }
            activity.runOnUiThread {
                if (plans.isEmpty()) {
                    activity.toast(R.string.vault_unsupported_location)
                    return@runOnUiThread
                }
                val totalFiles = plans.sumOf { it.files.size }
                val totalSubfolders = plans.sumOf { it.subfolderCount }
                val totalSkipped = plans.sumOf { it.skippedFiles }
                if (totalFiles == 0) {
                    activity.toast(R.string.vault_nothing_to_move)
                    return@runOnUiThread
                }

                val message = buildImportMessage(
                    activity = activity,
                    label = if (folderPaths.size == 1) File(folderPaths.first()).name else "${folderPaths.size}",
                    subfolders = totalSubfolders,
                    files = totalFiles,
                    skipped = totalSkipped
                )

                VaultDialogs.showImportConfirmationDialog(
                    activity = activity,
                    title = activity.getString(R.string.move_to_vault),
                    message = message,
                    onConfirm = { runImports(activity, plans, onComplete) }
                )
            }
        }
    }

    fun moveFilesToVault(
        activity: Activity,
        filePaths: List<String>,
        onComplete: () -> Unit = {}
    ) {
        if (filePaths.isEmpty()) {
            return
        }
        val vault = Vault.getInstance(activity)
        if (!vault.session.isUnlocked) {
            activity.startActivity(
                Intent(activity, VaultActivity::class.java).apply {
                    putStringArrayListExtra(VaultActivity.EXTRA_IMPORT_FILES, ArrayList(filePaths))
                }
            )
            return
        }

        ensureBackgroundThread {
            val plan = vault.planner.planFiles(filePaths.map(::File))
            activity.runOnUiThread {
                if (plan == null) {
                    activity.toast(R.string.vault_unsupported_location)
                    return@runOnUiThread
                }
                if (plan.files.isEmpty()) {
                    activity.toast(R.string.vault_nothing_to_move)
                    return@runOnUiThread
                }

                val message = buildImportMessage(
                    activity = activity,
                    label = null,
                    subfolders = 0,
                    files = plan.files.size,
                    skipped = plan.skippedFiles
                )

                VaultDialogs.showImportConfirmationDialog(
                    activity = activity,
                    title = activity.getString(R.string.move_to_vault),
                    message = message,
                    onConfirm = { runImports(activity, listOf(plan), onComplete) }
                )
            }
        }
    }

    private fun runImports(
        activity: Activity,
        plans: List<VaultImportPlan>,
        onComplete: () -> Unit
    ) {
        val vault = Vault.getInstance(activity)
        activity.toast(R.string.vault_moving)
        ensureBackgroundThread {
            var moved = 0
            var failures = 0
            for (plan in plans) {
                val report = vault.engine.import(plan)
                if (report == null) {
                    activity.runOnUiThread { activity.toast(R.string.vault_locked_toast) }
                    return@ensureBackgroundThread
                }
                moved += report.moved
                failures += report.failures.size
            }

            activity.runOnUiThread {
                if (failures > 0) {
                    activity.toast(activity.getString(R.string.vault_move_partial, moved, failures))
                } else {
                    activity.toast(activity.resources.getQuantityString(R.plurals.vault_moved_count, moved, moved))
                }
                onComplete()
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
