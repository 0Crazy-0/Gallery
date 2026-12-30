package org.fossify.gallery.vault

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.edit
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.TextViewCompat
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.isAValidFilename
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.gallery.R
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.File
import java.security.MessageDigest
import java.util.Base64

/** All dialogs used by the vault. Every dialog sets FLAG_SECURE to prevent screenshots and recents previews. */
internal object VaultDialogs {

    private const val RECOVERY_CODE_CLIPBOARD_TTL_MS = 60_000L
    private const val PREFS_NAME = "Prefs"
    private const val PREF_RECOVERY_CLIP_HASH = "vault_recovery_clip_hash"
    private const val PREF_RECOVERY_CLIP_DEADLINE = "vault_recovery_clip_deadline"
    private val clipboardHandler = Handler(Looper.getMainLooper())
    private var pendingClipboardClear: Runnable? = null

    private fun secure(dialog: AlertDialog): AlertDialog {
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        return dialog
    }

    fun showCreatePinDialog(
        activity: Activity,
        title: String,
        onPinConfirmed: (CharArray) -> Unit,
        onCancel: () -> Unit = {}
    ) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, 0)
        }

        val hint = TextView(activity).apply {
            text = activity.getString(R.string.vault_pin_requirements)
        }
        val firstInput = createPinInput(activity, activity.getString(R.string.vault_pin_hint))
        val confirmInput = createPinInput(activity, activity.getString(R.string.vault_pin_confirm_hint))
        val errorText = TextView(activity).apply {
            setPadding(0, margin / 4, 0, 0)
        }

        container.addView(hint)
        container.addView(firstInput)
        container.addView(confirmInput)
        container.addView(errorText)

        var confirmed = false
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> }
            .setOnDismissListener {
                if (!confirmed) {
                    onCancel()
                }
            }
            .apply {
                activity.setupDialogStuff(container, this, titleText = title) { dialog ->
                    secure(dialog)
                    dialog.setCanceledOnTouchOutside(false)
                    dialog.showKeyboard(firstInput)
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        val first = firstInput.text.toString().toCharArray()
                        val second = confirmInput.text.toString().toCharArray()
                        when {
                            !VaultPin.isValid(first) -> {
                                errorText.text = activity.getString(R.string.vault_pin_invalid)
                                first.fill('\u0000')
                                second.fill('\u0000')
                            }
                            !first.contentEquals(second) -> {
                                errorText.text = activity.getString(R.string.vault_pin_mismatch)
                                first.fill('\u0000')
                                second.fill('\u0000')
                            }
                            else -> {
                                second.fill('\u0000')
                                confirmed = true
                                dialog.dismiss()
                                onPinConfirmed(first)
                            }
                        }
                    }
                }
            }
    }

    fun showEnterPinDialog(
        activity: Activity,
        errorMessage: String? = null,
        showForgotButton: Boolean = true,
        onPinEntered: (CharArray) -> Unit,
        onForgotPin: () -> Unit = {},
        onCancel: () -> Unit = {}
    ) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, 0)
        }

        val input = createPinInput(activity, activity.getString(R.string.vault_pin_hint))
        container.addView(input)

        if (!errorMessage.isNullOrEmpty()) {
            val error = TextView(activity).apply {
                text = errorMessage
                setPadding(0, margin / 4, 0, 0)
            }
            container.addView(error)
        }

        var handled = false
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> }
            .setOnDismissListener {
                if (!handled) {
                    onCancel()
                }
            }

        if (showForgotButton) {
            builder.setNeutralButton(R.string.vault_forgot_pin) { _, _ ->
                handled = true
                onForgotPin()
            }
        }

        activity.setupDialogStuff(container, builder, titleText = activity.getString(R.string.vault_unlock_title)) { dialog ->
            secure(dialog)
            dialog.setCanceledOnTouchOutside(false)
            dialog.showKeyboard(input)
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val pin = input.text.toString().toCharArray()
                handled = true
                dialog.dismiss()
                onPinEntered(pin)
            }
        }
    }

    fun showRecoveryCodeInputDialog(
        activity: Activity,
        errorMessage: String? = null,
        onSubmitted: (String) -> Unit,
        onCancel: () -> Unit = {}
    ) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, 0)
        }

        val input = AppCompatEditText(activity).apply {
            hint = activity.getString(R.string.vault_recovery_code_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(input)

        if (!errorMessage.isNullOrEmpty()) {
            val error = TextView(activity).apply {
                text = errorMessage
                setPadding(0, margin / 4, 0, 0)
            }
            container.addView(error)
        }

        var handled = false
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                handled = true
                onSubmitted(input.text.toString())
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> }
            .setOnDismissListener {
                if (!handled) {
                    onCancel()
                }
            }

        activity.setupDialogStuff(container, builder, titleText = activity.getString(R.string.vault_recover_title)) { dialog ->
            secure(dialog)
            dialog.setCanceledOnTouchOutside(false)
            dialog.showKeyboard(input)
        }
    }

    fun showRecoveryCodeWarningDialog(
        activity: Activity,
        code: String,
        hasPin: Boolean = true,
        onConfirmed: () -> Unit,
        onCancel: () -> Unit
    ) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(margin, margin / 2, margin, 0)
        }

        val formattedCode = VaultRecoveryCode.format(code)
        val codeView = TextView(activity).apply {
            text = formattedCode
            textSize = 18f
            gravity = Gravity.CENTER
            setTextIsSelectable(false)
            setPadding(0, margin / 2, 0, margin / 4)
        }
        val copyButton = createCopyCodeButton(activity, formattedCode, margin)
        val warningRes = if (hasPin) {
            R.string.vault_recovery_code_warning
        } else {
            R.string.vault_recovery_code_warning_biometric
        }
        val warningView = TextView(activity).apply {
            text = activity.getString(warningRes)
            setPadding(0, margin / 2, 0, 0)
        }

        container.addView(codeView)
        container.addView(copyButton)
        container.addView(warningView)

        var confirmed = false
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.vault_recovery_code_confirm) { _, _ ->
                confirmed = true
                onConfirmed()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> }
            .setOnDismissListener {
                if (!confirmed) {
                    onCancel()
                }
            }

        activity.setupDialogStuff(container, builder, titleText = activity.getString(R.string.vault_recovery_code_title)) { dialog ->
            secure(dialog)
            dialog.setCanceledOnTouchOutside(false)
        }
    }

    fun showDeleteConfirmationDialog(
        activity: Activity,
        count: Int,
        onConfirm: () -> Unit
    ) {
        val message = activity.resources.getQuantityString(R.plurals.vault_delete_confirmation, count, count)
        val builder = activity.getAlertDialogBuilder()
            .setMessage(message)
            .setPositiveButton(org.fossify.commons.R.string.yes) { _, _ -> onConfirm() }
            .setNegativeButton(org.fossify.commons.R.string.no, null)

        activity.setupDialogStuff(TextView(activity).apply {
            val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
            setPadding(margin, margin / 2, margin, 0)
            text = message
        }, builder, titleText = activity.getString(org.fossify.commons.R.string.delete)) { dialog ->
            secure(dialog)
        }
    }

    fun showConflictDialog(
        activity: Activity,
        existing: File,
        onResolution: (VaultConflictResolution) -> Unit
    ) {
        val message = activity.getString(R.string.vault_conflict_message, existing.name)
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.vault_conflict_keep_both) { _, _ -> onResolution(VaultConflictResolution.KEEP_BOTH) }
            .setNeutralButton(R.string.vault_conflict_overwrite) { _, _ -> onResolution(VaultConflictResolution.OVERWRITE) }
            .setNegativeButton(org.fossify.commons.R.string.skip) { _, _ -> onResolution(VaultConflictResolution.SKIP) }
            .setOnCancelListener { onResolution(VaultConflictResolution.SKIP) }

        activity.setupDialogStuff(TextView(activity).apply {
            val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
            setPadding(margin, margin / 2, margin, 0)
            text = message
        }, builder, titleText = activity.getString(R.string.vault_conflict_title)) { dialog ->
            secure(dialog)
            dialog.setCanceledOnTouchOutside(false)
        }
    }

    fun showImportConfirmationDialog(
        activity: Activity,
        title: String,
        message: String,
        onConfirm: () -> Unit,
        onCancel: () -> Unit = {}
    ) {
        var confirmed = false
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.move_to_vault) { _, _ ->
                confirmed = true
                onConfirm()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> }
            .setOnDismissListener {
                if (!confirmed) {
                    onCancel()
                }
            }

        activity.setupDialogStuff(TextView(activity).apply {
            val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
            setPadding(margin, margin / 2, margin, 0)
            text = message
        }, builder, titleText = title) { dialog ->
            secure(dialog)
        }
    }

    fun showItemPropertiesDialog(activity: Activity, item: VaultItem) {
        val dateFormat = activity.config.dateFormat
        val timeFormat = activity.getTimeFormat()
        val typeLabel = when (item.type) {
            TYPE_IMAGES -> activity.getString(R.string.images)
            TYPE_VIDEOS -> activity.getString(R.string.videos)
            TYPE_GIFS -> activity.getString(R.string.gifs)
            TYPE_RAWS -> activity.getString(R.string.raw_images)
            TYPE_SVGS -> activity.getString(R.string.svgs)
            else -> ""
        }
        val lines = buildList {
            add("${activity.getString(org.fossify.commons.R.string.name)}: ${item.name}")
            if (typeLabel.isNotEmpty()) {
                add("${activity.getString(R.string.vault_property_type)}: $typeLabel")
            }
            add("${activity.getString(org.fossify.commons.R.string.size)}: ${item.size.formatSize()}")
            if (item.modified > 0L) {
                add("${activity.getString(org.fossify.commons.R.string.last_modified)}: ${item.modified.formatDate(activity, dateFormat, timeFormat)}")
            }
            if (item.taken > 0L) {
                add("${activity.getString(org.fossify.commons.R.string.date_taken)}: ${item.taken.formatDate(activity, dateFormat, timeFormat)}")
            }
            add("${activity.getString(R.string.vault_property_source)}: ${item.sourcePath}")
        }

        val view = TextView(activity).apply {
            val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
            setPadding(margin, margin / 2, margin, margin / 2)
            text = lines.joinToString("\n")
        }

        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)

        activity.setupDialogStuff(view, builder, titleText = activity.getString(org.fossify.commons.R.string.properties)) { dialog ->
            secure(dialog)
        }
    }

    fun showAlbumPropertiesDialog(activity: Activity, album: VaultAlbum, items: List<VaultItem>) {
        val dateFormat = activity.config.dateFormat
        val timeFormat = activity.getTimeFormat()
        val totalSize = items.sumOf { it.size }
        val lastModified = items.maxOfOrNull { it.modified } ?: 0L
        val lines = buildList {
            add("${activity.getString(org.fossify.commons.R.string.name)}: ${album.name}")
            add("${activity.resources.getQuantityString(R.plurals.files_count, items.size, items.size)} (${totalSize.formatSize()})")
            if (lastModified > 0L) {
                add("${activity.getString(org.fossify.commons.R.string.last_modified)}: ${lastModified.formatDate(activity, dateFormat, timeFormat)}")
            }
            if (album.sourcePath.isNotEmpty() && !album.sourcePath.startsWith(VAULT_VIRTUAL_PATH_PREFIX)) {
                add("${activity.getString(R.string.vault_property_source)}: ${album.sourcePath}")
            }
        }

        val view = TextView(activity).apply {
            val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
            setPadding(margin, margin / 2, margin, margin / 2)
            text = lines.joinToString("\n")
        }

        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)

        activity.setupDialogStuff(view, builder, titleText = activity.getString(org.fossify.commons.R.string.properties)) { dialog ->
            secure(dialog)
        }
    }

    fun showNameDialog(activity: Activity, titleId: Int, currentName: String, onName: (String) -> Unit) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val input = AppCompatEditText(activity).apply {
            setText(currentName)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
        }
        val container = LinearLayout(activity).apply {
            setPadding(margin, margin / 2, margin, 0)
            addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(container, this, titleId) { dialog ->
                    secure(dialog)
                    dialog.showKeyboard(input)
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val name = input.text.toString().trim()
                        if (name.isAValidFilename()) {
                            dialog.dismiss()
                            onName(name)
                        } else {
                            activity.toast(org.fossify.commons.R.string.invalid_name)
                        }
                    }
                }
            }
    }

    fun showMessageDialog(
        activity: Activity,
        title: String,
        message: String,
        onDismiss: () -> Unit = {}
    ) {
        val margin = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val view = TextView(activity).apply {
            setPadding(margin, margin / 2, margin, 0)
            text = message
        }
        val builder = activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setOnDismissListener { onDismiss() }

        activity.setupDialogStuff(view, builder, titleText = title) { dialog ->
            secure(dialog)
        }
    }

    private fun createCopyCodeButton(activity: Activity, formattedCode: String, margin: Int): TextView {
        val primaryColor = activity.getProperPrimaryColor()
        val selectableBg = TypedValue().also {
            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }
        return TextView(activity).apply {
            text = activity.getString(R.string.vault_recovery_code_copy)
            setTextColor(primaryColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minHeight = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                48f,
                activity.resources.displayMetrics
            ).toInt()
            compoundDrawablePadding = margin / 2
            setCompoundDrawablesRelativeWithIntrinsicBounds(org.fossify.commons.R.drawable.ic_copy_vector, 0, 0, 0)
            TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(primaryColor))
            setBackgroundResource(selectableBg.resourceId)
            val verticalPadding = margin / 2
            val horizontalPadding = margin
            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            })
            setOnClickListener {
                copySensitiveText(activity, activity.getString(R.string.vault_recovery_code_hint), formattedCode)
            }
        }
    }

    private fun copySensitiveText(activity: Activity, label: String, text: String) {
        val appContext = activity.applicationContext
        val clipboard = appContext.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        val expectedHash = sha256(text)
        val deadline = System.currentTimeMillis() + RECOVERY_CODE_CLIPBOARD_TTL_MS
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(PREF_RECOVERY_CLIP_HASH, expectedHash)
            putLong(PREF_RECOVERY_CLIP_DEADLINE, deadline)
        }
        clipboard.setPrimaryClip(clip)
        scheduleClipboardClear(appContext, RECOVERY_CODE_CLIPBOARD_TTL_MS)
        activity.toast(R.string.vault_recovery_code_copied)
    }

    /** Clears a previously copied recovery code if its deadline has passed and it is still the active clip. */
    fun clearExpiredRecoveryCodeClip(context: Context, hasWindowFocus: Boolean = false) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val deadline = prefs.getLong(PREF_RECOVERY_CLIP_DEADLINE, 0L)
        val expectedHash = prefs.getString(PREF_RECOVERY_CLIP_HASH, null)
        if (deadline == 0L || expectedHash == null) {
            return
        }
        val remaining = deadline - System.currentTimeMillis()
        if (remaining > 0L) {
            if (pendingClipboardClear == null) {
                scheduleClipboardClear(appContext, remaining)
            }
            return
        }
        clearRecoveryCodeClipIfCurrent(appContext, expectedHash, hasWindowFocus)
    }

    private fun scheduleClipboardClear(appContext: Context, delayMs: Long) {
        pendingClipboardClear?.let(clipboardHandler::removeCallbacks)
        val clearTask = Runnable {
            pendingClipboardClear = null
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val expectedHash = prefs.getString(PREF_RECOVERY_CLIP_HASH, null) ?: return@Runnable
            val deadline = prefs.getLong(PREF_RECOVERY_CLIP_DEADLINE, 0L)
            val remaining = deadline - System.currentTimeMillis()
            if (remaining > 0L) {
                scheduleClipboardClear(appContext, remaining)
                return@Runnable
            }
            clearRecoveryCodeClipIfCurrent(appContext, expectedHash, hasWindowFocus = false)
        }
        pendingClipboardClear = clearTask
        clipboardHandler.postDelayed(clearTask, delayMs)
    }

    private fun clearRecoveryCodeClipIfCurrent(context: Context, expectedHash: String, hasWindowFocus: Boolean) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val canConfirmEmpty = hasWindowFocus && keyguard?.isKeyguardLocked != true
        if (!clipboard.hasPrimaryClip()) {
            if (canConfirmEmpty) {
                clearStoredClipMetadata(context)
            }
            return
        }
        val clip = try {
            clipboard.primaryClip
        } catch (ignored: SecurityException) {
            return
        } ?: return
        val currentText = if (clip.itemCount > 0) clip.getItemAt(0)?.text?.toString() else null
        if (currentText != null && sha256(currentText) == expectedHash) {
            clearClipboard(clipboard)
        }
        clearStoredClipMetadata(context)
    }

    private fun clearStoredClipMetadata(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(PREF_RECOVERY_CLIP_HASH)
            remove(PREF_RECOVERY_CLIP_DEADLINE)
        }
    }

    private fun clearClipboard(clipboard: ClipboardManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    private fun createPinInput(activity: Activity, hintText: String): AppCompatEditText {
        return AppCompatEditText(activity).apply {
            hint = hintText
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(VaultPin.MAX_LENGTH))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }
}
