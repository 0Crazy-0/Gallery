package org.fossify.gallery.dialogs

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.WindowManager
import androidx.core.graphics.ColorUtils
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.updateTextColors
import org.fossify.gallery.R
import org.fossify.gallery.activities.SimpleActivity
import org.fossify.gallery.databinding.DialogPickSourceActionBinding

/**
 * Asks what to do with the media picked for an empty folder: move them, copy them or cancel.
 * Shown as a floating bottom sheet, same as the other sheets of the app.
 */
class PickSourceActionDialog(
    val activity: SimpleActivity,
    private val itemCount: Int,
    private val secure: Boolean = false,
    private val onAction: (isCopyOperation: Boolean) -> Unit,
    private val onCancel: () -> Unit
) {
    private var actionTaken = false

    init {
        val textColor = activity.getProperTextColor()
        val backgroundColor = activity.getProperBackgroundColor()
        val isDarkTheme = ColorUtils.calculateLuminance(backgroundColor) < 0.5
        val cardColor = if (isDarkTheme) {
            ColorUtils.blendARGB(backgroundColor, textColor, CARD_TINT_DARK)
        } else {
            backgroundColor
        }
        val cancelColor = ColorUtils.blendARGB(cardColor, textColor, CANCEL_TINT)
        val rippleColor = ColorUtils.setAlphaComponent(textColor, RIPPLE_ALPHA)

        val binding = DialogPickSourceActionBinding.inflate(activity.layoutInflater).apply {
            activity.updateTextColors(root)

            pickSourceActionMessage.apply {
                text = activity.resources.getQuantityString(
                    R.plurals.pick_source_action_message,
                    itemCount,
                    itemCount
                )
                setTextColor(ColorUtils.setAlphaComponent(textColor, MESSAGE_ALPHA))
            }

            pickSourceActionCard.apply {
                background = roundedBackground(
                    color = cardColor,
                    radius = activity.resources.getDimension(R.dimen.pick_source_action_corner_radius)
                )
                // keeps the ripple of the options inside the rounded corners
                clipToOutline = true
            }

            val cancelRadius = activity.resources.getDimension(R.dimen.pick_source_action_cancel_corner_radius)
            pickSourceActionCancel.background = RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                roundedBackground(cancelColor, cancelRadius),
                roundedBackground(Color.WHITE, cancelRadius)
            )
        }

        val dialog = BottomSheetDialog(activity, R.style.CustomBottomSheetDialogTheme)
        if (secure) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.setContentView(binding.root)
        dialog.behavior.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }

        binding.pickSourceActionMove.setOnClickListener { takeAction(dialog, isCopyOperation = false) }
        binding.pickSourceActionCopy.setOnClickListener { takeAction(dialog, isCopyOperation = true) }
        binding.pickSourceActionCancel.setOnClickListener { dialog.dismiss() }

        dialog.setOnDismissListener {
            if (!actionTaken) {
                onCancel()
            }
        }
        dialog.show()
    }

    private fun takeAction(dialog: BottomSheetDialog, isCopyOperation: Boolean) {
        actionTaken = true
        dialog.dismiss()
        onAction(isCopyOperation)
    }

    private fun roundedBackground(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }

    private companion object {
        const val CARD_TINT_DARK = 0.14f
        const val CANCEL_TINT = 0.10f
        const val RIPPLE_ALPHA = 31
        const val MESSAGE_ALPHA = 153
    }
}
