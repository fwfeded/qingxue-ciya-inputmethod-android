//! 已确认互传 V1 的关联设备页；单次连接码建立信任，双端确认后才保存凭据。
package dev.qingstudy.ime

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.TextView
import org.json.JSONObject
import java.util.concurrent.Executors

class TransferActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var network: TransferNetwork? = null
    private var pending: JSONObject? = null
    private var endpoint: TransferEndpoint? = null
    private var confirming = false
    private var alive = true
    private var busy = false
    private var generation = 0
    private lateinit var ui: SettingsUi
    private lateinit var status: TextView
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        state?.getString("endpoint")?.let { endpoint = TransferEndpoint.parse(it) }
        state?.getString("pending")?.let { pending = JSONObject(it) }
        endpoint?.let { network = TransferNetwork(it.origin, it.pin) }
        show()
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        endpoint?.let { out.putString("endpoint", "${it.origin}#${it.pin}.${it.invite}") }
        pending?.let { out.putString("pending", it.toString()) }
    }
    private fun work(task: () -> JSONObject, done: (JSONObject) -> Unit) {
        if (busy) return
        busy = true
        val token = generation
        executor.execute {
            val result = runCatching(task)
            main.post {
                if (!alive || token != generation) return@post
                busy = false
                result.onSuccess(done).onFailure { show(); status.text = it.message ?: "未连接，请检查电脑服务和 Wi-Fi" }
            }
        }
    }
    private fun show() {
        ui = SettingsUi(this)
        ui.label("手机电脑，复制粘贴文字", 21f, false)
        ui.label("同一局域网，一次配对后使用。收到内容由你点击插入；不自动发送输入或剪贴板。")
        status = ui.label("", 13f).apply { contentDescription = "互传状态" }
        ui.button("图片与文件") { startActivity(android.content.Intent(this, TransferFilesActivity::class.java)) }
        val config = TransferStore.config(this)
        if (pending != null) pairing()
        else if (config.optString("token").isEmpty()) {
            ui.section("已关联设备")
            ui.label("尚未关联电脑")
            ui.button("添加电脑", true) { add() }
        } else {
            ui.section("已关联设备")
            ui.row("我的电脑", config.optString("origin"), "⇄") { check(config) }
            ui.toggle("启用互传", "键盘显示时接收文字；图片和文件在附件页明确接收。暂停同时停止文字和文件传输。", config.optBoolean("enabled")) { enabled ->
                if (busy) { show(); status.text = "正在处理，请稍候"; return@toggle }
                if (!enabled) TransferStore.enabled(this, false)
                network?.close(); network = TransferNetwork(config.getString("origin"), config.getString("pin"))
                work({ network!!.call("pause", JSONObject().put("paused", !enabled), config.getString("token")) }) {
                    TransferStore.enabled(this, enabled); show(); status.text = if (enabled) "已恢复互传" else "已暂停互传"
                }
            }
            ui.button("检查连接") { check(TransferStore.config(this)) }
            ui.button("清空手机接收记录") { TransferStore.clear(this); status.text = "已清空接收记录" }
            ui.button("解除关联") {
                AlertDialog.Builder(this).setTitle("解除与电脑的关联？").setMessage("本机将停止互传并清除文字记录。已接收附件保留，可在图片与文件页清理。若电脑离线，请同时在电脑移除这台手机。")
                    .setNegativeButton("取消", null).setPositiveButton("解除") { _, _ ->
                        generation++; busy = false
                        TransferStore.forget(this); show(); status.text = "本机已解除；正在通知电脑"
                        network?.close(); network = TransferNetwork(config.getString("origin"), config.getString("pin"))
                        work({ network!!.call("revoke", token = config.getString("token")) }) { status.text = "两端已解除关联" }
                    }.show()
            }
        }
        ui.section("使用方式")
        ui.label("电脑启动“青学文字互传”，点击添加手机，将完整连接码填入手机，然后核对双端的 6 位号码并分别确认。\n\n键盘 → 工具 → 手机电脑互传：查看文字及已接收图片；图片与文件页选文件发送或确认接收。电脑页面可复制文字或保存附件。\n\n文字保留最近 20 条；附件单个最大 100 MiB，手机最多暂存 200 MiB，可保存后清理。语音服务独立。", 13f)
        ui.show("手机电脑互传", { finish() })
    }
    private fun add() {
        if (busy) return
        val input = EditText(this).apply {
            hint = "粘贴电脑显示的完整连接码"; contentDescription = "电脑连接码"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            privateImeOptions = "dev.qingstudy.ime.literal"; maxLines = 4
        }
        val dialog = AlertDialog.Builder(this).setTitle("添加电脑").setView(input).setNegativeButton("取消", null).setPositiveButton("连接", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val parsed = runCatching { TransferEndpoint.parse(input.text.toString()) }.getOrElse { input.error = it.message; return@setOnClickListener }
            endpoint = parsed; network?.close(); network = TransferNetwork(parsed.origin, parsed.pin)
            dialog.dismiss(); status.text = "正在连接电脑…"
            work({ network!!.call("pair", JSONObject().put("invite", parsed.invite).put("name", android.os.Build.MODEL)) }) { pending = it; show() }
        } }
        dialog.show()
    }
    private fun pairing() {
        ui.section("核对配对码")
        ui.label(pending!!.getString("code"), 32f, false).contentDescription = "互传配对码"
        ui.label("请确认电脑页面也显示同一号码。两端都确认后才能交换文字；3 分钟内有效。")
        ui.button("号码一致，确认配对", true) { confirming = true; confirm() }
        ui.button("取消配对") {
            generation++; busy = false
            confirming = false; main.removeCallbacksAndMessages(null)
            val item = pending!!; pending = null; show()
            work({ network!!.call("cancel", JSONObject().put("id", item.getString("id")), item.getString("secret")) }) { status.text = "已取消配对" }
        }
    }
    private fun confirm() {
        val item = pending ?: return
        work({ network!!.call("confirm", JSONObject().put("id", item.getString("id")), item.getString("secret")) }) {
            if (it.optString("status") == "paired") {
                TransferStore.pair(this, endpoint!!, it); pending = null; confirming = false; show(); status.text = "已关联电脑"
            } else {
                status.text = "等待电脑确认相同号码…"
                main.postDelayed({ if (confirming && alive) confirm() }, 1500)
            }
        }
    }
    private fun check(config: JSONObject) {
        if (busy) return
        network?.close(); network = TransferNetwork(config.getString("origin"), config.getString("pin"))
        status.text = "正在检查连接…"
        work({ network!!.call("poll", token = config.getString("token")) }) { status.text = "电脑连接正常" }
    }
    override fun onDestroy() {
        alive = false; confirming = false; main.removeCallbacksAndMessages(null)
        network?.close(); executor.shutdownNow(); super.onDestroy()
    }
}
