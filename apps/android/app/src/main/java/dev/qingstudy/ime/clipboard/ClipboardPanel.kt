//! 剪贴栏在键盘原高度内显示，按点选顺序组合多段文字。
package dev.qingstudy.ime

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch

internal class ClipboardPanel(context: Context, private val history: ClipboardHistory,
        private val paste: (String) -> Unit, private val edit: (List<Long>) -> Unit,
        private val close: () -> Unit) : LinearLayout(context) {
    private val palette = KeyboardPalette(context, KeyboardAppearance.read(context))
    private val store = ClipboardStore.get(context)
    private val selected = linkedMapOf<Long, String>()
    private var multiple = false
    private var saved = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(value: String) = TextView(context).apply {
        text = value; textSize = 14f; setTextColor(palette.ink); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(4), 0)
    }
    private fun control(value: String, click: () -> Unit) = Button(context).apply {
        text = value; contentDescription = value; textSize = 13f; isAllCaps = false
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; stateListAnimator = null
        setPadding(dp(7), dp(2), dp(7), dp(2)); setTextColor(palette.highlight); background = palette.surface(palette.function, true)
        setOnClickListener { click() }
    }
    init { orientation = VERTICAL; refresh() }
    fun back() {
        if (multiple) { multiple = false; selected.clear(); refresh() } else close()
    }
    fun refresh() {
        removeAllViews()
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(control("‹") { back() }.apply { contentDescription = "返回键盘或上一步" }, LayoutParams(dp(36), -1))
        header.addView(label(if (multiple) "按粘贴顺序点选" else "剪贴栏"), LayoutParams(0, -1, 1f))
        if (!saved) header.addView(control(if (multiple) "取消多选" else "多选") {
            multiple = !multiple; selected.clear(); refresh()
        }, LayoutParams(-2,-1))
        addView(header, LayoutParams(-1,dp(36)))
        val nav = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        if (!multiple) {
            for ((title, isSaved) in listOf("最近复制" to false, "快捷输入" to true)) nav.addView(control(title) {
                saved = isSaved; refresh()
            }.apply { isSelected = saved == isSaved; if (isSelected) background = palette.surface(palette.key) })
            nav.addView(Switch(context).apply {
                text = "记录历史"; contentDescription = "记录剪贴历史"; textSize = 12f; setTextColor(palette.ink)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL; isChecked = history.enabled
                setOnCheckedChangeListener { _, enabled -> history.enable(enabled); refresh() }
            }, LayoutParams(0,-1,1f))
            addView(nav, LayoutParams(-1,dp(40)))
        }
        val list = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply { addView(list) }, LayoutParams(-1,0,1f))
        fun row(title: String, identity: String, click: () -> Unit): LinearLayout {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; background = palette.surface(palette.key, true) }
            line.addView(control(title, click).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL; contentDescription = identity
                textSize = 14f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.ink); background = palette.surface(palette.key, true)
            }, LayoutParams(0,-1,1f))
            list.addView(line, LayoutParams(-1,dp(46)))
            return line
        }
        if (saved) {
            store.shortcuts().values.forEach { item ->
                val line = row(item.title + " · " + item.code + " · " + item.count + " 条", "粘贴快捷输入 " + item.title) {
                    store.body(item.code)?.let(paste)
                }
                line.addView(control("移除") { store.remove(item.code); refresh() }.apply { contentDescription = "移除简码 " + item.code })
            }
            if (list.childCount == 0) list.addView(label("从最近复制中选一条或多条，再设简码。"))
        } else {
            val recent = store.history()
            selected.keys.retainAll(recent.map { it.id }.toSet())
            for (entry in recent) {
                val index = selected.keys.indexOf(entry.id)
                val title = if (index >= 0) "〔" + (index + 1) + "〕 " + entry.text else entry.text
                val line = row(title, entry.text) {
                    if (!multiple) paste(entry.text)
                    else { if (selected.remove(entry.id) == null) selected[entry.id] = entry.text; refresh() }
                }
                if (!multiple) {
                    line.addView(control("设简码") { edit(listOf(entry.id)) }.apply { contentDescription = "为这条设简码" })
                    line.addView(control("移除") { store.remove(entry.id); refresh() }.apply { contentDescription = "移除这条历史" })
                }
            }
            if (recent.isEmpty()) list.addView(label(if (history.enabled) "接下来复制的文字会显示在这里。" else "开启记录后，在手机上复制文字即可在此找回。"))
        }
        if (multiple) {
            val bar = LinearLayout(context)
            bar.addView(control("粘贴所选") { paste(selected.values.joinToString("\n")) }.apply { isEnabled = selected.isNotEmpty() }, LayoutParams(0,-1,1f))
            bar.addView(control("设简码 · " + selected.size + " 条") { edit(selected.keys.toList()) }.apply { isEnabled = selected.isNotEmpty() }, LayoutParams(0,-1,1f))
            addView(bar, LayoutParams(-1,dp(40)))
        }
    }
}

