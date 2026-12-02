//! 专用附件私有目录；随机文件名与原子元数据，不接触模型、词库或聊天草稿。
package dev.qingstudy.ime

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID

object TransferFiles {
    const val LIMIT = 100L * 1024 * 1024
    fun directory(context: Context) = File(context.noBackupFilesDir, "transfer-files").apply { mkdirs() }
    private fun identifier(value: String): String { require(value.matches(Regex("[a-f0-9]{32}"))); return value }
    fun data(context: Context, id: String) = File(directory(context), identifier(id) + ".bin")
    fun partial(context: Context, id: String) = File(directory(context), identifier(id) + ".part")
    private fun <T> locked(context: Context, block: () -> T): T = synchronized(this) {
        RandomAccessFile(File(directory(context), "lock"), "rw").use { it.channel.lock().use { block() } }
    }
    private fun readRecords(context: Context): List<JSONObject> =
        directory(context).listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{32}\\.json")) }.mapNotNull {
            runCatching { JSONObject(it.readText()).takeIf { record -> data(context, record.getString("id")).isFile } }.getOrNull()
        }.sortedByDescending { it.optLong("received") }
    fun records(context: Context): List<JSONObject> = locked(context) { readRecords(context) }
    fun record(context: Context, id: String) = records(context).firstOrNull { it.optString("id") == id } ?: error("附件已清理，请重新接收")
    fun store(context: Context, item: JSONObject, part: File) = locked(context) {
        val id = identifier(item.getString("id"))
        val records = readRecords(context).filter { it.optString("id") != id }
        check(records.size < 20 && records.sumOf { it.optLong("size") } + part.length() <= 2 * LIMIT) { "手机附件已满，请先保存并清理旧附件" }
        check(part.canonicalFile == partial(context, id).canonicalFile && part.length() == item.getLong("size"))
        check(part.renameTo(data(context, id))) { "保存附件失败" }
        val claimed = item.optString("mime", "application/octet-stream")
        val meta = JSONObject(item.toString()).put("received", System.currentTimeMillis())
            .put("mime", imageMime(data(context, id)) ?: claimed.takeUnless { it.startsWith("image/") } ?: "application/octet-stream")
        val file = AtomicFile(File(directory(context), "$id.json")); val out = file.startWrite()
        try { out.write(meta.toString().toByteArray()); file.finishWrite(out) }
        catch (error: Exception) { file.failWrite(out); data(context, id).delete(); throw error }
    }
    fun remove(context: Context, id: String) = locked(context) {
        context.revokeUriPermission(uri(context, id), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        data(context, id).delete(); partial(context, id).delete(); File(directory(context), identifier(id) + ".json").delete()
    }
    fun uri(context: Context, id: String): Uri = Uri.parse("content://${context.packageName}.transfer/${identifier(id)}")
    fun imageMime(file: File): String? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outMimeType?.takeIf { it in setOf("image/png", "image/jpeg", "image/webp") && options.outWidth > 0 && options.outHeight > 0 && options.outWidth.toLong() * options.outHeight <= 32_000_000 }
    }
    fun prepare(context: Context, uri: Uri): Pair<JSONObject, File> {
        val resolver = context.contentResolver
        var name = "手机文件"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0).orEmpty().replace(Regex("[/\\\\\\p{Cntrl}]"), "_").take(180).ifBlank { "手机文件" }
                if (!it.isNull(1)) check(it.getLong(1) <= LIMIT) { "单个文件不能超过 100 MiB" }
            }
        }
        val id = UUID.randomUUID().toString().replace("-", "")
        val file = partial(context, id); val digest = MessageDigest.getInstance("SHA-256"); var total = 0L
        try {
            resolver.openInputStream(uri)?.use { input -> file.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    check(!Thread.currentThread().isInterrupted) { "已取消读取" }
                    val count = input.read(buffer); if (count < 0) break
                    total += count; check(total <= LIMIT && file.parentFile!!.usableSpace > 1024 * 1024) { "文件超过 100 MiB 或存储空间不足" }
                    output.write(buffer, 0, count); digest.update(buffer, 0, count)
                }
            } } ?: error("无法读取所选文件")
            val mime = resolver.getType(uri).orEmpty().takeIf { it.matches(Regex("[a-zA-Z0-9.+-]+/[a-zA-Z0-9.+-]+")) } ?: "application/octet-stream"
            return JSONObject().put("name", name).put("size", total).put("mime", mime)
                .put("sha256", digest.digest().joinToString("") { "%02x".format(it) }) to file
        } catch (error: Exception) { file.delete(); throw error }
    }
}
