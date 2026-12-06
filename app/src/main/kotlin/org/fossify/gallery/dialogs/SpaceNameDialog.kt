package org.fossify.gallery.dialogs

import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.toColorInt
import androidx.core.widget.addTextChangedListener
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beInvisible
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogSpaceNameBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.MAX_SPACE_NAME_LENGTH
import org.fossify.gallery.helpers.SpaceNameValidationError
import org.fossify.gallery.helpers.SpaceNameValidator

/** Dialog for creating or renaming a Space with live character-limit and uniqueness feedback. */
class SpaceNameDialog(
    private val activity: BaseSimpleActivity,
    private val initialName: String = "",
    private val excludeSpaceId: String? = null,
    private val titleResId: Int = R.string.add_space,
    private val callback: (name: String) -> Unit
) {
    companion object {
        private const val WARNING_REMAINING_THRESHOLD = 5
        private const val COUNTER_MUTED_ALPHA = 0.65f
        private val WARNING_COLOR = "#F59E0B".toColorInt()
        private val ERROR_COLOR = "#EF4444".toColorInt()
    }

    private val binding = DialogSpaceNameBinding.inflate(activity.layoutInflater)
    private var dialog: AlertDialog? = null

    init {
        binding.spaceNameValue.apply {
            setText(initialName)
            setSelection(initialName.length)
            addTextChangedListener { editable ->
                updateLiveFeedback(editable?.toString().orEmpty())
            }
        }

        updateLiveFeedback(initialName)

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    titleId = titleResId
                ) { alertDialog ->
                    dialog = alertDialog
                    updatePositiveButtonState(binding.spaceNameValue.value)
                    alertDialog.showKeyboard(binding.spaceNameValue)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        validateAndSubmit(alertDialog)
                    }
                }
            }
    }

    private fun updateLiveFeedback(rawName: String) {
        val trimmed = rawName.trim()
        val count = SpaceNameValidator.countCharacters(trimmed)
        val error = validateName(rawName)
        val mutedColor = activity.getProperTextColor().adjustAlpha(COUNTER_MUTED_ALPHA)

        binding.spaceNameCounter.text = activity.getString(R.string.space_name_counter, count, MAX_SPACE_NAME_LENGTH)
        binding.spaceNameHint.error = when (error) {
            SpaceNameValidationError.TOO_LONG -> {
                activity.resources.getQuantityString(
                    R.plurals.space_name_too_long,
                    MAX_SPACE_NAME_LENGTH,
                    MAX_SPACE_NAME_LENGTH
                )
            }
            SpaceNameValidationError.RESERVED_HOME -> activity.getString(R.string.space_name_reserved)
            SpaceNameValidationError.DUPLICATE -> activity.getString(R.string.space_name_exists)
            SpaceNameValidationError.EMPTY, null -> null
        }

        val remaining = MAX_SPACE_NAME_LENGTH - count
        when {
            error == SpaceNameValidationError.TOO_LONG -> {
                binding.spaceNameWarning.beInvisible()
                binding.spaceNameCounter.setTextColor(ERROR_COLOR)
            }
            error == null && remaining <= WARNING_REMAINING_THRESHOLD -> {
                binding.spaceNameWarning.apply {
                    text = if (remaining == 0) {
                        activity.getString(R.string.space_character_limit_reached)
                    } else {
                        activity.resources.getQuantityString(
                            R.plurals.space_characters_remaining,
                            remaining,
                            remaining
                        )
                    }
                    setTextColor(WARNING_COLOR)
                    beVisible()
                }
                binding.spaceNameCounter.setTextColor(WARNING_COLOR)
            }
            else -> {
                binding.spaceNameWarning.beInvisible()
                binding.spaceNameCounter.setTextColor(mutedColor)
            }
        }

        updatePositiveButtonState(rawName)
    }

    private fun updatePositiveButtonState(rawName: String) {
        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = validateName(rawName) == null
    }

    private fun validateName(rawName: String): SpaceNameValidationError? {
        return SpaceNameValidator.validate(
            rawName = rawName,
            existingSpaces = activity.config.getSpaces(),
            excludeSpaceId = excludeSpaceId,
            reservedHomeName = activity.getString(R.string.space_home)
        )
    }

    private fun validateAndSubmit(alertDialog: AlertDialog) {
        val rawName = binding.spaceNameValue.value
        val error = validateName(rawName)
        if (error == null) {
            alertDialog.dismiss()
            callback(rawName.trim())
            return
        }

        val message = when (error) {
            SpaceNameValidationError.EMPTY -> activity.getString(R.string.space_name_empty)
            SpaceNameValidationError.TOO_LONG -> {
                activity.resources.getQuantityString(
                    R.plurals.space_name_too_long,
                    MAX_SPACE_NAME_LENGTH,
                    MAX_SPACE_NAME_LENGTH
                )
            }
            SpaceNameValidationError.RESERVED_HOME -> activity.getString(R.string.space_name_reserved)
            SpaceNameValidationError.DUPLICATE -> activity.getString(R.string.space_name_exists)
        }
        activity.toast(message)
    }
}
