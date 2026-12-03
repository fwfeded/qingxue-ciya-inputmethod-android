//! 独立文字进程；同一编辑会话只短暂保留公开系统提示状态，每轮结束释放模型与用户上下文。
package dev.qingstudy.ime

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Log
import java.io.File
import java.io.FileInputStream
import org.json.JSONObject

class TextService : Service() {
    internal companion object {
        const val RUN = 1
        const val CLOSE = 2
        const val RESULT = 3
        const val RELEASED = 4
        const val IDLE_MS = 12_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("text-model", Process.THREAD_PRIORITY_BACKGROUND)
    private lateinit var worker: Handler
    @Volatile private var active = 0L
    private var newestRequest = 0L
    private var ownerId = 0L
    private var owner: Messenger? = null
    private var death: IBinder.DeathRecipient? = null
    private var expiresAt = 0L
    private val idle = Runnable { evict() }
    // 固定样例只用于从 Rust 取得公共模板；这里不接收本次请求的原文。
    private val publicHeader by lazy {
        val template = JSONObject(NativeBridge.textTool("公开样例", "", false)).getString("prompt")
        val end = template.indexOf("<|im_end|>\n<|im_start|>user\n")
        if (!template.startsWith("<|im_start|>system\n") || end < 0) byteArrayOf()
        else template.substring(0, end + "<|im_end|>".length).toByteArray(Charsets.UTF_8)
    }
    // 仅持有文件描述符，避免旧包删除、相同路径重新安装后 inode 被复用。
    private var prefixFile: FileInputStream? = null

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.sendingUid == Process.myUid()) when (msg.what) {
            RUN -> start(msg)
            CLOSE -> if (ownerId == msg.data.getLong("id") && msg.replyTo?.binder == owner?.binder) clearOwner()
        }
        true
    })
    override fun onCreate() { super.onCreate(); thread.start(); worker = Handler(thread.looper) }
    override fun onBind(intent: Intent): IBinder = messenger.binder
    override fun onUnbind(intent: Intent): Boolean { clearOwner(); return false }
    override fun onDestroy() {
        clearOwner()
        thread.quitSafely()
        super.onDestroy()
        // 仅结束本服务独占的 :text 进程，释放所有映射，不影响 :ime 或设置页。
        Process.killProcess(Process.myPid())
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) evict()
    }
    override fun onLowMemory() { super.onLowMemory(); evict() }

    private fun send(target: Messenger, what: Int, id: Long, answer: JSONObject? = null) = runCatching {
        target.send(Message.obtain(null, what).apply { data = Bundle().apply {
            putLong("id", id)
            if (answer != null) putString("result", answer.toString())
        } })
    }.isSuccess

    private fun evict() {
        val target = owner ?: return
        if (active != 0L) send(target, RESULT, active, JSONObject().put("error", "系统已释放文字模型，原文已保留，请重试"))
        else send(target, RELEASED, ownerId)
        clearOwner()
    }

    private fun clearOwner(keepPrefix: Boolean = false) {
        val target = owner ?: return
        main.removeCallbacks(idle)
        expiresAt = 0L
        if (active != 0L) { active = 0L; TextNative.select(0) }
        death?.let { runCatching { target.binder.unlinkToDeath(it, 0) } }
        death = null; owner = null; ownerId = 0L
        if (!keepPrefix) worker.post { clearPrefix() }
    }
    private fun clearPrefix() {
        TextNative.release()
        val file = prefixFile
        prefixFile = null
        runCatching { file?.close() }
    }
    private fun pinPrefixModel(file: File) {
        val current = Os.stat(file.absolutePath)
        prefixFile?.let {
            val previous = Os.fstat(it.fd)
            if (current.st_dev == previous.st_dev && current.st_ino == previous.st_ino) return
            clearPrefix()
        }
        prefixFile = FileInputStream(file)
    }

    private fun start(msg: Message) {
        val id = msg.data.getLong("id"); if (id == 0L) return
        val target = msg.replyTo ?: return
        // 两个窗口的绑定回调可能乱序；用户后发起的请求始终优先。
        if (id <= newestRequest) {
            send(target, RESULT, id, JSONObject().put("error", "此请求已过期，原文保留"))
            return
        }
        newestRequest = id
        val keepWarm = msg.data.getBoolean("keepWarm")
        val sameOwner = target.binder == owner?.binder
        val reuse = keepWarm && sameOwner && active == 0L && SystemClock.elapsedRealtime() < expiresAt
        owner?.let {
            if (active != 0L) send(it, RESULT, active, JSONObject().put("error", "已有新的整理请求，原文保留"))
            else if (!sameOwner) send(it, RELEASED, ownerId)
        }
        clearOwner(keepPrefix = reuse)
        owner = target; ownerId = id; active = id
        TextNative.select(id)
        val recipient = IBinder.DeathRecipient { main.post { if (ownerId == id) clearOwner() } }
        death = recipient
        try { target.binder.linkToDeath(recipient, 0) } catch (_: Exception) { clearOwner(); return }

        val source = msg.data.getString("source").orEmpty()
        worker.post {
            val answer = runCatching { generate(source, id, keepWarm) }
                .getOrElse { JSONObject().put("error", it.message ?: "推理失败，已保留原文") }
            main.post { finish(id, target, answer, keepWarm) }
        }
    }
    private fun generate(source: String, id: Long, keepWarm: Boolean): JSONObject {
        check(source.length <= 1200) { "原文过长" }
        val prompt = JSONObject(NativeBridge.textTool(source, "", false)).getString("prompt")
        return TextModels.locked(this, { active != id }) {
            check(TextModels.ready(this)) { "请先下载离线文字包" }
            val model = TextModels.model(this)
            val path = model.absolutePath.toByteArray(Charsets.UTF_8)
            val input = prompt.toByteArray(Charsets.UTF_8)
            val canCache = keepWarm && runCatching { pinPrefixModel(model); publicHeader.isNotEmpty() }.getOrDefault(false)
            val output = if (canCache) TextNative.generateCleanup(path, input, publicHeader, id)
                else try { TextNative.generate(path, input, id) } finally { clearPrefix() }
            val answer = JSONObject(output.toString(Charsets.UTF_8))
            if (answer.has("error")) error(answer.getString("error"))
            if (!canCache) answer.put("prefixReused", false).put("prefixBytes", 0).put("prefixTokens", 0)
            val review = JSONObject(NativeBridge.textTool(source, answer.getString("text"), answer.optBoolean("complete")))
            answer.put("accepted", review.getBoolean("accepted")).put("reason", review.getString("reason")).put("modelReused", false)
        }
    }
    private fun finish(id: Long, target: Messenger, answer: JSONObject, keepWarm: Boolean) {
        if (active != id) return
        active = 0L
        TextNative.select(0)
        val delivered = send(target, RESULT, id, answer)
        Log.i("QingText", "load=${answer.optLong("loadMs")} first=${answer.optLong("firstMs")} total=${answer.optLong("totalMs")} accepted=${answer.optBoolean("accepted")} reused=${answer.optBoolean("modelReused")} " +
            "prefixReused=${answer.optBoolean("prefixReused")} prefixBytes=${answer.optLong("prefixBytes")} prefixTokens=${answer.optInt("prefixTokens")}")
        if (delivered && keepWarm && !answer.has("error")) {
            expiresAt = SystemClock.elapsedRealtime() + IDLE_MS
            main.postDelayed(idle, IDLE_MS)
        } else clearOwner()
    }
}
