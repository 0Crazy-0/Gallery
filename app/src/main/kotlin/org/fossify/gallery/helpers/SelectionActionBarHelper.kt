package org.fossify.gallery.helpers

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.AutoTransition
import androidx.transition.TransitionManager
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.databinding.LayoutSelectionActionBarBinding

enum class SelectionAction {
    ADD_TO_SPACE,
    SHARE,
    COPY,
    MOVE,
    DELETE,
    REMOVE_FROM_SPACE,
}

data class SelectionActionState(
    val isVisible: Boolean,
    val showAddToSpace: Boolean = false,
    val showShare: Boolean = false,
    val showCopy: Boolean = false,
    val showMove: Boolean = false,
    val showDelete: Boolean = false,
    val showRemoveFromSpace: Boolean = false,
) {
    val hasAnyAction: Boolean
        get() = showAddToSpace || showShare || showCopy || showMove || showDelete || showRemoveFromSpace

    companion object {
        val Hidden = SelectionActionState(isVisible = false)
    }
}

class SelectionActionBarHelper(
    private val activity: BaseSimpleActivity,
    private val binding: LayoutSelectionActionBarBinding,
    private val targetRecyclerView: RecyclerView,
    private val onAction: (SelectionAction) -> Unit,
) {
    private val root = binding.selectionActionBar
    private val showInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val hideInterpolator = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
    private val reflowTransition = AutoTransition().apply {
        duration = 160L
        interpolator = showInterpolator
    }

    private var isBarShown = false
    private val baseContainerBottomPadding = root.paddingBottom
    private val baseRecyclerBottomPadding = targetRecyclerView.paddingBottom
    private var currentRecyclerBottomInset = 0
    private var currentState: SelectionActionState = SelectionActionState.Hidden

    init {
        binding.selectionActionAddToSpace.setOnClickListener { onAction(SelectionAction.ADD_TO_SPACE) }
        binding.selectionActionShare.setOnClickListener { onAction(SelectionAction.SHARE) }
        binding.selectionActionCopy.setOnClickListener { onAction(SelectionAction.COPY) }
        binding.selectionActionMove.setOnClickListener { onAction(SelectionAction.MOVE) }
        binding.selectionActionDelete.setOnClickListener { onAction(SelectionAction.DELETE) }
        binding.selectionActionRemoveFromSpace.setOnClickListener { onAction(SelectionAction.REMOVE_FROM_SPACE) }

        ViewCompat.setOnApplyWindowInsetsListener(targetRecyclerView) { _, insets ->
            val bottomInset = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            ).bottom
            if (currentRecyclerBottomInset != bottomInset) {
                currentRecyclerBottomInset = bottomInset
                syncRecyclerBottomPadding()
            }
            insets
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bottomInset = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()
            ).bottom
            root.updatePadding(bottom = baseContainerBottomPadding + bottomInset)
            if (isBarShown) {
                root.post { syncRecyclerBottomPadding() }
            }
            insets
        }

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (isBarShown) {
                syncRecyclerBottomPadding()
            }
        }

        ViewCompat.requestApplyInsets(targetRecyclerView)
        updateColors()
    }

    fun updateColors() {
        val backgroundColor = activity.getProperBackgroundColor()
        val textColor = activity.getProperTextColor()
        val isDarkSurface = ColorUtils.calculateLuminance(backgroundColor) < 0.5
        val barSurfaceColor = if (isDarkSurface) {
            ColorUtils.blendARGB(backgroundColor, textColor, 0.085f)
        } else {
            ColorUtils.blendARGB(backgroundColor, 0xFFFFFFFF.toInt(), 0.7f)
        }
        val strokeColor = textColor.adjustAlpha(if (isDarkSurface) 0.14f else 0.10f)
        val normalIconTint = ColorStateList.valueOf(textColor.adjustAlpha(0.92f))
        val normalLabelColor = textColor.adjustAlpha(0.86f)

        binding.selectionActionPill.setCardBackgroundColor(barSurfaceColor)
        binding.selectionActionPill.strokeColor = strokeColor

        binding.selectionActionAddToSpaceIcon.imageTintList = normalIconTint
        binding.selectionActionShareIcon.imageTintList = normalIconTint
        binding.selectionActionCopyIcon.imageTintList = normalIconTint
        binding.selectionActionMoveIcon.imageTintList = normalIconTint
        binding.selectionActionDeleteIcon.imageTintList = normalIconTint
        binding.selectionActionRemoveFromSpaceIcon.imageTintList = normalIconTint

        binding.selectionActionAddToSpaceLabel.setTextColor(normalLabelColor)
        binding.selectionActionShareLabel.setTextColor(normalLabelColor)
        binding.selectionActionCopyLabel.setTextColor(normalLabelColor)
        binding.selectionActionMoveLabel.setTextColor(normalLabelColor)
        binding.selectionActionDeleteLabel.setTextColor(normalLabelColor)
        binding.selectionActionRemoveFromSpaceLabel.setTextColor(normalLabelColor)

        val normalRippleColor = ColorStateList.valueOf(textColor.adjustAlpha(0.12f))
        applyRippleColor(binding.selectionActionAddToSpace, normalRippleColor)
        applyRippleColor(binding.selectionActionShare, normalRippleColor)
        applyRippleColor(binding.selectionActionCopy, normalRippleColor)
        applyRippleColor(binding.selectionActionMove, normalRippleColor)
        applyRippleColor(binding.selectionActionDelete, normalRippleColor)
        applyRippleColor(binding.selectionActionRemoveFromSpace, normalRippleColor)
    }

    private fun applyRippleColor(view: View, rippleColor: ColorStateList) {
        val existing = view.background
        if (existing is RippleDrawable) {
            existing.setColor(rippleColor)
        } else {
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f * view.resources.displayMetrics.density
                setColor(0xFFFFFFFF.toInt())
            }
            view.background = RippleDrawable(rippleColor, null, mask)
        }
    }

    fun updateState(state: SelectionActionState) {
        val shouldShow = state.isVisible && state.hasAnyAction
        if (!shouldShow) {
            currentState = SelectionActionState.Hidden
            hide()
            return
        }

        val wasShown = isBarShown
        val buttonsChanged = state.showAddToSpace != currentState.showAddToSpace ||
            state.showShare != currentState.showShare ||
            state.showCopy != currentState.showCopy ||
            state.showMove != currentState.showMove ||
            state.showDelete != currentState.showDelete ||
            state.showRemoveFromSpace != currentState.showRemoveFromSpace
        currentState = state

        if (wasShown && buttonsChanged) {
            TransitionManager.beginDelayedTransition(root, reflowTransition)
        }

        binding.selectionActionAddToSpace.isVisible = state.showAddToSpace
        binding.selectionActionShare.isVisible = state.showShare
        binding.selectionActionCopy.isVisible = state.showCopy
        binding.selectionActionMove.isVisible = state.showMove
        binding.selectionActionDelete.isVisible = state.showDelete
        binding.selectionActionRemoveFromSpace.isVisible = state.showRemoveFromSpace

        if (!wasShown) {
            show()
        } else {
            root.post { syncRecyclerBottomPadding() }
        }
    }

    fun hideImmediately() {
        currentState = SelectionActionState.Hidden
        isBarShown = false
        root.animate().cancel()
        root.alpha = 0f
        root.translationY = 0f
        binding.selectionActionPill.scaleX = 1f
        binding.selectionActionPill.scaleY = 1f
        root.visibility = View.GONE
        syncRecyclerBottomPadding()
    }

    private fun show() {
        isBarShown = true
        root.animate().cancel()
        binding.selectionActionPill.animate().cancel()
        val startOffset = 28f * root.resources.displayMetrics.density

        root.visibility = View.VISIBLE
        ViewCompat.requestApplyInsets(root)
        root.alpha = 0f
        root.translationY = startOffset
        binding.selectionActionPill.scaleX = 0.94f
        binding.selectionActionPill.scaleY = 0.94f
        root.post {
            if (!isBarShown) {
                return@post
            }
            syncRecyclerBottomPadding()
            root.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(240L)
                .setInterpolator(showInterpolator)
                .start()
            binding.selectionActionPill.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(showInterpolator)
                .start()
        }
    }

    private fun hide() {
        if (!isBarShown && root.isGone) {
            return
        }
        isBarShown = false
        root.animate().cancel()
        binding.selectionActionPill.animate().cancel()
        syncRecyclerBottomPadding()
        val endOffset = 22f * root.resources.displayMetrics.density
        binding.selectionActionPill.animate()
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(170L)
            .setInterpolator(hideInterpolator)
            .start()
        root.animate()
            .translationY(endOffset)
            .alpha(0f)
            .setDuration(170L)
            .setInterpolator(hideInterpolator)
            .withEndAction {
                if (!isBarShown) {
                    root.visibility = View.GONE
                    root.translationY = 0f
                    binding.selectionActionPill.scaleX = 1f
                    binding.selectionActionPill.scaleY = 1f
                }
            }
            .start()
    }

    private fun syncRecyclerBottomPadding() {
        val barContentHeight = if (isBarShown && root.height > 0) {
            (root.height - root.paddingBottom + baseContainerBottomPadding).coerceAtLeast(0)
        } else {
            0
        }
        val newBottom = baseRecyclerBottomPadding + currentRecyclerBottomInset + barContentHeight
        if (targetRecyclerView.paddingBottom != newBottom) {
            targetRecyclerView.updatePadding(bottom = newBottom)
        }
    }
}
