package org.fossify.gallery.dialogs

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogSelectSpaceBinding
import org.fossify.gallery.databinding.ItemSelectSpaceBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.isMediumInSpace
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.Space

/** Dialog allowing the user to pick an existing Space for the selected directories or files. */
class SelectSpaceDialog(
    private val activity: BaseSimpleActivity,
    private val spaces: List<Space>,
    private val selectedPaths: List<String>,
    private val isFilesSelection: Boolean = false,
    private val onSpaceSelected: (Space) -> Unit
) {
    companion object {
        private const val ALREADY_ADDED_ITEM_ALPHA = 0.5f
        private const val DETAILS_TEXT_ALPHA = 0.6f
    }

    private val binding = DialogSelectSpaceBinding.inflate(activity.layoutInflater)
    private var dialog: AlertDialog? = null

    init {
        binding.selectSpaceList.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = SpacesListAdapter()
        }

        activity.getAlertDialogBuilder()
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    titleId = R.string.add_to_space
                ) { alertDialog ->
                    dialog = alertDialog
                }
            }
    }

    private fun areAllSelectedItemsInSpace(space: Space): Boolean {
        if (selectedPaths.isEmpty()) {
            return false
        }

        if (isFilesSelection) {
            return selectedPaths.all { path ->
                path.normalizeSpacePath().isMediumInSpace(space)
            }
        }

        return selectedPaths.all { path ->
            val normalized = path.normalizeSpacePath()
            val hasExcludedFolder = space.excludedFolders.orEmpty().any { excluded ->
                excluded.isPathInSpace(listOf(normalized))
            }
            val hasExcludedFile = space.excludedFiles.orEmpty().any { excludedFile ->
                excludedFile.isPathInSpace(listOf(normalized))
            }
            normalized.isPathInSpace(space) && !hasExcludedFolder && !hasExcludedFile
        }
    }

    private fun formatSpaceDetails(space: Space): String {
        val foldersCount = space.folders.size
        val filesCount = space.files?.size ?: 0
        if (filesCount == 0) {
            return activity.resources.getQuantityString(
                R.plurals.space_folders_count,
                foldersCount,
                foldersCount
            )
        }
        if (foldersCount == 0) {
            return activity.resources.getQuantityString(
                R.plurals.space_files_count,
                filesCount,
                filesCount
            )
        }
        val foldersText = activity.resources.getQuantityString(
            R.plurals.space_folders_count,
            foldersCount,
            foldersCount
        )
        val filesText = activity.resources.getQuantityString(
            R.plurals.space_files_count,
            filesCount,
            filesCount
        )
        return "$foldersText, $filesText"
    }

    private inner class SpacesListAdapter : RecyclerView.Adapter<SpacesListAdapter.SpaceViewHolder>() {
        private val textColor = activity.getProperTextColor()
        private val primaryColor = activity.getProperPrimaryColor()
        private val activeSpaceId = activity.config.activeSpaceId
        private val fontSize = activity.getTextSize()
        private val defaultSpaceIcon = activity.resources.getColoredDrawableWithColor(
            R.drawable.ic_spaces_menu_vector,
            textColor
        )
        private val activeSpaceIcon = activity.resources.getColoredDrawableWithColor(
            R.drawable.ic_spaces_menu_vector,
            primaryColor
        )

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpaceViewHolder {
            val itemBinding = ItemSelectSpaceBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return SpaceViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: SpaceViewHolder, position: Int) {
            holder.bind(spaces[position])
        }

        override fun getItemCount(): Int = spaces.size

        inner class SpaceViewHolder(private val itemBinding: ItemSelectSpaceBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(space: Space) {
                val allAlreadyAdded = areAllSelectedItemsInSpace(space)
                val isActiveSpace = space.id == activeSpaceId

                itemBinding.selectSpaceItemIcon.setImageDrawable(
                    if (isActiveSpace) activeSpaceIcon else defaultSpaceIcon
                )

                itemBinding.selectSpaceItemName.apply {
                    text = space.name
                    setTextColor(if (isActiveSpace) primaryColor else textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }

                itemBinding.selectSpaceItemDetails.apply {
                    text = if (allAlreadyAdded) {
                        activity.getString(R.string.space_folder_already_added)
                    } else {
                        formatSpaceDetails(space)
                    }
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                    alpha = DETAILS_TEXT_ALPHA
                }

                itemBinding.selectSpaceItemHolder.apply {
                    alpha = if (allAlreadyAdded) ALREADY_ADDED_ITEM_ALPHA else 1f
                    isEnabled = !allAlreadyAdded
                    isClickable = !allAlreadyAdded
                    setOnClickListener {
                        if (!allAlreadyAdded) {
                            onSpaceSelected(space)
                            dialog?.dismiss()
                        }
                    }
                }
            }
        }
    }
}
