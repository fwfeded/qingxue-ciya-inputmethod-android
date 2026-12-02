//! 附件页可见期间的收发会话；读取、散列及网络均在后台，退出主动取消未完成任务。
package dev.qingstudy.ime

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

internal class TransferFileSession(private val context: Context, private val changed: (List<JSONObject>, String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val workers = Executors.newFixedThreadPool(2)
    private val outgoing = ConcurrentHashMap<String, File>()
    private val accepted = mutableSetOf<String>()
    private val failed = mutableSetOf<String>()
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var alive = true
    @Volatile private var activeNetwork: TransferNetwork? = null
    private var activeId = ""
    private var fetching = false
    private var items = emptyList<JSONObject>()
    private var message = "正在检查电脑连接…"
    private val ticker = Runnable { refresh() }
    private fun config(): JSONObject = TransferStore.config(context).also { check(it.optBoolean("enabled") && it.optString("token").isNotEmpty()) { "请先关联电脑并启用互传" } }
    private fun connection(cfg: JSONObject) = TransferNetwork(cfg.getString("origin"), cfg.getString("pin"))
    private fun call(operation: String, body: JSONObject = JSONObject()): JSONObject {
        val cfg = config()
        return connection(cfg).use { it.call(operation, body, cfg.getString("token")) }
    }
    fun start() { refresh() }
    private fun publish() { if (alive) changed(items, message) }
    fun refresh() {
        if (!alive || fetching) return
        fetching = true; main.removeCallbacks(ticker)
        workers.execute {
            val result = runCatching { call("file-list").getJSONArray("files") }
            main.post {
                fetching = false; if (!alive) return@post
                result.onSuccess { array ->
                    items = (0 until array.length()).map { array.getJSONObject(it) }
                    if (message == "正在检查电脑连接…" || message.startsWith("连接未就绪")) message = "已连接；收到文件后请明确接收。传输时保持此页打开。"
                    advance()
                }.onFailure { message = "连接未就绪：${it.message}" }
                publish(); main.postDelayed(ticker, if (result.isSuccess) 1500 else 4000)
            }
        }
    }
    fun offer(uri: Uri) {
        if (!alive) return
        message = "正在读取并校验所选文件…"; publish()
        workers.execute {
            var temporary: File? = null
            val result = runCatching {
                val (meta, file) = TransferFiles.prepare(context, uri); temporary = file
                check(alive) { "已取消" }
                val offer = call("file-offer", meta)
                val id = offer.getString("id")
                outgoing[id] = file
                if (!alive) { runCatching { call("file-cancel", JSONObject().put("id", id)) }; error("已取消") }
                offer
            }
            if (result.isFailure) temporary?.delete()
            main.post { if (alive) { message = result.fold({ "等待电脑确认接收" }, { "未发送：${it.message}" }); publish(); refresh() } }
        }
    }
    fun command(id: String, operation: String) {
        if (operation != "file-accept") {
            cancelled.add(id)
            failed.add(id); accepted.remove(id)
            if (activeId == id) { activeNetwork?.close(); activeNetwork = null }
        }
        workers.execute {
            val result = runCatching { call(operation, JSONObject().put("id", id)) }
            main.post {
                if (!alive) return@post
                result.onSuccess {
                    if (operation == "file-accept") { accepted.add(id); failed.remove(id) }
                    message = when (operation) { "file-accept" -> "已接收请求，等待电脑发送…"; "file-reject" -> "已拒绝"; else -> "已取消；重发须重新确认" }
                }.onFailure { message = "操作未完成：${it.message}" }
                refresh(); publish()
            }
        }
    }
    fun receiveAgain(id: String) { accepted.add(id); failed.remove(id); advance() }
    private fun advance() {
        if (activeId.isNotEmpty()) return
        for (item in items) {
            val id = item.getString("id"); val state = item.getString("status")
            if (state in listOf("ready", "cancelled", "rejected", "failed")) outgoing[id]?.let { it.delete(); outgoing.remove(id) }
            if (id in failed) continue
            val source = outgoing[id]
            val upload = state == "accepted" && source != null
            val download = state == "ready" && item.getString("sender") == "admin" && id in accepted && !TransferFiles.data(context, id).isFile
            if (!upload && !download) continue
            activeId = id; message = "${if (upload) "发送" else "接收"} ${item.getString("name")}…"; publish()
            workers.execute {
                var last = 0L
                val progress: (Long) -> Unit = { count ->
                    check(alive && id !in cancelled) { "传输已取消" }
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - last > 200) { last = now; main.post {
                        if (alive && activeId == id) { message = "${if (upload) "发送" else "接收"} ${item.getString("name")} · ${if (item.getLong("size") == 0L) 100 else count * 100 / item.getLong("size")}%"; publish() }
                    } }
                }
                val result = runCatching {
                    val cfg = config()
                    connection(cfg).use { client ->
                        activeNetwork = client
                        check(alive) { "已取消" }
                        if (upload) client.upload(item, source!!, cfg.getString("token"), progress)
                        else {
                            val part = TransferFiles.partial(context, id)
                            try {
                                client.download(item, part, cfg.getString("token"), progress)
                                check(alive && id !in cancelled) { "已取消" }; TransferFiles.store(context, item, part)
                            } finally { part.delete() }
                        }
                    }
                }
                main.post {
                    activeId = ""; activeNetwork = null
                    if (!alive) return@post
                    result.onSuccess { accepted.remove(id); message = if (upload) "已传到电脑，可下载保存" else "接收完成，校验一致；可保存或返回键盘查看图片" }
                        .onFailure { failed.add(id); message = "传输未完成：${it.message}" }
                    publish(); refresh()
                }
            }
            break
        }
    }
    fun close() {
        if (!alive) return
        alive = false; main.removeCallbacksAndMessages(null); activeNetwork?.close()
        val cancel = outgoing.keys.toList() + accepted.toList()
        workers.execute {
            for (id in cancel.distinct()) runCatching { call("file-cancel", JSONObject().put("id", id)) }
            outgoing.values.forEach { it.delete() }; outgoing.clear()
        }
        workers.shutdown()
    }
}
