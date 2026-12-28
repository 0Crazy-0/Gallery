package org.fossify.gallery.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import org.fossify.gallery.R
import kotlin.math.abs

/**
 * Left-side drawer container supporting full-screen horizontal swipe with 1:1 finger tracking.
 * Dragging left-to-right from anywhere on screen opens the drawer proportionally, and reversing
 * direction mid-gesture closes it smoothly.
 */
class SpacesDrawerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    companion object {
        private const val MAX_SCRIM_ALPHA = 0.36f
        private const val OPEN_THRESHOLD = 0.5f
        private const val HORIZONTAL_SLOPE_FACTOR = 1.2f
        private const val ANIM_DURATION_MS = 240L
        private const val VELOCITY_UNITS_MS = 1000
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity

    private lateinit var scrimView: View
    private var contentView: View? = null
    private var drawerView: View? = null

    private var isLocked = false
    private var currentProgress = 0f
    private var animator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null
    var onDrawerClosed: (() -> Unit)? = null
    var onDrawerOpened: (() -> Unit)? = null

    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var isDragging = false
    private var dragIgnored = false

    override fun onFinishInflate() {
        super.onFinishInflate()
        drawerView = findViewById(R.id.spaces_drawer_container) ?: getChildAt(childCount - 1)
        contentView = (0 until childCount)
            .map { getChildAt(it) }
            .firstOrNull { it !== drawerView }

        scrimView = View(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            visibility = GONE
            setOnClickListener { closeDrawer() }
        }

        val drawerIndex = indexOfChild(drawerView).coerceAtLeast(0)
        addView(
            scrimView,
            drawerIndex,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )

        drawerView?.visibility = INVISIBLE
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applyProgress(currentProgress)
    }

    fun setDrawerLocked(locked: Boolean) {
        isLocked = locked
        if (locked) {
            if (isDragging) {
                resetTouchTracking()
            }
            if (isDrawerOpen() || animator?.isRunning == true || animator?.isStarted == true) {
                closeDrawer()
            }
        }
    }

    fun isDrawerOpen(): Boolean = currentProgress > 0f

    fun openDrawer() {
        if (!isLocked) {
            animateTo(open = true)
        }
    }

    fun closeDrawer() {
        animateTo(open = false)
    }

    fun snapOpen() {
        animator?.cancel()
        applyProgress(1f)
    }

    fun snapClosed() {
        animator?.cancel()
        applyProgress(0f)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isLocked) {
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleActionDown(ev)
            MotionEvent.ACTION_MOVE -> {
                if (!dragIgnored && !isDragging && shouldStartDrag(ev)) {
                    startDrag(ev)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> resetTouchTracking()
        }

        return isDragging
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (isLocked) {
            return false
        }

        trackVelocity(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handleActionDown(ev)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragIgnored && !isDragging && shouldStartDrag(ev)) {
                    startDrag(ev)
                }
                if (isDragging) {
                    val delta = ev.x - lastTouchX
                    lastTouchX = ev.x
                    val width = getDrawerWidth()
                    if (width > 0f) {
                        val nextTranslation = ((drawerView?.translationX ?: -width) + delta)
                            .coerceIn(-width, 0f)
                        applyProgress(1f + nextTranslation / width)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    finishDrag()
                } else if (ev.actionMasked == MotionEvent.ACTION_UP && !dragIgnored) {
                    performClick()
                }
                resetTouchTracking()
            }
        }
        return isDragging || currentProgress > 0f || super.onTouchEvent(ev)
    }

    private fun handleActionDown(ev: MotionEvent) {
        downX = ev.x
        downY = ev.y
        lastTouchX = ev.x
        isDragging = false
        dragIgnored = false
        trackVelocity(ev)
    }

    private fun shouldStartDrag(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) {
            dragIgnored = true
            return false
        }

        val isHorizontalDrag = abs(dx) > touchSlop && abs(dx) > abs(dy) * HORIZONTAL_SLOPE_FACTOR
        if (!isHorizontalDrag) {
            return false
        }

        val canOpenFromClosed = currentProgress == 0f && dx > 0f && !isContentScrollingHorizontally(dx, ev)
        val canDragWhileOpen = currentProgress > 0f
        val shouldStart = canOpenFromClosed || canDragWhileOpen
        if (!shouldStart) {
            dragIgnored = true
        }
        return shouldStart
    }

    private fun isContentScrollingHorizontally(dx: Float, ev: MotionEvent): Boolean {
        val content = contentView ?: return false
        return canChildScrollHorizontally(content, dx.toInt(), ev.x.toInt(), ev.y.toInt())
    }

    private fun startDrag(ev: MotionEvent) {
        animator?.cancel()
        isDragging = true
        lastTouchX = ev.x
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun finishDrag() {
        velocityTracker?.computeCurrentVelocity(VELOCITY_UNITS_MS)
        val vx = velocityTracker?.xVelocity ?: 0f
        val shouldOpen = when {
            vx > minFlingVelocity -> true
            vx < -minFlingVelocity -> false
            else -> currentProgress >= OPEN_THRESHOLD
        }
        animateTo(open = shouldOpen)
    }

    private fun resetTouchTracking() {
        isDragging = false
        dragIgnored = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun trackVelocity(ev: MotionEvent) {
        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(ev)
    }

    private fun animateTo(open: Boolean) {
        animator?.cancel()
        val target = if (open) 1f else 0f
        if (currentProgress == target) {
            applyProgress(target)
            return
        }

        animator = ValueAnimator.ofFloat(currentProgress, target).apply {
            duration = ANIM_DURATION_MS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                applyProgress(anim.animatedValue as Float)
            }
            start()
        }
    }

    private fun applyProgress(progress: Float) {
        val wasOpen = currentProgress > 0f
        val clamped = progress.coerceIn(0f, 1f)
        currentProgress = clamped
        val width = getDrawerWidth()
        drawerView?.apply {
            translationX = -width * (1f - clamped)
            visibility = if (clamped > 0f) VISIBLE else INVISIBLE
        }
        scrimView.apply {
            alpha = clamped * MAX_SCRIM_ALPHA
            visibility = if (clamped > 0f) VISIBLE else GONE
        }
        if (!wasOpen && clamped > 0f) {
            onDrawerOpened?.invoke()
        } else if (wasOpen && clamped == 0f) {
            onDrawerClosed?.invoke()
        }
    }

    private fun getDrawerWidth(): Float {
        return (drawerView?.width ?: 0).toFloat()
    }

    private fun canChildScrollHorizontally(view: View, dx: Int, x: Int, y: Int): Boolean {
        if (view is ViewGroup) {
            val scrollX = view.scrollX
            val scrollY = view.scrollY
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i)
                val childX = x + scrollX - child.left
                val childY = y + scrollY - child.top
                val isInsideChild = child.isVisible &&
                    childX >= 0 && childX < child.width &&
                    childY >= 0 && childY < child.height
                if (isInsideChild && canChildScrollHorizontally(child, dx, childX, childY)) {
                    return true
                }
            }
        }
        return dx != 0 && view.canScrollHorizontally(-dx)
    }
}
