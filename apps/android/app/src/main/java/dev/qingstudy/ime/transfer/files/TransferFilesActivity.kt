//! 互传 V1 文件页；系统选择器读写单个文件，先确认接收，保留取消与返回宿主。
package dev.qingstudy.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import org.json.JSONObject
import java.util.concurrent.Executors

class TransferFilesActivity : Activity() {
    private var session: TransferFileSession? = null
    private var picking = false
    private var saveId: String? = null
    private var lastItems = emptyList<JSONObject>()
    private var lastKey = ""
    private lateinit var ui: SettingsUi
    private lateinit var status: TextView
    private val disk = Executors.newSingleThreadExecutor()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); saveId = state?.getString("saveId")
        picking = state?.getBoolean("picking") ?: false
        render(emptyList(), "正在连接…")
        if (state == null) intent.getStringExtra("save")?.let { id -> saveId = id; save(id) }
    }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("saveId", saveId); out.putBoolean("picking", picking) }
    override fun onStart() { super.onStart(); if (!picking) connect() }
    private fun connect() { if (session == null) { session = TransferFileSession(this) { items, message -> render(items, message) }; session!!.start() } }
    override fun onStop() { if (!picking) { session?.close(); session = null }; super.onStop() }
    override fun onDestroy() { session?.close(); session = null; disk.shutdown(); super.onDestroy() }
    private fun render(items: List<JSONObject>, message: String) {
        if (isFinishing || isDestroyed) return
        lastItems = items
        val records = TransferFiles.records(this)
        val key = items.toString() + records.toString()
        if (::ui.isInitialized && key == lastKey) { status.text = message; return }
        lastKey = key
        val scroll = if (::ui.isInitialized) ui.scroll.scrollY else 0
        ui = SettingsUi(this)
        ui.label("图片与文件", 21f, false)
        status = ui.label(message, 13f).apply { contentDescription = "附件传输状态" }
        ui.button("选择图片或文件", true) {
            picking = true
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 10)
        }
        ui.label("同一 Wi-Fi，单个文件不超过 100 MiB。接收方确认后才开始传输；请保持此页打开。退出或取消后重新发送，不保留半个文件。", 12f)
        ui.section("传输记录")
        if (items.isEmpty()) ui.label("暂无传输。电脑页面选择文件后，本页会出现接收请求。")
        for (item in items.asReversed()) {
            val id = item.getString("id"); val incoming = item.getString("sender") == "admin"; val state = item.getString("status")
            val stored = records.any { it.getString("id") == id }
            ui.label("${if (incoming) "来自电脑" else "发送到电脑"} · ${item.getString("name")}", 16f, false)
            ui.label("${size(item.getLong("size"))} · ${statusName(state)}", 12f)
            if (incoming && state == "offered") {
                ui.button("接收 ${item.getString("name")}", true) { session?.command(id, "file-accept") }
                ui.button("拒绝 ${item.getString("name")}") { session?.command(id, "file-reject") }
            }
            if (incoming && state == "ready" && !stored) ui.button("接收到手机 ${item.getString("name")}", true) { session?.receiveAgain(id) }
            if (state in listOf("offered", "accepted", "uploading", "ready") && !stored) ui.button("取消 ${item.getString("name")}") { session?.command(id, "file-cancel") }
        }
        ui.section("手机已接收")
        if (records.isEmpty()) ui.label("接收完成并通过校验后，会显示在这里。")
        for (item in records) {
            val id = item.getString("id")
            ui.label(item.getString("name"), 16f, false)
            ui.label("${size(item.getLong("size"))} · 已校验", 12f)
            ui.button("保存 ${item.getString("name")}", true) { save(id) }
            ui.button("清理 ${item.getString("name")}") {
                AlertDialog.Builder(this).setTitle("清理接收副本？").setMessage("只删除青学内的这份附件，已保存到其他位置的文件不受影响。")
                    .setNegativeButton("取消", null).setPositiveButton("清理") { _, _ ->
                        TransferFiles.remove(this, id); session?.command(id, "file-cancel"); lastKey = ""; render(lastItems, "已清理手机副本")
                    }.show()
            }
        }
        ui.show("手机电脑互传", { finish() }); ui.scroll.post { ui.scroll.scrollTo(0, scroll) }
    }
    private fun save(id: String) {
        runCatching {
            val item = TransferFiles.record(this, id); saveId = id; picking = true
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(item.getString("mime")).putExtra(Intent.EXTRA_TITLE, item.getString("name")), 11)
        }.onFailure { picking = false; status.text = it.message }
    }
    @Deprecated("平台 Activity 回调")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data); picking = false; connect()
        val uri = data?.data
        if (result != RESULT_OK || uri == null) { status.text = "已取消选择，原文件和输入内容未改变"; return }
        if (request == 10) {
            AlertDialog.Builder(this).setTitle("发送所选文件到电脑？").setMessage("点发送后读取这一个文件，电脑确认接收后才传输内容。")
                .setNegativeButton("取消", null).setPositiveButton("发送") { _, _ -> session?.offer(uri) }.show()
        } else if (request == 11) {
            val id = saveId ?: return
            status.text = "正在保存…"
            disk.execute {
                val resultValue = runCatching {
                    val source = TransferFiles.data(this, id)
                    check(source.isFile) { "附件已被清理" }
                    contentResolver.openOutputStream(uri, "w")?.use { output -> source.inputStream().use { it.copyTo(output, 65536) } } ?: error("无法写入所选位置")
                }
                if (resultValue.isFailure) runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) }
                runOnUiThread { if (!isDestroyed) status.text = resultValue.fold({ "已保存到所选位置" }, { "保存失败：${it.message}" }) }
            }
        }
    }
    companion object {
        fun size(value: Long) = if (value < 1048576) "${value / 1024} KiB" else "${"%.1f".format(value / 1048576.0)} MiB"
        fun statusName(value: String) = when (value) { "offered" -> "等待接收确认"; "accepted" -> "已确认，等待发送"; "uploading" -> "传输中"; "ready" -> "内容已校验"; "cancelled" -> "已取消"; "rejected" -> "已拒绝"; else -> "未完成，请重新发送" }
    }
}
