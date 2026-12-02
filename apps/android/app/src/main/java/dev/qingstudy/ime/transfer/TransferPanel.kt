//! 互传 V1 剪贴板面板：原键区内查看、明确发送与粘贴，不自动覆盖聊天文字。
package dev.qingstudy.ime

import android.content.Context
import android.widget.*
import org.json.JSONArray

internal class TransferPanel(context: Context, items: JSONArray, source: String, sourceLabel: String, connected: Boolean,
                             action: (String, String) -> Unit) : LinearLayout(context) {
    private val palette = KeyboardPalette(context, KeyboardAppearance.read(context))
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL; setPadding(dp(6), 0, dp(6), 0); setBackgroundColor(palette.background)
        fun button(label: String, key: String, value: String = "", enabled: Boolean = true) = Button(context).apply {
            text = label; textSize = 13f; isAllCaps = false; isEnabled = enabled
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; stateListAnimator = null
            setTextColor(palette.highlight); background = palette.surface(palette.key)
            setOnClickListener { action(key, value) }
        }
        val header = LinearLayout(context)
        header.addView(button("‹ 返回键盘", "close"), LayoutParams(0, dp(44), 1f))
        header.addView(button("关联设备", "settings"), LayoutParams(0, dp(44), 1f))
        addView(header)
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        fun label(text: String, large: Boolean = false) = TextView(context).apply {
            this.text = text; textSize = if (large) 16f else 12f; setTextColor(if (large) palette.ink else palette.muted)
            setPadding(dp(10), dp(7), dp(10), dp(7)); content.addView(this)
        }
        if (!connected) label("互传尚未启用。可以查看已接收内容；点“关联设备”连接电脑。")
        content.addView(button("图片与文件", "files"), LayoutParams(-1, dp(44)))
        for (file in TransferFiles.records(context)) {
            label(file.getString("name"))
            if (file.optString("mime") in setOf("image/png", "image/jpeg", "image/webp")) content.addView(button("查看图片", "image", file.getString("id")), LayoutParams(-1, dp(44)))
            else content.addView(button("保存文件", "save", file.getString("id")), LayoutParams(-1, dp(44)))
        }
        if (items.length() == 0) label("暂无电脑内容。在电脑窗口点击“复制并同步”。")
        for (index in items.length() - 1 downTo 0) {
            val item = items.getJSONObject(index)
            label("来自我的电脑")
            label(item.getString("text"), true).apply { contentDescription = "电脑接收文字"; background = palette.surface(palette.key) }
            content.addView(button("粘贴到输入框", "paste", item.getString("text")), LayoutParams(-1, dp(44)))
        }
        label(sourceLabel)
        label(source.ifEmpty { "可以先选中文字，或读取手机剪贴板后核对发送。" }, true)
        content.addView(button("复制并传到电脑", "send", source, connected && source.isNotBlank() && source.codePointCount(0, source.length) <= 8192), LayoutParams(-1, dp(44)))
        content.addView(button("读取手机剪贴板", "clipboard"), LayoutParams(-1, dp(44)))
        content.addView(button("清空接收记录", "clear"), LayoutParams(-1, dp(44)))
        addView(ScrollView(context).apply { addView(content) }, LayoutParams(-1, 0, 1f))
    }
}
