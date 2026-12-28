package org.fossify.gallery.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.gallery.R
import org.fossify.gallery.adapters.SpacesAdapter
import org.fossify.gallery.databinding.LayoutSpacesDrawerBinding
import org.fossify.gallery.dialogs.SpaceNameDialog
import org.fossify.gallery.extensions.config
import org.fossify.gallery.models.Space
import org.fossify.gallery.views.SpaceCradleIndicatorDrawable
import org.fossify.gallery.views.SpacesDrawerLayout

/** Manages the shared left Spaces drawer UI, theming, gestures, and CRUD dialogs. */
class SpacesDrawerHelper(
    private val activity: BaseSimpleActivity,
    private val drawerLayout: SpacesDrawerLayout,
    private val drawerBinding: LayoutSpacesDrawerBinding,
    private val isLocked: Boolean = false,
    private val onReturnToSpaceRoot: () -> Boolean = { false },
    private val onSwitchToSpace: (spaceId: String) -> Boolean
) {
    companion object {
        private const val DRAWER_SURFACE_TINT_ALPHA = 0.045f
        private const val DRAWER_STROKE_ALPHA = 0.06f
        private const val DRAWER_CORNER_RADIUS_DP = 28f
        private const val DRAWER_STROKE_WIDTH_DP = 0.75f
        private const val EMPTY_STATE_ICON_ALPHA = 0.30f
        private const val EMPTY_STATE_TEXT_ALPHA = 0.60f
        private const val BOTTOM_DIVIDER_ALPHA = 0.08f
        private const val MANAGE_ICON_ALPHA = 0.75f
        private const val DRAGGING_ITEM_ALPHA = 0.92f
        private const val DRAGGING_ITEM_SCALE = 1.02f
        private const val DRAGGING_ITEM_ELEVATION_DP = 4f
    }

    private val config = activity.config
    private var spacesAdapter: SpacesAdapter? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private var isEditMode = false
    private var lastKnownActiveSpaceId = config.getActiveSpace()?.id.orEmpty()

    init {
        if (isLocked) {
            drawerLayout.setDrawerLocked(true)
        }

        drawerLayout.onDrawerClosed = {
            if (isEditMode) {
                isEditMode = false
                refresh()
            }
        }

        drawerLayout.onDrawerOpened = {
            refresh()
        }

        ViewCompat.setOnApplyWindowInsetsListener(drawerBinding.spacesDrawerContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, 0, bars.bottom)
            insets
        }

        fun setEditMode(enabled: Boolean) {
            if (isEditMode == enabled) {
                return
            }
            isEditMode = enabled
            refresh(animateEditMode = true)
        }

        spacesAdapter = SpacesAdapter(
            spaces = config.getSpaces(),
            activeSpaceId = config.getActiveSpace()?.id.orEmpty(),
            onSelectSpace = { space ->
                if (config.activeSpaceId == space.id) {
                    returnToSpaceRootFromDrawer()
                } else {
                    switchSpaceFromDrawer(space.id)
                }
            },
            onEnterEditMode = { setEditMode(true) },
            onRenameSpace = { space -> showRenameSpaceDialog(space) },
            onDeleteSpace = { space -> showDeleteSpaceDialog(space) },
            onStartDrag = { viewHolder ->
                drawerBinding.spacesList.parent?.requestDisallowInterceptTouchEvent(true)
                itemTouchHelper?.startDrag(viewHolder)
            },
            onSpacesReordered = { orderedIds ->
                config.reorderSpaces(orderedIds)
            }
        )

        itemTouchHelper = ItemTouchHelper(createDragCallback())

        drawerBinding.spacesList.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = spacesAdapter
            (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
            itemTouchHelper?.attachToRecyclerView(this)
        }

        drawerBinding.spacesAddButton.setOnClickListener {
            showCreateSpaceDialog()
        }

        drawerBinding.spacesManageButton.setOnClickListener {
            setEditMode(!isEditMode)
        }

        drawerBinding.spacesHomeHolder.setOnClickListener {
            if (config.activeSpaceId.isEmpty()) {
                returnToSpaceRootFromDrawer()
            } else {
                switchSpaceFromDrawer("")
            }
        }

        refresh()
        updateColors()
    }

    fun openDrawer() {
        activity.hideKeyboard()
        drawerLayout.openDrawer()
    }

    private fun returnToSpaceRootFromDrawer() {
        if (isEditMode) {
            isEditMode = false
            refresh()
        }
        if (!onReturnToSpaceRoot()) {
            closeDrawer()
        }
    }

    private fun switchSpaceFromDrawer(spaceId: String) {
        if (isEditMode) {
            isEditMode = false
            refresh()
        }
        if (!onSwitchToSpace(spaceId)) {
            closeDrawer()
        }
    }

    fun closeDrawer(animate: Boolean = true) {
        if (isEditMode) {
            isEditMode = false
            refresh()
        }
        if (animate) {
            if (drawerLayout.isDrawerOpen()) {
                drawerLayout.closeDrawer()
            }
        } else {
            drawerLayout.snapClosed()
        }
    }

    fun playDrawerCloseAnimation() {
        if (isEditMode) {
            isEditMode = false
        }
        refresh()
        drawerLayout.snapOpen()
        drawerLayout.post {
            closeDrawer()
        }
    }

    fun handleBackPressed(): Boolean {
        return if (drawerLayout.isDrawerOpen()) {
            drawerLayout.closeDrawer()
            true
        } else {
            false
        }
    }

    fun setSearchLocked(searchOpen: Boolean) {
        drawerLayout.setDrawerLocked(searchOpen || isLocked)
    }

    fun refresh(animateEditMode: Boolean = false) {
        val spaces = config.getSpaces()
        if (spaces.isEmpty()) {
            isEditMode = false
        }

        val activeSpaceId = config.getActiveSpace()?.id.orEmpty()
        val didActiveChange = activeSpaceId != lastKnownActiveSpaceId
        lastKnownActiveSpaceId = activeSpaceId
        val textColor = activity.getProperTextColor()
        val primaryColor = activity.getProperPrimaryColor()

        val hasSpaces = spaces.isNotEmpty()
        drawerBinding.spacesList.beVisibleIf(hasSpaces)
        drawerBinding.spacesEmptyHolder.beVisibleIf(!hasSpaces)
        spacesAdapter?.updateData(spaces, activeSpaceId, isEditMode, animateEditMode)
        updateSpacesManageButton(
            button = drawerBinding.spacesManageButton,
            hasSpaces = hasSpaces,
            isEditMode = isEditMode,
            animate = animateEditMode,
            iconColor = if (isEditMode) primaryColor else textColor.adjustAlpha(MANAGE_ICON_ALPHA),
            primaryColor = primaryColor,
            textColor = textColor
        )

        val isHomeActive = activeSpaceId.isEmpty()
        val homeColor = if (isHomeActive) primaryColor else textColor

        drawerBinding.spacesHomeHolder.background = createSpaceItemBackground(
            context = activity,
            primaryColor = primaryColor,
            textColor = textColor,
            isActive = isHomeActive,
            isEditMode = false,
            animateIndicator = didActiveChange && isHomeActive
        )
        drawerBinding.spacesHomeTitle.apply {
            setTextColor(homeColor)
            setTypeface(null, if (isHomeActive) Typeface.BOLD else Typeface.NORMAL)
        }
        drawerBinding.spacesHomeIcon.drawable.mutate().applyColorFilter(homeColor)
    }

    fun updateColors() {
        val backgroundColor = activity.getProperBackgroundColor()
        val primaryColor = activity.getProperPrimaryColor()
        val textColor = activity.getProperTextColor()
        val surfaceColor = ColorUtils.blendARGB(backgroundColor, primaryColor, DRAWER_SURFACE_TINT_ALPHA)
        val drawerRadius = dpToPx(activity, DRAWER_CORNER_RADIUS_DP)
        val isRtl = drawerBinding.spacesDrawerContainer.resources.configuration.layoutDirection ==
            View.LAYOUT_DIRECTION_RTL

        val shapeBuilder = ShapeAppearanceModel.builder()
        if (isRtl) {
            shapeBuilder
                .setTopLeftCorner(CornerFamily.ROUNDED, drawerRadius)
                .setBottomLeftCorner(CornerFamily.ROUNDED, drawerRadius)
        } else {
            shapeBuilder
                .setTopRightCorner(CornerFamily.ROUNDED, drawerRadius)
                .setBottomRightCorner(CornerFamily.ROUNDED, drawerRadius)
        }

        val drawerBackground = MaterialShapeDrawable(shapeBuilder.build()).apply {
            fillColor = ColorStateList.valueOf(surfaceColor)
            setStroke(
                dpToPx(activity, DRAWER_STROKE_WIDTH_DP),
                textColor.adjustAlpha(DRAWER_STROKE_ALPHA)
            )
        }

        drawerBinding.spacesDrawerContainer.background = drawerBackground
        drawerBinding.spacesDrawerTitle.setTextColor(textColor)
        drawerBinding.spacesAddButton.apply {
            background = createPillBackground(
                fillColor = Color.TRANSPARENT,
                rippleColor = textColor.adjustAlpha(MANAGE_BUTTON_IDLE_RIPPLE_ALPHA),
                cornerRadiusPx = dpToPx(activity, MANAGE_BUTTON_CORNER_DP)
            )
            drawable.mutate().applyColorFilter(textColor.adjustAlpha(MANAGE_ICON_ALPHA))
        }
        drawerBinding.spacesEmptyIcon.drawable.mutate().applyColorFilter(
            textColor.adjustAlpha(EMPTY_STATE_ICON_ALPHA)
        )
        drawerBinding.spacesEmptyText.setTextColor(textColor.adjustAlpha(EMPTY_STATE_TEXT_ALPHA))
        drawerBinding.spacesBottomDivider.setBackgroundColor(textColor.adjustAlpha(BOTTOM_DIVIDER_ALPHA))
        refresh()
    }

    private fun showCreateSpaceDialog() {
        SpaceNameDialog(activity, titleResId = R.string.add_space) { name ->
            val space = config.createSpace(name)
            switchSpaceFromDrawer(space.id)
        }
    }

    private fun showRenameSpaceDialog(space: Space) {
        SpaceNameDialog(
            activity = activity,
            initialName = space.name,
            excludeSpaceId = space.id,
            titleResId = R.string.rename_space
        ) { newName ->
            config.renameSpace(space.id, newName)
            refresh()
        }
    }

    private fun showDeleteSpaceDialog(space: Space) {
        val message = String.format(activity.getString(R.string.delete_space_confirmation), space.name)
        ConfirmationDialog(
            activity = activity,
            message = message,
            positive = org.fossify.commons.R.string.delete,
            negative = org.fossify.commons.R.string.cancel
        ) {
            val wasActive = config.activeSpaceId == space.id
            config.deleteSpace(space.id)
            if (wasActive) {
                switchSpaceFromDrawer("")
            } else {
                refresh()
            }
        }
    }

    private fun createDragCallback(): ItemTouchHelper.Callback {
        return object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun isLongPressDragEnabled(): Boolean = false

            override fun isItemViewSwipeEnabled(): Boolean = false

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                return if (spacesAdapter?.canDrag() == true) {
                    makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
                } else {
                    0
                }
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                return spacesAdapter?.onItemMove(
                    viewHolder.bindingAdapterPosition,
                    target.bindingAdapterPosition
                ) == true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    viewHolder?.itemView?.apply {
                        alpha = DRAGGING_ITEM_ALPHA
                        scaleX = DRAGGING_ITEM_SCALE
                        scaleY = DRAGGING_ITEM_SCALE
                        elevation = dpToPx(context, DRAGGING_ITEM_ELEVATION_DP)
                    }
                    drawerBinding.spacesList.parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.apply {
                    alpha = 1f
                    scaleX = 1f
                    scaleY = 1f
                    elevation = 0f
                }
                spacesAdapter?.onDragFinished()
            }
        }
    }
}

private const val MANAGE_BUTTON_OUT_DURATION_MS = 70L
private const val MANAGE_BUTTON_IN_DURATION_MS = 110L
private const val MANAGE_BUTTON_ROTATION_DEGREES = 45f
private const val MANAGE_BUTTON_MIN_SCALE = 0.78f
private const val MANAGE_BUTTON_CORNER_DP = 20f
private const val MANAGE_BUTTON_ACTIVE_FILL_ALPHA = 0.14f
private const val MANAGE_BUTTON_ACTIVE_RIPPLE_ALPHA = 0.20f
private const val MANAGE_BUTTON_IDLE_RIPPLE_ALPHA = 0.10f
private const val ITEM_PILL_CORNER_DP = 24f
private const val ITEM_EDIT_CARD_CORNER_DP = 16f
private const val ITEM_EDIT_CARD_FILL_ALPHA = 0.05f
private const val ITEM_ACTIVE_RIPPLE_ALPHA = 0.18f
private const val ITEM_NEUTRAL_RIPPLE_ALPHA = 0.10f

internal fun dpToPx(context: Context, dp: Float): Float {
    return dp * context.resources.displayMetrics.density
}

internal fun createSpaceItemBackground(
    context: Context,
    primaryColor: Int,
    textColor: Int,
    isActive: Boolean,
    isEditMode: Boolean,
    animateIndicator: Boolean
): Drawable {
    val cornerRadiusPx = dpToPx(
        context,
        if (isEditMode) ITEM_EDIT_CARD_CORNER_DP else ITEM_PILL_CORNER_DP
    )
    val fillColor = if (isEditMode) textColor.adjustAlpha(ITEM_EDIT_CARD_FILL_ALPHA) else Color.TRANSPARENT
    val rippleColor = if (isActive) {
        primaryColor.adjustAlpha(ITEM_ACTIVE_RIPPLE_ALPHA)
    } else {
        textColor.adjustAlpha(ITEM_NEUTRAL_RIPPLE_ALPHA)
    }
    val ripple = createPillBackground(
        fillColor = fillColor,
        rippleColor = rippleColor,
        cornerRadiusPx = cornerRadiusPx
    )
    if (!isActive || isEditMode) {
        return ripple
    }

    val cradle = SpaceCradleIndicatorDrawable(context, primaryColor, cornerRadiusPx)
    if (animateIndicator) {
        cradle.animateEntrance()
    }
    return LayerDrawable(arrayOf(ripple, cradle))
}

internal fun createPillBackground(
    fillColor: Int,
    rippleColor: Int,
    cornerRadiusPx: Float,
    strokeColor: Int = Color.TRANSPARENT,
    strokeWidthPx: Int = 0
): Drawable {
    val content = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0 && strokeColor != Color.TRANSPARENT) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }
    val mask = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx
        setColor(Color.WHITE)
    }
    return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
}

private fun updateSpacesManageButton(
    button: ImageView,
    hasSpaces: Boolean,
    isEditMode: Boolean,
    animate: Boolean,
    iconColor: Int,
    primaryColor: Int,
    textColor: Int
) {
    button.beVisibleIf(hasSpaces)
    button.background = createPillBackground(
        fillColor = if (isEditMode) primaryColor.adjustAlpha(MANAGE_BUTTON_ACTIVE_FILL_ALPHA) else Color.TRANSPARENT,
        rippleColor = if (isEditMode) {
            primaryColor.adjustAlpha(MANAGE_BUTTON_ACTIVE_RIPPLE_ALPHA)
        } else {
            textColor.adjustAlpha(MANAGE_BUTTON_IDLE_RIPPLE_ALPHA)
        },
        cornerRadiusPx = dpToPx(button.context, MANAGE_BUTTON_CORNER_DP)
    )

    val resetTransform = {
        button.alpha = 1f
        button.scaleX = 1f
        button.scaleY = 1f
        button.rotation = 0f
    }
    val applyIcon = {
        val iconRes = if (isEditMode) {
            R.drawable.ic_check_vector
        } else {
            R.drawable.ic_edit_outline_vector
        }
        button.setImageResource(iconRes)
        button.drawable.mutate().applyColorFilter(iconColor)
    }

    button.animate().withEndAction(null).cancel()
    if (!hasSpaces || !animate || !button.isLaidOut) {
        resetTransform()
        if (hasSpaces) {
            applyIcon()
        }
        return
    }

    val rotationOut = if (isEditMode) MANAGE_BUTTON_ROTATION_DEGREES else -MANAGE_BUTTON_ROTATION_DEGREES
    button.animate()
        .rotation(rotationOut)
        .scaleX(MANAGE_BUTTON_MIN_SCALE)
        .scaleY(MANAGE_BUTTON_MIN_SCALE)
        .alpha(0f)
        .setDuration(MANAGE_BUTTON_OUT_DURATION_MS)
        .setInterpolator(AccelerateInterpolator())
        .withEndAction {
            if (!button.isAttachedToWindow) {
                resetTransform()
                return@withEndAction
            }
            applyIcon()
            button.rotation = -rotationOut
            button.animate()
                .rotation(0f)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(MANAGE_BUTTON_IN_DURATION_MS)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction(null)
                .start()
        }
        .start()
}
