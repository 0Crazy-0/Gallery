package org.fossify.gallery.vault

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.widget.ImageView
import androidx.core.graphics.createBitmap

/**
 * The vault is a single activity, so going from its albums to its files has no window transition of
 * its own. This plays the system activity transition on the views instead: a picture of the screen
 * being left animates out while the next one animates in. The activity lifecycle is not involved,
 * so it cannot lock the vault.
 */
internal class VaultScreenTransition(private val activity: Activity, private val screen: View) {
    private var previousScreen: ImageView? = null
    private var screenBackground: Drawable? = null
    private val finish = Runnable { cancel() }

    fun play(isClosing: Boolean, backgroundColor: Int, showNextScreen: () -> Unit) {
        cancel()
        val scale = Settings.Global.getFloat(activity.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        val picture = if (scale > 0f && screen.isLaidOut) takePicture(backgroundColor) else null
        showNextScreen()
        if (picture == null) {
            return
        }

        val enter = loadAnimation(
            if (isClosing) android.R.attr.activityCloseEnterAnimation else android.R.attr.activityOpenEnterAnimation,
            scale
        )
        val exit = loadAnimation(
            if (isClosing) android.R.attr.activityCloseExitAnimation else android.R.attr.activityOpenExitAnimation,
            scale
        )
        // the old picture must not come back between the end of its animation and its removal
        exit.fillAfter = true

        val container = screen.parent as ViewGroup
        val overlay = ImageView(activity).apply { setImageBitmap(picture) }
        // a closing screen leaves on top, an opening one covers the screen it comes from
        val index = if (isClosing) container.childCount else container.indexOfChild(screen)
        container.addView(overlay, index, ViewGroup.LayoutParams(picture.width, picture.height))
        previousScreen = overlay

        // both screens have to be opaque, like two windows
        screenBackground = screen.background
        screen.setBackgroundColor(backgroundColor)

        overlay.startAnimation(exit)
        screen.startAnimation(enter)
        screen.postDelayed(finish, maxOf(enter.computeDurationHint(), exit.computeDurationHint()))
    }

    /** Also drops the picture of the previous screen, so it has to run whenever the vault hides its content. */
    fun cancel() {
        val overlay = previousScreen ?: return
        previousScreen = null
        screen.removeCallbacks(finish)
        screen.clearAnimation()
        screen.background = screenBackground
        overlay.clearAnimation()
        (overlay.parent as? ViewGroup)?.removeView(overlay)
    }

    private fun takePicture(backgroundColor: Int): Bitmap? {
        val bitmap = createBitmap(screen.width, screen.height)
        return try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(backgroundColor)
            screen.draw(canvas)
            bitmap
        } catch (ignored: IllegalArgumentException) {
            // a hardware bitmap cannot be drawn here, skip the transition rather than fail
            null
        }
    }

    // the same animation the system uses between two activities of this app
    private fun loadAnimation(attribute: Int, scale: Float): Animation {
        val windowStyle = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.windowAnimationStyle, windowStyle, true)
        val style = windowStyle.resourceId.takeIf { it != 0 } ?: android.R.style.Animation_Activity
        val attributes = activity.obtainStyledAttributes(style, intArrayOf(attribute))
        val animationId = attributes.getResourceId(0, 0)
        attributes.recycle()
        return AnimationUtils.loadAnimation(activity, animationId).apply { scaleCurrentDuration(scale) }
    }
}
