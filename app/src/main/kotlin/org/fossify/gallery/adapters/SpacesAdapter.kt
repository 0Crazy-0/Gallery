package org.fossify.gallery.adapters

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.databinding.ItemSpaceBinding
import org.fossify.gallery.models.Space
import java.util.Collections

/** Displays user-created spaces inside the navigation drawer with reorder, rename, and delete actions. */
class SpacesAdapter(
    spaces: List<Space>,
    private var activeSpaceId: String,
    private var isEditMode: Boolean = false,
    private val onSelectSpace: (Space) -> Unit,
    private val onRenameSpace: (Space) -> Unit,
    private val onDeleteSpace: (Space) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit = {},
    private val onSpacesReordered: (List<String>) -> Unit = {}
) : RecyclerView.Adapter<SpacesAdapter.SpaceViewHolder>() {

    private val spaces = ArrayList(spaces)
    private var hasReordered = false

    fun updateData(newSpaces: List<Space>, newActiveSpaceId: String, newIsEditMode: Boolean) {
        spaces.clear()
        spaces.addAll(newSpaces)
        activeSpaceId = newActiveSpaceId
        isEditMode = newIsEditMode
        hasReordered = false
        notifyDataSetChanged()
    }

    fun canDrag(): Boolean = isEditMode && spaces.size > 1

    fun onItemMove(fromPosition: Int, toPosition: Int): Boolean {
        if (fromPosition !in spaces.indices || toPosition !in spaces.indices || fromPosition == toPosition) {
            return false
        }

        if (fromPosition < toPosition) {
            for (i in fromPosition until toPosition) {
                Collections.swap(spaces, i, i + 1)
            }
        } else {
            for (i in fromPosition downTo toPosition + 1) {
                Collections.swap(spaces, i, i - 1)
            }
        }
        hasReordered = true
        notifyItemMoved(fromPosition, toPosition)
        return true
    }

    fun onDragFinished() {
        if (hasReordered) {
            hasReordered = false
            onSpacesReordered(spaces.map { it.id })
        }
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

        @SuppressLint("ClickableViewAccessibility")
        fun bind(space: Space) {
            val context = binding.root.context
            val isActive = space.id == activeSpaceId
            val textColor = if (isActive) {
                context.getProperPrimaryColor()
            } else {
                context.getProperTextColor()
            }
            val iconColor = context.getProperTextColor()

            binding.spaceItemDragHandle.apply {
                beVisibleIf(isEditMode)
                drawable.mutate().applyColorFilter(iconColor)
                if (isEditMode) {
                    setOnTouchListener { _, event ->
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                            onStartDrag(this@SpaceViewHolder)
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    setOnTouchListener(null)
                }
            }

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
