package org.fossify.gallery.helpers

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

/**
 * Plays a calm crossfade when switching spaces in place.
 * A snapshot of the previous space stays opaque on top until the new space is ready to draw,
 * preventing any flash of the empty window background.
 */
internal class SpaceSwitchTransition(
    private val activity: Activity,
    private val contentView: View
) {
    private var overlay: ImageView? = null
    private var pendingPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var activeScale = 1f
    private var isPlaying = false
    private val finish = Runnable { cancel() }
    private val interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)

    fun prepare(backgroundColor: Int) {
        cancel()
        val scale = Settings.Global.getFloat(
            activity.contentResolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f
        )
        if (scale <= 0f || !contentView.isLaidOut || contentView.width <= 0 || contentView.height <= 0) {
            return
        }

        val container = contentView.parent as? ViewGroup ?: return
        val picture = takePicture(backgroundColor) ?: return

        val snapshotView = ImageView(activity).apply {
            setImageBitmap(picture)
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            x = contentView.x
            y = contentView.y
        }
        val insertIndex = (container.indexOfChild(contentView) + 1).coerceAtMost(container.childCount)
        container.addView(snapshotView, insertIndex, ViewGroup.LayoutParams(picture.width, picture.height))
        overlay = snapshotView
        activeScale = scale
        contentView.postDelayed(finish, PREPARE_FALLBACK_DELAY_MS)
    }

    fun play() {
        val snapshotView = overlay ?: return
        if (isPlaying) {
            return
        }
        isPlaying = true
        contentView.removeCallbacks(finish)

        // Wait until the new space's items have completed layout and are ready to draw.
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                removePreDrawListener()
                if (overlay !== snapshotView) {
                    return true
                }
                startAnimations(snapshotView)
                return true
            }
        }
        pendingPreDrawListener = listener
        contentView.viewTreeObserver.addOnPreDrawListener(listener)
        contentView.invalidate()
        contentView.postDelayed(finish, (DURATION_MS * activeScale).toLong() + START_FALLBACK_DELAY_MS)
    }

    fun cancel() {
        removePreDrawListener()
        contentView.removeCallbacks(finish)
        isPlaying = false

        val snapshotView = overlay ?: return
        overlay = null
        snapshotView.animate().cancel()
        (snapshotView.parent as? ViewGroup)?.removeView(snapshotView)
    }

    private fun startAnimations(snapshotView: ImageView) {
        val duration = (DURATION_MS * activeScale).toLong().coerceAtLeast(1L)
        contentView.removeCallbacks(finish)
        // New content is now drawn underneath, so touches can go through during the fade out.
        snapshotView.isClickable = false

        // Pure crossfade over the opaque new content: calm and quiet without sliding motion or background flash.
        snapshotView.animate()
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction { contentView.post(finish) }
            .start()

        contentView.postDelayed(finish, duration + FINISH_FALLBACK_DELAY_MS)
    }

    private fun removePreDrawListener() {
        val listener = pendingPreDrawListener ?: return
        pendingPreDrawListener = null
        val observer = contentView.viewTreeObserver
        if (observer.isAlive) {
            observer.removeOnPreDrawListener(listener)
        }
    }

    private fun takePicture(backgroundColor: Int): Bitmap? {
        val bitmap = createBitmap(contentView.width, contentView.height)
        return try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(backgroundColor)
            contentView.draw(canvas)
            bitmap
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private const val DURATION_MS = 230L
        private const val PREPARE_FALLBACK_DELAY_MS = 1200L
        private const val START_FALLBACK_DELAY_MS = 400L
        private const val FINISH_FALLBACK_DELAY_MS = 100L
    }
}

/**
 * Disables touch, focus, accessibility, pull-to-refresh, and fast-scroll interactions
 * on stale adapter content while a space switch is waiting for replacement data.
 * Intentionally independent from [SpaceSwitchTransition] timeouts and animation settings.
 */
internal class SpaceSwitchInteractionGuard(
    private val recyclerView: RecyclerView,
    private val refreshLayout: SwipeRefreshLayout,
    private val fastScroller: ViewGroup? = null
) {
    private var isLocked = false
    private var savedDescendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    private var savedImportantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private val touchBlocker = object : RecyclerView.SimpleOnItemTouchListener() {
        override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean = true
    }
    // the fast scroller handle has its own touch listener, which ignores the parent being disabled
    private val fastScrollerBlocker = fastScroller?.let {
        View(it.context).apply {
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    fun lock() {
        if (isLocked) {
            refreshLayout.isEnabled = false
            return
        }
        isLocked = true
        savedDescendantFocusability = refreshLayout.descendantFocusability
        savedImportantForAccessibility = refreshLayout.importantForAccessibility
        recyclerView.addOnItemTouchListener(touchBlocker)
        refreshLayout.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        refreshLayout.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        refreshLayout.clearFocus()
        refreshLayout.isEnabled = false
        fastScrollerBlocker?.let {
            fastScroller?.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    fun unlock(restoreRefreshLayoutEnabled: Boolean) {
        if (!isLocked) {
            return
        }
        isLocked = false
        recyclerView.removeOnItemTouchListener(touchBlocker)
        refreshLayout.descendantFocusability = savedDescendantFocusability
        refreshLayout.importantForAccessibility = savedImportantForAccessibility
        fastScrollerBlocker?.let { fastScroller?.removeView(it) }
        refreshLayout.isEnabled = restoreRefreshLayoutEnabled
    }

    fun isInteractionLocked(): Boolean = isLocked
}
