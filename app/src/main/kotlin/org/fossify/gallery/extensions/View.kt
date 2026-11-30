package org.fossify.gallery.extensions

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.OrientationHelper
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.toast
import org.fossify.gallery.helpers.SPACE_SCROLL_OFFSET
import org.fossify.gallery.helpers.SPACE_SCROLL_POSITION
import org.fossify.gallery.models.ScrollPositionState

fun View.sendFakeClick(x: Float, y: Float) {
    val uptime = SystemClock.uptimeMillis()
    val event = MotionEvent.obtain(uptime, uptime, MotionEvent.ACTION_DOWN, x, y, 0)
    dispatchTouchEvent(event)
    event.action = MotionEvent.ACTION_UP
    dispatchTouchEvent(event)
}

fun View.showContentDescriptionOnLongClick() {
    setOnLongClickListener {
        val contentDescription = contentDescription
        if (contentDescription != null) {
            context.toast(contentDescription.toString())
        }
        true
    }
}

fun RecyclerView.captureScrollPosition(): ScrollPositionState? {
    val itemCount = adapter?.itemCount ?: 0
    if (itemCount <= 0) {
        return null
    }
    val lm = layoutManager as? LinearLayoutManager ?: return null
    val pos = lm.findFirstVisibleItemPosition()
    if (pos == RecyclerView.NO_POSITION) {
        return null
    }
    val firstView = lm.findViewByPosition(pos) ?: return ScrollPositionState(pos, 0)
    val helper = OrientationHelper.createOrientationHelper(lm, lm.orientation)
    val offset = helper.getDecoratedStart(firstView) - helper.startAfterPadding
    return if (pos == 0 && offset == 0) {
        null
    } else {
        ScrollPositionState(position = pos, offset = offset)
    }
}

fun RecyclerView.restoreScrollPosition(state: ScrollPositionState) {
    val lm = layoutManager as? LinearLayoutManager ?: return
    val itemCount = adapter?.itemCount ?: 0
    if (itemCount <= 0) {
        return
    }
    val targetPos = state.position.coerceIn(0, itemCount - 1)
    val targetOffset = if (targetPos == state.position) state.offset else 0
    lm.scrollToPositionWithOffset(targetPos, targetOffset)
}

fun Intent.putScrollPositionExtra(state: ScrollPositionState?) {
    if (state != null) {
        putExtra(SPACE_SCROLL_POSITION, state.position)
        putExtra(SPACE_SCROLL_OFFSET, state.offset)
    } else {
        removeExtra(SPACE_SCROLL_POSITION)
        removeExtra(SPACE_SCROLL_OFFSET)
    }
}

fun Intent.getScrollPositionExtra(): ScrollPositionState? {
    if (!hasExtra(SPACE_SCROLL_POSITION)) {
        return null
    }
    return ScrollPositionState(
        position = getIntExtra(SPACE_SCROLL_POSITION, 0),
        offset = getIntExtra(SPACE_SCROLL_OFFSET, 0)
    )
}
