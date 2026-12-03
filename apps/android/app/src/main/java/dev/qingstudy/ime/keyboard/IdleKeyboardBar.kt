// R3 空闲工具与标点区；与组合文字、候选区等高替换。
package dev.qingstudy.ime

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class IdleKeyboardBar(context: Context, palette: KeyboardPalette, height: Int, action: (String, String) -> Unit) : LinearLayout(context) {
    private var voiceLabel: TextView? = null
    private var voiceButton: View? = null
    private var clipboardButton: View? = null
    fun allowClipboard(allowed: Boolean) { clipboardButton?.visibility = if (allowed) VISIBLE else GONE }
    private val punctuation = LinearLayout(context)
    private val quickRow = android.widget.FrameLayout(context)
    private val incoming = Button(context)
    fun voiceAvailability(available: Boolean, visible: Boolean) {
        voiceButton?.isEnabled = available
        voiceButton?.visibility = if (visible) VISIBLE else GONE
    }
    fun received(text: String) {
        incoming.text = "电脑：${text.replace('\n', ' ').take(40)} · 点击粘贴"
        incoming.visibility = if (text.isEmpty()) GONE else VISIBLE
        quickRow.visibility = if (text.isEmpty()) VISIBLE else GONE
    }
    fun voiceProvider(provider: String) {
        val label = when (provider) { "online" -> "电脑语音"; "offline" -> "离线语音"; else -> "手机语音" }
        voiceLabel?.let { if (it.text.toString() != label) {
            it.text = label
            if (android.os.Build.VERSION.SDK_INT >= 30) (it.parent as? android.view.View)?.stateDescription = label
        } }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL
        val tools = LinearLayout(context).apply { setPadding(dp(5), 0, dp(5), 0); isBaselineAligned = false }
        val entries = listOf(Triple(R.drawable.ic_keyboard_menu, "工具", "menu"), Triple(R.drawable.ic_keyboard_book, "释义", "details"),
            Triple(R.drawable.ic_keyboard_clipboard, "剪贴", "clipboard"),
            Triple(R.drawable.ic_keyboard_emoji, "表情", "emoji"), Triple(R.drawable.ic_keyboard_voice, "语音", "voice"),
            Triple(R.drawable.ic_keyboard_hide, "收起", "hide"))
        for ((icon, label, key) in entries) {
            tools.addView(LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER
                contentDescription = if (key == "hide") "收起键盘" else "工具 $key"
                tooltipText = if (key == "details") "候选释义" else label
                isFocusable = true; background = palette.surface(palette.background)
                if (key == "voice") { voiceButton = this; tag = "voice-entry" }
                if (key == "clipboard") clipboardButton = this
                addView(ImageView(context).apply {
                    setImageResource(icon); setColorFilter(palette.ink)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(dp(20), dp(20)))
                addView(TextView(context).apply {
                    text = label; textSize = 10f; gravity = Gravity.CENTER; setTextColor(palette.muted)
                    if (key == "voice") {
                        voiceLabel = this; maxLines = 1
                        setAutoSizeTextTypeUniformWithConfiguration(8, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    }
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(-1, -2).apply { topMargin = dp(2) })
                setOnClickListener { action(key, "") }
            }, LayoutParams(0, dp(height - 32), 1f))
        }
        addView(tools)
        incoming.apply {
            textSize = 13f; isAllCaps = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            contentDescription = "来自电脑，点击粘贴"; setPadding(dp(8), 0, dp(8), 0)
            minHeight = 0; minimumHeight = 0; stateListAnimator = null
            setTextColor(palette.highlight); background = palette.surface(palette.key)
            visibility = GONE; setOnClickListener { action("transfer-paste", "") }
        }
        addView(incoming, LayoutParams(-1, dp(32)))
        listOf("，" to ",", "。" to ".", "？" to "?", "！" to "!", "、" to "\\", "…" to "…", "：" to ":", "；" to ";").forEach { (label, value) ->
            punctuation.addView(Button(context).apply {
                text = label; textSize = 16f; typeface = android.graphics.Typeface.DEFAULT; contentDescription = "标点 $label"
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(0, 0, 0, 0); includeFontPadding = false; stateListAnimator = null
                setTextColor(palette.muted); background = palette.surface(palette.background)
                setOnClickListener { action("punctuate", value) }
            }, LayoutParams(0, dp(32), 1f))
        }
        quickRow.apply {
            addView(punctuation, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(View(context).apply {
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                setBackgroundColor(palette.function)
            }, android.widget.FrameLayout.LayoutParams(-1, dp(1).coerceAtLeast(1)).apply {
                leftMargin = dp(5); rightMargin = dp(5)
            })
        }
        addView(quickRow, LayoutParams(-1, dp(32)))
    }
}
