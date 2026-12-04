// 自绘双行候选共用基线，首选给英文留宽，下滑时显示即将上屏的译词。
package dev.qingstudy.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

class CandidateView(context: Context, private val chinese: String, private var gloss: String,
    private val compact: Boolean = false, private val fresh: Boolean = false,
    private val appearance: KeyboardAppearance = KeyboardAppearance.read(context),
    private val first: Boolean = false, missingGloss: String = "暂无释义") : View(context) {
    private val density = resources.displayMetrics.density
    internal var swipe: CandidateSwipe? = null
    private val palette = KeyboardPalette(context, appearance)
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = appearance.textPixels(context, appearance.candidateSize)
        color = if (first) palette.candidateInk else palette.ink
        if (first) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subtitle = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = appearance.textPixels(context, appearance.glossSize)
        color = if (first) palette.candidateInk else palette.muted
    }
    private val desiredWidth = maxOf(title.measureText(chinese) + 20 * density,
        if (first) subtitle.measureText(gloss) + 25 * density else 0f).coerceIn(68 * density, 168 * density).toInt()
    internal var translationArmed = false
        set(value) {
            if (field == value) return
            field = value
            subtitle.typeface = if (value) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            title.color = if (value) palette.onAccent else if (first) palette.candidateInk else palette.ink
            subtitle.color = if (value) palette.onAccent else if (first) palette.candidateInk else palette.muted
            background = palette.surface(if (value) palette.accent else if (first) palette.candidateColor else palette.background,
                inset = true, outline = if (value) palette.onAccent else null)
            invalidate()
        }
    init {
        contentDescription = "候选 $chinese，${gloss.ifEmpty { missingGloss }}"
        isClickable = true
        isFocusable = true
        background = palette.surface(if (first) palette.candidateColor else palette.background, true)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    private var deferredGloss: (() -> Unit)? = null
    internal fun supplement(text: String, gesture: CandidateSwipe) {
        fun applyGloss() {
            gloss = text
            swipe = gesture
            contentDescription = "候选 $chinese，$text"
            invalidate()
        }
        if (swipe?.tracking == true) deferredGloss = ::applyGloss else applyGloss()
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = swipe?.touch(event) ?: super.onTouchEvent(event)
        if (swipe?.tracking != true) {
            deferredGloss?.invoke()
            deferredGloss = null
        }
        return handled
    }

    override fun onDetachedFromWindow() {
        swipe?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        swipe?.translation?.takeIf { isEnabled }?.let {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.commit_first_translation, "输入译词：$it"))
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val gesture = swipe
        if (action == R.id.commit_first_translation && isEnabled && gesture?.translation != null) {
            gesture.commit()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize((appearance.candidateHeight(context) * density).toInt(), heightMeasureSpec))
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val top = title.fontMetrics
        val bottom = subtitle.fontMetrics
        val linesHeight = top.bottom - top.top + bottom.bottom - bottom.top + density
        val firstBaseline = (height - linesHeight) / 2 - top.top
        val available = (width - 20 * density).coerceAtLeast(0f)
        canvas.drawText(TextUtils.ellipsize(chinese, title, available, TextUtils.TruncateAt.END).toString(),
            10 * density, firstBaseline, title)
        val caption = if (translationArmed) swipe?.translation ?: gloss else gloss
        if (caption.isNotEmpty()) canvas.drawText(TextUtils.ellipsize(caption, subtitle, available, TextUtils.TruncateAt.END).toString(),
            10 * density, firstBaseline + top.bottom + density - bottom.top, subtitle)
        if (fresh) canvas.drawCircle(width - 5 * density, 5 * density, 2 * density, subtitle)
    }
}
