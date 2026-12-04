//! 释义词典的下载目录、本机词表、出版社授权入口及离线试查。
package dev.qingstudy.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.NumberFormat
import java.util.Locale

class ReferenceActivity : Activity() {
    private lateinit var ui: SettingsUi
    private lateinit var state: ReferencePageState
    private lateinit var tabs: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText
    private lateinit var results: LinearLayout
    private var tab = 0
    private val expanded = mutableSetOf<String>()
    private var replaceDialog: AlertDialog? = null
    private var documentResult: Pair<Int, Uri>? = null
    private val numbers = NumberFormat.getIntegerInstance(Locale.CHINA)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val retained = lastNonConfigurationInstance as? ReferencePageState
        state = retained ?: ReferencePageState(applicationContext).apply {
            word = savedInstanceState?.getString("word") ?: "灌溉"
            val uri = savedInstanceState?.getString("replaceUri")
            val name = savedInstanceState?.getString("replaceName")
            if (uri != null && name != null) replace = Uri.parse(uri) to name
        }
        tab = savedInstanceState?.getInt("tab") ?: 0
        savedInstanceState?.getStringArrayList("expanded")?.let { expanded.addAll(it) }
        savedInstanceState?.getString("documentUri")?.let { uri ->
            documentResult = savedInstanceState.getInt("documentRequest") to Uri.parse(uri)
        }
        ui = SettingsUi(this)
        ui.box.isFocusableInTouchMode = true
        ui.box.addView(copy("为候选词添加更多解释。下载后，断网也能查。", 14f))
        tabs = LinearLayout(this)
        ui.box.addView(tabs)
        status = copy("", 14f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        ui.box.addView(status)
        panel = column()
        ui.box.addView(panel)
        addLookup(savedInstanceState?.getString("draft") ?: state.word)
        ui.box.requestFocus()
        ui.show("释义词典") { finish() }
        state.onLibrary = ::showLibrary
        state.onLookup = ::showHits
        showHits()
        if (retained == null) state.load(savedInstanceState?.getString("status").orEmpty()) else showLibrary()
        val scrollY = savedInstanceState?.getInt("scroll") ?: 0
        ui.scroll.post { ui.scroll.scrollTo(0, scrollY) }
    }

    override fun onRetainNonConfigurationInstance(): Any = state

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        out.putInt("scroll", ui.scroll.scrollY)
        out.putString("word", state.word)
        out.putString("draft", query.text.toString())
        out.putString("status", if (state.busy) "请核对词典列表以确认上次操作结果。" else state.status)
        out.putStringArrayList("expanded", ArrayList(expanded))
        documentResult?.let { (request, uri) ->
            out.putInt("documentRequest", request)
            out.putString("documentUri", uri.toString())
        }
        state.replace?.let { (uri, name) ->
            out.putString("replaceUri", uri.toString())
            out.putString("replaceName", name)
        }
    }

    override fun onDestroy() {
        state.onLibrary = null
        state.onLookup = null
        replaceDialog?.dismiss()
        super.onDestroy()
    }

    private fun dp(value: Int) = ui.dp(value)
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun weighted() = LinearLayout.LayoutParams(0, -2, 1f)

    private fun copy(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(if (bold) ui.textColor else ui.secondaryColor)
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun action(title: String, primary: Boolean = false, click: () -> Unit) = Button(this).apply {
        text = title
        textSize = 14f
        isAllCaps = false
        setMinWidth(0)
        minimumWidth = 0
        minHeight = dp(48)
        stateListAnimator = null
        setPadding(dp(10), dp(4), dp(10), dp(4))
        setTextColor(if (primary) ui.palette.onAccent else ui.iconColor)
        background = RippleDrawable(ColorStateList.valueOf(ui.palette.pressed),
            ui.rounded(if (primary) ui.palette.accent else ui.cardColor, 10, if (primary) null else ui.edgeColor), null)
        setOnClickListener { click() }
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(ui.dividerColor) },
            LinearLayout.LayoutParams(-1, dp(1).coerceAtLeast(1)).apply { topMargin = dp(10); bottomMargin = dp(9) })
    }

    private fun actions(parent: LinearLayout, vararg views: Button) {
        val row = LinearLayout(this)
        views.forEachIndexed { index, view ->
            row.addView(view, weighted().apply { if (index > 0) marginStart = dp(6) })
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    private fun showLibrary() {
        tabs.removeAllViews()
        listOf("下载目录", "我的词典", "出版社词典").forEachIndexed { index, title ->
            val selected = tab == index
            val section = column()
            val button = action(title) { selectTab(index) }.apply {
                isSelected = selected
                setPadding(0, dp(4), 0, dp(4))
                setTextColor(if (selected) ui.iconColor else ui.secondaryColor)
                background = RippleDrawable(ColorStateList.valueOf(ui.palette.pressed), null, null)
            }
            section.addView(button, LinearLayout.LayoutParams(-1, -2))
            section.addView(View(this).apply { setBackgroundColor(if (selected) ui.iconColor else ui.dividerColor) },
                LinearLayout.LayoutParams(-1, dp(if (selected) 3 else 1).coerceAtLeast(1)))
            tabs.addView(section, weighted())
        }
        status.text = state.status
        status.visibility = if (state.status.isEmpty()) View.GONE else View.VISIBLE
        panel.removeAllViews()
        when (tab) {
            0 -> catalog()
            1 -> installed()
            2 -> publishers()
        }
        val pending = state.replace
        if (pending != null && replaceDialog?.isShowing != true && !isFinishing) {
            replaceDialog = AlertDialog.Builder(this).setTitle("替换同名词表？")
                .setMessage("用此次选择的文件替换「${pending.second}」的全部词条？")
                .setNegativeButton("取消") { _, _ -> state.replace = null }
                .setPositiveButton("替换") { _, _ ->
                    state.replace = null
                    state.importFile(pending.first, pending.second)
                }.setOnCancelListener { state.replace = null }.show()
        }
        dispatchDocument()
    }

    private fun selectTab(index: Int) {
        if (tab == index) return
        tab = index
        if (!state.busy) state.status = ""
        showLibrary()
        ui.scroll.scrollTo(0, 0)
    }

    private fun heading(parent: LinearLayout, id: String, title: String, meta: String, end: Button? = null) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(3)) }
        val spine = copy(ReferenceSource.books[id]?.spine ?: "词", 17f, true).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(ui.fieldColor, 5)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(spine, LinearLayout.LayoutParams(dp(30), dp(42)).apply { marginEnd = dp(9) })
        val body = column()
        body.addView(copy(title, 16f, true))
        body.addView(copy(meta, 12f))
        row.addView(body, weighted())
        end?.let { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }) }
        parent.addView(row)
    }

    private fun size(bytes: Long): String = if (bytes < 1048576L) String.format(Locale.CHINA, "%.1f KiB", bytes / 1024.0)
        else String.format(Locale.CHINA, "%.1f MiB", bytes / 1048576.0)

    private fun catalog() {
        if (state.packs.isEmpty() && !state.busy) panel.addView(copy("目录暂时无法读取，仍可导入本地词表。", 14f))
        val installed = state.books.associateBy { it.id }
        for (pack in state.packs) {
            val source = ReferenceSource.books[pack.id] ?: continue
            val saved = installed[pack.id]
            val current = saved?.sha256 == pack.sha256
            val title = if (current) "已安装" else if (saved == null) "下载" else "更新"
            val button = action(title, !current) { if (current) selectTab(1) else state.install(pack) }.apply {
                isEnabled = !state.busy
                contentDescription = "$title ${pack.name}"
            }
            heading(panel, pack.id, pack.name, "${source.direction} · ${numbers.format(pack.entries)} ${source.unit}", button)
            panel.addView(copy(source.description, 14f))
            panel.addView(action("${size(pack.bytes)} · 版本 ${pack.version.substringBefore('T')} · 来源与许可") {
                if (!expanded.add(pack.id)) expanded.remove(pack.id)
                showLibrary()
            }.apply { contentDescription = "${pack.name} 来源与许可" })
            if (expanded.contains(pack.id)) {
                panel.addView(copy("${source.attribution}。原始数据已转换为可离线查询的词头与释义。", 13f))
                val links = mutableListOf(action("官方数据") { openLink(source.website) }, action("许可声明") { showLicense(pack.name, source) })
                source.repository?.let { links.add(action("GitHub 项目") { openLink(it) }) }
                actions(panel, *links.toTypedArray())
            }
            divider(panel)
        }
        panel.addView(action("检查更新") { state.checkUpdates() }.apply { isEnabled = !state.busy })
    }

    private fun installed() {
        actions(panel,
            action("导入本地词表", true) {
                openDocument(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT)
            }.apply { isEnabled = !state.busy },
            action("保存 TSV 示例") {
                openDocument(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/tab-separated-values").putExtra(Intent.EXTRA_TITLE, "青学示例.tsv"), EXAMPLE)
            }.apply { isEnabled = !state.busy })
        panel.addView(copy("支持 UTF-8 TSV，每行依次填写词头、制表符和释义。文件最大 8 MiB。", 13f))
        if (state.books.isEmpty() && !state.busy) panel.addView(copy("尚未安装释义词典。可从下载目录添加，也可以导入自己的词表。", 14f))
        for (book in state.books) {
            val info = ReferenceSource.books[book.id]
            val source = if (book.local) "本地词表" else "版本 ${book.version.substringBefore('T')}"
            val enabled = if (book.enabled) "已启用" else "已停用"
            heading(panel, book.id, book.name,
                "$source · ${numbers.format(book.entries)} ${info?.unit ?: "条"} · ${size(book.bytes)} · $enabled")
            val toggle = if (book.enabled) "停用" else "启用"
            actions(panel,
                action(toggle) { state.toggle(book) }.apply { isEnabled = !state.busy; contentDescription = "$toggle ${book.name}" },
                action("移除") {
                    AlertDialog.Builder(this).setTitle("移除「${book.name}」？")
                        .setMessage(if (book.local) "将从本机移除这本词表，保留你导入时选择的文件。" else "将从本机移除这本词典。可从下载目录重新安装。")
                        .setNegativeButton("取消", null).setPositiveButton("移除") { _, _ -> state.remove(book) }.show()
                }.apply { isEnabled = !state.busy; contentDescription = "移除 ${book.name}" })
            divider(panel)
        }
    }

    private fun publishers() {
        panel.addView(copy("以下五个来源均待授权。可查看出版社的官方说明。", 14f))
        for ((name, detail, url) in ReferenceSource.publishers) {
            panel.addView(copy(name, 16f, true))
            panel.addView(copy(detail, 14f))
            panel.addView(action("官方授权说明 ↗") { openLink(url) }.apply { contentDescription = "$name 官方授权说明" })
            divider(panel)
        }
    }

    private fun addLookup(draft: String) {
        val area = column()
        divider(ui.box)
        ui.box.addView(area)
        area.addView(copy("词条试查", 19f, true))
        area.addView(copy("中文或英文词头", 13f))
        val field = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        query = EditText(this).apply {
            isSingleLine = true
            contentDescription = "中文或英文词头"
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textSize = 16f
            minHeight = dp(48)
            setTextColor(ui.textColor)
            background = ui.rounded(ui.fieldColor, 10, ui.edgeColor)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setText(draft)
            setSelection(length())
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) { submit(); true } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { state.lookup("") }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        field.addView(query, weighted().apply { marginEnd = dp(6) })
        field.addView(action("查词", true) { submit() })
        area.addView(field)
        val chips = LinearLayout(this)
        for (term in listOf("灌溉", "peristalsis", "irrigation", "read")) {
            chips.addView(action(term) { query.setText(term); query.setSelection(query.length()); submit() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(5) })
        }
        area.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        results = column().apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        area.addView(results)
    }

    private fun submit() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(query.windowToken, 0)
        state.lookup(query.text.toString())
    }

    private fun showHits() {
        results.removeAllViews()
        if (state.lookupStatus.isNotBlank()) results.addView(copy(state.lookupStatus, 14f))
        for ((_, hits) in state.hits.groupBy { it.bookId }) {
            results.addView(copy(state.word, 17f, true))
            results.addView(copy(hits.first().bookName, 13f))
            for (hit in hits) {
                if (hit.label.isNotEmpty()) results.addView(copy(hit.label, 13f, true))
                results.addView(copy(hit.senses.mapIndexed { index, sense -> "${index + 1}. $sense" }.joinToString("\n"), 15f).apply {
                    setTextColor(ui.textColor)
                    setTextIsSelectable(true)
                })
            }
            divider(results)
        }
        val next = state.nextOffset
        if (state.hits.isNotEmpty() && (state.offset > 0 || next != null)) {
            results.addView(copy("第 ${state.offset + 1}–${state.offset + state.hits.size} 条", 13f))
            actions(results, action("上一页") { state.lookup(state.word, (state.offset - ReferencePageState.PAGE_SIZE).coerceAtLeast(0)) }
                .apply { isEnabled = state.offset > 0 },
                action("下一页") { if (next != null) state.lookup(state.word, next) }.apply { isEnabled = next != null })
        }
    }

    private fun openLink(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: ActivityNotFoundException) {
            AlertDialog.Builder(this).setTitle("官方链接").setMessage(url).setPositiveButton("关闭", null).show()
        }
    }

    private fun showLicense(name: String, source: ReferenceSource) {
        Thread {
            val notice = runCatching {
                source.notices.joinToString("\n\n") { path -> assets.open("reference/$path").bufferedReader().use { it.readText() } }
            }.getOrElse { "许可声明无法读取：${it.localizedMessage}" }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) AlertDialog.Builder(this).setTitle("$name · 许可声明")
                    .setMessage(notice).setPositiveButton("关闭", null).show()
            }
        }.start()
    }

    private fun openDocument(intent: Intent, request: Int) {
        try { startActivityForResult(intent, request) }
        catch (_: ActivityNotFoundException) { state.status = "系统文件选择器暂时不可用。"; showLibrary() }
    }

    @Deprecated("系统文档选择器回调")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || requestCode !in listOf(IMPORT, EXAMPLE)) return
        val uri = data?.data ?: return
        documentResult = requestCode to uri
        dispatchDocument()
    }

    // 从文件选择器返回时进程可能刚被重建，先等初次目录读取完成。
    private fun dispatchDocument() {
        val (request, uri) = documentResult ?: return
        if (state.busy || state.replace != null) return
        documentResult = null
        when (request) {
            IMPORT -> state.importFile(uri)
            EXAMPLE -> state.saveExample(uri)
        }
    }

    private companion object {
        const val IMPORT = 1
        const val EXAMPLE = 2
    }
}
