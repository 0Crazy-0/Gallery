package org.fossify.gallery.dialogs

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogManageSpaceFoldersBinding
import org.fossify.gallery.databinding.ItemManageSpaceFolderBinding
import org.fossify.gallery.models.Space

/** Dialog allowing the user to select one or more directories to remove from a Space. */
class ManageSpaceFoldersDialog(
    private val activity: BaseSimpleActivity,
    private val space: Space,
    private val onRemoveFolders: (List<String>) -> Unit
) {
    private val binding = DialogManageSpaceFoldersBinding.inflate(activity.layoutInflater)
    private val selectedFolders = LinkedHashSet<String>()

    init {
        val folders = space.folders
        binding.manageSpaceFoldersEmpty.apply {
            setTextColor(activity.getProperTextColor())
            beVisibleIf(folders.isEmpty())
        }

        binding.manageSpaceFoldersList.apply {
            beVisibleIf(folders.isNotEmpty())
            layoutManager = LinearLayoutManager(activity)
            adapter = SpaceFoldersAdapter(folders)
        }

        val builder = activity.getAlertDialogBuilder()
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)

        if (folders.isNotEmpty()) {
            builder.setPositiveButton(org.fossify.commons.R.string.remove) { _, _ ->
                if (selectedFolders.isNotEmpty()) {
                    onRemoveFolders(selectedFolders.toList())
                }
            }
        }

        builder.apply {
            activity.setupDialogStuff(
                view = binding.root,
                dialog = this,
                titleId = R.string.remove_folder_from_space
            )
        }
    }

    private inner class SpaceFoldersAdapter(
        private val folders: List<String>
    ) : RecyclerView.Adapter<SpaceFoldersAdapter.FolderViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
            val itemBinding = ItemManageSpaceFolderBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return FolderViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
            holder.bind(folders[position])
        }

        override fun getItemCount(): Int = folders.size

        inner class FolderViewHolder(private val itemBinding: ItemManageSpaceFolderBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(folderPath: String) {
                itemBinding.spaceFolderPath.apply {
                    text = activity.humanizePath(folderPath)
                    setTextColor(activity.getProperTextColor())
                }

                itemBinding.spaceFolderCheckbox.isChecked = selectedFolders.contains(folderPath)
                itemBinding.spaceFolderHolder.setOnClickListener {
                    val isNowSelected = !selectedFolders.contains(folderPath)
                    if (isNowSelected) {
                        selectedFolders.add(folderPath)
                    } else {
                        selectedFolders.remove(folderPath)
                    }
                    itemBinding.spaceFolderCheckbox.isChecked = isNowSelected
                }
            }
        }
    }
}
