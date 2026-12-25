package org.fossify.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val SIZE_DP = 35
private const val ORBIT_MS = 1500L
private const val ROTATION_MS = 2500L
private const val DOT_RADIUS_RATIO = 0.2f
private const val MIN_SCALE = 0.47368f
private const val MIN_ALPHA = 0.3f
private const val SMALLEST_DOT_PHASE = 0.25f
private const val SECOND_DOT_PHASE = 0.5f
private const val FULL_TURN = 360f
private const val MAX_ALPHA = 255

// horizontal position of a dot every 5% of its orbit, as a fraction of the loader size
private val OFFSETS = floatArrayOf(
    0.25f, 0.235f, 0.182f, 0.129f, 0.076f, 0f, -0.076f, -0.129f, -0.182f, -0.235f, -0.25f,
    -0.235f, -0.182f, -0.129f, -0.076f, 0f, 0.076f, 0.129f, 0.182f, 0.235f, 0.25f
)

/**
 * Two dots orbiting each other while the whole thing rotates. It follows the clock instead of an animator, so it keeps
 * moving when system animations are turned off.
 */
class OrbitLoaderView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    fun setColor(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (SIZE_DP * resources.displayMetrics.density).roundToInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        val now = SystemClock.uptimeMillis()
        val progress = (now % ORBIT_MS) / ORBIT_MS.toFloat()
        canvas.rotate(FULL_TURN * (now % ROTATION_MS) / ROTATION_MS, width / 2f, height / 2f)
        drawDot(canvas, size, progress)
        drawDot(canvas, size, (progress + SECOND_DOT_PHASE) % 1f)
        postInvalidateOnAnimation()
    }

    private fun drawDot(canvas: Canvas, size: Float, progress: Float) {
        val step = progress * (OFFSETS.size - 1)
        val index = step.toInt().coerceAtMost(OFFSETS.size - 2)
        val offset = OFFSETS[index] + (OFFSETS[index + 1] - OFFSETS[index]) * (step - index)

        // 0 when the dot is at its smallest, 1 half an orbit later
        val distance = abs(progress - SMALLEST_DOT_PHASE)
        val depth = min(distance, 1f - distance) * 2f

        paint.alpha = (MAX_ALPHA * (MIN_ALPHA + (1f - MIN_ALPHA) * depth)).roundToInt()
        val radius = size * DOT_RADIUS_RATIO * (MIN_SCALE + (1f - MIN_SCALE) * depth)
        canvas.drawCircle(width / 2f + size * offset, height / 2f, radius, paint)
    }
}
