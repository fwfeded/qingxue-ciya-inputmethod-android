// 独立按键触点：普通点击、上滑副符号、长按备选与有背压的连续退格。
package dev.qingstudy.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.PopupMenu
import kotlin.math.abs

class KeyboardKey(context: Context) : Button(context) {
    var secondary: String = ""
        private set
    private var secondaryColor: Int = 0
    var faceIcon: android.graphics.drawable.Drawable? = null
    var actionLabel: String? = null
    var onSwipe: (() -> Unit)? = null
    var repeatAction: (() -> Unit)? = null
    var canRepeat: () -> Boolean = { true }
    var onFeedback: (() -> Unit)? = null
    var feedbackKind = "letter"
    internal var pressOrder: LetterPressOrder? = null
    internal var isLetterKey = false
    private var press: LetterPressOrder.Press? = null
    @get:JvmName("getTapOrigin")
    internal var tapOrigin: PointF? = null
        private set
    init { isSoundEffectsEnabled = false; isHapticFeedbackEnabled = false }
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
    }
    private var secondaryBaseline = 0f
    private var originX = 0f
    private var originY = 0f
    private var pointer = -1
    private var swiped = false
    private var longFired = false
    private var canceled = false
    private var popup: PopupMenu? = null
    private val hold = Runnable {
        if (pointer != -1 && isPressed && isEnabled && isShown) {
            press?.leave()
            if (repeatAction != null) {
                longFired = true
                repeatDelete.run()
            } else if (isLongClickable && pointer != -1) longFired = performLongClick()
        }
    }
    private val repeatDelete = object : Runnable {
        override fun run() {
            if (pointer == -1 || canceled || !isShown) return
            // 引擎忙时跳过本拍，避免松手后积压一串退格。
            if (isEnabled && canRepeat()) {
                if (pressOrder?.beforeOtherAction() == false) return
                onFeedback?.invoke(); repeatAction?.invoke()
            }
            postDelayed(this, 85)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        actionLabel?.let { info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, it)) }
    }

    internal fun showSecondary(symbol: String, color: Int, keyGap: Int) {
        secondary = symbol
        secondaryColor = color
        val inset = (keyGap * density / 2).toInt()
        val metrics = small.fontMetrics
        val line = maxOf(11f * density, metrics.descent - metrics.ascent)
        secondaryBaseline = inset + 3f * density + (line - metrics.descent - metrics.ascent) / 2
        // 系统大字体占用更多副标行高，主字仍由 TextView 自动缩放。
        setPadding(paddingLeft, inset + kotlin.math.ceil(line).toInt(), paddingRight, inset)
    }

    override fun draw(canvas: Canvas) {
        val offset = (background as? KeycapDrawable)?.offsetY ?: 0f
        if (offset == 0f) { super.draw(canvas); return }
        val checkpoint = canvas.save()
        canvas.translate(0f, offset)
        super.draw(canvas)
        canvas.restoreToCount(checkpoint)
    }

    override fun onDraw(canvas: Canvas) {
        val checkpoint = canvas.save()
        super.onDraw(canvas)
        // TextView 会在绘制文字时裁剪到 padding 内；副标使用完整按键坐标。
        canvas.restoreToCount(checkpoint)
        faceIcon?.let { icon ->
            val size = minOf(icon.intrinsicWidth, width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
            if (size > 0) {
                val left = (width - size) / 2
                val top = (height - size) / 2
                icon.setBounds(left, top, left + size, top + size)
                icon.draw(canvas)
            }
        }
        if (secondary.isEmpty()) return
        small.color = secondaryColor
        canvas.drawText(secondary, width / 2f, secondaryBaseline, small)
    }

    fun showChoices(values: List<String>, select: (String) -> Unit) {
        popup?.dismiss()
        popup = PopupMenu(context, this).also { menu ->
            for (value in values) menu.menu.add(value).setOnMenuItemClickListener { select(value); true }
            menu.setOnDismissListener { popup = null }
            menu.show()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) { cancelInteraction(); return false }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelTouch()
                pointer = event.getPointerId(0); originX = event.x; originY = event.y
                if (isLetterKey) press = pressOrder?.down()
                canceled = false; longFired = false; swiped = false; isPressed = true
                onFeedback?.invoke()
                drawableHotspotChanged(event.x, event.y)
                if (press != null || repeatAction != null || isLongClickable) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> { canceled = true; cancelTouch() }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index < 0 || canceled) return true
                val x = event.getX(index); val y = event.getY(index)
                if (!longFired && onSwipe != null && originY - y >= maxOf(14 * density, height * .28f) && abs(x - originX) < width * .8f) {
                    swiped = true; isPressed = false; removeCallbacks(hold); press?.leave()
                } else if (!swiped && !withinTapBounds(x, y)) {
                    canceled = true; cancelTouch()
                }
            }
            MotionEvent.ACTION_UP -> {
                val index = event.findPointerIndex(pointer)
                val palmCanceled = android.os.Build.VERSION.SDK_INT >= 33 && event.flags and MotionEvent.FLAG_CANCELED != 0
                val valid = pointer != -1 && !canceled && !palmCanceled && index >= 0 &&
                    (swiped || withinTapBounds(event.getX(index), event.getY(index)))
                val swipe = swiped; val held = longFired
                val slot = press
                val x = originX; val y = originY
                stopTouch()
                if (valid && !swipe && !held) {
                    if (slot != null) slot.tap { performTouchClick(x, y) } else performTouchClick(x, y)
                } else {
                    slot?.leave()
                    if (valid && swipe && pressOrder?.beforeOtherAction() != false) onSwipe?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouch()
            else -> return super.onTouchEvent(event)
        }
        return true
    }
    // 容差只属于最初按下的键，不移动命中目标；移远后仍永久取消，避免拖动误选。
    private fun withinTapBounds(x: Float, y: Float): Boolean =
        x >= -touchSlop && x <= width + touchSlop && y >= -touchSlop && y <= height + touchSlop
    private fun stopTouch() {
        pointer = -1; press = null; isPressed = false
        removeCallbacks(hold); removeCallbacks(repeatDelete)
    }
    private fun cancelTouch() {
        val slot = press
        stopTouch()
        slot?.leave()
    }
    fun cancelInteraction() { cancelTouch(); popup?.dismiss(); popup = null }
    override fun onDetachedFromWindow() {
        // 整棵键盘拆除时子键先收到通知，留给根视图统一清空，避免中途提交等待的字母。
        stopTouch(); (background as? KeycapDrawable)?.jumpToCurrentState()
        popup?.dismiss(); popup = null
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus) cancelTouch()
        super.onWindowFocusChanged(hasWindowFocus)
    }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        if (!isVisible) cancelInteraction()
        super.onVisibilityAggregated(isVisible)
    }
    private fun performTouchClick(x: Float, y: Float) {
        tapOrigin = PointF(x, y)
        try { performClick() } finally { tapOrigin = null }
    }
    override fun performClick(): Boolean {
        if (!isEnabled) return false
        if ((!isLetterKey || tapOrigin == null) && pressOrder?.beforeOtherAction() == false) return false
        if (tapOrigin == null) onFeedback?.invoke()
        return super.performClick()
    }
    override fun performLongClick(): Boolean {
        if (pressOrder?.beforeOtherAction() == false) return false
        return super.performLongClick()
    }
}
