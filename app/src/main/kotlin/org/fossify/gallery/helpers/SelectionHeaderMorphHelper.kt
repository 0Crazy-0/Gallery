package org.fossify.gallery.helpers

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.ActionMode
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import kotlin.math.roundToInt
import androidx.activity.OnBackPressedCallback
import androidx.core.view.get
import androidx.core.view.isVisible
import androidx.core.view.size
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getPopupMenuTheme
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.views.MySearchMenu
import org.fossify.gallery.R
import org.fossify.gallery.databinding.LayoutSelectionHeaderPillsBinding

/**
 * Replaces the default AppCompat contextual ActionMode bar with a fluid morph of [MySearchMenu]'s
 * search pill: the pill shrinks from the left to hold Properties, Pin/Unpin (or Edit for media),
 * and the overflow menu, a flush left edge close tab slides in from the screen wall, and the
 * selection count floats centered between them.
 */
class SelectionHeaderMorphHelper(
    private val activity: BaseSimpleActivity,
    private val searchMenu: MySearchMenu,
) {
    private val menuBinding = searchMenu.binding
    private val searchBarContainer = menuBinding.searchBarContainer
    private val toolbarContainer = menuBinding.toolbarContainer
    private val searchIcon = menuBinding.topToolbarSearchIcon
    private val searchInput = menuBinding.topToolbarSearch
    private val toolbar = menuBinding.topToolbar

    private val showInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    // Expanding back to the full search bar should decelerate gently into place instead of snapping shut.
    private val hideInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val cornerRadiusPx = activity.resources.getDimension(org.fossify.commons.R.dimen.material_dialog_corner_radius)
    private val density = activity.resources.displayMetrics.density

    private val morphPillBg = View(activity).apply {
        background = createPillDrawable()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val pillsBinding: LayoutSelectionHeaderPillsBinding
    private val closeTab: View
    private val closeButton: View
    private val counterSlot: View
    private val countText: TextView
    private val actionsPill: View
    private val propertiesButton: View
    private val secondaryButton: android.widget.ImageButton
    private val overflowButton: View

    private var morphAnimator: ValueAnimator? = null
    private var widthAnimator: ValueAnimator? = null
    private var morphProgress = 0f
    private var isSelectionActive = false
    private var activeMode: FloatingActionMode? = null
    private var activePopup: PopupMenu? = null

    private var primaryActionId: Int? = null
    private var secondaryActionId: Int? = null
    private var secondaryActionEnabled = true
    private var currentSecondaryIconRes = 0

    private var searchInputWasFocusable = true
    private var searchInputWasFocusableInTouchMode = true

    init {
        searchMenu.clipChildren = false
        searchBarContainer.clipChildren = false
        searchBarContainer.clipToPadding = false

        val pillLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END or Gravity.CENTER_VERTICAL
        )
        searchBarContainer.addView(morphPillBg, 0, pillLp)

        LayoutInflater.from(activity).inflate(R.layout.layout_selection_header_pills, searchBarContainer, true)
        pillsBinding = LayoutSelectionHeaderPillsBinding.bind(searchBarContainer)
        closeTab = pillsBinding.selectionCloseTab
        closeButton = pillsBinding.selectionHeaderClose
        counterSlot = pillsBinding.selectionCounterSlot
        countText = pillsBinding.selectionHeaderCount
        actionsPill = pillsBinding.selectionActionsPill
        propertiesButton = pillsBinding.selectionHeaderProperties
        secondaryButton = pillsBinding.selectionHeaderSecondary
        overflowButton = pillsBinding.selectionHeaderOverflow

        closeTab.background = createLeftTabDrawable()
        closeTab.clipToOutline = true

        closeTab.setOnClickListener { activeMode?.finish() }
        closeButton.setOnClickListener { activeMode?.finish() }
        countText.setOnClickListener { activeMode?.customView?.performClick() }
        propertiesButton.setOnClickListener {
            primaryActionId?.let { id -> dispatchAction(id) }
        }
        secondaryButton.setOnClickListener {
            if (secondaryActionEnabled) {
                secondaryActionId?.let { id -> dispatchAction(id) }
            }
        }
        overflowButton.setOnClickListener { showOverflowPopup() }

        searchBarContainer.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                syncPillHeights()
                syncCloseTabAndCounterLayout()
                if (isSelectionActive && morphAnimator?.isRunning != true) {
                    applyMorphProgress(morphProgress)
                }
            }
        }

        toolbarContainer.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                syncPillHeights()
            }
        }

        updateColors()
        syncPillHeights()
        syncCloseTabAndCounterLayout()
    }

    fun startActionMode(callback: ActionMode.Callback): ActionMode {
        activeMode?.finish()
        val mode = FloatingActionMode(callback)
        if (!mode.start()) {
            return mode
        }
        activeMode = mode
        return mode
    }

    fun finishSelectionMode(): Boolean {
        val mode = activeMode ?: return false
        mode.finish()
        return true
    }

    fun hideImmediately() {
        activePopup?.dismiss()
        activePopup = null
        activeMode?.let { mode ->
            activeMode = null
            mode.destroySilently()
        }
        isSelectionActive = false
        morphAnimator?.cancel()
        widthAnimator?.cancel()
        secondaryButton.animate().cancel()
        secondaryButton.scaleX = 1f
        secondaryButton.scaleY = 1f
        morphProgress = 0f
        applyMorphProgress(0f)
        setSearchInteractive(true)
        closeTab.visibility = View.GONE
        counterSlot.visibility = View.GONE
        actionsPill.visibility = View.GONE
        toolbar.visibility = View.VISIBLE
        morphPillBg.layoutParams = morphPillBg.layoutParams.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
        }
    }

    fun updateColors() {
        // Transfer MySearchMenu's pill surface onto morphPillBg so the capsule can shrink
        // cleanly from the left without relayouting the EditText or toolbar.
        toolbarContainer.background = null
        val backgroundColor = activity.getProperBackgroundColor()
        val contentColor = backgroundColor.getContrastColor()
        val pillColor = activity.getProperPrimaryColor().adjustAlpha(0.25f)
        val iconTint = ColorStateList.valueOf(contentColor)
        val rippleColor = ColorStateList.valueOf(contentColor.adjustAlpha(0.16f))

        (morphPillBg.background as? GradientDrawable)?.setColor(pillColor)
        (closeTab.background as? GradientDrawable)?.setColor(pillColor)

        pillsBinding.selectionHeaderClose.imageTintList = iconTint
        pillsBinding.selectionHeaderProperties.imageTintList = iconTint
        pillsBinding.selectionHeaderSecondary.imageTintList = iconTint
        pillsBinding.selectionHeaderOverflow.imageTintList = iconTint
        countText.setTextColor(contentColor)

        applyCircularRipple(closeButton, rippleColor)
        applyCircularRipple(propertiesButton, rippleColor)
        applyCircularRipple(secondaryButton, rippleColor)
        applyCircularRipple(overflowButton, rippleColor, insetPx = (4f * density).roundToInt())
        applyPillRipple(countText, rippleColor)
    }

    private fun createPillDrawable() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx
    }

    private fun isRtlLayout(): Boolean =
        activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    private fun createLeftTabDrawable() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadii = if (isRtlLayout()) {
            floatArrayOf(cornerRadiusPx, cornerRadiusPx, 0f, 0f, 0f, 0f, cornerRadiusPx, cornerRadiusPx)
        } else {
            floatArrayOf(0f, 0f, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, 0f, 0f)
        }
    }

    private fun applyCircularRipple(view: View, color: ColorStateList, insetPx: Int = 0) {
        val existing = view.background
        if (existing is RippleDrawable) {
            existing.setColor(color)
        } else {
            val oval = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFFFFFFF.toInt())
            }
            val mask = if (insetPx > 0) InsetDrawable(oval, insetPx) else oval
            view.background = RippleDrawable(color, null, mask)
        }
    }

    private fun applyPillRipple(view: View, color: ColorStateList) {
        val existing = view.background
        if (existing is RippleDrawable) {
            existing.setColor(color)
        } else {
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(0xFFFFFFFF.toInt())
            }
            view.background = RippleDrawable(color, null, mask)
        }
    }

    private fun syncPillHeights() {
        val targetHeight = toolbarContainer.height.takeIf { it > 0 }
            ?: (searchBarContainer.height - searchBarContainer.paddingTop - searchBarContainer.paddingBottom)
                .takeIf { it > 0 }
            ?: (40f * density).toInt()

        updateHeightIfNeeded(morphPillBg, targetHeight)
        updateHeightIfNeeded(closeTab, targetHeight)
        updateHeightIfNeeded(counterSlot, targetHeight)
        updateHeightIfNeeded(actionsPill, targetHeight)
    }

    private fun updateHeightIfNeeded(view: View, height: Int) {
        val lp = view.layoutParams ?: return
        if (lp.height != height) {
            lp.height = height
            view.layoutParams = lp
        }
    }

    private fun syncSelectionContent(mode: FloatingActionMode) {
        val menu = mode.menu
        val rawCounterLabel = (mode.customView as? TextView)?.text?.toString().orEmpty()
        val counterLabel = formatCounterLabel(rawCounterLabel)
        if (counterLabel.isNotEmpty() && countText.text?.toString() != counterLabel) {
            countText.text = counterLabel
        }

        val propertiesItem = menu.findItem(R.id.cab_properties)?.takeIf { it.isVisible }
        primaryActionId = propertiesItem?.itemId
        propertiesButton.isVisible = propertiesItem != null

        val confirmItem = menu.findItem(R.id.cab_confirm_selection)?.takeIf { it.isVisible }
        val pinItem = menu.findItem(R.id.cab_pin)?.takeIf { it.isVisible }
        val unpinItem = menu.findItem(R.id.cab_unpin)?.takeIf { it.isVisible }
        val editMenuItem = menu.findItem(R.id.cab_edit)
        val editItem = editMenuItem?.takeIf { it.isVisible }
        val isReordering =
            menu.findItem(R.id.cab_move_to_top)?.isVisible == true ||
                menu.findItem(R.id.cab_move_to_bottom)?.isVisible == true

        val nextSecondaryId: Int?
        val nextIconRes: Int
        val nextContentDesc: CharSequence?
        val nextEnabled: Boolean

        when {
            confirmItem != null -> {
                nextSecondaryId = confirmItem.itemId
                nextIconRes = R.drawable.ic_check_outline_vector
                nextContentDesc = confirmItem.title
                nextEnabled = true
            }
            pinItem != null -> {
                nextSecondaryId = pinItem.itemId
                nextIconRes = R.drawable.ic_pin_outline_vector
                nextContentDesc = pinItem.title
                nextEnabled = true
            }
            unpinItem != null -> {
                nextSecondaryId = unpinItem.itemId
                nextIconRes = R.drawable.ic_unpin_outline_vector
                nextContentDesc = unpinItem.title
                nextEnabled = true
            }
            editItem != null -> {
                nextSecondaryId = editItem.itemId
                nextIconRes = R.drawable.ic_edit_outline_vector
                nextContentDesc = editItem.title
                nextEnabled = true
            }
            !isReordering && editMenuItem != null -> {
                // Keep the 3-button pill geometry steady for media selections where Edit is unavailable
                // (e.g. multiple selected items, videos, or SVGs in Vault).
                nextSecondaryId = editMenuItem.itemId
                nextIconRes = R.drawable.ic_edit_outline_vector
                nextContentDesc = editMenuItem.title
                nextEnabled = false
            }
            else -> {
                nextSecondaryId = null
                nextIconRes = 0
                nextContentDesc = null
                nextEnabled = false
            }
        }

        val previousWidth = currentActionsPillWidth()
        secondaryActionId = nextSecondaryId
        secondaryActionEnabled = nextEnabled
        secondaryButton.isVisible = nextSecondaryId != null
        secondaryButton.isEnabled = nextEnabled
        secondaryButton.isClickable = nextEnabled
        secondaryButton.contentDescription = nextContentDesc

        if (nextIconRes != 0) {
            updateSecondaryIcon(nextIconRes, nextEnabled)
        }

        val hasOverflowItems = collectVisibleOverflowItems(menu).isNotEmpty()
        overflowButton.isVisible = hasOverflowItems
        syncCloseTabAndCounterLayout()

        if (isSelectionActive && morphAnimator?.isRunning != true) {
            val targetWidth = measureActionsPillWidth()
            if (previousWidth > 0 && targetWidth != previousWidth && morphProgress >= 0.99f) {
                animateRightPillWidth(previousWidth, targetWidth)
            } else {
                applyMorphProgress(morphProgress)
            }
        }
    }

    private fun updateSecondaryIcon(iconRes: Int, enabled: Boolean) {
        val targetAlpha = if (enabled) 1f else 0.38f
        if (currentSecondaryIconRes == iconRes) {
            secondaryButton.animate().alpha(targetAlpha).setDuration(120L).start()
            return
        }
        val shouldCrossfade = isSelectionActive && morphProgress > 0.5f && currentSecondaryIconRes != 0
        currentSecondaryIconRes = iconRes
        if (!shouldCrossfade) {
            secondaryButton.animate().cancel()
            secondaryButton.setImageResource(iconRes)
            secondaryButton.scaleX = 1f
            secondaryButton.scaleY = 1f
            secondaryButton.alpha = targetAlpha
            return
        }
        secondaryButton.animate().cancel()
        secondaryButton.animate()
            .alpha(0f)
            .scaleX(0.65f)
            .scaleY(0.65f)
            .setDuration(75L)
            .withEndAction {
                if (currentSecondaryIconRes == iconRes) {
                    secondaryButton.setImageResource(iconRes)
                }
                secondaryButton.animate()
                    .alpha(targetAlpha)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(110L)
                    .setInterpolator(showInterpolator)
                    .start()
            }
            .start()
    }

    private fun animateToSelection() {
        if (isSelectionActive) {
            return
        }
        isSelectionActive = true
        activity.hideKeyboard()
        searchInput.clearFocus()
        setSearchInteractive(false)

        syncPillHeights()
        syncCloseTabAndCounterLayout()
        closeTab.visibility = View.VISIBLE
        counterSlot.visibility = View.VISIBLE
        actionsPill.visibility = View.VISIBLE
        closeTab.isClickable = true
        actionsPill.isClickable = true

        if (searchBarContainer.width <= 0) {
            searchBarContainer.post {
                if (isSelectionActive) {
                    startMorphAnimation(target = 1f, durationMs = 280L, interpolator = showInterpolator)
                }
            }
            return
        }
        startMorphAnimation(target = 1f, durationMs = 280L, interpolator = showInterpolator)
    }

    private fun animateToSearch() {
        activePopup?.dismiss()
        activePopup = null
        if (!isSelectionActive && morphProgress == 0f) {
            return
        }
        isSelectionActive = false
        toolbar.visibility = View.VISIBLE
        startMorphAnimation(target = 0f, durationMs = 300L, interpolator = hideInterpolator) {
            if (!isSelectionActive) {
                closeTab.visibility = View.GONE
                counterSlot.visibility = View.GONE
                actionsPill.visibility = View.GONE
                setSearchInteractive(true)
                morphPillBg.layoutParams = morphPillBg.layoutParams.apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                }
            }
        }
    }

    private fun startMorphAnimation(
        target: Float,
        durationMs: Long,
        interpolator: PathInterpolator,
        onEnd: (() -> Unit)? = null,
    ) {
        morphAnimator?.cancel()
        widthAnimator?.cancel()
        val start = morphProgress
        morphAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = durationMs
            this.interpolator = interpolator
            addUpdateListener { animator ->
                val value = animator.animatedValue as Float
                applyMorphProgress(value)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled) {
                        morphProgress = target
                        applyMorphProgress(target)
                        if (target == 1f) {
                            toolbar.visibility = View.INVISIBLE
                        }
                        onEnd?.invoke()
                    }
                }
            })
            start()
        }
    }

    private fun animateRightPillWidth(fromWidth: Int, toWidth: Int) {
        widthAnimator?.cancel()
        widthAnimator = ValueAnimator.ofInt(fromWidth, toWidth).apply {
            duration = 160L
            interpolator = showInterpolator
            addUpdateListener { animator ->
                val lp = morphPillBg.layoutParams
                lp.width = animator.animatedValue as Int
                morphPillBg.layoutParams = lp
            }
            start()
        }
    }

    private fun applyMorphProgress(t: Float) {
        morphProgress = t

        val fullWidth = searchBarContainer.width - searchBarContainer.paddingStart - searchBarContainer.paddingEnd
        val targetWidth = measureActionsPillWidth()
        if (fullWidth > 0 && targetWidth > 0) {
            val lerpedWidth = (fullWidth + (targetWidth - fullWidth) * t).roundToInt().coerceAtLeast(targetWidth)
            val lp = morphPillBg.layoutParams
            if (lp.width != lerpedWidth) {
                lp.width = lerpedWidth
                morphPillBg.layoutParams = lp
            }
        }

        // Fade search icon & query softly near the resting search state.
        val rawSearchOut = (1f - t / 0.5f).coerceIn(0f, 1f)
        val searchOut = rawSearchOut * rawSearchOut * (3f - 2f * rawSearchOut)
        searchIcon.alpha = searchOut
        val iconScale = 0.78f + 0.22f * searchOut
        searchIcon.scaleX = iconScale
        searchIcon.scaleY = iconScale
        searchIcon.translationX = (1f - searchOut) * 14f * density

        searchInput.alpha = searchOut
        searchInput.translationX = (1f - searchOut) * 14f * density

        toolbar.alpha = searchOut
        val toolbarScale = 0.88f + 0.12f * searchOut
        toolbar.scaleX = toolbarScale
        toolbar.scaleY = toolbarScale

        // Fade selection action buttons into the shrunk right pill.
        val actionsIn = ((t - 0.30f) / 0.70f).coerceIn(0f, 1f)
        actionsPill.alpha = actionsIn
        val actionsScale = 0.86f + 0.14f * actionsIn
        actionsPill.scaleX = actionsScale
        actionsPill.scaleY = actionsScale

        // Slide the flush left-edge close tab out of the screen wall as the pill shrinks away.
        val tabIn = ((t - 0.30f) / 0.70f).coerceIn(0f, 1f)
        val tabWidth = closeTab.layoutParams?.width?.takeIf { it > 0 } ?: (56f * density).toInt()
        val tabOffset = (1f - tabIn) * tabWidth
        closeTab.translationX = if (isRtlLayout()) tabOffset else -tabOffset
        closeTab.alpha = (tabIn * 1.4f).coerceIn(0f, 1f)

        // Fade the centered selection count cleanly into the open space between the tab and right pill.
        val counterIn = ((t - 0.38f) / 0.62f).coerceIn(0f, 1f)
        counterSlot.alpha = counterIn
        val counterScale = 0.94f + 0.06f * counterIn
        counterSlot.scaleX = counterScale
        counterSlot.scaleY = counterScale
    }

    private fun formatCounterLabel(rawLabel: String): String {
        val selectedCount = rawLabel.substringBefore('/').trim().toIntOrNull() ?: return rawLabel
        return activity.resources.getQuantityString(R.plurals.selection_items_count, selectedCount, selectedCount)
    }

    private fun syncCloseTabAndCounterLayout() {
        val tabLp = closeTab.layoutParams as? ViewGroup.MarginLayoutParams
        val startPadding = searchBarContainer.paddingStart
        val tabWidth = tabLp?.width?.takeIf { it > 0 } ?: (56f * density).toInt()
        if (tabLp != null && tabLp.marginStart != -startPadding) {
            tabLp.marginStart = -startPadding
            closeTab.layoutParams = tabLp
        }

        val slotLp = counterSlot.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val actionsWidth = measureActionsPillWidth()
        val gapPx = (8f * density).toInt()
        val desiredStart = (tabWidth - startPadding + gapPx).coerceAtLeast(0)
        val desiredEnd = actionsWidth + gapPx
        if (slotLp.marginStart != desiredStart || slotLp.marginEnd != desiredEnd) {
            slotLp.marginStart = desiredStart
            slotLp.marginEnd = desiredEnd
            counterSlot.layoutParams = slotLp
        }
    }

    private fun currentActionsPillWidth(): Int = morphPillBg.layoutParams?.width ?: 0

    private fun measureActionsPillWidth(): Int {
        val heightSpec = View.MeasureSpec.makeMeasureSpec(
            toolbarContainer.height.takeIf { it > 0 } ?: (40f * density).toInt(),
            View.MeasureSpec.EXACTLY
        )
        val widthSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        actionsPill.measure(widthSpec, heightSpec)
        return actionsPill.measuredWidth
    }

    private fun setSearchInteractive(interactive: Boolean) {
        if (!interactive) {
            if (searchInput.isEnabled) {
                searchInputWasFocusable = searchInput.isFocusable
                searchInputWasFocusableInTouchMode = searchInput.isFocusableInTouchMode
            }
            searchInput.isEnabled = false
            searchInput.isFocusable = false
            searchInput.isFocusableInTouchMode = false
            searchInput.isClickable = false
            searchIcon.isClickable = false
            searchIcon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            searchInput.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            toolbar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            searchInput.isEnabled = true
            searchInput.isFocusable = searchInputWasFocusable
            searchInput.isFocusableInTouchMode = searchInputWasFocusableInTouchMode
            searchInput.isClickable = true
            searchIcon.isClickable = true
            searchIcon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            searchInput.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            toolbar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
    }

    private fun dispatchAction(itemId: Int) {
        val mode = activeMode ?: return
        val item = mode.menu.findItem(itemId) ?: return
        mode.dispatchItemClick(item)
    }

    private fun collectVisibleOverflowItems(source: Menu): List<MenuItem> {
        val excludedIds = HashSet<Int>(2)
        primaryActionId?.let(excludedIds::add)
        secondaryActionId?.let(excludedIds::add)

        val result = ArrayList<MenuItem>(source.size)
        for (i in 0 until source.size) {
            val item = source[i]
            if (item.isVisible && item.itemId !in excludedIds) {
                result.add(item)
            }
        }
        return result
    }

    private fun showOverflowPopup() {
        val mode = activeMode ?: return
        val visibleItems = collectVisibleOverflowItems(mode.menu)
        if (visibleItems.isEmpty()) {
            return
        }

        activePopup?.dismiss()
        val theme = activity.getPopupMenuTheme()
        val contextTheme = ContextThemeWrapper(activity, theme)
        val popup = PopupMenu(contextTheme, overflowButton, Gravity.END)
        val destMenu = popup.menu

        for (item in visibleItems) {
            if (item.hasSubMenu()) {
                val subMenu = item.subMenu ?: continue
                val destSub = destMenu.addSubMenu(item.groupId, item.itemId, item.order, item.title)
                for (j in 0 until subMenu.size) {
                    val subItem = subMenu[j]
                    if (subItem.isVisible) {
                        destSub.add(subItem.groupId, subItem.itemId, subItem.order, subItem.title).apply {
                            isEnabled = subItem.isEnabled
                            isCheckable = subItem.isCheckable
                            isChecked = subItem.isChecked
                        }
                    }
                }
            } else {
                destMenu.add(item.groupId, item.itemId, item.order, item.title).apply {
                    isEnabled = item.isEnabled
                    isCheckable = item.isCheckable
                    isChecked = item.isChecked
                }
            }
        }

        popup.setOnMenuItemClickListener { clicked ->
            if (clicked.hasSubMenu()) {
                return@setOnMenuItemClickListener false
            }
            val sourceItem = mode.menu.findItem(clicked.itemId) ?: clicked
            mode.dispatchItemClick(sourceItem)
            true
        }
        popup.setOnDismissListener {
            if (activePopup === popup) {
                activePopup = null
            }
        }
        activePopup = popup
        popup.show()
    }

    private inner class FloatingActionMode(
        private val callback: ActionMode.Callback,
    ) : ActionMode() {
        private val backingMenu: Menu = PopupMenu(activity, searchBarContainer).menu
        private var titleValue: CharSequence? = null
        private var subtitleValue: CharSequence? = null
        private var customViewValue: View? = null
        private var isFinished = false

        private val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        }

        fun start(): Boolean {
            if (!callback.onCreateActionMode(this, backingMenu)) {
                return false
            }
            activity.onBackPressedDispatcher.addCallback(activity, backCallback)
            callback.onPrepareActionMode(this, backingMenu)
            syncSelectionContent(this)
            animateToSelection()
            return true
        }

        fun dispatchItemClick(item: MenuItem): Boolean {
            if (isFinished) {
                return false
            }
            return callback.onActionItemClicked(this, item)
        }

        fun destroySilently() {
            if (isFinished) {
                return
            }
            isFinished = true
            backCallback.remove()
            callback.onDestroyActionMode(this)
        }

        override fun setTitle(title: CharSequence?) {
            titleValue = title
        }

        override fun setTitle(resId: Int) {
            titleValue = activity.getString(resId)
        }

        override fun setSubtitle(subtitle: CharSequence?) {
            subtitleValue = subtitle
        }

        override fun setSubtitle(resId: Int) {
            subtitleValue = activity.getString(resId)
        }

        override fun setCustomView(view: View?) {
            customViewValue = view
        }

        override fun invalidate() {
            if (isFinished) {
                return
            }
            callback.onPrepareActionMode(this, backingMenu)
            syncSelectionContent(this)
        }

        override fun finish() {
            if (isFinished) {
                return
            }
            isFinished = true
            backCallback.remove()
            if (activeMode === this) {
                activeMode = null
            }
            callback.onDestroyActionMode(this)
            animateToSearch()
        }

        override fun getMenu(): Menu = backingMenu

        override fun getTitle(): CharSequence? = titleValue

        override fun getSubtitle(): CharSequence? = subtitleValue

        override fun getCustomView(): View? = customViewValue

        override fun getMenuInflater(): MenuInflater = activity.menuInflater
    }
}
