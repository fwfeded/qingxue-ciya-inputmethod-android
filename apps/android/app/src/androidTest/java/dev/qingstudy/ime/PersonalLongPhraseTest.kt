// 设备上的真实随包词库与 JNI：长词重复分选、落盘、重建和英文释义。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class PersonalLongPhraseTest {
    @Test fun restoredPersonalPhrasesSurviveFullMixedAndInitialInput() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "personal-restore-" + UUID.randomUUID()).apply { check(mkdir()) }
        val assets = File(root, "engine").apply { check(mkdir()) }
        val learned = File(root, "learned").apply { check(mkdir()) }
        // 模拟已有的两次分选记录，不把这些用例添加进公共词库。
        val words = linkedMapOf(
            "青学输入法工具体验" to "qing xue shu ru fa gong ju ti yan",
            "晨光家庭采购清单" to "chen guang jia ting cai gou qing dan",
            "星河校园读书会" to "xing he xiao yuan du shu hui",
            "海棠社区志愿小组" to "hai tang she qu zhi yuan xiao zu",
            "银杏小区业主群" to "yin xing xiao qu ye zhu qun",
            "松林工作室会议室" to "song lin gong zuo shi hui yi shi",
            "山海旅行准备清单" to "shan hai lv xing zhun bei qing dan",
            "向日葵项目周报" to "xiang ri kui xiang mu zhou bao",
        )
        var handle = 0L
        try {
            for (name in listOf("dict.tsv", "mobile-common.tsv", "glossary-en.tsv", "english.tsv", "lm.qj")) {
                context.assets.open("engine/$name").use { input -> File(assets, name).outputStream().use(input::copyTo) }
            }
            File(learned, "user-words.tsv").writeText(words.entries.joinToString("") { (text, pinyin) ->
                "$text\t$pinyin\t100\n"
            })
            File(learned, "user-choices.tsv").writeText(words.entries.joinToString("") { (text, pinyin) ->
                pinyin.replace(" ", "") + "\t$text\t2\n"
            })
            handle = NativeBridge.create(assets.absolutePath)
            assertNotEquals(0L, handle)
            fun step(action: String, value: String = "") = JSONObject(NativeBridge.step(handle, action, value))
                .also { assertFalse(it.toString(), it.has("error")) }
            step("configure", JSONObject().put("directory", learned.absolutePath).put("learning", true)
                .put("habitLearning", false).put("mixed", true).toString())
            val misses = mutableListOf<String>()
            for ((text, pinyin) in words) {
                val syllables = pinyin.split(" ")
                val initials = syllables.joinToString("") { it.take(1) }
                for (keys in listOf(syllables.joinToString(""), initials, syllables.first() + initials.drop(1))) {
                    step("reset")
                    val frame = step("input", keys)
                    val first = frame.getJSONArray("candidates").getJSONObject(0).getString("text")
                    if (first != text) {
                        misses.add("$keys → $first")
                    } else {
                        val result = step("select", "0")
                        assertEquals(keys, text, result.getString("commit"))
                        assertEquals(keys, "", result.getString("input"))
                    }
                }
            }
            assertTrue("24 条个人短语回放，未首选 " + misses.size + " 条，" + misses, misses.isEmpty())
        } finally {
            if (handle != 0L) NativeBridge.close(handle)
            root.deleteRecursively()
        }
    }

    @Test fun repeatedSplitPhrasePersistsWithoutChangingGlosses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "personal-long-${UUID.randomUUID()}").apply { check(mkdir()) }
        val assets = File(root, "engine").apply { check(mkdir()) }
        val learned = File(root, "learned")
        for (name in listOf("dict.tsv", "glossary-en.tsv", "lm.qj")) {
            context.assets.open("engine/$name").use { input -> File(assets, name).outputStream().use(input::copyTo) }
        }
        var handle = NativeBridge.create(assets.absolutePath)
        assertTrue(handle != 0L)
        fun step(action: String, value: String = "") = JSONObject(NativeBridge.step(handle, action, value)).also { assertFalse(it.toString(), it.has("error")) }
        fun configure() { step("configure", JSONObject().put("directory", learned.absolutePath).put("learning", true).toString()) }
        fun choose(frame: JSONObject, word: String): JSONObject {
            val items = frame.getJSONArray("candidates")
            val i = (0 until items.length()).first { items.getJSONObject(it).getString("text") == word }
            return step("select", i.toString())
        }
        try {
            configure()
            repeat(2) {
                step("reset")
                val remainder = choose(step("input", "gaoxiaoshurufa"), "高效")
                assertEquals("shurufa", remainder.getString("input"))
                assertEquals("输入法", choose(remainder, "输入法").getString("commit"))
            }
            assertTrue(File(learned, "user-words.tsv").readText().contains("高效输入法"))
            NativeBridge.close(handle); handle = NativeBridge.create(assets.absolutePath); configure()
            for (keys in listOf("gaoxiaoshurufa", "gxsrf", "gaoxsrf")) {
                step("reset")
                val frame = step("input", keys)
                assertEquals(keys, "高效输入法", frame.getJSONArray("candidates").getJSONObject(0).getString("text"))
                assertEquals("高效输入法", step("select", "0").getString("commit"))
            }
            step("reset")
            val greeting = step("input", "nihao").getJSONArray("candidates")
            assertTrue((0 until greeting.length()).any {
                greeting.getJSONObject(it).getString("text") == "你好" &&
                    greeting.getJSONObject(it).getString("gloss").contains("hello")
            })
        } finally {
            if (handle != 0L) NativeBridge.close(handle)
            root.deleteRecursively()
        }
    }
}
