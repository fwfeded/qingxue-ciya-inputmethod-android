//! 长按语音的 C 版滑动扇面。手指移回空白处继续说话，动作在松手时由键盘分发。
package dev.qingstudy.ime

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal class VoiceHoldView(context: Context, private val action: (String, String) -> Unit) : FrameLayout(context) {
    private val palette = KeyboardPalette(context, KeyboardAppearance.read(context))
    private val wave = VoiceWaveformView(context, palette.muted, palette)
    private val prompt = TextView(context).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(palette.muted)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val sectors = VoiceFanSector.values()
    private val buttons = sectors.associateWith { button(it.command, it.description) }
    private val home = button("finish", "松手结束")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
    }
    private val tone = if (palette.themeId in listOf("qing", "light")) palette.onAccent else palette.accent
    private val selectedFill = mix(tone, palette.key, .23f)
    private val selectedStroke = mix(tone, palette.key, .5f)
    private val rimColor = mix(palette.muted, palette.background, .55f)
    private val homeFill = mix(palette.key, palette.background, .63f)
    private val homeStroke = (palette.ink and 0xFFFFFF) or 0x1F000000
    private val backdrop = RadialGradient(0f, 0f, 1f, mix(palette.accent, palette.background, .12f),
        palette.background, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply {
            setScale(FAN_WIDTH * .5f * 1.4142f * .78f, FAN_HEIGHT * .55f * 1.4142f * .78f)
            postTranslate(FAN_WIDTH * .5f, FAN_HEIGHT * .55f)
        })
    }
    private val homeShape = Path().apply {
        val left = FAN_WIDTH * .13f
        val right = FAN_WIDTH * .87f
        val top = FAN_HEIGHT * .76f
        val ry = FAN_HEIGHT * .43f * .48f
        moveTo(left, FAN_HEIGHT + 1f)
        arcTo(left, top, right, top + 2f * ry, 180f, 180f, false)
        lineTo(right, FAN_HEIGHT + 1f)
        close()
    }
    private var target: VoiceFanSector? = null
    private var message = ""
    private var fillFraction = 1f
    private var animator: ValueAnimator? = null
    var feedback: (() -> Unit)? = null

    init {
        setWillNotDraw(false)
        addView(wave)
        addView(prompt)
        buttons.values.forEach { addView(it) }
        addView(home)
        updatePrompt()
    }

    private fun button(command: String, description: String) = Button(context).apply {
        background = null
        stateListAnimator = null
        isFocusable = true
        contentDescription = description
        setOnClickListener { action(command, "") }
        onFocusChangeListener = OnFocusChangeListener { _, _ -> this@VoiceHoldView.invalidate() }
    }

    fun mode(@Suppress("UNUSED_PARAMETER") enterLabel: String) {
        // 发送、搜索等宿主输入动作都不改变右扇区的换行语义。
        animator?.cancel()
        target = null
        buttons.values.forEach { it.isSelected = false }
        message = ""
        updatePrompt()
        invalidate()
    }

    fun level(value: Float, pitch: Float = Float.NaN) { wave.level(value, pitch) }

    fun update(message: String, running: Boolean, processing: Boolean) {
        wave.active(running && !processing)
        this.message = if (!running || processing || message.contains("载入") ||
            message.contains("准备") || message.contains("连接")) message else ""
        updatePrompt()
    }

    private fun updatePrompt() {
        val hint = target?.hint ?: message.ifBlank { "滑向操作，松手确认" }
        if (prompt.text != hint) prompt.text = hint
    }

    fun hover(x: Float, y: Float): String {
        val next = if (width > 0 && height > 0 && x >= 0 && x < width && y >= 0 && y < height) {
            sectors.firstOrNull { it.contains(x * FAN_WIDTH / width, y * FAN_HEIGHT / height) }
        } else null
        if (next != target) {
            target = next
            buttons.forEach { (sector, view) -> view.isSelected = sector == next }
            updatePrompt()
            animator?.cancel()
            fillFraction = 1f
            if (next != null && ValueAnimator.areAnimatorsEnabled() && isAttachedToWindow) {
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 160L
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { fillFraction = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
            invalidate()
            feedback?.invoke()
        }
        return next?.command ?: "finish"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val sx = measuredWidth / FAN_WIDTH
        val sy = measuredHeight / FAN_HEIGHT
        fun measure(view: View, w: Float, h: Float) = view.measure(
            MeasureSpec.makeMeasureSpec(w.roundToInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h.roundToInt(), MeasureSpec.EXACTLY))
        measure(wave, measuredWidth * .49f, measuredHeight * .2015f)
        prompt.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * minOf(sx, sy))
        measure(prompt, measuredWidth * .97f, measuredHeight * .10f)
        // 无障碍节点只覆盖各自扇面中部，两道缝可自由穿过。
        buttons.values.forEach { measure(it, 64f * sx, 28f * sy) }
        measure(home, measuredWidth * .5f, measuredHeight * .20f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val sx = width / FAN_WIDTH
        val sy = height / FAN_HEIGHT
        fun place(view: View, centerX: Float, top: Float) {
            val x = (centerX - view.measuredWidth * .5f).roundToInt()
            val y = top.roundToInt()
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }
        place(wave, width * .5f, height * .04f)
        place(prompt, width * .5f, height * .245f)
        buttons.forEach { (sector, view) -> place(view, sector.anchor.x * sx, sector.anchor.y * sy - view.measuredHeight * .5f) }
        place(home, width * .5f, height * .80f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val sx = width / FAN_WIDTH
        val sy = height / FAN_HEIGHT
        canvas.save()
        canvas.scale(sx, sy)
        fill(Color.WHITE)
        paint.shader = backdrop
        canvas.drawRect(0f, 0f, FAN_WIDTH, FAN_HEIGHT, paint)
        paint.shader = null
        for (sector in sectors) {
            val selected = sector == target
            if (selected) {
                fill(selectedFill)
                paint.alpha = (255 * fillFraction).roundToInt()
                canvas.drawPath(sector.face, paint)
                stroke(selectedStroke, .7f)
                paint.alpha = (255 * fillFraction).roundToInt()
                canvas.drawPath(sector.face, paint)
            }
            if (buttons.getValue(sector).isFocused) {
                stroke(palette.ink, 1.7f)
                canvas.drawPath(sector.face, paint)
            }
            stroke(if (selected) tone else rimColor, if (selected) 2.2f else 1.5f)
            canvas.drawPath(sector.rim, paint)
        }
        fill(homeFill)
        canvas.drawPath(homeShape, paint)
        stroke(if (home.isFocused) palette.ink else homeStroke, if (home.isFocused) 1.7f else 1f)
        canvas.drawPath(homeShape, paint)
        canvas.restore()

        // 扇面随键盘宽高伸缩；图文保持等比，矮横屏下也能辨认。
        val scale = minOf(sx, sy)
        for (sector in sectors) {
            canvas.save()
            canvas.translate(sector.anchor.x * sx, sector.anchor.y * sy)
            canvas.scale(scale, scale)
            fill(palette.ink)
            paint.textSize = 15f
            canvas.drawText(sector.label, 11f, 5f, paint)
            canvas.translate(-28f, -9f)
            canvas.scale(.82f, .82f)
            stroke(if (sector == target) palette.ink else palette.muted, 1.65f)
            canvas.drawPath(sector.glyph, paint)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(width * .5f, height * .76f)
        canvas.scale(scale, scale)
        fill(palette.muted)
        paint.alpha = 163
        canvas.drawRoundRect(-9.5f, 12f, 9.5f, 15f, 1.5f, 1.5f, paint)
        fill(palette.muted)
        paint.textSize = 12f
        canvas.drawText(if (target == null) "松手结束" else "移回继续说", 0f, 32f, paint)
        canvas.restore()
    }

    private fun fill(color: Int) { paint.style = Paint.Style.FILL; paint.color = color }
    private fun stroke(color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        wave.active(false)
        super.onDetachedFromWindow()
    }
}

private fun mix(front: Int, back: Int, fraction: Float): Int {
    fun channel(a: Int, b: Int) = (b + (a - b) * fraction).roundToInt()
    return Color.rgb(channel(Color.red(front), Color.red(back)),
        channel(Color.green(front), Color.green(back)), channel(Color.blue(front), Color.blue(back)))
}
