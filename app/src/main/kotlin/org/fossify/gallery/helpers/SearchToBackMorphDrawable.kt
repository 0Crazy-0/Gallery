package org.fossify.gallery.helpers

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stroke-based morphing drawable matching the exact geometry of the app's
 * `ic_search_vector` (`progress = 0f`) and `ic_arrow_left_vector` (`progress = 1f`).
 *
 * Opening the search bar parts the right half of the lens open, gently relaxes the
 * left half into the rounded back chevron, and swings/extends the handle straight
 * through the opening to become the arrow shaft. Closing runs the exact inverse.
 */
class SearchToBackMorphDrawable(
    private val sizePx: Int,
    private val isRtlProvider: () -> Boolean = { false },
) : Drawable() {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_WIDTH
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }

    private val morphPath = Path()
    private val rightArcBounds = RectF()
    private var tintColor: Int? = null
    private var currentAlpha = 255

    var progress: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field != clamped) {
                field = clamped
                invalidateSelf()
            }
        }

    fun setIconColor(color: Int) {
        if (tintColor != color) {
            tintColor = color
            strokePaint.color = color
            strokePaint.alpha = currentAlpha
            invalidateSelf()
        }
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return

        val scale = minOf(bounds.width(), bounds.height()) / VIEWPORT_SIZE
        val offsetX = bounds.left + (bounds.width() - VIEWPORT_SIZE * scale) * 0.5f
        val offsetY = bounds.top + (bounds.height() - VIEWPORT_SIZE * scale) * 0.5f

        val isRtl = isRtlProvider()
        canvas.withTranslation(offsetX, offsetY) {
            scale(scale, scale)

            val t = progress
            when {
                t <= 0f -> drawExactSearch(this)
                t >= 1f -> {
                    if (isRtl) {
                        // Mirror only the resting back arrow in RTL, matching autoMirrored.
                        scale(-1f, 1f, VIEWPORT_CENTER, VIEWPORT_CENTER)
                    }
                    drawExactArrow(this)
                }
                else -> drawMorphed(this, t, isRtl)
            }
        }
    }

    private fun drawExactSearch(canvas: Canvas) {
        canvas.drawCircle(CIRCLE_CX, CIRCLE_CY, CIRCLE_R, strokePaint)
        canvas.drawLine(HANDLE_START_X, HANDLE_START_Y, HANDLE_END_X, HANDLE_END_Y, strokePaint)
    }

    private fun drawExactArrow(canvas: Canvas) {
        morphPath.reset()
        morphPath.moveTo(CHEVRON_TOP_X, CHEVRON_TOP_Y)
        morphPath.lineTo(CHEVRON_TIP_IN_X, CHEVRON_TIP_UPPER_Y)
        morphPath.quadTo(CHEVRON_TIP_CTRL_X, CHEVRON_TIP_CTRL_Y, CHEVRON_TIP_IN_X, CHEVRON_TIP_LOWER_Y)
        morphPath.lineTo(CHEVRON_BOTTOM_X, CHEVRON_BOTTOM_Y)
        canvas.drawPath(morphPath, strokePaint)
        canvas.drawLine(SHAFT_END_X, SHAFT_Y, SHAFT_START_X, SHAFT_Y, strokePaint)
    }

    private fun drawMorphed(canvas: Canvas, t: Float, isRtl: Boolean) {
        val openArcClose = 1f - smoothStep(0f, 0.48f, t)
        val chevronT = smoothStep(0.14f, 1f, t)
        val shaftT = smoothStep(0.06f, 0.94f, t)

        // 1. Keep the semicircle on the arrow-tip side (left in LTR, right in RTL) and relax it into the chevron.
        val targetChevronTopX = if (isRtl) mirrorX(CHEVRON_TOP_X) else CHEVRON_TOP_X
        val targetChevronBottomX = if (isRtl) mirrorX(CHEVRON_BOTTOM_X) else CHEVRON_BOTTOM_X

        val topX = lerp(CIRCLE_CX, targetChevronTopX, chevronT)
        val topY = lerp(CIRCLE_CY - CIRCLE_R, CHEVRON_TOP_Y, chevronT)
        val bottomX = lerp(CIRCLE_CX, targetChevronBottomX, chevronT)
        val bottomY = lerp(CIRCLE_CY + CIRCLE_R, CHEVRON_BOTTOM_Y, chevronT)

        morphPath.reset()
        for (i in 0..CURVE_SAMPLES) {
            val u = i.toFloat() / CURVE_SAMPLES // 0 = top, 0.5 = outer apex, 1 = bottom
            val angle = if (isRtl) {
                -HALF_PI + u * PI_FLOAT
            } else {
                -HALF_PI - u * PI_FLOAT
            }
            val cx = CIRCLE_CX + CIRCLE_R * cos(angle)
            val cy = CIRCLE_CY + CIRCLE_R * sin(angle)

            val rawAx = sampleChevronX(u)
            val ax = if (isRtl) mirrorX(rawAx) else rawAx
            val ay = sampleChevronY(u)

            val x = lerp(cx, ax, chevronT)
            val y = lerp(cy, ay, chevronT)
            if (i == 0) {
                morphPath.moveTo(x, y)
            } else {
                morphPath.lineTo(x, y)
            }
        }
        canvas.drawPath(morphPath, strokePaint)

        // 2. Part the opposite semicircle open symmetrically (right in LTR, left in RTL).
        if (openArcClose > 0.002f) {
            val sweepDir = if (isRtl) -1f else 1f
            val sweep = 90f * openArcClose * sweepDir
            val shiftX = topX - CIRCLE_CX
            val shiftTopY = topY - (CIRCLE_CY - CIRCLE_R)
            val shiftBottomY = bottomY - (CIRCLE_CY + CIRCLE_R)

            // Upper arc anchored to the top end of the persistent curve.
            rightArcBounds.set(
                CIRCLE_CX - CIRCLE_R + shiftX,
                CIRCLE_CY - CIRCLE_R + shiftTopY,
                CIRCLE_CX + CIRCLE_R + shiftX,
                CIRCLE_CY + CIRCLE_R + shiftTopY,
            )
            canvas.drawArc(rightArcBounds, -90f, sweep, false, strokePaint)

            // Lower arc anchored to the bottom end of the persistent curve.
            rightArcBounds.set(
                CIRCLE_CX - CIRCLE_R + shiftX,
                CIRCLE_CY - CIRCLE_R + shiftBottomY,
                CIRCLE_CX + CIRCLE_R + shiftX,
                CIRCLE_CY + CIRCLE_R + shiftBottomY,
            )
            canvas.drawArc(rightArcBounds, 90f, -sweep, false, strokePaint)
        }

        // 3. Swing and extend the handle smoothly into the arrow shaft.
        val swingCurve = sin(shaftT * PI_FLOAT)
        val targetShaftStartX = if (isRtl) mirrorX(SHAFT_START_X) else SHAFT_START_X
        val targetShaftEndX = if (isRtl) mirrorX(SHAFT_END_X) else SHAFT_END_X
        val startX = lerp(HANDLE_START_X, targetShaftStartX, shaftT)
        val startY = lerp(HANDLE_START_Y, SHAFT_Y, shaftT) + swingCurve * 0.45f
        val endX = lerp(HANDLE_END_X, targetShaftEndX, shaftT) + swingCurve * if (isRtl) -0.55f else 0.55f
        val endY = lerp(HANDLE_END_Y, SHAFT_Y, shaftT)
        canvas.drawLine(startX, startY, endX, endY, strokePaint)
    }

    private fun sampleChevronX(u: Float): Float {
        return when {
            u <= 0.45f -> lerp(CHEVRON_TOP_X, CHEVRON_TIP_IN_X, u / 0.45f)
            u >= 0.55f -> lerp(CHEVRON_TIP_IN_X, CHEVRON_BOTTOM_X, (u - 0.55f) / 0.45f)
            else -> {
                val q = (u - 0.45f) / 0.10f
                quadBezier(CHEVRON_TIP_IN_X, CHEVRON_TIP_CTRL_X, CHEVRON_TIP_IN_X, q)
            }
        }
    }

    private fun sampleChevronY(u: Float): Float {
        return when {
            u <= 0.45f -> lerp(CHEVRON_TOP_Y, CHEVRON_TIP_UPPER_Y, u / 0.45f)
            u >= 0.55f -> lerp(CHEVRON_TIP_LOWER_Y, CHEVRON_BOTTOM_Y, (u - 0.55f) / 0.45f)
            else -> {
                val q = (u - 0.45f) / 0.10f
                quadBezier(CHEVRON_TIP_UPPER_Y, CHEVRON_TIP_CTRL_Y, CHEVRON_TIP_LOWER_Y, q)
            }
        }
    }

    override fun getIntrinsicWidth(): Int = sizePx

    override fun getIntrinsicHeight(): Int = sizePx

    override fun setAlpha(alpha: Int) {
        if (currentAlpha != alpha) {
            currentAlpha = alpha
            strokePaint.alpha = alpha
            invalidateSelf()
        }
    }

    override fun getAlpha(): Int = currentAlpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    override fun getColorFilter(): ColorFilter? = strokePaint.colorFilter

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val VIEWPORT_SIZE = 24f
        private const val VIEWPORT_CENTER = 12f
        private const val STROKE_WIDTH = 1.85f
        private const val CURVE_SAMPLES = 24

        private const val CIRCLE_CX = 10.7f
        private const val CIRCLE_CY = 10.7f
        private const val CIRCLE_R = 6.3f

        private const val HANDLE_START_X = 15.2f
        private const val HANDLE_START_Y = 15.2f
        private const val HANDLE_END_X = 19.6f
        private const val HANDLE_END_Y = 19.6f

        private const val CHEVRON_TOP_X = 11.0f
        private const val CHEVRON_TOP_Y = 5.5f
        private const val CHEVRON_BOTTOM_X = 11.0f
        private const val CHEVRON_BOTTOM_Y = 18.5f
        private const val CHEVRON_TIP_IN_X = 5.1f
        private const val CHEVRON_TIP_UPPER_Y = 11.4f
        private const val CHEVRON_TIP_LOWER_Y = 12.6f
        private const val CHEVRON_TIP_CTRL_X = 4.5f
        private const val CHEVRON_TIP_CTRL_Y = 12.0f

        private const val SHAFT_START_X = 5.0f
        private const val SHAFT_END_X = 19.5f
        private const val SHAFT_Y = 12.0f

        private const val PI_FLOAT = PI.toFloat()
        private const val HALF_PI = (PI / 2.0).toFloat()

        private fun mirrorX(x: Float): Float = VIEWPORT_SIZE - x

        private fun lerp(start: Float, end: Float, fraction: Float): Float {
            return start + (end - start) * fraction
        }

        private fun quadBezier(p0: Float, p1: Float, p2: Float, t: Float): Float {
            val inv = 1f - t
            return inv * inv * p0 + 2f * inv * t * p1 + t * t * p2
        }

        private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
