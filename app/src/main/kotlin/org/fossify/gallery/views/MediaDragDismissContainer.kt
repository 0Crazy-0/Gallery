package org.fossify.gallery.views

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import org.fossify.gallery.helpers.MediaDragDismissHelper

/** Wraps the media ViewPager so drag-to-dismiss and swipe-up-to-share intercept cleanly without affecting chrome. */
class MediaDragDismissContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    var dragDismissHelper: MediaDragDismissHelper? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val helper = dragDismissHelper
        return if (helper != null) {
            helper.dispatchTouchEvent(
                ev = ev,
                superDispatch = { super.dispatchTouchEvent(it) },
                superCancel = { super.dispatchTouchEvent(it) }
            )
        } else {
            super.dispatchTouchEvent(ev)
        }
    }
}
