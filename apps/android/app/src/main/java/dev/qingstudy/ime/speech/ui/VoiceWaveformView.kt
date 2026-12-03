//! 四组五条音量历史。每次采音只替换一条，静音、松手和切换会话都清空历史。
package dev.qingstudy.ime

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.View

internal class VoiceWaveformView(context: Context, color: Int, palette: KeyboardPalette? = null) : View(context) {
    private val levels = FloatArray(20)
    private val pitches = FloatArray(levels.size) { Float.NaN }
    private val gradients = arrayOfNulls<LinearGradient>(levels.size)
    private val muted = palette?.muted ?: color
    private val dark = palette?.dark == true
    private val hsv = FloatArray(3)
    private val themeHue: Float
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var oldest = 0
    private var live = true
    private var hasSignal = false
    private var nextReducedFrame = 0L

    init {
        val reference = when (palette?.themeId) {
            "qing", "light" -> palette.onAccent
            else -> palette?.accent ?: color
        }
        Color.colorToHSV(reference, hsv)
        themeHue = hsv[0]
        contentDescription = "实时语音音量"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun level(value: Float, pitch: Float = Float.NaN) {
        if (!live) return
        if (!value.isFinite() || value < .012f) {
            reset()
            return
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            val now = SystemClock.uptimeMillis()
            if (now < nextReducedFrame) return
            nextReducedFrame = now + 150
        }
        levels[oldest] = value.coerceAtMost(1f)
        pitches[oldest] = if (pitch.isFinite()) pitch.coerceIn(0f, 1f) else Float.NaN
        gradients[oldest] = gradient(oldest)
        oldest = (oldest + 1) % levels.size
        hasSignal = true
        invalidate()
    }

    fun active(value: Boolean) {
        live = value
        if (!value) reset()
    }

    private fun reset() {
        if (!hasSignal) return
        levels.fill(0f)
        pitches.fill(Float.NaN)
        gradients.fill(null)
        oldest = 0
        hasSignal = false
        nextReducedFrame = 0
        invalidate()
    }

    private fun halfLength(level: Float): Float {
        val desired = height * (4f + level * 99f) / 112f
        return minOf(desired, (height - paint.strokeWidth).coerceAtLeast(0f)) / 2f
    }

    // 色相随有周期的声音变化；系统只报告 RMS 时固定主题色相，响度仍改变明度与饱和度。
    private fun gradient(index: Int): LinearGradient? {
        val level = levels[index]
        if (level == 0f || height == 0) return null
        val pitch = pitches[index]
        val tone = if (pitch.isFinite()) pitch else 0f
        val hue = themeHue + if (pitch.isFinite()) tone * 36f - 12f else 0f
        val saturation = .30f + tone * .23f + level * .14f
        val lightness = if (dark) .62f + tone * .12f + level * .07f else .29f + tone * .14f + level * .08f
        val half = halfLength(level)
        return LinearGradient(0f, height / 2f - half, 0f, height / 2f + half,
            tint(hue, saturation, lightness + .07f), tint(hue, saturation, lightness), Shader.TileMode.CLAMP)
    }

    private fun tint(hue: Float, saturation: Float, lightness: Float): Int {
        val brightness = lightness + saturation * minOf(lightness, 1f - lightness)
        hsv[0] = (hue + 360f) % 360f
        hsv[1] = 2f * (1f - lightness / brightness)
        hsv[2] = brightness
        return Color.HSVToColor(hsv)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        paint.strokeWidth = minOf(w / 22.5f * .48f, h.toFloat())
        for (i in levels.indices) gradients[i] = gradient(i)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val step = width / 22.5f
        val center = height / 2f
        for (i in levels.indices) {
            val index = (oldest + i) % levels.size
            val x = step * (1f + i + i / 5 * .5f)
            val half = halfLength(levels[index])
            paint.shader = gradients[index]
            paint.color = if (levels[index] == 0f) muted else Color.WHITE
            paint.alpha = if (levels[index] == 0f) 122 else 242
            canvas.drawLine(x, center - half, x, center + half, paint)
        }
        paint.shader = null
    }

    override fun onDetachedFromWindow() {
        active(false)
        super.onDetachedFromWindow()
    }
}
