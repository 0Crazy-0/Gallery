package org.fossify.gallery.helpers

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.core.graphics.drawable.toDrawable
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.gallery.R
import org.fossify.gallery.adapters.DirectoryAdapter
import org.fossify.gallery.adapters.MediaAdapter
import org.fossify.gallery.extensions.config
import org.fossify.gallery.models.Medium
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

data class DismissThumbnailTarget(
    val rect: RectF,
    val isCropped: Boolean,
    val cornerRadiusPx: Float,
    val sourceViewRef: WeakReference<View>? = null
)

/**
 * Tracks the source gallery RecyclerView so a viewer can morph the dismissed item straight back
 * into its thumbnail cell without leaking Activity or View references.
 */
object MediaThumbnailBoundsRegistry {
    private class Entry(
        val owner: WeakReference<Activity>,
        val recyclerView: WeakReference<RecyclerView>
    )

    private val entries = ArrayList<Entry>()

    fun register(activity: Activity, recyclerView: RecyclerView) {
        entries.removeAll { it.owner.get() == null || it.owner.get() === activity || it.recyclerView.get() == null }
        entries.add(Entry(WeakReference(activity), WeakReference(recyclerView)))
    }

    fun getTargetIn(container: View, excludedActivity: Activity, mediaKey: String): DismissThumbnailTarget? {
        if (mediaKey.isEmpty() || container.width <= 0 || container.height <= 0) {
            return null
        }
        for (i in entries.lastIndex downTo 0) {
            val entry = entries[i]
            val owner = entry.owner.get()
            val recyclerView = entry.recyclerView.get()
            if (owner == null || recyclerView == null || owner.isDestroyed || owner.isFinishing) {
                entries.removeAt(i)
                continue
            }
            if (owner === excludedActivity || !recyclerView.isAttachedToWindow) {
                continue
            }
            val (position, isListViewType) = when (val adapter = recyclerView.adapter) {
                is MediaAdapter -> {
                    val pos = adapter.media.indexOfFirst { (it as? Medium)?.path == mediaKey }
                    if (pos < 0) continue
                    val settingsPath = if (owner.config.showAll && !adapter.isVaultMode) SHOW_ALL else adapter.path
                    pos to (owner.config.getFolderViewType(settingsPath) == VIEW_TYPE_LIST)
                }

                is DirectoryAdapter -> {
                    val mediaIndex = adapter.spaceMedia.indexOfFirst { it.path == mediaKey }
                    if (mediaIndex < 0) continue
                    (adapter.dirs.size + mediaIndex) to (owner.config.viewTypeFolders == VIEW_TYPE_LIST)
                }

                else -> continue
            }
            val holder = recyclerView.findViewHolderForAdapterPosition(position) ?: return null
            val thumbnail = holder.itemView.findViewById<View>(R.id.medium_thumbnail) ?: return null
            if (!thumbnail.isAttachedToWindow || thumbnail.width <= 0 || thumbnail.height <= 0) {
                return null
            }
            val rvRect = Rect()
            if (!recyclerView.getGlobalVisibleRect(rvRect)) {
                return null
            }
            val thumbLoc = IntArray(2)
            thumbnail.getLocationOnScreen(thumbLoc)
            val thumbCx = thumbLoc[0] + thumbnail.width * 0.5f
            val thumbCy = thumbLoc[1] + thumbnail.height * 0.5f
            if (!rvRect.contains(thumbCx.toInt(), thumbCy.toInt())) {
                return null
            }
            val containerLoc = IntArray(2)
            container.getLocationOnScreen(containerLoc)
            val left = (thumbLoc[0] - containerLoc[0]).toFloat()
            val top = (thumbLoc[1] - containerLoc[1]).toFloat()
            val isCropped = owner.config.cropThumbnails && !isListViewType
            val cornerRadiusPx = when {
                isListViewType -> owner.resources.getDimension(org.fossify.commons.R.dimen.rounded_corner_radius_small)
                owner.config.fileRoundedCorners -> owner.resources.getDimension(org.fossify.commons.R.dimen.rounded_corner_radius_big)
                else -> 0f
            }
            return DismissThumbnailTarget(
                rect = RectF(left, top, left + thumbnail.width, top + thumbnail.height),
                isCropped = isCropped,
                cornerRadiusPx = cornerRadiusPx,
                sourceViewRef = WeakReference(if (isListViewType) thumbnail else holder.itemView)
            )
        }
        return null
    }
}

internal fun computeCenteredFitBounds(
    container: View,
    intrinsicWidth: Int,
    intrinsicHeight: Int
): RectF? {
    val cw = container.width
    val ch = container.height
    if (intrinsicWidth <= 0 || intrinsicHeight <= 0 || cw <= 0 || ch <= 0) {
        return null
    }
    val scale = minOf(cw.toFloat() / intrinsicWidth, ch.toFloat() / intrinsicHeight)
    val drawW = intrinsicWidth * scale
    val drawH = intrinsicHeight * scale
    val left = (cw - drawW) * 0.5f
    val top = (ch - drawH) * 0.5f
    return RectF(left, top, left + drawW, top + drawH)
}

interface MediaDragDismissTarget {
    fun isZoomedOutForDrag(): Boolean
    fun shouldIgnoreVerticalDrag(rawX: Float, rawY: Float): Boolean
    fun getDisplayedMediaBoundsIn(container: View): RectF? = null
    fun onVerticalDragStarted()
    fun onVerticalDragChanged(
        translationX: Float,
        translationY: Float,
        scale: Float,
        chromeAlpha: Float,
        mediaAlpha: Float
    )

    fun onVerticalDragEnded()
}

fun View.containsRawPoint(rawX: Float, rawY: Float): Boolean {
    if (visibility != View.VISIBLE || width == 0 || height == 0) {
        return false
    }
    val location = IntArray(2)
    getLocationOnScreen(location)
    val left = location[0].toFloat()
    val top = location[1].toFloat()
    return rawX >= left && rawX <= left + width && rawY >= top && rawY <= top + height
}

/**
 * Adds interactive drag-to-dismiss (free X/Y drag with smooth shrinking and translucent backdrop
 * reveal) and silent swipe-up-to-share to media viewers built on `activity_medium.xml`.
 *
 * Window translucency is enabled only while dragging down (API 30+) and reverted when the drag
 * snaps back or before a normal finish so existing open/close and predictive back transitions
 * are preserved.
 */
class MediaDragDismissHelper(
    private val activity: Activity,
    private val rootContainer: ViewGroup,
    private val dragContainer: ViewGroup,
    private val viewPager: ViewGroup,
    private val chromeViews: List<View>,
    private val targetProvider: () -> MediaDragDismissTarget?,
    private val dismissTargetProvider: (() -> DismissThumbnailTarget?)? = null,
    private val allowDownDrag: () -> Boolean,
    private val allowUpShare: () -> Boolean,
    private val onDismiss: () -> Unit,
    private val onShare: () -> Unit,
    private val onTranslucencyChanged: ((Boolean) -> Unit)? = null
) {
    private enum class DragMode {
        IDLE,
        PENDING,
        DRAG_DOWN,
        SWIPE_UP
    }

    companion object {
        private const val DOWN_SLOPE_RATIO = 1.15f
        private const val UP_SLOPE_RATIO = 1.25f
        private const val MAX_SCALE_REDUCTION = 0.42f
        private const val SCALE_PROGRESS_HEIGHT_FRACTION = 0.40f
        private const val BACKDROP_FADE_MULTIPLIER = 1.15f
        private const val CHROME_FADE_MULTIPLIER = 4f

        private const val DISMISS_DISTANCE_DP = 120f
        private const val DISMISS_VELOCITY_DP = 900f
        private const val SHARE_DISTANCE_DP = 90f
        private const val SHARE_VELOCITY_DP = 800f
        private const val MIN_FLING_DISTANCE_DP = 32f

        private const val UP_MAX_OFFSET_DP = 56f
        private const val UP_RESISTANCE_DP = 180f

        private const val SNAP_BACK_DURATION_MS = 220L
        private const val SHARE_RETURN_DURATION_MS = 180L
        private const val DISMISS_DURATION_MS = 200L
        private const val DISMISS_RETURN_DURATION_MS = 220L
        private const val DISMISS_EXTRA_SCALE_DROP = 0.14f
        private const val DISMISS_EXTRA_TRANSLATE_DP = 120f
        private const val OUTLINE_EPSILON_PX = 1f
    }

    private val density = activity.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
    private val dismissDistance = DISMISS_DISTANCE_DP * density
    private val dismissVelocity = DISMISS_VELOCITY_DP * density
    private val shareDistance = SHARE_DISTANCE_DP * density
    private val shareVelocity = SHARE_VELOCITY_DP * density
    private val minFlingDistance = MIN_FLING_DISTANCE_DP * density
    private val upMaxOffset = UP_MAX_OFFSET_DP * density
    private val upResistance = UP_RESISTANCE_DP * density
    private val dismissExtraTranslate = DISMISS_EXTRA_TRANSLATE_DP * density

    private val backdropDrawable = Color.BLACK.toDrawable()
    private var backdropColor = Color.BLACK
    private var isWindowTranslucent = false
    private var isDismissing = false

    private var mode = DragMode.IDLE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downRawX = 0f
    private var downRawY = 0f
    private var downLocalX = 0f
    private var downLocalY = 0f
    private var lastTx = 0f
    private var lastTy = 0f
    private var lastScale = 1f
    private var lastBackdropAlpha = 1f
    private var lastChromeAlpha = 1f

    private var velocityTracker: VelocityTracker? = null
    private var activeTarget: MediaDragDismissTarget? = null
    private var savedChromeAlphas = FloatArray(chromeViews.size) { 1f }
    private var savedRootClipChildren = true
    private var savedDragClipChildren = true
    private var savedPagerClipChildren = true
    private var savedDragOutlineProvider: ViewOutlineProvider? = null
    private var savedDragClipToOutline = false
    private var isReturnClipActive = false
    private var hiddenSourceViewRef: WeakReference<View>? = null
    private var savedSourceViewAlpha = 1f
    private var isDragDownVisualActive = false
    private var animator: ValueAnimator? = null

    init {
        rootContainer.background = backdropDrawable
        viewPager.background = null
    }

    fun updateBackdropColor(color: Int) {
        backdropColor = color
        backdropDrawable.color = color
        if (mode == DragMode.IDLE && !isDismissing && animator == null) {
            backdropDrawable.alpha = 255
        }
    }

    fun enableWindowTranslucency() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !isWindowTranslucent) {
            isWindowTranslucent = true
            activity.window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            activity.window.decorView.setBackgroundColor(Color.TRANSPARENT)
            val converted = try {
                activity.setTranslucent(true)
            } catch (_: Throwable) {
                false
            }
            if (converted) {
                onTranslucencyChanged?.invoke(true)
            } else {
                isWindowTranslucent = false
                activity.window.setBackgroundDrawable(backdropColor.toDrawable())
                activity.window.decorView.setBackgroundColor(backdropColor)
            }
        }
    }

    fun disableWindowTranslucency() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isWindowTranslucent) {
            isWindowTranslucent = false
            activity.window.setBackgroundDrawable(backdropColor.toDrawable())
            activity.window.decorView.setBackgroundColor(backdropColor)
            try {
                activity.setTranslucent(false)
            } catch (_: Throwable) {
            }
            onTranslucencyChanged?.invoke(false)
        }
    }

    fun cancelAnimations() {
        animator?.cancel()
        animator = null
        isDismissing = false
        releaseVelocityTracker()
        val disableTranslucency = !activity.isFinishing
        if (mode != DragMode.IDLE || isDragDownVisualActive || activeTarget != null || (disableTranslucency && isWindowTranslucent)) {
            resetVisualState(disableTranslucency = disableTranslucency)
            mode = DragMode.IDLE
            activeTarget = null
        }
    }

    fun dispatchTouchEvent(
        ev: MotionEvent,
        superDispatch: (MotionEvent) -> Boolean,
        superCancel: (MotionEvent) -> Unit
    ): Boolean {
        if (isDismissing) {
            return true
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (animator != null) {
                    // Finish any in-flight snap-back immediately so the user can re-grab seamlessly
                    animator?.cancel()
                    animator = null
                    resetVisualState()
                }
                initPending(ev)
                return superDispatch(ev)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                when (mode) {
                    DragMode.PENDING -> {
                        mode = DragMode.IDLE
                        releaseVelocityTracker()
                        return superDispatch(ev)
                    }

                    DragMode.DRAG_DOWN, DragMode.SWIPE_UP -> {
                        animateBackToRest(triggerShare = false, durationMs = SNAP_BACK_DURATION_MS)
                        return true
                    }

                    DragMode.IDLE -> return superDispatch(ev)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                val pointerIndex = ev.findPointerIndex(activePointerId)
                if (pointerIndex < 0) {
                    return if (mode == DragMode.DRAG_DOWN || mode == DragMode.SWIPE_UP) true else superDispatch(ev)
                }

                when (mode) {
                    DragMode.IDLE -> return superDispatch(ev)

                    DragMode.PENDING -> {
                        val target = activeTarget
                        if (target == null || !target.isZoomedOutForDrag()) {
                            mode = DragMode.IDLE
                            releaseVelocityTracker()
                            return superDispatch(ev)
                        }

                        val rawX = getRawXForPointer(ev, pointerIndex)
                        val rawY = getRawYForPointer(ev, pointerIndex)
                        val dx = rawX - downRawX
                        val dy = rawY - downRawY
                        val absDx = abs(dx)
                        val absDy = abs(dy)

                        if (absDx <= touchSlop && absDy <= touchSlop) {
                            return superDispatch(ev)
                        }

                        val canDown = allowDownDrag() && dy > touchSlop && dy > absDx * DOWN_SLOPE_RATIO
                        val canUp = allowUpShare() && dy < -touchSlop && absDy > absDx * UP_SLOPE_RATIO

                        if (canDown) {
                            startDrag(DragMode.DRAG_DOWN, ev, target, superCancel)
                            applyDragDown(dx, dy)
                            return true
                        } else if (canUp) {
                            startDrag(DragMode.SWIPE_UP, ev, target, superCancel)
                            applySwipeUp(dy)
                            return true
                        } else {
                            // Horizontal swipe (ViewPager) or gesture disabled — step aside completely
                            mode = DragMode.IDLE
                            releaseVelocityTracker()
                            return superDispatch(ev)
                        }
                    }

                    DragMode.DRAG_DOWN -> {
                        val rawX = getRawXForPointer(ev, pointerIndex)
                        val rawY = getRawYForPointer(ev, pointerIndex)
                        applyDragDown(rawX - downRawX, rawY - downRawY)
                        return true
                    }

                    DragMode.SWIPE_UP -> {
                        val rawY = getRawYForPointer(ev, pointerIndex)
                        applySwipeUp(rawY - downRawY)
                        return true
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if ((mode == DragMode.DRAG_DOWN || mode == DragMode.SWIPE_UP) &&
                    ev.getPointerId(ev.actionIndex) == activePointerId
                ) {
                    animateBackToRest(triggerShare = false, durationMs = SNAP_BACK_DURATION_MS)
                    return true
                }
                return superDispatch(ev)
            }

            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(ev)
                val pointerIndex = ev.findPointerIndex(activePointerId)
                val rawY = if (pointerIndex >= 0) getRawYForPointer(ev, pointerIndex) else ev.rawY
                val dy = rawY - downRawY
                velocityTracker?.computeCurrentVelocity(1000)
                val vy = velocityTracker?.getYVelocity(activePointerId) ?: 0f

                return when (mode) {
                    DragMode.DRAG_DOWN -> {
                        val shouldDismiss = dy > dismissDistance || (vy > dismissVelocity && dy > minFlingDistance)
                        releaseVelocityTracker()
                        if (shouldDismiss) {
                            animateDismiss(vy)
                        } else {
                            animateBackToRest(triggerShare = false, durationMs = SNAP_BACK_DURATION_MS)
                        }
                        true
                    }

                    DragMode.SWIPE_UP -> {
                        val upDist = -dy
                        val shouldShare = upDist > shareDistance || (-vy > shareVelocity && upDist > minFlingDistance)
                        releaseVelocityTracker()
                        animateBackToRest(triggerShare = shouldShare, durationMs = SHARE_RETURN_DURATION_MS)
                        true
                    }

                    DragMode.PENDING, DragMode.IDLE -> {
                        mode = DragMode.IDLE
                        if (animator == null) {
                            activeTarget = null
                        }
                        releaseVelocityTracker()
                        superDispatch(ev)
                    }
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                releaseVelocityTracker()
                return when (mode) {
                    DragMode.DRAG_DOWN, DragMode.SWIPE_UP -> {
                        animateBackToRest(triggerShare = false, durationMs = SNAP_BACK_DURATION_MS)
                        true
                    }

                    DragMode.PENDING, DragMode.IDLE -> {
                        mode = DragMode.IDLE
                        if (animator == null) {
                            activeTarget = null
                        }
                        superDispatch(ev)
                    }
                }
            }

            else -> return superDispatch(ev)
        }
    }

    private fun initPending(ev: MotionEvent) {
        mode = DragMode.IDLE
        activeTarget = null
        releaseVelocityTracker()

        val target = targetProvider() ?: return
        if ((!allowDownDrag() && !allowUpShare()) ||
            !target.isZoomedOutForDrag() ||
            target.shouldIgnoreVerticalDrag(ev.rawX, ev.rawY)
        ) {
            return
        }

        activeTarget = target
        activePointerId = ev.getPointerId(0)
        downRawX = ev.rawX
        downRawY = ev.rawY
        downLocalX = ev.x
        downLocalY = ev.y
        mode = DragMode.PENDING
        velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun startDrag(
        newMode: DragMode,
        ev: MotionEvent,
        target: MediaDragDismissTarget,
        superCancel: (MotionEvent) -> Unit
    ) {
        mode = newMode
        lastTx = 0f
        lastTy = 0f
        lastScale = 1f
        lastBackdropAlpha = 1f
        lastChromeAlpha = 1f

        val cancelEvent = MotionEvent.obtain(ev).apply {
            action = MotionEvent.ACTION_CANCEL
        }
        superCancel(cancelEvent)
        cancelEvent.recycle()

        if (newMode == DragMode.DRAG_DOWN) {
            enableWindowTranslucency()
            hideSourceThumbnail()
            savedRootClipChildren = rootContainer.clipChildren
            savedDragClipChildren = dragContainer.clipChildren
            savedPagerClipChildren = viewPager.clipChildren
            rootContainer.clipChildren = false
            dragContainer.clipChildren = false
            viewPager.clipChildren = false
            savedChromeAlphas = FloatArray(chromeViews.size) { index -> chromeViews[index].alpha }
            isDragDownVisualActive = true
        }

        target.onVerticalDragStarted()
    }

    private fun applyDragDown(dx: Float, dy: Float) {
        val height = dragContainer.height.takeIf { it > 0 }
            ?: activity.resources.displayMetrics.heightPixels
        val progress = (dy.coerceAtLeast(0f) / (height * SCALE_PROGRESS_HEIGHT_FRACTION)).coerceIn(0f, 1f)
        val scale = 1f - progress * MAX_SCALE_REDUCTION
        val pivotX = dragContainer.width / 2f
        val pivotY = dragContainer.height / 2f

        // Pin the point the user originally grabbed directly under their finger while shrinking
        val tx = dx + (downLocalX - pivotX) * (1f - scale)
        val ty = dy + (downLocalY - pivotY) * (1f - scale)
        val backdropAlpha = (1f - progress * BACKDROP_FADE_MULTIPLIER).coerceIn(0f, 1f)
        val chromeAlpha = (1f - progress * CHROME_FADE_MULTIPLIER).coerceIn(0f, 1f)

        lastTx = tx
        lastTy = ty
        lastScale = scale
        lastBackdropAlpha = backdropAlpha
        lastChromeAlpha = chromeAlpha

        backdropDrawable.alpha = (backdropAlpha * 255f).toInt()
        for (i in chromeViews.indices) {
            chromeViews[i].alpha = savedChromeAlphas[i] * chromeAlpha
        }
        activeTarget?.onVerticalDragChanged(tx, ty, scale, chromeAlpha, mediaAlpha = 1f)
    }

    private fun applySwipeUp(dy: Float) {
        val visualDy = if (dy < 0f) {
            -upMaxOffset * (1f - exp(dy / upResistance))
        } else {
            0f
        }
        lastTx = 0f
        lastTy = visualDy
        lastScale = 1f
        lastBackdropAlpha = 1f
        lastChromeAlpha = 1f
        activeTarget?.onVerticalDragChanged(0f, visualDy, 1f, chromeAlpha = 1f, mediaAlpha = 1f)
    }

    private fun animateBackToRest(triggerShare: Boolean, durationMs: Long) {
        val wasDragDown = mode == DragMode.DRAG_DOWN
        val startTx = lastTx
        val startTy = lastTy
        val startScale = lastScale
        val startBackdrop = lastBackdropAlpha
        val startChrome = lastChromeAlpha
        val target = activeTarget
        mode = DragMode.IDLE

        if (triggerShare) {
            onShare()
        }

        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val tx = startTx * (1f - f)
                val ty = startTy * (1f - f)
                val scale = startScale + (1f - startScale) * f
                val chromeAlpha = if (wasDragDown) startChrome + (1f - startChrome) * f else 1f
                if (wasDragDown) {
                    val backdropAlpha = startBackdrop + (1f - startBackdrop) * f
                    backdropDrawable.alpha = (backdropAlpha * 255f).toInt()
                    for (i in chromeViews.indices) {
                        chromeViews[i].alpha = savedChromeAlphas[i] * chromeAlpha
                    }
                }
                target?.onVerticalDragChanged(tx, ty, scale, chromeAlpha, mediaAlpha = 1f)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        resetVisualState(target = target, wasDragDown = wasDragDown)
                        animator = null
                        activeTarget = null
                    }
                }
            })
            start()
        }
    }

    private fun animateDismiss(velocityY: Float) {
        isDismissing = true
        val startTx = lastTx
        val startTy = lastTy
        val startScale = lastScale
        val startBackdrop = lastBackdropAlpha
        val startChrome = lastChromeAlpha
        val target = activeTarget
        mode = DragMode.IDLE

        val thumbnailTarget = dismissTargetProvider?.invoke()
        if (thumbnailTarget != null) {
            animateDismissToThumbnail(
                target = target,
                thumbnailTarget = thumbnailTarget,
                startTx = startTx,
                startTy = startTy,
                startScale = startScale,
                startBackdrop = startBackdrop,
                startChrome = startChrome
            )
            return
        }

        val endTx = startTx
        val extraY = maxOf(dismissExtraTranslate, (velocityY * 0.14f).coerceAtLeast(0f))
        val endTy = startTy + extraY
        val endScale = (startScale - DISMISS_EXTRA_SCALE_DROP).coerceAtLeast(0.35f)
        restoreSourceThumbnail()

        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DISMISS_DURATION_MS
            interpolator = AccelerateInterpolator(1.5f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val tx = startTx + (endTx - startTx) * f
                val ty = startTy + (endTy - startTy) * f
                val scale = startScale + (endScale - startScale) * f
                val backdropAlpha = startBackdrop * (1f - f)
                val chromeAlpha = startChrome * (1f - f)
                val mediaAlpha = 1f - f
                backdropDrawable.alpha = (backdropAlpha * 255f).toInt()
                for (i in chromeViews.indices) {
                    chromeViews[i].alpha = savedChromeAlphas[i] * chromeAlpha
                }
                target?.onVerticalDragChanged(tx, ty, scale, chromeAlpha, mediaAlpha)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        animator = null
                        activeTarget = null
                        onDismiss()
                    }
                }
            })
            start()
        }
    }

    private fun animateDismissToThumbnail(
        target: MediaDragDismissTarget?,
        thumbnailTarget: DismissThumbnailTarget,
        startTx: Float,
        startTy: Float,
        startScale: Float,
        startBackdrop: Float,
        startChrome: Float
    ) {
        val cw = dragContainer.width.toFloat()
        val ch = dragContainer.height.toFloat()
        val pivotX = cw * 0.5f
        val pivotY = ch * 0.5f
        val mediaBounds = target?.getDisplayedMediaBoundsIn(dragContainer)
            ?: RectF(0f, 0f, cw, ch)
        val thumbRect = thumbnailTarget.rect
        val scaleX = thumbRect.width() / mediaBounds.width().coerceAtLeast(1f)
        val scaleY = thumbRect.height() / mediaBounds.height().coerceAtLeast(1f)
        val endScale = if (thumbnailTarget.isCropped) maxOf(scaleX, scaleY) else minOf(scaleX, scaleY)
        val endTx = thumbRect.centerX() - (pivotX + (mediaBounds.centerX() - pivotX) * endScale)
        val endTy = thumbRect.centerY() - (pivotY + (mediaBounds.centerY() - pivotY) * endScale)

        val startCx = pivotX + (mediaBounds.centerX() - pivotX) * startScale + startTx
        val startCy = pivotY + (mediaBounds.centerY() - pivotY) * startScale + startTy
        val startHalfW = mediaBounds.width() * startScale * 0.5f
        val startHalfH = mediaBounds.height() * startScale * 0.5f
        val startClip = RectF(
            startCx - startHalfW,
            startCy - startHalfH,
            startCx + startHalfW,
            startCy + startHalfH
        )
        val endClip = if (thumbnailTarget.isCropped) {
            RectF(thumbRect)
        } else {
            val endHalfW = mediaBounds.width() * endScale * 0.5f
            val endHalfH = mediaBounds.height() * endScale * 0.5f
            RectF(
                thumbRect.centerX() - endHalfW,
                thumbRect.centerY() - endHalfH,
                thumbRect.centerX() + endHalfW,
                thumbRect.centerY() + endHalfH
            )
        }

        val currentClip = RectF(startClip)
        var lastClipLeft = startClip.left
        var lastClipTop = startClip.top
        var lastClipRight = startClip.right
        var lastClipBottom = startClip.bottom
        var lastCornerRadius = 0f
        var currentCornerRadius = 0f

        savedDragOutlineProvider = dragContainer.outlineProvider
        savedDragClipToOutline = dragContainer.clipToOutline
        isReturnClipActive = true
        dragContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val left = currentClip.left.roundToInt()
                val top = currentClip.top.roundToInt()
                val right = currentClip.right.roundToInt()
                val bottom = currentClip.bottom.roundToInt()
                if (right > left && bottom > top) {
                    outline.setRoundRect(left, top, right, bottom, currentCornerRadius)
                }
            }
        }
        dragContainer.clipToOutline = true
        dragContainer.invalidateOutline()

        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DISMISS_RETURN_DURATION_MS
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val tx = startTx + (endTx - startTx) * f
                val ty = startTy + (endTy - startTy) * f
                val scale = startScale + (endScale - startScale) * f
                val backdropAlpha = startBackdrop * (1f - f)
                val chromeAlpha = startChrome * (1f - f)

                currentClip.set(
                    startClip.left + (endClip.left - startClip.left) * f,
                    startClip.top + (endClip.top - startClip.top) * f,
                    startClip.right + (endClip.right - startClip.right) * f,
                    startClip.bottom + (endClip.bottom - startClip.bottom) * f
                )
                currentCornerRadius = thumbnailTarget.cornerRadiusPx * f
                if (abs(currentClip.left - lastClipLeft) >= OUTLINE_EPSILON_PX ||
                    abs(currentClip.top - lastClipTop) >= OUTLINE_EPSILON_PX ||
                    abs(currentClip.right - lastClipRight) >= OUTLINE_EPSILON_PX ||
                    abs(currentClip.bottom - lastClipBottom) >= OUTLINE_EPSILON_PX ||
                    abs(currentCornerRadius - lastCornerRadius) >= OUTLINE_EPSILON_PX
                ) {
                    lastClipLeft = currentClip.left
                    lastClipTop = currentClip.top
                    lastClipRight = currentClip.right
                    lastClipBottom = currentClip.bottom
                    lastCornerRadius = currentCornerRadius
                    dragContainer.invalidateOutline()
                }

                backdropDrawable.alpha = (backdropAlpha * 255f).toInt()
                for (i in chromeViews.indices) {
                    chromeViews[i].alpha = savedChromeAlphas[i] * chromeAlpha
                }
                target?.onVerticalDragChanged(tx, ty, scale, chromeAlpha, mediaAlpha = 1f)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        animator = null
                        activeTarget = null
                        restoreSourceThumbnail()
                        if (dragContainer.isAttachedToWindow) {
                            dragContainer.postOnAnimation {
                                if (isDismissing && !activity.isFinishing && !activity.isDestroyed) {
                                    onDismiss()
                                }
                            }
                        } else {
                            onDismiss()
                        }
                    }
                }
            })
            start()
        }
    }

    private fun hideSourceThumbnail() {
        val view = dismissTargetProvider?.invoke()?.sourceViewRef?.get() ?: return
        val previous = hiddenSourceViewRef?.get()
        if (previous === view) {
            return
        }
        restoreSourceThumbnail()
        savedSourceViewAlpha = view.alpha
        hiddenSourceViewRef = WeakReference(view)
        view.alpha = 0f
    }

    private fun restoreSourceThumbnail() {
        val view = hiddenSourceViewRef?.get()
        hiddenSourceViewRef = null
        if (view != null) {
            view.alpha = savedSourceViewAlpha
        }
        savedSourceViewAlpha = 1f
    }

    private fun resetVisualState(
        target: MediaDragDismissTarget? = activeTarget,
        wasDragDown: Boolean = isDragDownVisualActive,
        disableTranslucency: Boolean = true
    ) {
        restoreSourceThumbnail()
        backdropDrawable.alpha = 255
        dragContainer.alpha = 1f
        if (isReturnClipActive) {
            dragContainer.clipToOutline = savedDragClipToOutline
            dragContainer.outlineProvider = savedDragOutlineProvider
            dragContainer.invalidateOutline()
            savedDragOutlineProvider = null
            isReturnClipActive = false
        }
        if (wasDragDown || isDragDownVisualActive) {
            rootContainer.clipChildren = savedRootClipChildren
            dragContainer.clipChildren = savedDragClipChildren
            viewPager.clipChildren = savedPagerClipChildren
            for (i in chromeViews.indices) {
                chromeViews[i].alpha = savedChromeAlphas[i]
            }
            isDragDownVisualActive = false
        }
        target?.onVerticalDragChanged(0f, 0f, 1f, chromeAlpha = 1f, mediaAlpha = 1f)
        target?.onVerticalDragEnded()
        if (disableTranslucency) {
            disableWindowTranslucency()
        }
        lastTx = 0f
        lastTy = 0f
        lastScale = 1f
        lastBackdropAlpha = 1f
        lastChromeAlpha = 1f
    }

    private fun getRawXForPointer(ev: MotionEvent, pointerIndex: Int): Float {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ev.getRawX(pointerIndex)
        } else {
            ev.rawX
        }
    }

    private fun getRawYForPointer(ev: MotionEvent, pointerIndex: Int): Float {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ev.getRawY(pointerIndex)
        } else {
            ev.rawY
        }
    }

    private fun releaseVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
