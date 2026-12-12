// 原生设置页的标题、分类行与安全区；颜色跟随键盘外观。
package dev.qingstudy.ime

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class SettingsUi(private val activity: Activity) {
    var palette = KeyboardPalette(activity, KeyboardAppearance.read(activity))
        private set
    private var repaintHeader: (() -> Unit)? = null
    private val controlColors = mutableListOf<() -> Unit>()
    private lateinit var root: LinearLayout
    private var pendingScroll: Int? = null
    private val paper get() = palette.key
    private val mist get() = palette.themeId == "qing" || palette.themeId == "light"
    internal val pageColor get() = if (mist) 0xFFF7F8F4.toInt() else palette.background
    internal val cardColor get() = if (mist) Color.WHITE else palette.key
    internal val fieldColor get() = if (mist) 0xFFE8EDE5.toInt() else palette.function
    internal val edgeColor get() = if (mist) 0xFFE0E6DC.toInt() else palette.function
    internal val dividerColor get() = if (mist) 0xFFEDF0E9.toInt() else palette.function
    internal val textColor get() = if (mist) 0xFF223D32.toInt() else palette.ink
    internal val secondaryColor get() = if (mist) 0xFF5E6B61.toInt() else palette.muted
    internal val iconColor get() = if (mist) 0xFF50705E.toInt() else palette.highlight
    var fixedPreview: View? = null
    val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), dp(20)) }
    val scroll: ScrollView = object : ScrollView(activity) {
        private var lastTop: Int? = null

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // 只根据本次布局前的滚动位置补偿预览高度。没有改变高度的操作不留下旧坐标。
            val position = scrollY
            val previousTop = lastTop
            lastTop = t
            super.onLayout(changed, l, t, r, b)
            val target = pendingScroll
            pendingScroll = null
            if (target != null) {
                // 首帧就显示原位置，避免先显示列表顶部再异步滚动。
                scrollTo(0, target)
            } else if (fixedPreview != null && previousTop != null && previousTop != t) {
                scrollTo(0, position + t - previousTop)
            }
        }
    }.apply { isFillViewport = true; addView(box) }

    internal fun restoreScroll(position: Int) {
        pendingScroll = position
        scroll.requestLayout()
    }

    // 多行共享同一张卡片，按压、键盘焦点都只着色本行。
    internal fun rowFeedback() = StateListDrawable().apply {
        fun tint(alpha: Int) = ColorDrawable((palette.pressed and 0xFFFFFF) or (alpha shl 24))
        addState(intArrayOf(android.R.attr.state_pressed), tint(128))
        addState(intArrayOf(android.R.attr.state_focused), tint(104))
        addState(intArrayOf(android.R.attr.state_hovered), tint(72))
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }
    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    internal fun rounded(color: Int, radius: Int, border: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (border != null) setStroke(dp(1).coerceAtLeast(1), border)
    }
    internal fun brandImage(radius: Int) = ImageView(activity).apply {
        setImageResource(R.drawable.qingxue_brand)
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = rounded(cardColor, radius)
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    // 只有外观页会留在当前视图内换色；其他页面无需保留控件引用。
    internal fun bindColors(style: () -> Unit) {
        style()
        if (fixedPreview != null) controlColors.add(style)
    }

    internal fun clearControls() {
        controlColors.clear()
        box.minimumHeight = 0
        box.removeAllViews()
    }

    fun label(value: String, size: Float = 14f, muted: Boolean = true): TextView = TextView(activity).apply {
        text = value; textSize = size
        bindColors { setTextColor(if (muted) palette.muted else palette.ink) }
        setPadding(0, dp(10), 0, dp(12)); box.addView(this)
    }
    fun section(title: String) { label(title, 13f, false).setTextColor(palette.highlight) }
    fun button(title: String, primary: Boolean = false, click: () -> Unit): Button = Button(activity).apply {
        text = title; textSize = 15f; isAllCaps = false; minHeight = dp(48)
        stateListAnimator = null; elevation = 0f
        bindColors {
            setTextColor(if (primary) palette.onAccent else palette.highlight)
            background = palette.surface(if (primary) palette.accent else paper, true)
        }
        setOnClickListener { click() }; box.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    fun row(title: String, summary: String, icon: String = "", compact: Boolean = false, click: () -> Unit) {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(if (compact) 65 else 72); setPadding(0, dp(8), 0, dp(8))
            background = palette.surface(if (compact) palette.key else paper); isFocusable = true
            setOnClickListener { click() }
        }
        if (icon.isNotEmpty()) row.addView(TextView(activity).apply {
            text = icon; textSize = 18f; gravity = Gravity.CENTER; setTextColor(palette.onAccent)
            background = palette.surface(palette.accent); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(12) })
        val copy = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(TextView(activity).apply { text = title; textSize = if (compact) 14f else 17f; setTextColor(palette.ink) })
        copy.addView(TextView(activity).apply { text = summary; textSize = if (compact) 11f else 12f; setTextColor(palette.muted); setPadding(0, dp(4), 0, 0) })
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(activity).apply { text = "›"; textSize = 22f; setTextColor(palette.muted); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        box.addView(row, LinearLayout.LayoutParams(-1, -2))
        box.addView(View(activity).apply { setBackgroundColor(palette.function) }, LinearLayout.LayoutParams(-1, dp(1)))
    }
    fun toggle(title: String, summary: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit): Switch {
        val toggle = Switch(activity).apply {
            text = title; textSize = 16f; minHeight = dp(48); isChecked = checked; isEnabled = enabled
            setPadding(0, dp(8), 0, dp(8))
            bindColors {
                setTextColor(palette.ink)
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(palette.highlight, palette.muted))
            }
            setOnCheckedChangeListener { _, value -> change(value) }
        }
        box.addView(toggle, LinearLayout.LayoutParams(-1, -2))
        if (summary.isNotEmpty()) label(summary, 12f)
        return toggle
    }
    fun styleContents(view: View = box) {
        if (view is TextView) view.setTextColor(palette.ink)
        if (view is Button) {
            view.stateListAnimator = null; view.elevation = 0f
            view.textSize = 15f; view.isAllCaps = false; view.minHeight = dp(48)
            view.background = palette.surface(palette.accent, true)
            view.setTextColor(palette.onAccent)
        }
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) styleContents(view.getChildAt(index))
            view.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) { child?.let { styleContents(it) } }
                override fun onChildViewRemoved(parent: View?, child: View?) = Unit
            })
        }
    }
    fun show(title: String, back: (() -> Unit)? = null) {
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(58)
            setPadding(dp(14), dp(4), dp(18), dp(4))
        }
        val backButton = if (back == null) null else ImageButton(activity).apply {
            contentDescription = "返回上一级"
            setImageResource(R.drawable.settings_back)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { back() }
        }
        backButton?.let { header.addView(it, LinearLayout.LayoutParams(dp(48), dp(48))) }
        val heading = TextView(activity).apply {
            text = title; textSize = if (back == null) 23f else 22f
            setPadding(dp(8), 0, 0, 0); setTypeface(null, Typeface.BOLD)
        }
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        repaintHeader = {
            header.background = palette.panelSurface(14)
            heading.setTextColor(textColor)
            backButton?.apply {
                imageTintList = ColorStateList.valueOf(textColor)
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(palette.pressed), rounded(fieldColor, 24), null)
            }
        }
        repaintHeader?.invoke()
        if (back == null) header.addView(brandImage(9), LinearLayout.LayoutParams(dp(34), dp(34)))
        if (back != null && fixedPreview == null) {
            scroll.setPadding(dp(12), dp(4), dp(12), dp(12))
            box.setPadding(dp(12), dp(4), dp(12), dp(16))
            box.background = palette.panelSurface(17) ?: rounded(cardColor, 17, edgeColor)
        }
        present(header, if (back == null) paper else pageColor)
    }

    internal fun showSettingsHome() = present(null, pageColor)

    private fun present(header: View?, backgroundColor: Int) {
        root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        header?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        val fixed = fixedPreview
        if (fixed != null && activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            val body = LinearLayout(activity).apply { isBaselineAligned = false }
            body.addView(fixed, LinearLayout.LayoutParams(0, -1, .42f))
            body.addView(scroll, LinearLayout.LayoutParams(0, -1, .58f))
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            fixed?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            } else view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        colorWindow(backgroundColor)
        activity.setContentView(root)
    }

    internal fun recolorAppearance(appearance: KeyboardAppearance) {
        palette = KeyboardPalette(activity, appearance)
        repaintHeader?.invoke()
        controlColors.forEach { it() }
        colorWindow(pageColor)
    }

    private fun colorWindow(backgroundColor: Int) {
        root.setBackgroundColor(backgroundColor)
        activity.window.decorView.systemUiVisibility = if (palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        activity.window.statusBarColor = backgroundColor
        activity.window.navigationBarColor = backgroundColor
    }
}
