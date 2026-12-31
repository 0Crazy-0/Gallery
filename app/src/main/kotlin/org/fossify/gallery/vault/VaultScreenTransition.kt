package org.fossify.gallery.vault

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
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
    private var pendingPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var activeEnter: Animation? = null
    private var activeExit: Animation? = null
    private val finish = Runnable { cancel() }

    fun play(isClosing: Boolean, backgroundColor: Int, showNextScreen: () -> Unit) {
        cancel()
        val scale = Settings.Global.getFloat(activity.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        val picture = if (scale > 0f && screen.isLaidOut) takePicture(backgroundColor) else null
        showNextScreen()
        if (picture == null) {
            return
        }

        val rawEnter = loadAnimation(
            if (isClosing) android.R.attr.activityCloseEnterAnimation else android.R.attr.activityOpenEnterAnimation,
            scale
        )
        val rawExit = loadAnimation(
            if (isClosing) android.R.attr.activityCloseExitAnimation else android.R.attr.activityOpenExitAnimation,
            scale
        )
        // Keep the underlying screen opaque so system fade animations never expose the window background.
        val enter = if (isClosing) stripAlpha(rawEnter) else rawEnter
        val exit = if (isClosing) rawExit else stripAlpha(rawExit)
        // the old picture must not come back between the end of its animation and its removal
        exit?.fillAfter = true

        val container = screen.parent as ViewGroup
        val overlay = ImageView(activity).apply { setImageBitmap(picture) }
        // a closing screen leaves on top, an opening one covers the screen it comes from
        val index = if (isClosing) container.childCount else container.indexOfChild(screen)
        container.addView(overlay, index, ViewGroup.LayoutParams(picture.width, picture.height))
        previousScreen = overlay

        // both screens have to be opaque, like two windows
        screenBackground = screen.background
        screen.setBackgroundColor(backgroundColor)

        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                removePreDrawListener()
                if (previousScreen !== overlay) {
                    return true
                }
                startAnimations(overlay, enter, exit)
                return true
            }
        }
        pendingPreDrawListener = listener
        screen.viewTreeObserver.addOnPreDrawListener(listener)
    }

    /** Also drops the picture of the previous screen, so it has to run whenever the vault hides its content. */
    fun cancel() {
        removePreDrawListener()
        val overlay = previousScreen ?: return
        previousScreen = null
        screen.removeCallbacks(finish)
        activeEnter?.setAnimationListener(null)
        activeExit?.setAnimationListener(null)
        activeEnter = null
        activeExit = null
        screen.clearAnimation()
        screen.background = screenBackground
        overlay.clearAnimation()
        (overlay.parent as? ViewGroup)?.removeView(overlay)
    }

    private fun startAnimations(overlay: ImageView, enter: Animation?, exit: Animation?) {
        val enterDuration = enter?.computeDurationHint() ?: 0L
        val exitDuration = exit?.computeDurationHint() ?: 0L
        val maxDuration = maxOf(enterDuration, exitDuration)
        if (maxDuration <= 0L) {
            screen.post(finish)
            return
        }

        val longest = if (exitDuration >= enterDuration) exit else enter
        longest?.setAnimationListener(object : Animation.AnimationListener {
            override fun onAnimationStart(animation: Animation?) = Unit
            override fun onAnimationRepeat(animation: Animation?) = Unit
            override fun onAnimationEnd(animation: Animation?) {
                screen.post(finish)
            }
        })

        activeEnter = enter
        activeExit = exit
        if (exit != null) {
            overlay.startAnimation(exit)
        }
        if (enter != null) {
            screen.startAnimation(enter)
        }
        screen.postDelayed(finish, maxDuration + FINISH_FALLBACK_DELAY_MS)
    }

    private fun removePreDrawListener() {
        val listener = pendingPreDrawListener ?: return
        pendingPreDrawListener = null
        val observer = screen.viewTreeObserver
        if (observer.isAlive) {
            observer.removeOnPreDrawListener(listener)
        }
    }

    private fun stripAlpha(animation: Animation): Animation? {
        return when (animation) {
            is AlphaAnimation -> null
            is AnimationSet -> {
                if (animation.animations.none { containsAlpha(it) }) {
                    return animation
                }
                val filtered = AnimationSet(false).apply {
                    startOffset = animation.startOffset
                    fillAfter = animation.fillAfter
                    fillBefore = animation.fillBefore
                    isFillEnabled = animation.isFillEnabled
                }
                animation.animations.forEach { child ->
                    stripAlpha(child)?.let {
                        if (it.interpolator == null && animation.interpolator != null) {
                            it.interpolator = animation.interpolator
                        }
                        filtered.addAnimation(it)
                    }
                }
                if (filtered.animations.isEmpty()) null else filtered
            }
            else -> animation
        }
    }

    private fun containsAlpha(animation: Animation): Boolean {
        return when (animation) {
            is AlphaAnimation -> true
            is AnimationSet -> animation.animations.any { containsAlpha(it) }
            else -> false
        }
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

    companion object {
        private const val FINISH_FALLBACK_DELAY_MS = 100L
    }
}
