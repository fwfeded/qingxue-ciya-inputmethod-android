//! 已确认 V1：原键盘区域内滚动核对，底部动作固定，不主动夺取聊天输入框焦点。
package dev.qingstudy.ime

import android.content.Context
import android.view.Gravity
import android.widget.*

internal class SelectedTextPanel(context: Context, source: String, title: String = "整理选中内容", private val action: (String) -> Unit) : LinearLayout(context) {
    private val palette = KeyboardPalette(context, KeyboardAppearance.read(context))
    private val status = TextView(context)
    private val result = TextView(context)
    private val progress = ProgressBar(context)
    private lateinit var resultTitle: TextView
    private val adopt = Button(context)
    private val cancel = Button(context)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL; setPadding(dp(6), 0, dp(6), 0)
        setBackgroundColor(palette.background)
        addView(TextView(context).apply {
            text = title; textSize = 16f; setTextColor(palette.ink); gravity = Gravity.CENTER_VERTICAL
        }, LayoutParams(-1, dp(32)))
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        fun label(value: String, desc: String, primary: Boolean = false) = TextView(context).apply {
            text = value; contentDescription = desc; textSize = if (primary) 16f else 12f
            setTextColor(if (primary) palette.ink else palette.muted)
            setPadding(dp(10), dp(5), dp(10), dp(5)); content.addView(this)
        }
        label("所选原文", "选区原文标题")
        label(source, "选区整理原文", true).background = palette.surface(palette.key)
        status.apply { textSize = 12f; setTextColor(palette.muted); setPadding(dp(10), dp(6), dp(10), dp(6)); contentDescription = "选区整理状态" }
        val stateRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        progress.indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.highlight)
        stateRow.addView(progress, LayoutParams(dp(22), dp(22)))
        stateRow.addView(status, LayoutParams(0, -2, 1f)); content.addView(stateRow)
        resultTitle = label("整理结果 · 核对姓名、数字和条件关系", "选区结果标题")
        result.apply {
            textSize = 16f; setTextColor(palette.ink); setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "选区整理结果"; background = palette.surface(palette.key)
        }
        content.addView(result)
        addView(ScrollView(context).apply { isFillViewport = false; addView(content) }, LayoutParams(-1, 0, 1f))
        val footer = LinearLayout(context)
        listOf(cancel, adopt).forEach { button ->
            button.textSize = 14f; button.isAllCaps = false; button.minWidth = 0; button.minimumWidth = 0
            button.minHeight = 0; button.minimumHeight = 0; button.stateListAnimator = null
            button.setTextColor(palette.ink); button.background = palette.surface(palette.function)
            footer.addView(button, LayoutParams(0, -1, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        cancel.text = "取消整理"; cancel.setOnClickListener { action("cancel") }
        adopt.text = "采用结果"; adopt.isEnabled = false; adopt.setOnClickListener { action("adopt") }
        adopt.setTextColor(palette.onAccent); adopt.background = palette.surface(palette.accent)
        addView(footer, LayoutParams(-1, dp(48)))
        show("", "正在本机加载并整理…可随时取消", false, true)
    }
    fun show(text: String, message: String, accepted: Boolean, busy: Boolean, missing: Boolean = false) {
        result.text = text.ifEmpty { "原文保留在聊天框，整理不会自动发送或写入学习记录。" }
        status.text = message
        progress.visibility = if (busy) VISIBLE else GONE
        result.visibility = if (busy) GONE else VISIBLE
        resultTitle.visibility = if (busy) GONE else VISIBLE
        cancel.text = if (busy) "取消整理" else "保留原文"
        adopt.text = if (missing) "管理文字包" else "采用结果"
        adopt.visibility = if (busy) GONE else VISIBLE
        adopt.isEnabled = missing || accepted; adopt.alpha = if (adopt.isEnabled) 1f else .4f
        adopt.setOnClickListener { action(if (missing) "models" else "adopt") }
    }
}
