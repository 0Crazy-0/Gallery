package org.fossify.gallery.adapters

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.databinding.ItemSpaceBinding
import org.fossify.gallery.helpers.createSpaceItemBackground
import org.fossify.gallery.models.Space
import java.util.Collections
import java.util.Locale
import kotlin.math.abs

/** Displays user-created spaces inside the navigation drawer with reorder, rename, and delete actions. */
class SpacesAdapter(
    spaces: List<Space>,
    private var activeSpaceId: String,
    private var isEditMode: Boolean = false,
    private val onSelectSpace: (Space) -> Unit,
    private val onEnterEditMode: () -> Unit = {},
    private val onRenameSpace: (Space) -> Unit,
    private val onDeleteSpace: (Space) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit = {},
    private val onSpacesReordered: (List<String>) -> Unit = {}
) : RecyclerView.Adapter<SpacesAdapter.SpaceViewHolder>() {

    companion object {
        private const val ACTION_ICON_ALPHA = 0.6f
        private const val DRAG_HANDLE_ALPHA = 0.45f
        private const val ACTIVE_COUNT_ALPHA = 0.78f
        private const val INACTIVE_COUNT_ALPHA = 0.45f
        private const val EDIT_MODE_IN_DURATION_MS = 150L
        private const val EDIT_MODE_OUT_DURATION_MS = 110L
        private const val EDIT_MODE_ICON_MIN_SCALE = 0.8f
        private const val PAYLOAD_EDIT_MODE = "payload_edit_mode"
    }

    private val spaces = ArrayList(spaces)
    private var hasReordered = false
    private var animatingSpaceId: String? = null

    fun updateData(
        newSpaces: List<Space>,
        newActiveSpaceId: String,
        newIsEditMode: Boolean,
        animateEditMode: Boolean = false
    ) {
        if (animateEditMode && isEditMode != newIsEditMode && spaces.isNotEmpty()) {
            if (spaces == newSpaces && activeSpaceId == newActiveSpaceId) {
                isEditMode = newIsEditMode
                hasReordered = false
                notifyItemRangeChanged(0, spaces.size, PAYLOAD_EDIT_MODE)
                return
            }
        }

        val oldSpaces = ArrayList(spaces)
        val oldActiveSpaceId = activeSpaceId
        val oldIsEditMode = isEditMode

        animatingSpaceId = if (activeSpaceId != newActiveSpaceId && newActiveSpaceId.isNotEmpty()) {
            newActiveSpaceId
        } else {
            null
        }
        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldSpaces.size
            override fun getNewListSize(): Int = newSpaces.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldSpaces[oldItemPosition].id == newSpaces[newItemPosition].id
            }
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldItem = oldSpaces[oldItemPosition]
                val newItem = newSpaces[newItemPosition]
                return oldItem == newItem &&
                    (oldItem.id == oldActiveSpaceId) == (newItem.id == newActiveSpaceId) &&
                    oldIsEditMode == newIsEditMode
            }
        })
        spaces.clear()
        spaces.addAll(newSpaces)
        activeSpaceId = newActiveSpaceId
        isEditMode = newIsEditMode
        hasReordered = false
        diffResult.dispatchUpdatesTo(this)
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

    override fun onBindViewHolder(
        holder: SpaceViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_EDIT_MODE)) {
            holder.applyEditModeViews(spaces[position], animate = true)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun getItemCount(): Int = spaces.size

    inner class SpaceViewHolder(private val binding: ItemSpaceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val longPressTrigger = LongPressEditTrigger(
            targetView = binding.spaceItemHolder,
            canTrigger = { !isEditMode },
            onTrigger = onEnterEditMode
        )

        private val actionViews = listOf(
            binding.spaceItemDragHandle,
            binding.spaceItemRename,
            binding.spaceItemDelete
        )

        init {
            @SuppressLint("ClickableViewAccessibility")
            binding.spaceItemHolder.setOnTouchListener(longPressTrigger)
        }

        fun bind(space: Space) {
            longPressTrigger.cancel()
            val context = binding.root.context
            val isActive = space.id == activeSpaceId
            val baseTextColor = context.getProperTextColor()
            val primaryColor = context.getProperPrimaryColor()
            val textColor = if (isActive) primaryColor else baseTextColor

            binding.spaceItemName.apply {
                text = space.name
                setTextColor(textColor)
                setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
            }

            binding.spaceItemCount.apply {
                text = String.format(Locale.getDefault(), "%d", space.folders.size)
                setTextColor(
                    if (isActive) {
                        primaryColor.adjustAlpha(ACTIVE_COUNT_ALPHA)
                    } else {
                        baseTextColor.adjustAlpha(INACTIVE_COUNT_ALPHA)
                    }
                )
            }

            binding.spaceItemHolder.setOnClickListener {
                onSelectSpace(space)
            }

            applyEditModeViews(space, animate = false)
        }

        fun applyEditModeViews(space: Space, animate: Boolean) {
            applyRowBackground(space = space, isActive = space.id == activeSpaceId)
            if (!animate || !binding.spaceItemHolder.isLaidOut) {
                cancelAnimations()
                resetTransforms()
                actionViews.forEach { it.beVisibleIf(isEditMode) }
                binding.spaceItemCount.beVisibleIf(!isEditMode && space.folders.isNotEmpty())
                bindActionListeners(space, isEditMode)
                return
            }

            if (isEditMode) {
                animateEnterEditMode(space)
            } else {
                animateExitEditMode(space)
            }
        }

        private fun applyRowBackground(space: Space, isActive: Boolean) {
            val context = binding.root.context
            val shouldAnimateIndicator = isActive && !isEditMode && space.id == animatingSpaceId
            if (shouldAnimateIndicator) {
                animatingSpaceId = null
            }
            binding.spaceItemHolder.background = createSpaceItemBackground(
                context = context,
                primaryColor = context.getProperPrimaryColor(),
                textColor = context.getProperTextColor(),
                isActive = isActive,
                isEditMode = isEditMode,
                animateIndicator = shouldAnimateIndicator
            )
        }

        private fun animateEnterEditMode(space: Space) {
            val wasHandleVisible = binding.spaceItemDragHandle.isVisible
            val oldVisualLeft = binding.spaceItemName.left + binding.spaceItemName.translationX
            cancelAnimations()
            binding.spaceItemCount.beVisibleIf(false)
            actionViews.forEach { it.beVisibleIf(true) }
            bindActionListeners(space, enabled = true)

            if (!wasHandleVisible) {
                actionViews.forEach { view ->
                    view.alpha = 0f
                    view.scaleX = EDIT_MODE_ICON_MIN_SCALE
                    view.scaleY = EDIT_MODE_ICON_MIN_SCALE
                }
                binding.spaceItemName.doOnPreDraw {
                    if (isEditMode) {
                        binding.spaceItemName.translationX = oldVisualLeft - binding.spaceItemName.left
                        animateNameTranslation(0f, EDIT_MODE_IN_DURATION_MS)
                    }
                }
            } else {
                animateNameTranslation(0f, EDIT_MODE_IN_DURATION_MS)
            }

            actionViews.forEach { view ->
                view.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(EDIT_MODE_IN_DURATION_MS)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction(null)
                    .start()
            }
        }

        private fun animateExitEditMode(space: Space) {
            cancelAnimations()
            bindActionListeners(space, enabled = false)

            val dragHandle = binding.spaceItemDragHandle
            val marginEnd = (dragHandle.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0
            val handleFootprint = dragHandle.width + marginEnd
            if (dragHandle.visibility != View.VISIBLE || handleFootprint <= 0) {
                resetTransforms()
                actionViews.forEach { it.beVisibleIf(false) }
                showFolderCountIfNeeded(space, animate = false)
                return
            }

            val isRtl = binding.spaceItemHolder.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val targetTranslationX = if (isRtl) handleFootprint.toFloat() else -handleFootprint.toFloat()
            actionViews.forEach { view ->
                view.animate()
                    .alpha(0f)
                    .scaleX(EDIT_MODE_ICON_MIN_SCALE)
                    .scaleY(EDIT_MODE_ICON_MIN_SCALE)
                    .setDuration(EDIT_MODE_OUT_DURATION_MS)
                    .setInterpolator(AccelerateInterpolator())
                    .withEndAction(null)
                    .start()
            }
            animateNameTranslation(targetTranslationX, EDIT_MODE_OUT_DURATION_MS) {
                if (!isEditMode && binding.spaceItemHolder.isAttachedToWindow) {
                    resetTransforms()
                    actionViews.forEach { it.beVisibleIf(false) }
                    showFolderCountIfNeeded(space, animate = true)
                }
            }
        }

        private fun showFolderCountIfNeeded(space: Space, animate: Boolean) {
            val shouldShow = !isEditMode && space.folders.isNotEmpty()
            binding.spaceItemCount.beVisibleIf(shouldShow)
            if (!shouldShow) {
                return
            }
            if (animate) {
                binding.spaceItemCount.alpha = 0f
                binding.spaceItemCount.animate()
                    .alpha(1f)
                    .setDuration(EDIT_MODE_IN_DURATION_MS)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction(null)
                    .start()
            } else {
                binding.spaceItemCount.alpha = 1f
            }
        }

        private fun animateNameTranslation(
            targetX: Float,
            durationMs: Long,
            onEnd: (() -> Unit)? = null
        ) {
            binding.spaceItemName.animate()
                .translationX(targetX)
                .setDuration(durationMs)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction(onEnd)
                .start()
        }

        private fun cancelAnimations() {
            binding.spaceItemName.animate().withEndAction(null).cancel()
            binding.spaceItemCount.animate().withEndAction(null).cancel()
            actionViews.forEach { it.animate().withEndAction(null).cancel() }
        }

        private fun resetTransforms() {
            binding.spaceItemName.translationX = 0f
            binding.spaceItemCount.alpha = 1f
            actionViews.forEach { view ->
                view.alpha = 1f
                view.scaleX = 1f
                view.scaleY = 1f
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        private fun bindActionListeners(space: Space, enabled: Boolean) {
            val baseTextColor = binding.root.context.getProperTextColor()
            val actionIconColor = baseTextColor.adjustAlpha(ACTION_ICON_ALPHA)
            val dragHandleColor = baseTextColor.adjustAlpha(DRAG_HANDLE_ALPHA)

            binding.spaceItemDragHandle.apply {
                drawable.mutate().applyColorFilter(dragHandleColor)
                if (enabled) {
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

            binding.spaceItemRename.apply {
                drawable.mutate().applyColorFilter(actionIconColor)
                isClickable = enabled
                setOnClickListener(if (enabled) View.OnClickListener { onRenameSpace(space) } else null)
            }

            binding.spaceItemDelete.apply {
                drawable.mutate().applyColorFilter(actionIconColor)
                isClickable = enabled
                setOnClickListener(if (enabled) View.OnClickListener { onDeleteSpace(space) } else null)
            }
        }
    }
}

private class LongPressEditTrigger(
    private val targetView: View,
    private val canTrigger: () -> Boolean,
    private val onTrigger: () -> Unit
) : View.OnTouchListener, View.OnAttachStateChangeListener {
    private val touchSlop = ViewConfiguration.get(targetView.context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var triggered = false

    init {
        targetView.addOnAttachStateChangeListener(this)
    }

    private val triggerRunnable = Runnable {
        if (!targetView.isAttachedToWindow || !canTrigger()) {
            return@Runnable
        }
        triggered = true
        targetView.isPressed = false
        targetView.parent?.requestDisallowInterceptTouchEvent(true)
        targetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onTrigger()
    }

    fun cancel() {
        targetView.removeCallbacks(triggerRunnable)
        triggered = false
    }

    override fun onViewAttachedToWindow(v: View) = Unit

    override fun onViewDetachedFromWindow(v: View) {
        cancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                if (canTrigger()) {
                    downX = event.x
                    downY = event.y
                    view.postDelayed(triggerRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (triggered) {
                    true
                } else {
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                        cancel()
                    }
                    false
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                view.removeCallbacks(triggerRunnable)
                false
            }
            MotionEvent.ACTION_UP -> {
                view.removeCallbacks(triggerRunnable)
                val consumed = triggered
                triggered = false
                consumed
            }
            MotionEvent.ACTION_CANCEL -> {
                cancel()
                false
            }
            else -> false
        }
    }
}
