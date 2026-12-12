//! 真实编辑器集中验证快速输入、重复尾键、补充释义和整句偏好持久化。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.regex.Pattern

class InputQualityUiTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext

    @Test fun rapidSentencesDuplicateTailAndTouchGlossCommitInRealEditor() {
        val saved = Preferences.read(context)
        val device = UiDevice.getInstance(inst)
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        try {
            Preferences.save(context, JSONObject())
            device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            for ((keys, expected) in listOf(
                "qingbazhesangewenjianyiqifaguolai" to "请把这三个文件一起发过来",
                "qingbazhesangewenjianyiqiffaguolai" to "请把这三个文件一起发过来",
                "mingtianzaoshangijudianjian" to "明天早上九点见",
                "buyaoshanchuyuanlaidewenian" to "不要删除原来的文件",
                "mingtianzaosgangjiudianjian" to "明天早上九点见",
                "wojtxqbj" to "我今天想去北京",
                "woxhybkf" to "我想喝一杯咖啡",
                "wjianyjshangcl" to "文件已经上传了",
                "wmenyjshangcl" to "我们已经上车了",
                "mfanbzpianfw" to "麻烦把照片发我",
                "zwwsykm" to "周五晚上有空吗",
                "jtwsnykm" to "今天晚上你有空吗",
                "nxianjqba" to "你先进去吧",
                "wshangwqzhaon" to "晚上我去找你",
                "jtxianbqgongsl" to "今天先不去公司了",
                "nikyxianjqdengw" to "你可以先进去等我",
                "zhegewentixuyaojiejuee" to "这个问题需要解决",
                "wommtj" to "我们明天见",
                "nxzfbm" to "你现在方便吗",
                "wgxdt" to "我刚下地铁",
                "womzklyx" to "我们再考虑一下",
                "yuandaima" to "源代码",
                "shouhuodizhi" to "收货地址"
            )) {
                device.executeShellCommand("am start -W -f 0x10008000 -n dev.qingstudy.ime.test/dev.qingstudy.ime.PhoneFixtureActivity --es mode text")
                device.wait(Until.findObject(By.desc("手机测试输入框")), 10000)!!.click()
                assertTrue(device.wait(Until.hasObject(By.desc("按键 空格").enabled(true)), 30000))
                if (keys == "yuandaima") {
                    keys.forEach { key -> device.wait(Until.findObject(By.desc("按键 $key").enabled(true)), 10000)!!.click() }
                } else device.executeShellCommand("input text $keys")
                assertTrue(expected, device.wait(Until.hasObject(By.desc(Pattern.compile("候选 ${Pattern.quote(expected)}，.*")).enabled(true)), 15000))
                if (keys == "yuandaima") assertTrue(device.wait(Until.hasObject(By.desc(Pattern.compile("候选 源代码，.*source code.*"))), 5000))
                device.takeScreenshot(File(context.getExternalFilesDir(null), "quality-$keys.png"))
                device.executeShellCommand("input keyevent 62")
                assertTrue("$keys 空格后应提交 $expected", device.wait(Until.hasObject(By.desc("手机测试输入框").text(expected)), 10000))
                // 连续紧接下一段，不能残留被纠正的尾字母或旧候选。
                device.executeShellCommand("input text nihao")
                assertTrue(device.wait(Until.hasObject(By.desc(Pattern.compile("候选 你好，.*hello.*"))), 10000))
                device.executeShellCommand("input keyevent 62")
                assertTrue(device.wait(Until.hasObject(By.desc("手机测试输入框").text(expected + "你好")), 10000))
            }
        } finally { Preferences.save(context, saved) }
    }

    @Test fun chosenSentenceAlternativeSurvivesRestartAndPrivacyKeepsLearningUnchanged() {
        verifyPreference("ninengbangwonayixiama", "你能帮我拿一下吗")
    }

    @Test fun abbreviationCanLearnTheAlternativeInsteadOfTheChatDefault() {
        verifyPreference("wgxdt", "我更新动态")
    }

    private fun verifyPreference(keys: String, wanted: String) {
        val root = File(context.cacheDir, "quality-learning-${UUID.randomUUID()}")
        check(root.mkdir())
        val engine = EngineAssets.prepare(context)
        var handle = NativeBridge.create(engine.absolutePath)
        fun step(action: String, value: String = "") = JSONObject(NativeBridge.step(handle, action, value))
        fun query(): JSONObject { step("reset"); return step("input", keys) }
        val settings = JSONObject().put("directory", root.absolutePath).put("learning", true).put("habitLearning", true)
        fun select() {
            val candidates = query().getJSONArray("candidates")
            val index = (0 until candidates.length()).first { candidates.getJSONObject(it).getString("text") == wanted }
            assertEquals(wanted, step("select", index.toString()).getString("commit"))
        }
        try {
            step("configure", settings.toString())
            assertNotEquals(wanted, query().getJSONArray("candidates").getJSONObject(0).getString("text"))
            repeat(3) { select() }
            NativeBridge.close(handle)
            handle = NativeBridge.create(engine.absolutePath)
            step("configure", settings.toString())
            assertEquals(wanted, query().getJSONArray("candidates").getJSONObject(0).getString("text"))
            step("configure", settings.put("private", true).toString()); step("flush")
            val file = File(root, "user-ngram.tsv")
            assertTrue(file.isFile)
            val before = file.readBytes()
            repeat(3) { select() }
            step("flush")
            assertArrayEquals(before, file.readBytes())
        } finally {
            NativeBridge.close(handle)
            check(root.canonicalFile.parentFile == context.cacheDir.canonicalFile)
            check(root.deleteRecursively())
        }
    }
}
