//! 设置与输入法进程共用一个原子文件，解锁前读取默认值。
package dev.qingstudy.ime

import android.content.Context
import android.os.UserManager
import android.util.AtomicFile
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile

object Preferences {
    // AtomicFile.openRead() 可能清理未提交的 .new。读、改、写都走同一把锁。
    // 同进程先串行进入，避免 Java 通道抛出 OverlappingFileLockException。
    @Synchronized private fun <T> locked(context: Context, action: (AtomicFile) -> T): T {
        val dir = context.filesDir
        return RandomAccessFile(File(dir, "settings.lock"), "rw").use { lock ->
            lock.channel.lock().use { action(AtomicFile(File(dir, "settings.json"))) }
        }
    }

    private fun snapshot(file: AtomicFile): JSONObject = try {
        JSONObject(file.readFully().toString(Charsets.UTF_8))
    } catch (missing: FileNotFoundException) {
        if (file.baseFile.exists()) throw missing
        JSONObject()
    } catch (_: JSONException) {
        // 与旧版一致，旧文件格式无效时允许从默认值重新保存。
        JSONObject()
    }

    fun read(context: Context): JSONObject {
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return JSONObject()
        return runCatching { locked(context, ::snapshot) }.getOrElse { JSONObject() }
    }

    private fun write(file: AtomicFile, json: JSONObject) {
        val data = json.toString().toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(data)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    // 整体写入仅用于创建或恢复完整快照。实际操作只修改本次涉及的字段。
    fun save(context: Context, json: JSONObject) = locked(context) { write(it, json) }
    internal fun put(context: Context, key: String, value: Any) = edit(context) { it.put(key, value) }
    internal fun edit(context: Context, change: (JSONObject) -> Unit) = locked(context) { file ->
        val current = snapshot(file)
        change(current)
        write(file, current)
    }

    fun engine(context: Context, privateInput: Boolean): String {
        val unlocked = context.getSystemService(UserManager::class.java).isUserUnlocked
        return read(context).put("directory", if (unlocked) File(context.filesDir, "learning").absolutePath else "")
            .put("private", privateInput || !unlocked).toString()
    }
}
