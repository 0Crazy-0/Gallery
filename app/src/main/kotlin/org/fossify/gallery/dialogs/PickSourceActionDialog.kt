package org.fossify.gallery.dialogs

import androidx.appcompat.app.AlertDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.activities.SimpleActivity
import org.fossify.gallery.databinding.DialogPickSourceActionBinding

/**
 * Asks what to do with the media picked for an empty folder: copy them, move them or cancel.
 */
class PickSourceActionDialog(
    val activity: SimpleActivity,
    private val itemCount: Int,
    private val onAction: (isCopyOperation: Boolean) -> Unit,
    private val onCancel: () -> Unit
) {
    init {
        val binding = DialogPickSourceActionBinding.inflate(activity.layoutInflater).apply {
            pickSourceActionMessage.text = activity.resources.getQuantityString(
                R.plurals.pick_source_action_message,
                itemCount,
                itemCount
            )
        }

        var actionTaken = false
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.copy_here) { dialog, _ ->
                actionTaken = true
                dialog.dismiss()
                onAction(true)
            }
            .setNeutralButton(R.string.move_here) { dialog, _ ->
                actionTaken = true
                dialog.dismiss()
                onAction(false)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel) { dialog, _ ->
                dialog.dismiss()
            }
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    cancelOnTouchOutside = true
                ) { alertDialog: AlertDialog ->
                    alertDialog.setOnDismissListener {
                        if (!actionTaken) {
                            onCancel()
                        }
                    }
                }
            }
    }
}
