//! 公开数据按 APK 身份和文件状态缓存；跨进程锁、内容校验及原子替换保护升级与中断。
package dev.qingstudy.ime

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipFile

object EngineAssets {
    @Synchronized fun prepare(context: Context): File {
        val app = context.createDeviceProtectedStorageContext()
        val root = File(app.filesDir, "engine-v1").apply { mkdirs() }
        RandomAccessFile(File(root, ".asset-install.lock"), "rw").use { lockFile ->
            lockFile.channel.lock().use {
                val apk = File(app.applicationInfo.sourceDir)
                val identity = "${apk.absolutePath}:${apk.length()}:${apk.lastModified()}"
                val record = AtomicFile(File(root, ".asset-manifest.json"))
                val previous = runCatching { record.openRead().bufferedReader().use { JSONObject(it.readText()) } }.getOrDefault(JSONObject())
                val names = listOf("dict.tsv", "glossary-en.tsv", "english.tsv", "glossary-zh.tsv", "emoji-zh.tsv", "emoji-en.tsv", "lm.qj", "levels-en.tsv", "mobile-common.tsv") +
                    app.assets.list("engine/domains").orEmpty().filter { it.endsWith(".tsv") }.map { "domains/$it" }
                val state = previous.optJSONObject("files") ?: JSONObject()
                if (previous.optString("apk") == identity && names.all { name ->
                    val file = File(root, name)
                    val saved = state.optJSONObject(name)
                    file.isFile && saved != null && file.length() == saved.optLong("size", -1) && file.lastModified() == saved.optLong("modified", -1)
                }) return root
                val installed = JSONObject()
                ZipFile(apk).use { zip ->
                    for (name in names) {
                        val entry = checkNotNull(zip.getEntry("assets/engine/$name")) { "缺少公开数据：$name" }
                        val target = File(root, name)
                        target.parentFile!!.mkdirs()
                        val temporary = File.createTempFile("asset-", ".tmp", target.parentFile)
                        try {
                            val checksum = CRC32()
                            var size = 0L
                            zip.getInputStream(entry).use { input -> temporary.outputStream().use { output ->
                                val bytes = ByteArray(64 * 1024)
                                while (true) {
                                    val count = input.read(bytes)
                                    if (count < 0) break
                                    output.write(bytes, 0, count); checksum.update(bytes, 0, count); size += count
                                }
                                output.fd.sync()
                            } }
                            check(size == entry.size && checksum.value == entry.crc) { "公开数据校验失败：$name" }
                            check(temporary.renameTo(target)) { "无法更新公开数据：$name" }
                            installed.put(name, JSONObject().put("size", size).put("modified", target.lastModified()))
                        } finally { temporary.delete() }
                    }
                }
                val output = record.startWrite()
                try {
                    output.write(JSONObject().put("apk", identity).put("files", installed).toString().toByteArray(Charsets.UTF_8))
                    record.finishWrite(output)
                } catch (error: Throwable) { record.failWrite(output); throw error }
            }
        }
        return root
    }
}
