package org.fossify.gallery.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.gallery.helpers.dpToPx
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Lightweight bottom active indicator that hugs the pill's start corner with a concentric arc
 * and terminates as a clean horizontal line on the end side.
 */
class SpaceCradleIndicatorDrawable(
    context: Context,
    private val primaryColor: Int,
    private val pillCornerRadiusPx: Float = dpToPx(context, DEFAULT_PILL_CORNER_DP)
) : Drawable() {

    companion object {
        private const val DEFAULT_PILL_CORNER_DP = 24f
        private const val STROKE_WIDTH_DP = 2.25f
        private const val BORDER_INSET_DP = 2.5f
        private const val END_INSET_DP = 20f
        private const val SWEEP_DEGREES = 58f
        private const val BOTTOM_ANGLE_DEGREES = 90f
        private const val BASE_ALPHA = 0.90f
        private const val FILL_BOTTOM_ALPHA = 0.045f
        private const val ENTRANCE_DURATION_MS = 230L
        private const val FULL_PROGRESS = 1f
        private const val MAX_ALPHA = 255
    }

    private val borderInsetPx = dpToPx(context, BORDER_INSET_DP)
    private val endInsetPx = dpToPx(context, END_INSET_DP)
    private val strokeBaseAlpha = (Color.alpha(primaryColor) * BASE_ALPHA).toInt()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = primaryColor
        strokeWidth = dpToPx(context, STROKE_WIDTH_DP)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val arcRect = RectF()
    private val fullPath = Path()
    private val fillPath = Path()
    private val animatedPath = Path()

    private var startAngle = BOTTOM_ANGLE_DEGREES + SWEEP_DEGREES
    private var sweepAngle = -SWEEP_DEGREES
    private var arcAnchorX = 0f
    private var endX = 0f
    private var bottomY = 0f
    private var arcLength = 0f
    private var lineLength = 0f
    private var totalLength = 0f
    private var progress = FULL_PROGRESS
    private var animator: ValueAnimator? = null
    private var outerAlpha = MAX_ALPHA

    fun animateEntrance() {
        animator?.cancel()
        progress = 0f
        invalidateSelf()
        animator = ValueAnimator.ofFloat(0f, FULL_PROGRESS).apply {
            duration = ENTRANCE_DURATION_MS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                progress = anim.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        rebuildGeometry(bounds)
        invalidateSelf()
        return true
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rebuildGeometry(bounds)
    }

    private fun rebuildGeometry(bounds: Rect) {
        fullPath.reset()
        fillPath.reset()
        arcLength = 0f
        lineLength = 0f
        totalLength = 0f

        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) {
            return
        }

        val effectiveCornerRadius = min(pillCornerRadiusPx, min(width, height) / 2f)
        val arcRadius = (effectiveCornerRadius - borderInsetPx).coerceAtLeast(0f)
        if (arcRadius <= 0f) {
            return
        }

        val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val cx = if (isRtl) bounds.right - effectiveCornerRadius else bounds.left + effectiveCornerRadius
        val cy = bounds.bottom - effectiveCornerRadius
        val effectiveEndInset = min(endInsetPx, effectiveCornerRadius)

        arcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)
        arcAnchorX = cx
        bottomY = cy + arcRadius

        if (isRtl) {
            startAngle = BOTTOM_ANGLE_DEGREES - SWEEP_DEGREES
            sweepAngle = SWEEP_DEGREES
            endX = (bounds.left + effectiveEndInset).coerceAtMost(arcAnchorX)
        } else {
            startAngle = BOTTOM_ANGLE_DEGREES + SWEEP_DEGREES
            sweepAngle = -SWEEP_DEGREES
            endX = (bounds.right - effectiveEndInset).coerceAtLeast(arcAnchorX)
        }

        val startAngleRad = Math.toRadians(startAngle.toDouble())
        val arcStartY = (cy + arcRadius * sin(startAngleRad)).toFloat()
            .coerceAtLeast(bounds.top.toFloat())

        fullPath.arcTo(arcRect, startAngle, sweepAngle, true)
        fullPath.lineTo(endX, bottomY)

        fillPath.set(fullPath)
        fillPath.lineTo(endX, arcStartY)
        fillPath.close()

        arcLength = (arcRadius * Math.toRadians(SWEEP_DEGREES.toDouble())).toFloat()
        lineLength = abs(endX - arcAnchorX)
        totalLength = arcLength + lineLength

        fillPaint.shader = LinearGradient(
            0f,
            arcStartY,
            0f,
            bottomY,
            Color.TRANSPARENT,
            primaryColor.adjustAlpha(FILL_BOTTOM_ALPHA),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (totalLength <= 0f || progress <= 0f) {
            return
        }

        val alphaScale = outerAlpha / MAX_ALPHA.toFloat()
        val strokeAlpha = (strokeBaseAlpha * alphaScale).toInt()
        if (progress >= FULL_PROGRESS) {
            fillPaint.alpha = outerAlpha
            strokePaint.alpha = strokeAlpha
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(fullPath, strokePaint)
            return
        }

        val drawnLength = totalLength * progress
        animatedPath.reset()
        if (drawnLength <= arcLength || lineLength <= 0f) {
            val arcFraction = if (arcLength > 0f) (drawnLength / arcLength).coerceIn(0f, 1f) else 1f
            animatedPath.arcTo(arcRect, startAngle, sweepAngle * arcFraction, true)
        } else {
            animatedPath.arcTo(arcRect, startAngle, sweepAngle, true)
            val lineFraction = ((drawnLength - arcLength) / lineLength).coerceIn(0f, 1f)
            val currentEndX = arcAnchorX + (endX - arcAnchorX) * lineFraction
            animatedPath.lineTo(currentEndX, bottomY)
        }

        fillPaint.alpha = (MAX_ALPHA * progress * alphaScale).toInt()
        strokePaint.alpha = strokeAlpha
        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(animatedPath, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        outerAlpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
