package org.fossify.gallery.adapters

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.databinding.ItemSpaceBinding
import org.fossify.gallery.models.Space

/** Displays user-created spaces inside the navigation drawer with rename and delete actions. */
class SpacesAdapter(
    private var spaces: List<Space>,
    private var activeSpaceId: String,
    private var isEditMode: Boolean = false,
    private val onSelectSpace: (Space) -> Unit,
    private val onRenameSpace: (Space) -> Unit,
    private val onDeleteSpace: (Space) -> Unit
) : RecyclerView.Adapter<SpacesAdapter.SpaceViewHolder>() {

    fun updateData(newSpaces: List<Space>, newActiveSpaceId: String, newIsEditMode: Boolean) {
        spaces = newSpaces
        activeSpaceId = newActiveSpaceId
        isEditMode = newIsEditMode
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpaceViewHolder {
        val binding = ItemSpaceBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return SpaceViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SpaceViewHolder, position: Int) {
        holder.bind(spaces[position])
    }

    override fun getItemCount(): Int = spaces.size

    inner class SpaceViewHolder(private val binding: ItemSpaceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(space: Space) {
            val context = binding.root.context
            val isActive = space.id == activeSpaceId
            val textColor = if (isActive) {
                context.getProperPrimaryColor()
            } else {
                context.getProperTextColor()
            }
            val iconColor = context.getProperTextColor()

            binding.spaceItemName.apply {
                text = space.name
                setTextColor(textColor)
                setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
            }

            binding.spaceItemRename.apply {
                beVisibleIf(isEditMode)
                drawable.mutate().applyColorFilter(iconColor)
                setOnClickListener { onRenameSpace(space) }
            }

            binding.spaceItemDelete.apply {
                beVisibleIf(isEditMode)
                drawable.mutate().applyColorFilter(iconColor)
                setOnClickListener { onDeleteSpace(space) }
            }

            binding.spaceItemHolder.setOnClickListener {
                onSelectSpace(space)
            }
        }
    }
}
