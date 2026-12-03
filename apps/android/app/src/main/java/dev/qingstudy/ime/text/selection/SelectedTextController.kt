//! 宿主选区整理的会话与取消；Rust 决定替换范围，Android 核实实际写入并隔离迟到结果。
package dev.qingstudy.ime

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject

internal class SelectedTextController(
    private val ime: InputMethodService, private val keyboard: () -> KeyboardView?,
    private val eligible: () -> Boolean, private val prepare: () -> Unit, private val committed: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var session = 0L
    private var generation = 0
    private var original: JSONObject? = null
    private var applied: JSONObject? = null
    private var output = ""
    private var accepted = false
    private var writing = false
    private val client = TextClient(ime, keepWarm = true, result = ::received)
    private var panel: SelectedTextPanel? = null
    private var start = -1
    private var end = -1
    val visible: Boolean get() = panel != null
    private val watch = object : Runnable {
        override fun run() {
            checkCurrent()
            if (original != null || applied != null) main.postDelayed(this, 400)
        }
    }
    fun editorChanged() { session++; dismiss(); start = -1; end = -1; refresh() }
    fun selectionChanged(first: Int, last: Int) {
        start = first; end = last
        if (!writing) checkCurrent()
        refresh()
    }
    fun refresh() { keyboard()?.selectionActions(eligible() && start >= 0 && end >= 0 && start != end, applied != null) }
    fun dismiss() { client.close(); clearReview() }
    fun continueEditing() {
        client.cancelRunning()
        // 正常打字不读宿主文本、不更新空闲计时；同时让排队中的语音选区失效。
        if (original == null && applied == null && panel == null) generation++ else clearReview()
    }
    private fun clearReview() {
        generation++; original = null; applied = null
        output = ""; accepted = false; writing = false; main.removeCallbacks(watch)
        panel = null; keyboard()?.hideTextReview(); refresh()
    }
    fun cancel() { dismiss(); message("已保留原文") }
    private fun snapshot() = EditorTextSnapshot.read(ime.currentInputConnection, session)
    private fun policy(action: String, current: JSONObject, extra: (JSONObject) -> Unit = {}): JSONObject {
        val request = JSONObject().put("action", action).put("current", current).also(extra)
        return JSONObject(NativeBridge.textSelection(request.toString()))
    }
    private fun checkCurrent() {
        if (writing) return
        val expected = original ?: applied?.optJSONObject("after") ?: return
        if (!EditorTextSnapshot.same(expected, snapshot())) {
            continueEditing()
            message("原文或选区已变化，请重新选择后整理")
        }
    }
    fun beginVoice(offset: Int, source: String) {
        continueEditing()
        val target = ime.currentInputConnection ?: return
        val token = generation
        // 结束 composing 与选区通知可能异步返回；逐次核实宿主全文和光标，拒收迟到语音。
        fun select(attempt: Int) {
            if (generation != token || target !== ime.currentInputConnection || !eligible()) return
            val current = snapshot()
            val last = offset + source.length
            val whole = current?.optString("text").orEmpty()
            if (current == null || offset < 0 || last > whole.length || whole.substring(offset, last) != source ||
                current.optInt("start") != last || current.optInt("end") != last) {
                if (attempt < 3) main.postDelayed({ select(attempt + 1) }, 80)
                else message("输入框内容已变化，请选中需要整理的文字；原文已保留")
                return
            }
            if (!target.setSelection(offset, last)) { message("当前输入框不支持选区整理，原文已保留"); return }
            val expected = JSONObject(current.toString()).put("start", offset).put("end", last)
            fun verify(n: Int) {
                if (generation != token || target !== ime.currentInputConnection) return
                if (EditorTextSnapshot.same(expected, snapshot())) {
                    start = offset; end = last; begin("核对整理结果")
                } else if (n < 3) main.postDelayed({ verify(n + 1) }, 80)
                else message("原文或选区已变化，未开始整理")
            }
            main.postDelayed({ verify(0) }, 50)
        }
        main.postDelayed({ select(0) }, 50)
    }
    fun begin(title: String = "整理选中内容") {
        if (!eligible()) { message("请先完成拼音选词，再选中文字整理"); return }
        continueEditing()
        val before = snapshot() ?: run { message("当前输入框不支持可靠选区整理，原文已保留"); return }
        val source = runCatching { policy("source", before).getString("source") }.getOrElse { message(it.message ?: "请先选中文字"); return }
        prepare(); original = before
        panel = SelectedTextPanel(ime, source, title) { action -> when (action) {
            "cancel" -> cancel()
            "adopt" -> adopt()
            "models" -> {
                dismiss()
                KeyboardSettingsLauncher.open(ime, Intent(ime, TextModelActivity::class.java))
            }
        } }.also { keyboard()?.showTextReview(it) }
        main.postDelayed(watch, 400)
        if (!TextModels.ready(ime)) {
            client.close()
            panel?.show("", "请先下载离线文字包；返回聊天框后重新选择原文。", false, false, true); return
        }
        client.run(source)
    }
    private fun received(answer: JSONObject) {
        val token = generation
        checkCurrent()
        if (generation != token || original == null) return
        output = answer.optString("text"); accepted = answer.optBoolean("accepted") && !answer.has("error")
        panel?.show(output, when {
            answer.has("error") -> "未完成：${answer.optString("error")}"
            accepted -> "已完成 · 请核对后采用 · 不会自动发送"
            else -> "不能采用：${answer.optString("reason")}"
        }, accepted, false)
    }
    private fun adopt() {
        val before = original ?: return
        if (!accepted) return
        val current = snapshot() ?: run { cancel(); return }
        val plan = runCatching { policy("adopt", current) { it.put("before", before).put("output", output) } }
            .getOrElse { dismiss(); message(it.message ?: "原文已变化"); return }
        replace(plan, undo = false)
    }
    fun undo() {
        val previous = applied ?: return
        val current = snapshot() ?: run { dismiss(); return }
        val plan = runCatching { policy("undo", current) { it.put("applied", previous) } }
            .getOrElse { dismiss(); message(it.message ?: "输入已变化，不能撤回"); return }
        replace(plan, undo = true)
    }
    private fun replace(plan: JSONObject, undo: Boolean) {
        val connection = ime.currentInputConnection ?: return
        val token = generation
        val before = plan.getJSONObject("before")
        if (!EditorTextSnapshot.same(before, snapshot())) { dismiss(); message("输入已变化，原文保留"); return }
        writing = true
        var submitted = false
        connection.beginBatchEdit()
        try {
            val first = plan.getInt("start"); val last = plan.getInt("end")
            if (connection.setSelection(first, last)) {
                val selected = JSONObject(before.toString()).put("start", first).put("end", last)
                if (EditorTextSnapshot.same(selected, snapshot())) submitted = connection.commitText(plan.getString("insert"), 1)
            }
        } finally { connection.endBatchEdit() }
        if (!submitted) { dismiss(); message("输入框未确认替换，请检查原文"); return }
        fun verify(attempt: Int) {
            if (generation != token) return
            val actual = snapshot()
            if (EditorTextSnapshot.same(plan.getJSONObject("after"), actual)) {
                original = null; output = ""; accepted = false
                applied = if (undo) null else plan
                panel = null; keyboard()?.hideTextReview(); writing = false
                start = actual!!.getInt("start"); end = actual.getInt("end")
                committed(); refresh()
                main.removeCallbacks(watch); if (applied != null) main.postDelayed(watch, 400)
                message(if (undo) "已恢复原文" else "已采用，可撤回本次整理")
            } else if (attempt < 4) main.postDelayed({ verify(attempt + 1) }, 100)
            else { dismiss(); message("输入框未确认写入，请检查内容；不会再次覆盖") }
        }
        main.postDelayed({ verify(0) }, 80)
    }
    private fun message(text: String) { Toast.makeText(ime, text, Toast.LENGTH_SHORT).show() }
}
