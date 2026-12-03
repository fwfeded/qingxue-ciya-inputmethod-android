//! 键盘可见期间轻量轮询；只在用户点击时读取选区/剪贴板、插入或发送。
package dev.qingstudy.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.Executors

internal class TransferController(private val ime: InputMethodService, private val keyboard: () -> KeyboardView?,
                                  private val eligible: () -> Boolean, private val committed: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var running = false
    private var generation = 0
    private var failures = 0
    private var network: TransferNetwork? = null
    private var panel = false
    private var session = 0L
    private var snapshot: JSONObject? = null
    private var noticeText = ""
    private var paired = false
    private var defaultIme = false
    val visible get() = panel
    private val poll = Runnable { receive() }
    private fun config() = TransferStore.config(ime)
    private fun enabled(config: JSONObject) = config.optBoolean("enabled") && config.optString("token").isNotEmpty()
    private fun allowed(): Boolean = eligible() && defaultIme
    fun start() {
        if (running) return
        defaultIme = Settings.Secure.getString(ime.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            .orEmpty().substringBefore('/') == ime.packageName
        running = true; failures = 0; refresh(true); main.post(poll)
    }
    fun stop() { running = false; generation++; main.removeCallbacks(poll); network?.close(); network = null; dismiss() }
    fun editorChanged() { session++; dismiss(); refresh() }
    fun dismiss() { if (panel) { panel = false; snapshot = null; keyboard()?.hideUtilityPanel() } }
    fun refresh(reload: Boolean = false) {
        if (reload) {
            val inbox = TransferStore.inbox(ime)
            val items = inbox.optJSONArray("items") ?: JSONArray()
            val notice = inbox.optString("notice")
            noticeText = (0 until items.length()).map { items.getJSONObject(it) }.find { it.optString("id") == notice }?.optString("text").orEmpty()
            paired = enabled(config())
        }
        keyboard()?.transferNotice(if (allowed() && paired) noticeText else "")
    }
    private fun receive() {
        if (!running) return
        val cfg = config()
        if (!enabled(cfg) || !allowed()) { refresh(true); main.postDelayed(poll, 2000); return }
        val token = generation
        executor.execute {
            val result = runCatching {
                TransferNetwork(cfg.getString("origin"), cfg.getString("pin")).use {
                    network = it
                    it.call("poll", token = cfg.getString("token"))
                }
            }
            main.post {
                if (!running || token != generation) return@post
                result.onSuccess {
                    if (allowed()) TransferStore.receive(ime, cfg.getString("token"), it.getJSONArray("messages"))
                    failures = 0
                }.onFailure { failures = (failures + 1).coerceAtMost(4) }
                refresh(true)
                main.postDelayed(poll, (2000L shl failures).coerceAtMost(30000))
            }
        }
    }
    fun settings() { dismiss(); KeyboardSettingsLauncher.open(ime, Intent(ime, TransferActivity::class.java)) }
    fun show() {
        if (!allowed()) { message("请先完成拼音或语音输入，再打开互传"); return }
        snapshot = EditorTextSnapshot.read(ime.currentInputConnection, session)
        val source = snapshot?.let {
            val first = minOf(it.getInt("start"), it.getInt("end")); val last = maxOf(it.getInt("start"), it.getInt("end"))
            if (first != last) it.getString("text").substring(first, last) else it.getString("text")
        }.orEmpty()
        showPanel(source, "手机当前输入（有选区时仅取选区）")
    }
    private fun showPanel(source: String, label: String) {
        panel = true
        keyboard()?.showUtilityPanel(TransferPanel(ime, TransferStore.inbox(ime).optJSONArray("items") ?: JSONArray(), source, label, enabled(config())) { key, value ->
            when (key) {
                "close" -> dismiss()
                "settings" -> settings()
                "files" -> files()
                "save" -> files(value)
                "image" -> image(value)
                "paste" -> paste(value)
                "clear" -> { TransferStore.clear(ime); refresh(true); showPanel(source, label) }
                "clipboard" -> {
                    val clip = ime.getSystemService(ClipboardManager::class.java).primaryClip
                    val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString().orEmpty() else ""
                    showPanel(text.take(16384), "手机剪贴板（仅在点击时读取）")
                }
                "send" -> send(value)
            }
        })
    }
    private fun files(save: String = "") {
        dismiss()
        KeyboardSettingsLauncher.open(ime, Intent(ime, TransferFilesActivity::class.java).apply { if (save.isNotEmpty()) putExtra("save", save) })
    }
    private fun image(id: String) {
        if (!allowed()) return
        val item = runCatching { TransferFiles.record(ime, id) }.getOrElse { message("图片已清理"); return }
        val mime = item.optString("mime")
        fun supported() = ime.currentInputEditorInfo?.contentMimeTypes.orEmpty().any { android.content.ClipDescription.compareMimeTypes(mime, it) }
        keyboard()?.showUtilityPanel(TransferImagePanel(ime, item, supported()) { action ->
            when (action) {
                "back" -> show()
                "save" -> files(id)
                "copy" -> runCatching {
                    ime.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(ime.contentResolver, item.getString("name"), TransferFiles.uri(ime, id)))
                }.onSuccess { message("已复制图片，可在支持图片的应用粘贴") }.onFailure { message("图片复制失败，请重新接收") }
                "insert" -> {
                    if (!allowed() || !supported() || (snapshot != null && !EditorTextSnapshot.same(snapshot, EditorTextSnapshot.read(ime.currentInputConnection, session)))) {
                        dismiss(); message("输入框或选区已变化，请重新打开图片"); return@TransferImagePanel
                    }
                    val content = android.view.inputmethod.InputContentInfo(TransferFiles.uri(ime, id), android.content.ClipDescription(item.getString("name"), arrayOf(mime)), null)
                    val accepted = runCatching { ime.currentInputConnection?.commitContent(content, android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) == true }.getOrDefault(false)
                    if (accepted) { dismiss(); committed(); message("已交给当前应用处理图片") } else message("当前应用未接收图片，请复制或保存后使用")
                }
            }
        })
    }
    fun pasteNotice() {
        if (!allowed()) return
        val inbox = TransferStore.inbox(ime); val items = inbox.optJSONArray("items") ?: return
        val item = (0 until items.length()).map { items.getJSONObject(it) }.find { it.optString("id") == inbox.optString("notice") } ?: return
        paste(item.getString("text"))
    }
    private fun paste(text: String) {
        if (!allowed()) { dismiss(); message("当前输入状态已变化，请完成选词后重试"); return }
        if (panel && snapshot != null && !EditorTextSnapshot.same(snapshot, EditorTextSnapshot.read(ime.currentInputConnection, session))) {
            dismiss(); message("输入框或选区已变化，请重新打开互传"); return
        }
        if (ime.currentInputConnection?.commitText(text, 1) == true) {
            TransferStore.acknowledge(ime); dismiss(); committed(); refresh(true)
        }
    }
    private fun send(text: String) {
        val cfg = config()
        if (!allowed() || !enabled(cfg) || text.isBlank() || text.codePointCount(0, text.length) > 8192) { message("当前不能发送，请检查配对、开关与文字长度"); return }
        ime.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("青学互传", text))
        message("已复制，正在传给电脑…")
        val request = JSONObject().put("id", UUID.randomUUID().toString()).put("text", text)
        executor.execute {
            val result = runCatching {
                val latest = config()
                check(enabled(latest) && latest.optString("token") == cfg.optString("token")) { "关联或开关已变化，未发送" }
                TransferNetwork(cfg.getString("origin"), cfg.getString("pin")).use { it.call("send", request, cfg.getString("token")) }
            }
            main.post { message(result.fold({ "已传到电脑，在电脑页面点击复制" }, { "未发送：${it.message}；可重新点击发送" })) }
        }
    }
    private fun message(text: String) { Toast.makeText(ime, text, Toast.LENGTH_SHORT).show() }
    fun close() { stop(); executor.shutdownNow() }
}
