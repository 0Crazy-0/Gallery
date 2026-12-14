package org.fossify.gallery.dialogs

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogConfirmFolderDeletionDetailsBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.FOLDER_SCAN_ITEM_LIMIT
import org.fossify.gallery.helpers.FolderDeletionInspection
import org.fossify.gallery.helpers.NonMediaFiles

class ConfirmFolderDeletionDetailsDialog(
    private val activity: Activity,
    private val inspection: FolderDeletionInspection,
    private val nonMediaFiles: NonMediaFiles,
    private val useRecycleBin: Boolean,
    private val callback: () -> Unit
) {
    companion object {
        private const val SPECIAL_FOLDER_CONFIRM_DELAY_SECONDS = 3
        private const val MILLIS_PER_SECOND = 1000L
    }

    private var dialog: AlertDialog? = null
    private val handler = Handler(Looper.getMainLooper())

    init {
        val binding = DialogConfirmFolderDeletionDetailsBinding.inflate(activity.layoutInflater)
        val summaryText = buildSummaryText()
        if (summaryText != null) {
            binding.subfoldersSummary.text = summaryText
            binding.subfoldersSummary.beVisible()
        }

        val nonMediaText = buildNonMediaText()
        if (nonMediaText != null) {
            if (summaryText == null) {
                (binding.nonMediaSummary.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0
            }
            binding.nonMediaSummary.text = nonMediaText
            binding.nonMediaSummary.beVisible()
        }

        val hasSpecialFolders = inspection.specialFolders.isNotEmpty()
        val hasSummary = summaryText != null || nonMediaText != null
        if (hasSpecialFolders) {
            val errorColor = resolveThemeErrorColor(activity)
            if (!hasSummary) {
                (binding.specialFoldersHeader.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0
            }
            binding.specialFoldersHeader.setTextColor(errorColor)
            binding.specialFoldersHeader.beVisible()

            val systemTag = activity.getString(R.string.system_folder_tag)
            binding.specialFoldersList.text = inspection.specialFolders.joinToString("\n\n") { match ->
                "⚠ ${match.name} ($systemTag)\n${match.path}"
            }
            binding.specialFoldersList.setTextColor(errorColor)
            binding.specialFoldersList.beVisible()
        }

        if (useRecycleBin) {
            if (!hasSummary && !hasSpecialFolders) {
                (binding.recycleBinNote.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0
            }
            // with hidden items shown, they are binned like any other media
            if (activity.config.shouldShowHidden) {
                binding.recycleBinNote.setText(R.string.delete_recycle_bin_hidden_shown_warning)
            }
            binding.recycleBinNote.beVisible()
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.yes) { _, _ -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.no, null)
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    titleId = R.string.confirm_folder_deletion_title
                ) { alertDialog ->
                    dialog = alertDialog
                    alertDialog.setOnDismissListener {
                        handler.removeCallbacksAndMessages(null)
                    }
                    if (hasSpecialFolders) {
                        startConfirmButtonCountdown(alertDialog)
                    }
                }
            }
    }

    private fun buildSummaryText(): String? {
        val resources = activity.resources
        val filesText = formatFilesText()
        if (inspection.subfolderCount > 0) {
            val subfoldersText = if (inspection.subfolderCountCapped) {
                activity.getString(R.string.more_than_subfolders, FOLDER_SCAN_ITEM_LIMIT)
            } else {
                resources.getQuantityString(
                    R.plurals.subfolders_count,
                    inspection.subfolderCount,
                    inspection.subfolderCount
                )
            }

            val namesSummary = formatSampleNames(
                names = inspection.sampleSubfolderNames,
                totalCount = inspection.subfolderCount,
                countCapped = inspection.subfolderCountCapped
            )

            return if (filesText != null) {
                activity.getString(R.string.delete_subfolders_and_files_warning, subfoldersText, namesSummary, filesText)
            } else {
                activity.getString(R.string.delete_subfolders_only_warning, subfoldersText, namesSummary)
            }
        }

        if (filesText != null && inspection.specialFolders.isNotEmpty()) {
            return activity.getString(R.string.delete_files_inside_special_folder_warning, filesText)
        }

        return null
    }

    private fun buildNonMediaText(): String? {
        if (nonMediaFiles.count == 0) {
            return null
        }

        val filesText = if (nonMediaFiles.countCapped) {
            activity.getString(R.string.more_than_non_media_files, FOLDER_SCAN_ITEM_LIMIT)
        } else {
            activity.resources.getQuantityString(
                R.plurals.non_media_files_count,
                nonMediaFiles.count,
                nonMediaFiles.count
            )
        }
        val namesSummary = formatSampleNames(nonMediaFiles.sampleNames, nonMediaFiles.count, nonMediaFiles.countCapped)
        return activity.getString(R.string.delete_non_media_files_warning, filesText, namesSummary)
    }

    private fun formatSampleNames(names: List<String>, totalCount: Int, countCapped: Boolean): String {
        val joinedNames = names.joinToString(", ")
        return when {
            countCapped -> activity.getString(R.string.subfolder_names_capped, joinedNames)
            totalCount > names.size -> {
                activity.getString(R.string.subfolder_names_more, joinedNames, totalCount - names.size)
            }

            else -> joinedNames
        }
    }

    private fun formatFilesText(): String? {
        if (inspection.fileCountIncomplete && !inspection.fileCountCapped) {
            // subfolders past the scan limit were not counted: show a lower bound, or no number at all
            return if (inspection.fileCount > 0) {
                activity.resources.getQuantityString(
                    R.plurals.at_least_files_count,
                    inspection.fileCount,
                    inspection.fileCount
                )
            } else {
                activity.getString(R.string.unknown_files_count)
            }
        }

        if (inspection.fileCount <= 0 && !inspection.fileCountCapped) {
            return null
        }

        return if (inspection.fileCountCapped) {
            activity.getString(R.string.more_than_files, FOLDER_SCAN_ITEM_LIMIT)
        } else {
            activity.resources.getQuantityString(
                R.plurals.files_count,
                inspection.fileCount,
                inspection.fileCount
            )
        }
    }

    private fun startConfirmButtonCountdown(alertDialog: AlertDialog) {
        val positiveButton = alertDialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val baseLabel = activity.getString(org.fossify.commons.R.string.yes)
        var secondsLeft = SPECIAL_FOLDER_CONFIRM_DELAY_SECONDS
        positiveButton.isEnabled = false
        positiveButton.text = activity.getString(R.string.confirm_with_countdown, baseLabel, secondsLeft)

        val ticker = object : Runnable {
            override fun run() {
                if (activity.isFinishing || activity.isDestroyed || !alertDialog.isShowing) {
                    return
                }
                secondsLeft--
                if (secondsLeft > 0) {
                    positiveButton.text = activity.getString(R.string.confirm_with_countdown, baseLabel, secondsLeft)
                    handler.postDelayed(this, MILLIS_PER_SECOND)
                } else {
                    positiveButton.text = baseLabel
                    positiveButton.isEnabled = true
                }
            }
        }
        handler.postDelayed(ticker, MILLIS_PER_SECOND)
    }

    private fun resolveThemeErrorColor(context: Context): Int {
        val typedValue = TypedValue()
        val attrs = intArrayOf(
            androidx.appcompat.R.attr.colorError,
            android.R.attr.colorError
        )
        for (attr in attrs) {
            if (context.theme.resolveAttribute(attr, typedValue, true)) {
                if (typedValue.resourceId != 0) {
                    return ContextCompat.getColor(context, typedValue.resourceId)
                }
                if (typedValue.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
                    return typedValue.data
                }
            }
        }
        return ContextCompat.getColor(context, org.fossify.commons.R.color.md_red_700)
    }

    private fun dialogConfirmed() {
        handler.removeCallbacksAndMessages(null)
        dialog?.dismiss()
        callback()
    }
}
