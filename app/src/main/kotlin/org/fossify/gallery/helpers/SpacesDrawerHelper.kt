package org.fossify.gallery.helpers

import android.graphics.Typeface
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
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
    }

    private val config = activity.config
    private var spacesAdapter: SpacesAdapter? = null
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
            onDeleteSpace = { space -> showDeleteSpaceDialog(space) }
        )

        drawerBinding.spacesList.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = spacesAdapter
        }

        drawerBinding.spacesAddHolder.setOnClickListener {
            showCreateSpaceDialog()
        }

        drawerBinding.spacesManageButton.setOnClickListener {
            isEditMode = !isEditMode
            refresh()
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
        isEditMode = false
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

    fun refresh() {
        val spaces = config.getSpaces()
        if (spaces.isEmpty()) {
            isEditMode = false
        }

        val activeSpaceId = config.getActiveSpace()?.id.orEmpty()
        spacesAdapter?.updateData(spaces, activeSpaceId, isEditMode)

        drawerBinding.spacesManageButton.apply {
            beVisibleIf(spaces.isNotEmpty())
            val iconRes = if (isEditMode) {
                R.drawable.ic_check_vector
            } else {
                org.fossify.commons.R.drawable.ic_settings_cog_vector
            }
            val iconColor = if (isEditMode) {
                activity.getProperPrimaryColor()
            } else {
                activity.getProperTextColor()
            }
            setImageResource(iconRes)
            drawable.mutate().applyColorFilter(iconColor)
        }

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
}
