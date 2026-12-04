//! 键帽的独立绘制层。按下时立即换面，松开时仅重绘键帽和标记。
package dev.qingstudy.ime

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt

internal class KeycapDrawable(
    private val fill: Int,
    private val pressedOutline: Int,
    private val focusOutline: Int,
    private val density: Float,
    private val gap: Int,
    private val radius: Float,
    private val material: MaterialPainter? = null,
    private val shoulders: Boolean = false,
    private val space: Boolean = false,
    private val motionEnabled: () -> Boolean = ValueAnimator::areAnimatorsEnabled
) : Drawable() {
    private val face = RectF()
    private val topEdge = Path()
    private val insetShade = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pressed = false
    private var focused = false
    private var moves = false
    private var depth = 0f
    private var opacity = 255
    private var rebound: ValueAnimator? = null
    val offsetY: Float get() = if (moves) density * depth else 0f

    override fun onBoundsChange(bounds: Rect) {
        face.set(bounds)
        face.inset(gap.toFloat(), gap.toFloat())
        topEdge.reset()
        insetShade.reset()
        if (face.isEmpty) return
        val contour = Path().apply { addRoundRect(face, radius, radius, Path.Direction.CW) }
        fun upperBand(path: Path, thickness: Float) {
            path.set(contour)
            val shifted = Path(contour).apply { offset(0f, thickness) }
            path.op(shifted, Path.Op.DIFFERENCE)
        }
        upperBand(topEdge, density)
        upperBand(insetShade, 2f * density)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val down = android.R.attr.state_enabled in state && android.R.attr.state_pressed in state
        val focus = android.R.attr.state_focused in state
        if (down == pressed && focus == focused) return false
        focused = focus
        if (down != pressed) {
            pressed = down
            rebound?.cancel()
            if (down) {
                moves = motionEnabled()
                depth = 1f
            } else if (moves && motionEnabled() && isVisible && callback != null) {
                val animator = rebound ?: ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = 70L
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { depth = it.animatedValue as Float; invalidateSelf() }
                }.also { rebound = it }
                animator.start()
            } else depth = 0f
        }
        invalidateSelf()
        return true
    }

    override fun jumpToCurrentState() {
        rebound?.cancel()
        depth = if (pressed) 1f else 0f
        invalidateSelf()
    }

    private fun color(value: Int, strength: Float = 1f) {
        paint.color = value
        paint.alpha = (Color.alpha(value) * strength * opacity / 255f).roundToInt()
    }

    override fun draw(canvas: Canvas) {
        if (face.isEmpty) return
        val atRest = 1f - depth
        fun layer(offset: Float, tint: Int) {
            color(tint, atRest)
            canvas.drawRoundRect(face.left, face.top + offset, face.right, face.bottom + offset, radius, radius, paint)
        }
        if (atRest > 0f) {
            layer(2.5f * density, 0x05121813)
            layer(2f * density, 0x08121813)
            layer(1.5f * density, 0x32121813)
        }
        color(fill)
        if (material == null) canvas.drawRoundRect(face, radius, radius, paint)
        else material.draw(canvas, face, radius, fill, shoulders, space, depth = depth, alpha = opacity)
        if (atRest > 0f) {
            color(0x24ffffff, atRest)
            canvas.drawPath(topEdge, paint)
        }
        if (depth > 0f) {
            color(0x1a101418, depth)
            canvas.drawPath(insetShade, paint)
            color(0x20101418, depth)
            canvas.drawPath(topEdge, paint)
        }
        paint.style = Paint.Style.STROKE
        val stroke = if (focused) 2f * density else density
        val inset = stroke / 2
        fun outline(tint: Int, strength: Float) {
            color(tint, strength)
            paint.strokeWidth = stroke
            canvas.drawRoundRect(face.left + inset, face.top + inset, face.right - inset, face.bottom - inset,
                radius - inset, radius - inset, paint)
        }
        if (focused) outline(focusOutline, 1f) else {
            if (atRest > 0f) outline(0x0b101518, atRest)
            if (depth > 0f) outline(pressedOutline, depth)
        }
        paint.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun getAlpha() = opacity
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Drawable opacity is no longer used by Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
