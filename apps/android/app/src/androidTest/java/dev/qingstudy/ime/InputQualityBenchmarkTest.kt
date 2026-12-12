//! 同一固定语料在已安装发行包回放；分别记录 JNI 逐键和 Worker 初始化，不写学习数据。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class InputQualityBenchmarkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun startWorker(): Double {
        val ready = CountDownLatch(1)
        var error: String? = null
        val start = System.nanoTime()
        val worker = EngineWorker(context) { error = it; ready.countDown() }
        try {
            assertTrue("引擎初始化超时", ready.await(60, TimeUnit.SECONDS))
            assertNull(error)
            return (System.nanoTime() - start) / 1e6
        } finally { worker.close() }
    }
    @Test fun fixedCorpusOnInstalledEngine() {
        val args = InstrumentationRegistry.getArguments()
        assertEquals("显式基准参数", "true", args.getString("quality_bench"))
        val external = context.getExternalFilesDir(null)!!
        val cases = JSONArray(File(external, "quality-cases.json").readText())
        assertTrue("回放语料不能为空", cases.length() > 0)
        val startup = JSONArray()
        repeat(3) { startup.put(startWorker()) }
        val directory = File(context.createDeviceProtectedStorageContext().filesDir, "engine-v1")
        val handle = NativeBridge.create(directory.absolutePath)
        assertNotEquals(0L, handle)
        val results = JSONArray()
        try {
            NativeBridge.step(handle, "configure", "{\"mixed\":true,\"learning\":false}")
            for (index in 0 until cases.length()) {
                val case = cases.getJSONObject(index)
                NativeBridge.step(handle, "reset", "")
                val times = JSONArray()
                var frame = JSONObject()
                for (letter in case.getString("keys")) {
                    val start = System.nanoTime()
                    frame = JSONObject(NativeBridge.step(handle, "input", letter.toString()))
                    times.put((System.nanoTime() - start) / 1e6)
                }
                results.put(JSONObject(case.toString()).put("candidates", frame.getJSONArray("candidates")).put("keyMs", times))
            }
        } finally { NativeBridge.close(handle) }
        File(external, "quality-results.json").writeText(JSONObject().put("startupMs", startup).put("cases", results).toString())
        assertEquals(cases.length(), results.length())
    }
    @Test fun sentenceSelectionLeavesNoUnconsumedInitials() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("quality_bench") == "true")
        val external = requireNotNull(context.getExternalFilesDir(null))
        val cases = JSONArray(File(external, "quality-cases.json").readText())
        startWorker()
        val directory = File(context.createDeviceProtectedStorageContext().filesDir, "engine-v1")
        val handle = NativeBridge.create(directory.absolutePath)
        assertNotEquals(0L, handle)
        val selected = JSONArray()
        val residues = mutableListOf<String>()
        val categories = setOf("full", "mixed", "initials", "sentence", "abbreviation", "new-sentence",
            "new-abbreviation", "swap", "repeat", "near", "miss")
        try {
            fun step(action: String, value: String = "") = JSONObject(NativeBridge.step(handle, action, value))
                .also { assertFalse(it.toString(), it.has("error")) }
            step("configure", JSONObject().put("mixed", true).put("learning", false).toString())
            for (i in 0 until cases.length()) {
                val row = cases.getJSONObject(i)
                if (row.getString("category") !in categories) continue
                val expected = row.getJSONArray("expected").getString(0)
                step("reset")
                val keys = row.getString("keys")
                val list = step("input", keys).getJSONArray("candidates")
                val index = (0 until list.length()).firstOrNull { list.getJSONObject(it).getString("text") == expected } ?: continue
                val result = step("select", index.toString())
                assertEquals(keys, expected, result.getString("commit"))
                val left = result.getString("input")
                selected.put(JSONObject().put("id", row.getString("id")).put("left", left))
                if (left.isNotEmpty()) residues.add("$keys → $left")
            }
        } finally { NativeBridge.close(handle) }
        File(external, "quality-selections.json").writeText(selected.toString())
        assertTrue("至少选中一条完整语料", selected.length() > 0)
        assertTrue("整句上屏后仍有拼音 $residues", residues.isEmpty())
    }

    @Test fun workerReloadKeepsValidatedAssetFiles() {
        startWorker()
        val root = File(context.createDeviceProtectedStorageContext().filesDir, "engine-v1")
        val tracked = listOf(File(root, "dict.tsv"), File(root, "lm.qj"))
        val times = tracked.map { it.lastModified() }
        Thread.sleep(1100)
        startWorker()
        assertEquals("同一发行包重建不应重复覆盖已校验的公开词库", times, tracked.map { it.lastModified() })
    }

    @Test fun missingTruncatedAndStaleAssetsRecoverWithoutTouchingOtherFiles() {
        val root = EngineAssets.prepare(context)
        val name = "emoji-en.tsv"
        val expected = context.assets.open("engine/$name").use { it.readBytes() }
        val file = File(root, name)
        val sentinel = File(root, ".quality-user-sentinel")
        assertFalse(sentinel.exists())
        sentinel.writeText("preserve unrelated files")
        try {
            assertTrue(file.delete())
            EngineAssets.prepare(context)
            assertArrayEquals(expected, file.readBytes())
            file.writeText("interrupted install")
            EngineAssets.prepare(context)
            assertArrayEquals(expected, file.readBytes())
            val manifest = File(root, ".asset-manifest.json")
            manifest.writeText(JSONObject(manifest.readText()).put("apk", "previous-apk").toString())
            EngineAssets.prepare(context)
            assertArrayEquals(expected, file.readBytes())
            manifest.writeText("{broken")
            EngineAssets.prepare(context)
            assertArrayEquals(expected, file.readBytes())
            assertEquals("preserve unrelated files", sentinel.readText())
        } finally { sentinel.delete() }
    }

    @Test fun concurrentAssetInitializationUsesOneValidatedInstallation() {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val tasks = (0..2).map { pool.submit<File> { EngineAssets.prepare(context) } }
            val roots = tasks.map { it.get(30, TimeUnit.SECONDS) }
            assertTrue(roots.all { it == roots.first() })
            val root = roots.first()
            assertTrue(JSONObject(File(root, ".asset-manifest.json").readText()).getJSONObject("files").has("mobile-common.tsv"))
            assertTrue(root.listFiles()!!.none { it.name.startsWith("asset-") && it.name.endsWith(".tmp") })
        } finally { pool.shutdownNow() }
    }
}
