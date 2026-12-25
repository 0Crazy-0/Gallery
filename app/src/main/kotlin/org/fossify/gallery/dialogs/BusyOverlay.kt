package org.fossify.gallery.dialogs

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.databinding.DialogBusyOverlayBinding
import java.io.File

private const val BUSY_MIN_ITEMS = 15
private const val BUSY_MIN_BYTES = 104_857_600L
private const val DIM_AMOUNT = 0.3f

// how much of the text color goes into the pill, so it stands out from a screen with the same background
private const val PILL_TINT = 0.1f

/** Whether an operation on loose files takes long enough for the overlay to be worth showing. */
fun isBulkOperation(paths: List<String>): Boolean {
    return paths.size >= BUSY_MIN_ITEMS || paths.sumOf { File(it).length() } >= BUSY_MIN_BYTES
}

/** Same as above, for files whose sizes are already known. */
fun isBulkOperation(sizes: Collection<Long>): Boolean {
    return sizes.size >= BUSY_MIN_ITEMS || sizes.sum() >= BUSY_MIN_BYTES
}

/**
 * Blocks back and every touch on [activity] while files are being changed. The orientation is locked too, so that
 * rotating doesn't recreate the activity and leave the new one unblocked.
 */
class BusyOverlay(private val activity: Activity, @StringRes private val messageId: Int) {
    private var dialog: Dialog? = null
    private var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var isDismissed = false

    /** Holds on to whatever waits for the operation to end, for as long as the activity lives. */
    var keepAlive: Any? = null

    private val lifecycleObserver: DefaultLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            dismiss()
        }
    }

    init {
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(lifecycleObserver)
    }

    fun show() {
        activity.runOnUiThread {
            val isActivityGone = activity.isFinishing || activity.isDestroyed
            if (!isDismissed && dialog == null && !isActivityGone) {
                previousOrientation = activity.requestedOrientation
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
                dialog = createDialog().apply { show() }
            }
        }
    }

    /** Gets out of the way of a permission prompt, [show] brings it back. */
    fun pause() {
        activity.runOnUiThread { hide() }
    }

    fun dismiss() {
        activity.runOnUiThread {
            isDismissed = true
            hide()
            (activity as? LifecycleOwner)?.lifecycle?.removeObserver(lifecycleObserver)
        }
    }

    private fun hide() {
        val shown = dialog ?: return
        dialog = null
        if (!activity.isDestroyed) {
            shown.dismiss()
            activity.requestedOrientation = previousOrientation
        }
    }

    private fun createDialog(): Dialog {
        val binding = DialogBusyOverlayBinding.inflate(activity.layoutInflater)
        binding.busyOverlayText.setText(messageId)
        applyThemeColors(binding)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            insets
        }

        return Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
            setContentView(binding.root)
            setCancelable(false)
            window?.apply {
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                setDimAmount(DIM_AMOUNT)
            }
        }
    }

    private fun applyThemeColors(binding: DialogBusyOverlayBinding) {
        val textColor = activity.getProperTextColor()
        val pillColor = ColorUtils.blendARGB(activity.getProperBackgroundColor(), textColor, PILL_TINT)
        binding.busyOverlayPill.backgroundTintList = ColorStateList.valueOf(pillColor)
        binding.busyOverlayText.setTextColor(textColor)
        binding.busyOverlayLoader.setColor(textColor)
    }
}
