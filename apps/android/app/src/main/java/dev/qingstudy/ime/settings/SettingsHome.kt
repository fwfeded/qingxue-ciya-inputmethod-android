//! 设置首页的品牌标题、搜索与分类卡片；所有操作进入现有原生页面。
package dev.qingstudy.ime

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal class SettingsHome(private val activity: Activity, private val ui: SettingsUi, private val open: (String) -> Unit) {
    private fun dp(value: Int) = ui.dp(value)
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun text(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
    }
    private fun icon(resource: Int, color: Int) = ImageView(activity).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(color)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(initialQuery: String, catalog: SettingsCatalog, onQuery: (String) -> Unit) {
        ui.box.setPadding(dp(19), dp(12), dp(19), dp(24))
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(18))
        }
        ui.palette.panelSurface(14)?.let { header.background = it; header.setPadding(dp(12), dp(12), dp(12), dp(12)) }
        header.addView(ui.brandImage(16), LinearLayout.LayoutParams(dp(56), dp(56)))
        val heading = column()
        heading.addView(text(activity.getString(R.string.ime_name), 12f, ui.secondaryColor))
        heading.addView(text("设置", 27f, ui.textColor).apply {
            setTypeface(null, Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        ui.box.addView(header)

        val search = EditText(activity).apply {
            hint = "搜索设置"
            contentDescription = hint
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textSize = 16f
            minHeight = dp(48)
            setTextColor(ui.textColor)
            setHintTextColor(ui.secondaryColor)
            val magnifier = activity.getDrawable(R.drawable.settings_search)!!.mutate().apply {
                setTint(ui.secondaryColor)
                setBounds(0, 0, dp(21), dp(21))
            }
            setCompoundDrawablesRelative(magnifier, null, null, null)
            compoundDrawablePadding = dp(9)
            background = ui.rounded(ui.fieldColor, 14)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setText(initialQuery)
            setSelection(length())
        }
        ui.box.addView(search, LinearLayout.LayoutParams(-1, -2))
        val results = column()
        ui.box.addView(results)
        fun filter(value: String) {
            results.removeAllViews()
            for (group in catalog.groups) {
                val entries = group.results(value.trim())
                if (entries.isNotEmpty()) addGroup(results, group.title, entries)
            }
            if (results.childCount == 0) {
                results.addView(text("没有匹配的设置。试试“字体”“释义”或“模型”。", 14f, ui.secondaryColor).apply {
                    setPadding(0, dp(20), 0, 0)
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                })
            }
        }
        filter(initialQuery)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val value = s?.toString().orEmpty()
                onQuery(value)
                filter(value)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        val exit = ui.button("返回输入") { activity.finish() }
        (exit.layoutParams as LinearLayout.LayoutParams).topMargin = dp(18)
        ui.box.isFocusableInTouchMode = true
        ui.box.requestFocus()
        ui.showSettingsHome()
    }

    private fun addGroup(parent: LinearLayout, title: String, entries: List<SettingsCatalog.Entry>) {
        parent.addView(text(title, 12f, ui.iconColor).apply {
            setTypeface(null, Typeface.BOLD)
            letterSpacing = .06f
            setPadding(dp(3), dp(19), dp(3), dp(7))
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        val card = column().apply {
            background = ui.palette.panelSurface(17) ?: ui.rounded(ui.cardColor, 17, ui.edgeColor)
            clipToOutline = true
        }
        parent.addView(card)
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                val line = View(activity).apply { setBackgroundColor(ui.dividerColor) }
                card.addView(line, LinearLayout.LayoutParams(-1, dp(1).coerceAtLeast(1)).apply {
                    marginStart = dp(54)
                    marginEnd = dp(14)
                })
            }
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = RippleDrawable(ColorStateList.valueOf(ui.palette.pressed), null, null)
                isFocusable = true
                setOnClickListener { open(entry.route) }
            }
            row.addView(icon(entry.icon, ui.iconColor), LinearLayout.LayoutParams(dp(24), dp(24)))
            val copy = column()
            copy.addView(text(entry.title, 15f, ui.textColor).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            copy.addView(text(entry.summary, 12f, ui.secondaryColor).apply { setPadding(0, dp(2), 0, 0) })
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(12)
                marginEnd = dp(8)
            })
            row.addView(icon(R.drawable.settings_next, ui.secondaryColor), LinearLayout.LayoutParams(dp(16), dp(16)))
            card.addView(row)
        }
    }
}
