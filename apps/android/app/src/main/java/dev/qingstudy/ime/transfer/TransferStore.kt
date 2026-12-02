//! 独立的互传配置和接收记录；原子写入与文件锁隔离设置进程和输入法进程。
package dev.qingstudy.ime

import android.content.Context
import android.os.UserManager
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

object TransferStore {
    private fun <T> locked(context: Context, block: (File) -> T): T = synchronized(this) {
        check(context.getSystemService(UserManager::class.java).isUserUnlocked) { "请先解锁手机" }
        val directory = File(context.noBackupFilesDir, "transfer").apply { mkdirs() }
        RandomAccessFile(File(directory, "lock"), "rw").use { file -> file.channel.lock().use { block(directory) } }
    }
    private fun read(directory: File, name: String) = runCatching {
        JSONObject(AtomicFile(File(directory, name)).openRead().bufferedReader().use { it.readText() })
    }.getOrElse { JSONObject() }
    private fun write(directory: File, name: String, value: JSONObject) {
        val file = AtomicFile(File(directory, name)); val output = file.startWrite()
        try { output.write(value.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }
    fun config(context: Context): JSONObject = runCatching { locked(context) { read(it, "device.json") } }.getOrElse { JSONObject() }
    fun pair(context: Context, endpoint: TransferEndpoint, result: JSONObject) = locked(context) {
        write(it, "device.json", JSONObject().put("origin", endpoint.origin).put("pin", endpoint.pin)
            .put("token", result.getString("token")).put("device", result.getString("device")).put("enabled", true))
        write(it, "inbox.json", JSONObject())
    }
    fun enabled(context: Context, value: Boolean) = locked(context) {
        write(it, "device.json", read(it, "device.json").put("enabled", value))
    }
    fun forget(context: Context) = locked(context) { write(it, "device.json", JSONObject()); write(it, "inbox.json", JSONObject()) }
    fun inbox(context: Context): JSONObject = runCatching { locked(context) { read(it, "inbox.json") } }.getOrElse { JSONObject() }
    fun receive(context: Context, token: String, messages: JSONArray) = locked(context) {
        val config = read(it, "device.json")
        if (config.optString("token") != token || !config.optBoolean("enabled")) return@locked
        val inbox = read(it, "inbox.json")
        val seen = inbox.optJSONArray("seen") ?: JSONArray()
        val ids = (0 until seen.length()).map { index -> seen.getString(index) }.toMutableList()
        val items = inbox.optJSONArray("items") ?: JSONArray()
        val values = (0 until items.length()).map { index -> items.getJSONObject(index) }.toMutableList()
        for (index in 0 until messages.length()) {
            val message = messages.getJSONObject(index)
            val id = message.getString("id"); val text = message.getString("text")
            if (id in ids || text.length > 16384 || text.isBlank()) continue
            ids.add(id); values.add(message); inbox.put("notice", id)
        }
        inbox.put("seen", JSONArray(ids.takeLast(256))).put("items", JSONArray(values.takeLast(20)))
        if (inbox.toString() != read(it, "inbox.json").toString()) write(it, "inbox.json", inbox)
    }
    fun acknowledge(context: Context) = locked(context) {
        write(it, "inbox.json", read(it, "inbox.json").put("notice", ""))
    }
    fun clear(context: Context) = locked(context) {
        write(it, "inbox.json", read(it, "inbox.json").put("items", JSONArray()).put("notice", ""))
    }
}
