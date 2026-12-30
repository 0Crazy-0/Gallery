package org.fossify.gallery.helpers

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import kotlin.math.roundToInt
import org.fossify.commons.views.MySearchMenu

/**
 * Keeps [MySearchMenu]'s leading search icon backed by [SearchToBackMorphDrawable] and
 * smoothly animates between the magnifying glass and back arrow whenever search opens
 * or closes, without interfering with the external library's listeners.
 */
class SearchIconMorphHelper(
    private val searchMenu: MySearchMenu,
) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    private val searchIcon = searchMenu.binding.topToolbarSearchIcon
    private val iconSizePx = (24f * searchMenu.resources.displayMetrics.density).roundToInt()
    private val morphDrawable = SearchToBackMorphDrawable(
        sizePx = iconSizePx,
        isRtlProvider = { searchMenu.layoutDirection == View.LAYOUT_DIRECTION_RTL },
    )
    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    private var morphAnimator: ValueAnimator? = null
    private var targetIsArrow: Boolean = shouldShowArrow()
    private var observedTreeObserver: ViewTreeObserver? = null

    init {
        morphDrawable.progress = if (targetIsArrow) 1f else 0f
        searchIcon.setImageDrawable(morphDrawable)
        searchIcon.addOnAttachStateChangeListener(this)
        if (searchIcon.isAttachedToWindow) {
            attachPreDrawListener()
        }
    }

    fun updateColor(contentColor: Int) {
        morphDrawable.setIconColor(contentColor)
        if (searchIcon.drawable !== morphDrawable) {
            searchIcon.setImageDrawable(morphDrawable)
        }
    }

    override fun onPreDraw(): Boolean {
        if (searchIcon.drawable !== morphDrawable) {
            searchIcon.setImageDrawable(morphDrawable)
        }

        val shouldBeArrow = shouldShowArrow()
        if (shouldBeArrow != targetIsArrow) {
            targetIsArrow = shouldBeArrow
            animateTo(if (shouldBeArrow) 1f else 0f)
        }
        return true
    }

    override fun onViewAttachedToWindow(v: View) {
        attachPreDrawListener()
    }

    override fun onViewDetachedFromWindow(v: View) {
        detachPreDrawListener()
        morphAnimator?.cancel()
        morphAnimator = null
    }

    private fun shouldShowArrow(): Boolean {
        return searchMenu.useArrowIcon || searchMenu.isSearchOpen
    }

    private fun animateTo(target: Float) {
        morphAnimator?.cancel()
        val start = morphDrawable.progress
        if (start == target) return

        val remainingFraction = kotlin.math.abs(target - start)
        val durationMs = (ANIM_DURATION_MS * remainingFraction).roundToInt().coerceAtLeast(120).toLong()

        morphAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = durationMs
            interpolator = this@SearchIconMorphHelper.interpolator
            addUpdateListener { animator ->
                morphDrawable.progress = animator.animatedValue as Float
            }
            start()
        }
    }

    private fun attachPreDrawListener() {
        val observer = searchIcon.viewTreeObserver
        if (observer.isAlive && observedTreeObserver !== observer) {
            detachPreDrawListener()
            observer.addOnPreDrawListener(this)
            observedTreeObserver = observer
        }
    }

    private fun detachPreDrawListener() {
        val observer = observedTreeObserver
        if (observer != null && observer.isAlive) {
            observer.removeOnPreDrawListener(this)
        }
        observedTreeObserver = null
    }

    companion object {
        private const val ANIM_DURATION_MS = 300L
    }
}
