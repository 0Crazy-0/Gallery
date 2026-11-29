package org.fossify.gallery.helpers

import android.graphics.Typeface
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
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
import org.fossify.gallery.views.SpacesDrawerLayout

/** Manages the shared left Spaces drawer UI, theming, gestures, and CRUD dialogs. */
class SpacesDrawerHelper(
    private val activity: BaseSimpleActivity,
    private val drawerLayout: SpacesDrawerLayout,
    private val drawerBinding: LayoutSpacesDrawerBinding,
    private val isLocked: Boolean = false,
    private val onSwitchToSpace: (spaceId: String) -> Unit
) {
    companion object {
        private const val SPACE_DIVIDER_ALPHA = 0.15f
        private const val DRAGGING_ITEM_ALPHA = 0.85f
    }

    private val config = activity.config
    private var spacesAdapter: SpacesAdapter? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private var isEditMode = false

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

        ViewCompat.setOnApplyWindowInsetsListener(drawerBinding.spacesDrawerContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, 0, bars.bottom)
            insets
        }

        spacesAdapter = SpacesAdapter(
            spaces = config.getSpaces(),
            activeSpaceId = config.getActiveSpace()?.id.orEmpty(),
            onSelectSpace = { space ->
                closeDrawer()
                if (config.activeSpaceId != space.id) {
                    onSwitchToSpace(space.id)
                }
            },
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

        drawerBinding.spacesAddHolder.setOnClickListener {
            showCreateSpaceDialog()
        }

        drawerBinding.spacesManageButton.setOnClickListener {
            isEditMode = !isEditMode
            refresh(animateEditMode = true)
        }

        drawerBinding.spacesHomeHolder.setOnClickListener {
            closeDrawer()
            if (config.activeSpaceId.isNotEmpty()) {
                onSwitchToSpace("")
            }
        }

        refresh()
        updateColors()
    }

    fun openDrawer() {
        activity.hideKeyboard()
        refresh()
        drawerLayout.openDrawer()
    }

    fun closeDrawer() {
        if (isEditMode) {
            isEditMode = false
            refresh()
        }
        if (drawerLayout.isDrawerOpen()) {
            drawerLayout.closeDrawer()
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
        spacesAdapter?.updateData(spaces, activeSpaceId, isEditMode, animateEditMode)
        updateSpacesManageButton(
            button = drawerBinding.spacesManageButton,
            hasSpaces = spaces.isNotEmpty(),
            isEditMode = isEditMode,
            animate = animateEditMode,
            iconColor = if (isEditMode) activity.getProperPrimaryColor() else activity.getProperTextColor()
        )

        val isHomeActive = activeSpaceId.isEmpty()
        val homeColor = if (isHomeActive) {
            activity.getProperPrimaryColor()
        } else {
            activity.getProperTextColor()
        }

        drawerBinding.spacesHomeTitle.apply {
            setTextColor(homeColor)
            setTypeface(null, if (isHomeActive) Typeface.BOLD else Typeface.NORMAL)
        }
        drawerBinding.spacesHomeIcon.drawable.mutate().applyColorFilter(homeColor)
    }

    fun updateColors() {
        val backgroundColor = activity.getProperBackgroundColor()
        val textColor = activity.getProperTextColor()
        val dividerColor = textColor.adjustAlpha(SPACE_DIVIDER_ALPHA)

        drawerBinding.spacesDrawerContainer.setBackgroundColor(backgroundColor)
        drawerBinding.spacesDrawerTitle.setTextColor(textColor)
        drawerBinding.spacesHeaderDivider.setBackgroundColor(dividerColor)
        drawerBinding.spacesHomeDivider.setBackgroundColor(dividerColor)
        drawerBinding.spacesAddTitle.setTextColor(textColor)
        drawerBinding.spacesAddIcon.drawable.mutate().applyColorFilter(textColor)
        refresh()
    }

    private fun showCreateSpaceDialog() {
        SpaceNameDialog(activity, titleResId = R.string.add_space) { name ->
            val space = config.createSpace(name)
            closeDrawer()
            onSwitchToSpace(space.id)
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
                closeDrawer()
                onSwitchToSpace("")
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
                    viewHolder?.itemView?.alpha = DRAGGING_ITEM_ALPHA
                    drawerBinding.spacesList.parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                spacesAdapter?.onDragFinished()
            }
        }
    }
}

private const val MANAGE_BUTTON_OUT_DURATION_MS = 70L
private const val MANAGE_BUTTON_IN_DURATION_MS = 110L
private const val MANAGE_BUTTON_ROTATION_DEGREES = 45f
private const val MANAGE_BUTTON_MIN_SCALE = 0.78f

private fun updateSpacesManageButton(
    button: ImageView,
    hasSpaces: Boolean,
    isEditMode: Boolean,
    animate: Boolean,
    iconColor: Int
) {
    button.beVisibleIf(hasSpaces)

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
            org.fossify.commons.R.drawable.ic_settings_cog_vector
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
