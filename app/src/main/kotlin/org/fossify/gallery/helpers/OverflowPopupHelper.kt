package org.fossify.gallery.helpers

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.get
import androidx.core.view.isVisible
import androidx.core.view.size
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.min
import kotlin.math.roundToInt
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ItemSelectionOverflowPopupBinding
import org.fossify.gallery.databinding.LayoutSelectionOverflowPopupBinding

class OverflowPopupHelper(
    private val activity: Activity,
) {
    private val density = activity.resources.displayMetrics.density
    private val showInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val hideInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    private var activePopup: PopupWindow? = null
    private var dimScrimView: View? = null

    init {
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                hideImmediately()
                owner.lifecycle.removeObserver(this)
            }
        })
    }

    fun attachToToolbar(
        toolbar: Toolbar,
        anchor: View = toolbar,
        forceDarkSurface: Boolean = false,
        shouldIntercept: () -> Boolean = { true },
    ) {
        toolbar.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                if (child is ActionMenuView) {
                    hookActionMenuView(toolbar, child, anchor, forceDarkSurface, shouldIntercept)
                }
            }

            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })

        findActionMenuView(toolbar)?.let { menuView ->
            hookActionMenuView(toolbar, menuView, anchor, forceDarkSurface, shouldIntercept)
        }
    }

    fun dismiss() {
        activePopup?.dismiss()
        activePopup = null
    }

    fun hideImmediately() {
        activePopup?.dismiss()
        activePopup = null
        removeDimScrim(animate = false)
    }

    fun showPopup(
        anchor: View,
        visibleItems: List<MenuItem>,
        forceDarkSurface: Boolean = false,
        onItemClick: (MenuItem) -> Unit,
    ) {
        if (visibleItems.isEmpty()) {
            return
        }

        activePopup?.dismiss()
        removeDimScrim(animate = false)

        val inflater = LayoutInflater.from(activity)
        val popupBinding = LayoutSelectionOverflowPopupBinding.inflate(inflater, null, false)
        val card = popupBinding.overflowPopupCard
        val scroll = popupBinding.overflowPopupScroll
        val itemsContainer = popupBinding.overflowItemsContainer

        val isDarkSurface: Boolean
        val surfaceColor: Int
        val textColor: Int
        if (forceDarkSurface) {
            isDarkSurface = true
            textColor = Color.WHITE
            surfaceColor = 0xFF1F1F1F.toInt()
        } else {
            val backgroundColor = activity.getProperBackgroundColor()
            textColor = activity.getProperTextColor()
            isDarkSurface = ColorUtils.calculateLuminance(backgroundColor) < 0.5
            surfaceColor = if (isDarkSurface) {
                ColorUtils.blendARGB(backgroundColor, textColor, 0.085f)
            } else {
                ColorUtils.blendARGB(backgroundColor, Color.WHITE, 0.7f)
            }
        }
        val strokeColor = textColor.adjustAlpha(if (isDarkSurface) 0.14f else 0.10f)
        val iconColor = textColor.adjustAlpha(0.92f)
        val labelColor = textColor.adjustAlpha(0.92f)
        val rippleColor = ColorStateList.valueOf(textColor.adjustAlpha(0.14f))

        card.setCardBackgroundColor(surfaceColor)
        card.strokeColor = strokeColor

        val popupShadowPad = (12f * density).roundToInt()
        val verticalGap = (8f * density).roundToInt()
        val screenMargin = (16f * density).roundToInt()
        val displayMetrics = activity.resources.displayMetrics
        val decorView = activity.window.decorView
        val windowWidth = decorView.width.takeIf { it > 0 } ?: displayMetrics.widthPixels
        val maxCardWidth = min((280f * density).roundToInt(), (windowWidth - screenMargin * 2).coerceAtLeast(0))
        val minCardWidth = min((216f * density).roundToInt(), maxCardWidth)

        val visibleFrame = Rect()
        decorView.getWindowVisibleDisplayFrame(visibleFrame)
        val decorLocation = IntArray(2)
        decorView.getLocationOnScreen(decorLocation)
        val visibleBottomInWindow = visibleFrame.bottom - decorLocation[1]

        val anchorLocation = IntArray(2)
        anchor.getLocationInWindow(anchorLocation)
        val anchorBottom = anchorLocation[1] + anchor.height
        val availableHeight = (visibleBottomInWindow - anchorBottom - verticalGap - screenMargin)
            .coerceAtLeast((160f * density).roundToInt())

        val popup = PopupWindow(
            popupBinding.root,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            isFocusable = true
            elevation = 0f
            animationStyle = 0
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        }

        popupBinding.root.setOnClickListener { popup.dismiss() }

        var heightAnimator: ValueAnimator? = null
        var cardWidth = minCardWidth

        fun measureCardHeight(): Int {
            val wSpec = View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            itemsContainer.measure(wSpec, hSpec)
            return itemsContainer.measuredHeight.coerceAtMost(availableHeight)
        }

        fun animateCardToCurrentContent(slideFromRight: Boolean) {
            heightAnimator?.cancel()
            val startHeight = card.height.takeIf { it > 0 } ?: card.layoutParams.height
            val targetHeight = measureCardHeight()
            val maxPopupHeight = maxOf(startHeight, targetHeight) + popupShadowPad * 2

            if (popup.isShowing && popup.height < maxPopupHeight) {
                popup.update(cardWidth + popupShadowPad * 2, maxPopupHeight)
            }

            val slidePx = (18f * density) * if (slideFromRight) 1f else -1f
            val directionalSlide = if (isRtlLayout()) -slidePx else slidePx
            itemsContainer.animate().cancel()
            itemsContainer.alpha = 0f
            itemsContainer.translationX = directionalSlide
            itemsContainer.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(190L)
                .setInterpolator(showInterpolator)
                .start()

            if (startHeight == targetHeight) {
                return
            }

            heightAnimator = ValueAnimator.ofInt(startHeight, targetHeight).apply {
                duration = 210L
                interpolator = showInterpolator
                addUpdateListener { animator ->
                    val lp = card.layoutParams
                    lp.height = animator.animatedValue as Int
                    card.layoutParams = lp
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false

                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled && popup.isShowing) {
                            popup.update(cardWidth + popupShadowPad * 2, targetHeight + popupShadowPad * 2)
                        }
                    }
                })
                start()
            }
        }

        fun addMenuRow(
            container: LinearLayout,
            item: MenuItem,
            onClick: () -> Unit,
        ) {
            val rowBinding = ItemSelectionOverflowPopupBinding.inflate(inflater, container, false)
            val rowRoot = rowBinding.overflowRowRoot
            val rowIcon = rowBinding.overflowRowIcon
            val rowTitle = rowBinding.overflowRowTitle
            val rowChevron = rowBinding.overflowRowChevron

            val enabled = item.isEnabled
            rowRoot.isEnabled = enabled
            rowRoot.isClickable = enabled
            rowRoot.alpha = if (enabled) 1f else 0.42f
            rowRoot.background = createRowRipple(rippleColor)

            rowTitle.text = item.title
            rowTitle.setTextColor(labelColor)
            rowIcon.visibility = View.GONE
            rowIcon.setImageDrawable(null)

            if (item.hasSubMenu()) {
                rowChevron.visibility = View.VISIBLE
                rowChevron.imageTintList = ColorStateList.valueOf(textColor.adjustAlpha(0.56f))
            } else {
                rowChevron.visibility = View.GONE
            }

            rowRoot.setOnClickListener {
                if (enabled) {
                    onClick()
                }
            }
            container.addView(rowRoot)
        }

        fun populateItems(items: List<MenuItem>, parentTitle: CharSequence?, onBack: (() -> Unit)?) {
            itemsContainer.removeAllViews()
            scroll.scrollTo(0, 0)

            if (onBack != null) {
                val backBinding = ItemSelectionOverflowPopupBinding.inflate(inflater, itemsContainer, false)
                backBinding.overflowRowRoot.background = createRowRipple(rippleColor)
                backBinding.overflowRowIcon.visibility = View.VISIBLE
                backBinding.overflowRowIcon.setImageResource(R.drawable.ic_arrow_left_vector)
                backBinding.overflowRowIcon.imageTintList = ColorStateList.valueOf(iconColor)
                backBinding.overflowRowTitle.text = parentTitle
                backBinding.overflowRowTitle.setTextColor(labelColor)
                backBinding.overflowRowChevron.visibility = View.GONE
                backBinding.overflowRowRoot.setOnClickListener { onBack() }
                itemsContainer.addView(backBinding.overflowRowRoot)
            }

            items.forEach { item ->
                addMenuRow(itemsContainer, item) {
                    if (item.hasSubMenu()) {
                        val subMenu = item.subMenu ?: return@addMenuRow
                        val subItems = ArrayList<MenuItem>(subMenu.size)
                        for (j in 0 until subMenu.size) {
                            val subItem = subMenu[j]
                            if (subItem.isVisible) {
                                subItems.add(subItem)
                            }
                        }
                        if (subItems.isNotEmpty()) {
                            populateItems(subItems, item.title) {
                                populateItems(visibleItems, null, null)
                                animateCardToCurrentContent(slideFromRight = false)
                            }
                            animateCardToCurrentContent(slideFromRight = true)
                        }
                    } else {
                        popup.dismiss()
                        onItemClick(item)
                    }
                }
            }
        }

        populateItems(visibleItems, null, null)

        val widthSpec = View.MeasureSpec.makeMeasureSpec(maxCardWidth, View.MeasureSpec.AT_MOST)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        card.measure(widthSpec, heightSpec)
        cardWidth = card.measuredWidth.coerceIn(minCardWidth, maxCardWidth)
        val cardHeight = measureCardHeight()
        card.layoutParams = card.layoutParams.apply {
            width = cardWidth
            height = cardHeight
        }

        popup.width = cardWidth + popupShadowPad * 2
        popup.height = cardHeight + popupShadowPad * 2

        val desiredCardLeft = if (isRtlLayout()) {
            anchorLocation[0]
        } else {
            anchorLocation[0] + anchor.width - cardWidth
        }
        val clampedCardLeft = desiredCardLeft.coerceIn(
            screenMargin,
            (windowWidth - cardWidth - screenMargin).coerceAtLeast(screenMargin)
        )
        val popupX = clampedCardLeft - popupShadowPad
        val popupY = anchorBottom + verticalGap - popupShadowPad

        popup.setOnDismissListener {
            heightAnimator?.cancel()
            itemsContainer.animate().cancel()
            if (activePopup === popup) {
                activePopup = null
            }
            removeDimScrim(animate = true)
        }

        card.alpha = 0f
        card.scaleX = 0.92f
        card.scaleY = 0.92f
        card.pivotX = if (isRtlLayout()) 0f else cardWidth.toFloat()
        card.pivotY = 0f

        showDimScrim(isDarkSurface)
        activePopup = popup
        popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, popupX, popupY)
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180L)
            .setInterpolator(showInterpolator)
            .start()
    }

    private fun findActionMenuView(toolbar: Toolbar): ActionMenuView? {
        for (i in 0 until toolbar.childCount) {
            val child = toolbar.getChildAt(i)
            if (child is ActionMenuView) {
                return child
            }
        }
        return null
    }

    private fun hookActionMenuView(
        toolbar: Toolbar,
        menuView: ActionMenuView,
        anchor: View,
        forceDarkSurface: Boolean,
        shouldIntercept: () -> Boolean,
    ) {
        menuView.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                if (child != null && isOverflowButton(child)) {
                    overrideOverflowButton(toolbar, child, menuView, anchor, forceDarkSurface, shouldIntercept)
                }
            }

            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })

        for (i in 0 until menuView.childCount) {
            val child = menuView.getChildAt(i)
            if (isOverflowButton(child)) {
                overrideOverflowButton(toolbar, child, menuView, anchor, forceDarkSurface, shouldIntercept)
            }
        }
    }

    private fun isOverflowButton(view: View): Boolean {
        val overflowDesc = activity.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)
        return view.contentDescription?.toString() == overflowDesc ||
            view.javaClass.simpleName == "OverflowMenuButton"
    }

    private fun overrideOverflowButton(
        toolbar: Toolbar,
        button: View,
        menuView: ActionMenuView,
        anchor: View,
        forceDarkSurface: Boolean,
        shouldIntercept: () -> Boolean,
    ) {
        // Clear AppCompat's ForwardingListener so drag/tap never opens the stock PopupMenu.
        button.setOnTouchListener(null)
        button.setOnClickListener {
            if (!shouldIntercept()) return@setOnClickListener
            val visibleItems = collectToolbarOverflowItems(toolbar, menuView)
            showPopup(anchor, visibleItems, forceDarkSurface) { clicked ->
                toolbar.menu.performIdentifierAction(clicked.itemId, 0)
            }
        }
    }

    private fun collectToolbarOverflowItems(toolbar: Toolbar, menuView: ActionMenuView): List<MenuItem> {
        val shownIds = HashSet<Int>()
        val shownTitles = HashSet<String>()
        for (i in 0 until menuView.childCount) {
            val child = menuView.getChildAt(i)
            if (child.isVisible && !isOverflowButton(child)) {
                if (child.id != View.NO_ID) {
                    shownIds.add(child.id)
                }
                child.contentDescription?.toString()?.takeIf { it.isNotEmpty() }?.let(shownTitles::add)
            }
        }

        val menu = toolbar.menu
        val result = ArrayList<MenuItem>(menu.size)
        for (i in 0 until menu.size) {
            val item = menu[i]
            if (!item.isVisible) continue
            val isShownById = item.itemId != View.NO_ID && item.itemId in shownIds
            val title = item.title?.toString()
            val isShownByTitle = !title.isNullOrEmpty() && title in shownTitles
            if (!isShownById && !isShownByTitle) {
                result.add(item)
            }
        }
        return result
    }

    private fun isRtlLayout(): Boolean =
        activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    private fun createRowRipple(color: ColorStateList): RippleDrawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
            setColor(Color.WHITE)
        }
        return RippleDrawable(color, null, mask)
    }

    private fun showDimScrim(isDarkSurface: Boolean) {
        val decorView = activity.window?.decorView as? ViewGroup ?: return
        removeDimScrim(animate = false)
        val targetAlpha = if (isDarkSurface) 0.42f else 0.28f
        val scrim = View(activity).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        decorView.addView(scrim)
        dimScrimView = scrim
        scrim.animate()
            .alpha(targetAlpha)
            .setDuration(180L)
            .setInterpolator(showInterpolator)
            .start()
    }

    private fun removeDimScrim(animate: Boolean) {
        val scrim = dimScrimView ?: return
        dimScrimView = null
        scrim.animate().cancel()
        if (!animate) {
            (scrim.parent as? ViewGroup)?.removeView(scrim)
            return
        }
        scrim.animate()
            .alpha(0f)
            .setDuration(150L)
            .setInterpolator(hideInterpolator)
            .withEndAction {
                (scrim.parent as? ViewGroup)?.removeView(scrim)
            }
            .start()
    }
}
