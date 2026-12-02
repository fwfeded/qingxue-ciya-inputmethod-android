//! 跨两次 instrumentation 与真实覆盖安装保存词库夹具；不清除用户原词库。
package dev.qingstudy.ime

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class MigrationDictionaryFixtureTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val state get() = File(context.getExternalFilesDir(null), "migration-dictionary.json")
    private fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    private fun exported(id: String): File {
        val file = File(context.cacheDir, "migration-export.tsv")
        DictionaryFiles.manage(context, "export", JSONObject().put("id", id).put("format", "tsv").put("path", file.absolutePath))
        return file
    }

    @Test fun prepareBeforeUpgrade() {
        check(!state.exists()) { "迁移夹具已存在，必须先完成或清理本轮验证" }
        val before = JSONArray(DictionaryFiles.manage(context, "list"))
        val source = File(context.cacheDir, "migration-example.tsv")
        source.writeText("青学迁移\tqing xue qian yi\t9000000\n")
        try {
            val row = DictionaryFiles.import(context, Uri.fromFile(source))
            val id = row.getString("id")
            val exported = exported(id)
            state.writeText(JSONObject().put("id", id).put("sha256", hash(exported)).put("previousCount", before.length()).toString())
            assertEquals(before.length() + 1, JSONArray(DictionaryFiles.manage(context, "list")).length())
            exported.delete()
        } finally { source.delete() }
    }

    @Test fun verifyAfterUpgrade() {
        val evidence = JSONObject(state.readText())
        assertEquals(evidence.getInt("previousCount") + 1, JSONArray(DictionaryFiles.manage(context, "list")).length())
        val file = exported(evidence.getString("id"))
        try { assertEquals("升级前后导出词库逐字节一致", evidence.getString("sha256"), hash(file)) }
        finally { file.delete() }
        val handle = NativeBridge.create(File(context.filesDir, "engine-v1").absolutePath)
        check(handle != 0L)
        try {
            NativeBridge.step(handle, "configure", Preferences.engine(context, true))
            NativeBridge.step(handle, "reset", "")
            val candidates = JSONObject(NativeBridge.step(handle, "input", "qingxueqianyi")).getJSONArray("candidates")
            assertTrue("迁移词库必须实际参与候选", (0 until candidates.length()).any { candidates.getJSONObject(it).getString("text") == "青学迁移" })
        } finally { NativeBridge.close(handle) }
    }

    @Test fun cleanupFixture() {
        val evidence = JSONObject(state.readText())
        DictionaryFiles.manage(context, "remove", JSONObject().put("id", evidence.getString("id")))
        assertEquals(evidence.getInt("previousCount"), JSONArray(DictionaryFiles.manage(context, "list")).length())
        assertTrue(state.delete())
    }
}
