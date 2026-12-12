// R4 键盘：可调比例与安全区、常驻入口、副符号和连续退格。
package dev.qingstudy.ime

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.graphics.Rect
import org.json.JSONArray

class KeyboardView(context: Context, private val action: (String, String) -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val compact = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private var appearance = KeyboardAppearance.read(context)
    private var palette = KeyboardPalette(context, appearance)
    private var voiceSettings = VoiceSettings.read(context)
    private val feedback = KeyboardFeedback(context)
    private val letterPressOrder = LetterPressOrder()
    private val references = CandidateReferences(context)
    private var usableWidth = resources.configuration.screenWidthDp
    private val rowHeight: Int get() = appearance.resolvedRowHeight(usableWidth, compact)
    private val keyAreaHeight: Int get() = if (phoneticMode) (rowHeight * 4 / 5).coerceAtLeast(if (compact) 27 else 36) * 5
        else rowHeight * 4 + if (appearance.numberRow && !compact) 30 else 0
    private var safeInsets = Rect()
    private var voicePanel: VoicePanelView? = null
    private var textReview: View? = null
    private var transferPanel: View? = null
    private var receivedText = ""
    internal fun transferNotice(text: String) { receivedText = text; idleBar?.received(text) }
    internal var clipboardLabel: (String) -> String? = { null }
    private var clipboardPermitted = false
    internal fun allowClipboard(allowed: Boolean) {
        clipboardPermitted = allowed
        idleBar?.allowClipboard(allowed)
        selectionBar?.findViewWithTag<View>("clipboard")?.visibility = if (allowed) VISIBLE else GONE
    }
    internal fun showUtilityPanel(view: View) {
        closeOverlays(); hideUtilityPanel(); transferPanel = view
        addView(view, LayoutParams(-1, dp(32 + appearance.candidateHeight(context) + keyAreaHeight)))
        keys.visibility = GONE; updateTop()
    }
    internal fun hideUtilityPanel() {
        if (transferPanel == null) return
        transferPanel?.let { removeView(it) }; transferPanel = null
        keys.visibility = VISIBLE; updateTop()
    }
    private var selectionBar: LinearLayout? = null
    private var selectionState = false to false
    internal fun showTextReview(view: View) {
        closeOverlays(); hideTextReview(); textReview = view
        addView(view, LayoutParams(-1, dp(32 + appearance.candidateHeight(context) + keyAreaHeight)))
        keys.visibility = GONE; updateTop()
    }
    internal fun hideTextReview() {
        if (textReview == null) return
        textReview?.let { removeView(it) }; textReview = null
        keys.visibility = VISIBLE; updateTop()
    }
    internal fun selectionActions(selected: Boolean, undo: Boolean) {
        if (selectionState == (selected to undo) && selectionBar != null) { updateTop(); return }
        selectionState = selected to undo
        selectionBar?.let { removeView(it) }
        selectionBar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_keyboard_hide, "收起键盘", "收起键盘") { action("hide", "") }, LayoutParams(dp(40), -1))
            addView(toolButton(if (undo) "撤回本次整理" else "整理选中内容", "selected-text") {
                action(if (undo) "text-undo" else "text-organize", "")
            }.apply {
                contentDescription = if (undo) "撤回本次整理" else "整理选中内容"; textSize = 16f
            }, LayoutParams(0, -1, 1f))
            addView(iconButton(R.drawable.ic_keyboard_settings, "工具 settings", "全部设置") { action("settings", "") }, LayoutParams(dp(40), -1))
            addView(toolButton("⇄", "transfer") { action("transfer", "") }, LayoutParams(dp(40), -1))
            addView(toolButton("剪贴", "clipboard") { action("clipboard", "") }.apply {
                tag = "clipboard"; visibility = if (clipboardPermitted) VISIBLE else GONE
            }, LayoutParams(dp(48), -1))
        }
        addView(selectionBar, indexOfChild(keys).coerceAtLeast(0), LayoutParams(-1, dp(32 + appearance.candidateHeight(context))))
        updateTop()
    }
    private var holdingVoice = false
    val voiceHoldActive: Boolean get() = holdingVoice
    private var voiceHover = "finish"
    private var enterLabel = "换行"

    fun editor(info: android.view.inputmethod.EditorInfo?) {
        cancelGestures()
        val label = EditorAction.label(info)
        if (label != enterLabel) { enterLabel = label; buildKeys() }
    }

    fun showVoice(held: Boolean, label: String, source: String = "语音输入") {
        feedback.recording = true
        if (voicePanel == null) {
            voicePanel = VoicePanelView(context) { key, argument -> action("voice-$key", argument) }
            voicePanel?.zoneFeedback = { view -> feedback.press(view, sound = false) }
            voicePanel?.let { feedback.bind(it) }
            addView(voicePanel, LayoutParams(-1, dp(32 + appearance.candidateHeight(context) + keyAreaHeight)))
        }
        holdingVoice = held
        voicePanel?.mode(held, label, source)
        keys.visibility = GONE; toolbarSlot.visibility = GONE; candidateStrip.visibility = GONE; idleBar?.visibility = GONE
    }
    fun updateVoice(text: String, message: String, running: Boolean, processing: Boolean) { voicePanel?.update(text, message, running, processing) }
    fun voiceRecovery() { voicePanel?.recovery() }
    fun voiceLevel(level: Float, pitch: Float = Float.NaN) { voicePanel?.level(level, pitch) }
    fun voiceCandidates(items: List<Pair<String, String>>) { voicePanel?.candidates(items) }
    fun hideVoice(preservePendingHold: Boolean = false) {
        feedback.recording = false
        if (voicePanel != null) voiceSettings = VoiceSettings.read(context)
        holdingVoice = preservePendingHold
        setBackgroundColor(palette.background)
        voicePanel?.let { removeView(it) }; voicePanel = null
        keys.visibility = VISIBLE; updateTop()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) letterPressOrder.clear()
        if (holdingVoice) {
            val panel = voicePanel
            if (panel == null) {
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) holdingVoice = false
                return true
            }
            voiceHover = panel.hover(event.x - panel.left, event.y - panel.top)
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> { holdingVoice = false; action("voice-$voiceHover", "") }
                MotionEvent.ACTION_CANCEL -> { holdingVoice = false; action("voice-interrupt", "") }
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }
    private var idleBar: IdleKeyboardBar? = null
    private var expanded = false
    private var toolsOpen = false
    private data class GlossPanel(val candidateIndex: Int?)
    private var glossPanel: GlossPanel? = null
    private var blockedUndo: String? = null
    private var englishButton: Button? = null
    private val expand = iconButton(R.drawable.ic_keyboard_expand, "展开候选", "展开候选", ::toggleExpanded)
    private val book: ImageButton = iconButton(R.drawable.ic_keyboard_book, "工具 details", "候选释义") { openBook() }
    private val candidateStrip = LinearLayout(context)
    private val status = TextView(context)
    private val modeLabel = Button(context)
    private val candidates = LinearLayout(context)
    private val scroll = HorizontalScrollView(context)
    private val keys = LinearLayout(context)
    private var pending = false
    private var current: Frame? = null
    private var numbers = false
    private var direct = false
    private val phoneticMode: Boolean get() = current?.scheme == "大千注音" && current?.english == false && !direct
    private val zhuyinLayout: Boolean get() = phoneticMode && !numbers && !panelMode
    private var available = false
    private var shifted = false
    private var page = 0
    private var panelMode = false
    private val toolbar = LinearLayout(context).apply { isBaselineAligned = false }
    private val toolbarSlot = FrameLayout(context)
    private val swipeHint = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = 15f
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        visibility = GONE
    }
    private var visibleIndexes = emptyList<Int>()
    private var refreshReferenceViews = false
    private val reportVisible = Runnable {
        val rect = Rect()
        val indexes = candidateViews(if (expanded) keys else candidates).filter { it.isShown && it.getLocalVisibleRect(rect) }
            .mapNotNull { it.tag as? Int }.distinct()
        if ((indexes != visibleIndexes || refreshReferenceViews) && !pending && !panelMode) {
            if (indexes != visibleIndexes) {
                visibleIndexes = indexes
                action("displayed", JSONArray(indexes).toString())
            }
            refreshReferenceViews = false
            current?.let { supplementCandidates(it, indexes) }
        }
    }
    fun candidateIndex(digit: Int): Int? = current?.let { frame ->
        (page * 9 + digit - 1).takeIf { it in frame.candidates.indices }
    }
    fun turnPage(delta: Int) {
        val frame = current ?: return
        page = (page + delta).coerceIn(0, ((frame.candidates.size - 1) / 9).coerceAtLeast(0))
        showCandidates(frame)
    }

    init {
        orientation = VERTICAL
        applySafePadding()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnApplyWindowInsetsListener { view, insets ->
            safeInsets = KeyboardInsets.resolve(insets, view.rootWindowInsets)
            applySafePadding()
            insets
        }
        setBackgroundColor(palette.background)
        status.setTextColor(palette.muted)
        status.textSize = 12f
        status.isSingleLine = true
        status.ellipsize = android.text.TextUtils.TruncateAt.START
        status.gravity = Gravity.CENTER_VERTICAL
        status.setPadding(dp(6), 0, dp(6), 0)
        toolbar.addView(iconButton(R.drawable.ic_keyboard_menu, "工具 menu", "常用工具") { dispatch("menu", "") }, LayoutParams(dp(36), -1))
        val composition = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        modeLabel.apply {
            textSize = 11f; isAllCaps = false; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0); stateListAnimator = null; includeFontPadding = false
            setTextColor(palette.highlight); background = palette.toolSurface()
            setOnClickListener { if (available && !pending && !direct) action("english", "") }
        }
        composition.addView(modeLabel, LayoutParams(dp(62), dp(28)))
        composition.addView(status, LayoutParams(0, -1, 1f))
        toolbar.addView(composition, LayoutParams(0, -1, 1f))
        toolbar.addView(book, LayoutParams(dp(36), -1))
        toolbar.addView(iconButton(R.drawable.ic_keyboard_hide, "收起键盘", "收起键盘") { action("hide", "") }, LayoutParams(dp(36), -1))
        toolbarSlot.addView(toolbar)
        toolbarSlot.addView(swipeHint)
        addView(toolbarSlot, LayoutParams(-1, dp(32)))
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(candidates)
        scroll.setOnScrollChangeListener { _: View, _: Int, _: Int, _: Int, _: Int ->
            removeCallbacks(reportVisible); postDelayed(reportVisible, 80)
        }
        candidateStrip.addView(scroll, LayoutParams(0, -1, 1f))
        candidateStrip.addView(expand, LayoutParams(dp(32), -1))
        addView(candidateStrip, LayoutParams(-1, dp(appearance.candidateHeight(context))))
        buildIdleBar()
        keys.orientation = VERTICAL
        addView(keys)
        buildKeys()
        status("正在加载本地词库…", false)
        feedback.bind(toolbar); feedback.bind(expand)
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthDp = ((MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight + dp(10)) / density).toInt()
        if (widthDp > 0 && widthDp != usableWidth) {
            val oldHeight = rowHeight
            usableWidth = widthDp
            // 横屏导航栏 inset 会分帧到达；行高不变时只改缩进，保留正在点击的按键。
            if (rowHeight != oldHeight) buildKeys()
            else for (index in 0 until keys.childCount) {
                keys.getChildAt(index).takeIf { it.tag == "middle-row" }?.setPadding(dp(usableWidth / 20), 0, dp(usableWidth / 20), 0)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
    private fun dispatch(key: String, value: String = "") {
        when (key) {
            "menu" -> { toolsOpen = !toolsOpen; glossPanel = null; expanded = false; buildKeys(); updateExpand() }
            "details" -> openBook()
            "numbers" -> action("layout", "number")
            "panel-close" -> action("layout", "letters")
            "symbols", "emoji" -> action("panel-open", if (key == "symbols") "符号" else "表情")
            else -> action(key, value)
        }
    }
    private fun buildIdleBar() {
        idleBar?.let { removeView(it) }
        idleBar = IdleKeyboardBar(context, palette, 32 + appearance.candidateHeight(context), ::dispatch)
        idleBar?.allowClipboard(clipboardPermitted)
        feedback.bind(idleBar!!)
        addView(idleBar, 2, LayoutParams(-1, dp(32 + appearance.candidateHeight(context))))
        updateTop()
    }
    private fun updateTop() {
        book.isEnabled = available && !pending
        idleBar?.voiceProvider(voiceSettings.optString("provider", "system"))
        idleBar?.voiceAvailability(available, !direct && voiceSettings.optBoolean("entry", true))
        val selection = !direct && available && current?.input.isNullOrEmpty() && (selectionState.first || selectionState.second)
        idleBar?.received(if (!direct) receivedText else "")
        selectionBar?.visibility = if (selection && voicePanel == null && textReview == null && transferPanel == null) VISIBLE else GONE
        if (voicePanel != null || textReview != null || transferPanel != null || selection) { idleBar?.visibility = GONE; toolbarSlot.visibility = GONE; candidateStrip.visibility = GONE; return }
        val idle = available && current?.input.isNullOrEmpty() && current?.continuation != true
        idleBar?.visibility = if (idle) VISIBLE else GONE
        idleBar?.contentDescription = status.contentDescription
        toolbarSlot.visibility = if (idle) GONE else VISIBLE
        candidateStrip.visibility = if (idle) GONE else VISIBLE
    }
    fun setNumberLayout(value: Boolean) {
        if (numbers == value) return
        numbers = value
        buildKeys()
        current?.let { render(it) } ?: status(status.text.toString(), available)
    }
    fun setDirectLayout(value: Boolean) {
        if (direct == value) return
        direct = value
        buildKeys()
        updateTop()
    }
    private fun buildKeys() {
        try {
        cancelGestures()
        englishButton = null
        keys.removeAllViews()
        // 每行 dp 分别取整会差 1–4px；固定总预算，切换面板时不跳动。
        keys.layoutParams = keys.layoutParams.apply { height = dp(keyAreaHeight) }
        blockedUndo?.let { word ->
            val content = overlay("候选管理")
            content.addView(TextView(context).apply {
                text = "不再推荐「$word」\n可在个人学习中随时恢复。"
                textSize = 16f; setTextColor(palette.ink); setPadding(0, dp(8), 0, dp(8))
            })
            content.addView(toolButton("撤销屏蔽", "unblock") {
                if (!pending) action("unblock", word)
            }, LayoutParams(-1, dp(48)))
            return
        }
        glossPanel?.let { buildDetails(it.candidateIndex); return }
        if (toolsOpen) { buildTools(); return }
        if (panelMode) { buildPanel(); return }
        if (expanded) { buildExpanded(); return }
        if (appearance.numberRow && !compact && !zhuyinLayout && !numbers) row("1234567890".map { it.toString() to "auxiliary" }, heightOverride = 30)
        if (numbers) {
            keys.addView(NumericKeyboard(context, dp(keyAreaHeight)) { label, key, height ->
                keyButton(label, key, (height / density).toInt())
            }, LayoutParams(-1, dp(keyAreaHeight)))
        } else if (zhuyinLayout) {
            for (letters in listOf("1234567890-", "qwertyuiop", "asdfghjkl;", "zxcvbnm,./")) {
                row(letters.map { (current?.phoneticKeys?.get(it.toString()) ?: it.toString()) to "phonetic:$it" })
            }
            row(listOf((if (current?.english == true) "英" else "中") to "english", "123" to "layout", "，" to "，", "空格" to "space", "。" to "。", "⌫" to "delete", "回车" to "enter"))
        } else {
            row("qwertyuiop".map { it.toString() to "letter" })
            row("asdfghjkl".map { it.toString() to "letter" }, true)
            row(listOf((if (shifted) "⇪" else "⇧") to "shift") + "zxcvbnm".map { it.toString() to "letter" } + ("⌫" to "delete"))
            val left = if (appearance.splitBottom) listOf("符号" to "symbols", "123" to "layout") else listOf("?123" to "symbols", "☺" to "emoji")
            row(left + listOf("，" to "，", "空格" to "space", (if (current?.english == true) "英" else "中") to "english", "回车" to "enter"))
        }
        } finally { feedback.bind(keys) }
    }
    private fun dp(value: Int) = (value * density).toInt()
    private fun row(labels: List<Pair<String, String>>, stagger: Boolean = false, heightOverride: Int? = null) {
        // 不同字号的功能键按整格对齐，避免基线对齐把窄键挤出末行。
        val row = LinearLayout(context).apply { isBaselineAligned = false }
        val height = heightOverride ?: if (zhuyinLayout) (rowHeight * 4 / 5).coerceAtLeast(if (compact) 27 else 36) else rowHeight
        if (stagger) { row.tag = "middle-row"; row.setPadding(dp(usableWidth / 20), 0, dp(usableWidth / 20), 0) }
        for ((label, key) in labels) {
            val weight = when (key) { "space" -> 3.4f; "enter" -> 1.7f; "symbols" -> 1.12f; "emoji" -> .86f; "，" -> .8f; "english" -> 1.1f; "shift", "delete" -> 1.42f; else -> 1f }
            row.addView(keyButton(label, key, height), LayoutParams(0, dp(height), weight))
        }
        keys.addView(row, LayoutParams(-1, dp(height)))
    }
    private fun keyButton(label: String, key: String, height: Int): KeyboardKey =
            KeyboardKey(context).apply {
                pressOrder = letterPressOrder
                isLetterKey = key == "letter"
                feedbackKind = when (key) { "delete", "space", "enter" -> key; else -> "letter" }
                text = when (key) { "enter" -> enterLabel; "letter" -> label.uppercase(); "emoji" -> "☺︎"; "shift", "delete" -> ""; else -> label }
                val icon = when (key) {
                    "shift" -> if (shifted) R.drawable.ic_keyboard_shift_on else R.drawable.ic_keyboard_shift
                    "delete" -> R.drawable.ic_keyboard_delete
                    else -> 0
                }
                if (icon != 0) {
                    faceIcon = context.getDrawable(icon)?.mutate()?.apply { setTint(palette.ink) }
                    actionLabel = if (key == "delete") "退格" else if (shifted) "关闭大写" else "大写"
                }
                typeface = android.graphics.Typeface.DEFAULT
                if (label.singleOrNull()?.isDigit() == true) fontFeatureSettings = "tnum"
                stateListAnimator = null; elevation = 0f
                val font = if (key == "auxiliary") 16 else if (key in listOf("enter", "english", "symbols", "space", "layout")) 15 else if (key == "，") 22 else if (label.length > 1 && !key.startsWith("phonetic:")) 14 else appearance.keySize
                setAutoSizeTextTypeUniformWithConfiguration(10, font, 1, TypedValue.COMPLEX_UNIT_SP)
                includeFontPadding = false
                isSingleLine = true
                setHorizontallyScrolling(false)
                gravity = Gravity.CENTER
                minHeight = 0; minimumHeight = 0
                setTextColor(if (key == "enter") palette.onAccent else palette.ink)
                background = palette.keycap(when {
                    key == "enter" -> palette.accent
                    key in listOf("shift", "delete", "switch", "layout", "symbols", "emoji") -> palette.function
                    key == "english" && palette.material != null -> palette.function
                    else -> palette.key
                }, space = key == "space")
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(appearance.keyGap / 2 + 1), 0, dp(appearance.keyGap / 2 + 1), 0)
                contentDescription = if (key == "english") "工具 english" else "按键 $label"
                if (key == "letter") tag = label.single()
                if (key == "english") englishButton = this
                setOnClickListener {
                    if (key == "shift") { shifted = !shifted; buildKeys(); return@setOnClickListener }
                    if (key.startsWith("phonetic:")) { action("phonetic", key.substringAfter(':')); return@setOnClickListener }
                    if (key == "letter" && !shifted && !direct && current?.scheme == "全拼" && current?.english == false) {
                        neighborAtDown(keys)?.let { neighbor ->
                            dispatch("touch-letter", label + neighbor)
                            return@setOnClickListener
                        }
                    }
                    dispatch(if (key == "auxiliary") "punctuate" else key, when (key) {
                        "letter" -> if (shifted) label.uppercase() else label
                        "literal", "auxiliary" -> label
                        "layout" -> if (numbers) "letters" else "number"
                        else -> ""
                    })
                }
                if (key == "delete") { repeatAction = { action("delete", "") }; canRepeat = { !pending && available } }
                if (key == "space" && !direct) {
                    val showVoiceHint = !numbers && !compact && height >= 44
                    // 交给同一文本布局排两行，随系统字体和自动字号缩放，避免叠画副标。
                    if (showVoiceHint) {
                        isSingleLine = false; maxLines = 2
                        text = android.text.SpannableString("长按说话\n$label").apply {
                            setSpan(android.text.style.RelativeSizeSpan(.6f), 0, 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            setSpan(android.text.style.ForegroundColorSpan(palette.muted), 0, 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                    setOnLongClickListener { if (available) { holdingVoice = true; action("voicehold", ""); true } else false }
                }
                if (key == "letter" && appearance.auxiliary) {
                    // 横屏行高较矮，保留手势但不挤压主字母。
                    if (!compact) showSecondary(KeySymbols.primary(label).orEmpty(), palette.muted, appearance.keyGap)
                    if (appearance.swipeSymbols) onSwipe = { dispatch("punctuate", KeySymbols.primary(label).orEmpty()) }
                }
                if (key == "letter" && appearance.longPressSymbols) setOnLongClickListener {
                    showChoices(KeySymbols.choices(label, appearance.auxiliary)) { dispatch("punctuate", it) }; true
                }
                if (key == "，") setOnLongClickListener {
                    android.widget.PopupMenu(context, this).apply {
                        for ((title, value) in listOf("。" to ".", "？" to "?", "！" to "!", "、" to "\\", "：" to ":", "；" to ";")) {
                            menu.add(title).setOnMenuItemClickListener { dispatch("punctuate", value); true }
                        }
                        show()
                    }; true
                }
            }
    fun status(message: String, enabled: Boolean) {
        if (!enabled) cancelGestures()
        available = enabled
        status.text = if (message.endsWith("本地运行")) context.getString(R.string.brand_short) else message
        status.contentDescription = message
        updateTop()
        descendants(keys).filterIsInstance<Button>().forEach {
            it.isEnabled = enabled || it.contentDescription == "按键 切换"
        }
    }
    fun setPending(value: Boolean) {
        pending = value
        modeLabel.isEnabled = !value && !direct && available
        for (i in 0 until candidates.childCount) (candidates.getChildAt(i) as? Button)?.isEnabled = !value
        candidateViews(this).forEach { if (value) it.swipe?.cancel(); it.isEnabled = !value }
        expand.isEnabled = !value && !panelMode && current?.candidates?.isNotEmpty() == true
        book.isEnabled = available && !value
        if (glossPanel != null) descendants(keys).filterIsInstance<Button>().forEach { it.isEnabled = !value }
        if (panelMode) descendants(keys).filterIsInstance<Button>().forEach { it.isEnabled = !value && available }
        if (!value) { removeCallbacks(reportVisible); postDelayed(reportVisible, 80) }
    }
    fun render(frame: Frame) {
        val changed = current?.input != frame.input || current?.candidates != frame.candidates || current?.panel != frame.panel
        // 普通拼音中英切换共用字母键，不销毁正在接受快速点击的按键。
        val schemeChanged = current?.scheme != frame.scheme ||
            (frame.scheme == "大千注音" && current?.english != frame.english)
        current = frame
        englishButton?.text = if (frame.english) "英" else "中"
        modeLabel.text = if (frame.english) "英 · 英文" else "中 · ${frame.scheme}"
        modeLabel.contentDescription = "输入模式 ${modeLabel.text}"
        modeLabel.isEnabled = !pending && !direct
        if (schemeChanged) buildKeys()
        if (changed) { page = 0; if (expanded || glossPanel != null || toolsOpen || blockedUndo != null) { expanded = false; toolsOpen = false; glossPanel = null; blockedUndo = null; buildKeys() } }
        status(when {
            frame.panel.isNotEmpty() -> frame.panel
            frame.input.isNotEmpty() -> frame.marked
            frame.continuation -> "续词 · 本机学习"
            numbers -> "数字 · 本地输入"
            frame.english -> "英文 · 补全与纠错"
            else -> "${frame.scheme} · 英文释义 · 本地运行"
        }, true)
        val panelChanged = panelMode != frame.panel.isNotEmpty()
        panelMode = frame.panel.isNotEmpty()
        // 同一分类连续选词、空格或退格不重建面板，保留用户滚动到的位置。
        if (panelChanged || (panelMode && changed)) buildKeys()
        showCandidates(frame)
    }
    private fun showCandidates(frame: Frame) {
        candidates.removeAllViews()
        visibleIndexes = emptyList()
        if (!panelMode) frame.candidates.drop(page * 9).take(9).forEachIndexed { offset, candidate ->
            val index = page * 9 + offset
            candidates.addView(CandidateView(context, frame.displays.getOrElse(index) { candidate.first }, candidate.second, compact,
                frame.fresh.getOrElse(index) { false }, appearance, index == page * 9, frame.missingGloss(index)).apply {
                tag = index
                isEnabled = !pending
                fun active() = !pending && current === frame && isShown && isAttachedToWindow
                setOnClickListener { if (active()) action("select", index.toString()) }
                setOnLongClickListener { if (active()) action("details", index.toString()); true }
                val translation = frame.senses.getOrNull(index)?.firstOrNull()?.takeIf { it.isNotBlank() }
                swipe = CandidateSwipe(this, translation, ::showSwipeHint) {
                    if (active() && translation != null) action("translate", "$index:0")
                }
            })
        }
        if (!direct && !panelMode && !frame.expression && !frame.english && page == 0 && frame.input.isNotEmpty()) {
            clipboardLabel(frame.input)?.let { label ->
                val chip = toolButton(label, "clipboard-code") {
                    if (!pending && current === frame) action("clipboard-code", frame.input)
                }.apply {
                    contentDescription = label; textSize = 14f; maxWidth = dp(175); maxLines = 2
                    setPadding(dp(8),0,dp(8),0); background = palette.surface(palette.function, true)
                    isEnabled = !pending
                }
                candidates.addView(chip, minOf(1, candidates.childCount), LayoutParams(-2,-1))
            }
        }
        if (!direct && !panelMode && frame.english && frame.input.isNotEmpty() && frame.candidates.isEmpty()) {
            candidates.addView(Button(context).apply {
                text = "切回中文，保留拼音  →"; contentDescription = "切回中文，保留拼音"
                textSize = 14f; isAllCaps = false; minHeight = 0; minimumHeight = 0
                setTextColor(palette.highlight); background = palette.surface(palette.key)
                stateListAnimator = null; isEnabled = !pending
                setOnClickListener { if (!pending) action("english", "") }
            }, LayoutParams(-2, -1))
        }
        scroll.scrollTo(0, 0)
        feedback.bind(candidates)
        updateExpand()
        if (expanded) buildExpanded()
        removeCallbacks(reportVisible); postDelayed(reportVisible, 80)
    }
    private fun showSwipeHint(message: String?, translation: String?) {
        toolbar.visibility = if (message == null) VISIBLE else INVISIBLE
        swipeHint.visibility = if (message == null) GONE else VISIBLE
        swipeHint.setTextColor(palette.highlight)
        swipeHint.text = if (message != null && translation != null) android.text.SpannableString(message).apply {
            val start = message.indexOf('「') + 1
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, start + translation.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else message
    }
    fun reloadAppearance() {
        references.invalidate()
        feedback.settings = FeedbackSettings.read(context)
        voiceSettings = VoiceSettings.read(context)
        val next = KeyboardAppearance.read(context)
        if (next == appearance && KeyboardPalette(context, next).themeId == palette.themeId) { updateTop(); return }
        appearance = next
        applySafePadding()
        palette = KeyboardPalette(context, appearance)
        selectionBar?.let { removeView(it) }; selectionBar = null
        selectionActions(selectionState.first, selectionState.second)
        setBackgroundColor(palette.background)
        status.setTextColor(palette.muted)
        modeLabel.setTextColor(palette.highlight); modeLabel.background = palette.toolSurface()
        for (i in 0 until toolbar.childCount) (toolbar.getChildAt(i) as? ImageButton)?.apply {
            setColorFilter(palette.muted); background = palette.toolSurface()
        }
        expand.setColorFilter(palette.muted); expand.background = palette.toolSurface()
        candidateStrip.layoutParams.height = dp(appearance.candidateHeight(context))
        buildIdleBar()
        buildKeys()
        current?.let { showCandidates(it) }
        requestLayout()
    }
    private fun toggleExpanded() {
        expanded = !expanded; toolsOpen = false; glossPanel = null
        buildKeys(); updateExpand(); post(reportVisible)
    }
    private fun updateExpand() {
        book.isEnabled = available && !pending
        expand.rotation = if (expanded) 180f else 0f
        expand.contentDescription = if (expanded) "收起候选" else "展开候选"
        expand.tooltipText = expand.contentDescription
        expand.isEnabled = !pending && !panelMode && current?.candidates?.isNotEmpty() == true
    }
    private fun candidateViews(view: View): List<CandidateView> = when (view) {
        is CandidateView -> listOf(view)
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { candidateViews(view.getChildAt(it)) }
        else -> emptyList()
    }
    private fun buildExpanded() {
        keys.removeAllViews()
        val frame = current ?: return
        // 少量候选展开后索引可能完全相同，但网格是新建的，需补画释义且不能重复记曝光。
        refreshReferenceViews = true
        val grid = LinearLayout(context).apply { orientation = VERTICAL }
        frame.candidates.chunked(3).forEachIndexed { line, items ->
            val row = LinearLayout(context)
            items.forEachIndexed { column, candidate ->
                val index = line * 3 + column
                row.addView(CandidateView(context, frame.displays.getOrElse(index) { candidate.first }, candidate.second,
                    compact, frame.fresh.getOrElse(index) { false }, appearance, index == page * 9, frame.missingGloss(index)).apply {
                    tag = index; isEnabled = !pending
                    setOnClickListener { if (!pending) action("select", index.toString()) }
                    setOnLongClickListener { if (!pending) action("details", index.toString()); true }
                }, LayoutParams(0, dp(appearance.candidateHeight(context)), 1f))
            }
            grid.addView(row)
        }
        keys.addView(ScrollView(context).apply {
            addView(grid)
            setOnScrollChangeListener { _: View, _: Int, _: Int, _: Int, _: Int ->
                removeCallbacks(reportVisible); postDelayed(reportVisible, 80)
            }
        }, LayoutParams(-1, dp(keyAreaHeight)))
        feedback.bind(keys)
    }
    private fun iconButton(icon: Int, description: String, label: String, click: () -> Unit): ImageButton = ImageButton(context).apply {
        contentDescription = description; tooltipText = label
        setImageResource(icon); scaleType = ImageView.ScaleType.CENTER; setPadding(0, 0, 0, 0)
        setColorFilter(palette.muted); background = palette.toolSurface()
        stateListAnimator = null
        setOnClickListener { click() }
    }
    private fun toolButton(label: String, key: String, click: () -> Unit) = Button(context).apply {
        text = label; textSize = 16f; contentDescription = "工具 $key"
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0); isAllCaps = false; includeFontPadding = false
        stateListAnimator = null; elevation = 0f
        setTextColor(palette.muted); background = palette.toolSurface()
        setOnClickListener { click() }
    }
    private fun descendants(view: View): List<View> = listOf(view) + if (view is android.view.ViewGroup)
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    fun cancelGestures() {
        letterPressOrder.clear()
        descendants(keys).filterIsInstance<KeyboardKey>().forEach { it.cancelInteraction() }
    }
    override fun dispatchWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus) letterPressOrder.clear()
        super.dispatchWindowFocusChanged(hasWindowFocus)
    }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        if (!isVisible) letterPressOrder.clear()
        super.onVisibilityAggregated(isVisible)
    }
    override fun onDetachedFromWindow() { references.invalidate(); feedback.close(); cancelGestures(); super.onDetachedFromWindow() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); feedback.prepare() }
    private fun applySafePadding() {
        setPadding(dp(5) + safeInsets.left, dp(3), dp(5) + safeInsets.right, dp(4 + appearance.bottomSpace) + safeInsets.bottom)
    }
    fun closeOverlays() { toolsOpen = false; glossPanel = null; blockedUndo = null; expanded = false; buildKeys(); updateExpand() }
    fun showBlockUndo(word: String) {
        glossPanel = null; toolsOpen = false; expanded = false; blockedUndo = word
        buildKeys(); updateExpand()
    }
    fun showDetails(index: Int) {
        if (pending || current?.candidates?.getOrNull(index) == null) return
        showGlossPanel(index)
    }
    private fun openBook() {
        if (pending || !available) return
        val index = page * 9
        if (!direct && !panelMode && current?.candidates?.getOrNull(index) != null) action("details", index.toString())
        else showGlossPanel(null)
    }
    private fun showGlossPanel(index: Int?) {
        glossPanel = GlossPanel(index); expanded = false; toolsOpen = false; blockedUndo = null
        buildKeys(); updateExpand()
    }
    private fun overlay(title: String): LinearLayout {
        val content = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        header.addView(TextView(context).apply { text = title; textSize = 13f; setTextColor(palette.muted) }, LayoutParams(0, -2, 1f))
        header.addView(toolButton("返回键盘", "close") { closeOverlays() }, LayoutParams(dp(90), dp(36)))
        keys.addView(header, LayoutParams(-1, -2))
        keys.addView(ScrollView(context).apply { addView(content) }, LayoutParams(-1, 0, 1f))
        return content
    }
    private fun buildTools() {
        val content = overlay("常用工具")
        val separator = if (current?.scheme in listOf("微软双拼", "搜狗双拼")) ";" else "'"
        val items = buildList {
            add("全部设置" to "settings"); add("手机电脑互传" to "transfer")
            if (clipboardPermitted) add("剪贴栏" to "clipboard")
            add("数字键盘" to "numbers"); add("符号" to "symbols")
            add("表情" to "emoji")
            if (!direct && voiceSettings.optBoolean("entry", true)) add("语音输入" to "voice")
            add("上一页候选" to "previous"); add("下一页候选" to "next")
            add("候选释义" to "details"); add("语音设置" to "voice-settings")
            add("大小与字体" to "appearance"); add("输入方案" to "input-settings")
            add("个人学习" to "learning-settings"); add("切换输入法" to "switch")
            add("表情与符号" to "panel"); add("拼音分隔 $separator" to separator)
        }
        for (itemsInRow in items.chunked(2)) {
            val line = LinearLayout(context)
            for ((label, key) in itemsInRow) line.addView(toolButton(label, key) {
                toolsOpen = false
                if (key == "previous" || key == "next") { turnPage(if (key == "next") 1 else -1); buildKeys() }
                else { buildKeys(); dispatch(key, "") }
            }, LayoutParams(0, dp(44), 1f))
            content.addView(line)
        }
    }
    private fun buildDetails(index: Int?) {
        if (index == null) {
            val guide = overlay("候选释义")
            guide.addView(TextView(context).apply {
                text = "候选下方显示释义。轻点候选输入原词，有译词时可下滑输入译词，也可以长按查看完整释义。"
                textSize = 15f; setTextColor(palette.muted); setPadding(0, dp(8), 0, dp(8))
            })
            guide.addView(toolButton("管理个人学习", "learning-settings") { action("learning-settings", "") }, LayoutParams(-1, dp(44)))
            guide.addView(toolButton("管理释义词典", "reference-books") { action("reference-books", "") }, LayoutParams(-1, dp(44)))
            return
        }
        val frame = current ?: return
        val candidate = frame.candidates.getOrNull(index) ?: return
        val content = overlay("完整释义")
        val word = LinearLayout(context).apply {
            orientation = VERTICAL
            palette.panelSurface(12)?.let {
                background = it
                setPadding(dp(16), dp(10), dp(14), dp(14))
            }
        }
        content.addView(word)
        word.addView(TextView(context).apply { text = candidate.first; textSize = 22f; setTextColor(palette.ink); setPadding(0, dp(6), 0, dp(6)) })
        val senses = frame.senses.getOrElse(index) { emptyList() }
        val primary = senses.joinToString("; ").ifEmpty { candidate.second }
        val summary = TextView(context).apply {
            text = primary.ifEmpty { frame.missingGloss(index) }
            textSize = 15f; setTextColor(palette.muted)
        }
        word.addView(summary)
        fun command(label: String, key: String, value: String) {
            content.addView(toolButton(label, key) {
                if (!pending && current === frame) action(key, value)
            }.apply { contentDescription = label; isEnabled = !pending; minHeight = dp(44)
                if (key == "translate" && value == "$index:0" && palette.material != null) {
                    background = palette.keycap(palette.accent); setTextColor(palette.onAccent)
                } }, LayoutParams(-1, -2))
        }
        command(when {
            frame.custom.getOrElse(index) { false } -> "输入短语"
            frame.isEnglishCandidate(index) -> "输入英文"
            else -> "输入中文"
        }, "select", index.toString())
        val management = LinearLayout(context)
        management.addView(toolButton("清除学习排序", "forget") {
            if (!pending && current === frame) action("forget", index.toString())
        }, LayoutParams(0, dp(44), 1f))
        management.addView(toolButton("不再推荐", "block") {
            if (!pending && current === frame && frame.blockAllowed && frame.blockable.getOrElse(index) { false }) action("block", index.toString())
        }.apply {
            alpha = if (frame.blockAllowed && frame.blockable.getOrElse(index) { false }) 1f else 0.4f
        }, LayoutParams(0, dp(44), 1f))
        content.addView(management)
        command("管理个人学习", "learning-settings", "")
        senses.forEachIndexed { sense, text -> command("输入译词：$text", "translate", "$index:$sense") }
        if (!direct && !frame.custom.getOrElse(index) { false }) {
            references.lookup(listOf(candidate.first), false) { results ->
                if (!content.isAttachedToWindow || current !== frame) return@lookup
                val referencesForWord = results[candidate.first].orEmpty()
                if (primary.isBlank() && (frame.isEnglishCandidate(index) || frame.englishGlossEnabled)) {
                    CandidateReferences.shortTranslation(referencesForWord, frame.isEnglishCandidate(index))
                        ?.let { summary.text = it }
                }
                referencesForWord.groupBy { it.bookName }.forEach { (name, hits) ->
                    content.addView(TextView(context).apply {
                        text = name; textSize = 15f; setTextColor(palette.ink); setPadding(dp(6),dp(12),dp(6),0)
                    })
                    for (hit in hits) content.addView(TextView(context).apply {
                        text = listOf(hit.label, hit.senses.joinToString("；")).filter { it.isNotBlank() }.joinToString("\n")
                        textSize = 14f; setTextColor(palette.muted); setPadding(dp(6),dp(4),dp(6),dp(4))
                    })
                    val short = CandidateReferences.shortTranslation(hits, frame.isEnglishCandidate(index))
                    if (short != null && (frame.isEnglishCandidate(index) || frame.englishGlossEnabled)) {
                        command("输入译词：$short", "reference-translate", CandidateReferences.selection(frame, index, short))
                    }
                }
            }
        }
        content.addView(toolButton("管理释义词典", "reference-books") { action("reference-books", "") }, LayoutParams(-1, dp(44)))
    }

    private fun supplementCandidates(frame: Frame, indexes: List<Int>) {
        if (direct || frame.expression || frame.panel.isNotEmpty()) return
        references.supplement(frame, indexes) { result ->
            if (current !== frame || !isAttachedToWindow || pending) return@supplement
            val views = if (expanded) candidateViews(keys) + candidateViews(candidates) else candidateViews(candidates)
            for (view in views) {
                val index = view.tag as? Int ?: continue
                val text = result[index] ?: continue
                view.supplement(text, CandidateSwipe(view, text, ::showSwipeHint) {
                    if (current === frame && view.isShown && view.isAttachedToWindow && !pending) {
                        action("reference-translate", CandidateReferences.selection(frame, index, text))
                    }
                })
            }
        }
    }
    private fun buildPanel() {
        val frame = current ?: return
        keys.addView(SymbolPanelView(context, frame, rowHeight, palette, pending, ::dispatch, keyAreaHeight), LayoutParams(-1, dp(keyAreaHeight)))
    }
}
