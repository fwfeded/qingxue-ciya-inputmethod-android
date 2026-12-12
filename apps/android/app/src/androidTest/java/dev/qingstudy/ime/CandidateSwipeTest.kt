package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Point
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

class CandidateSwipeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val saved = Preferences.read(context)
    private val editor get() = By.desc("手机测试输入框")
    private val firstIme = device.executeShellCommand("settings get secure default_input_method").trim()
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    @After fun restore() {
        Preferences.save(context, saved)
        device.executeShellCommand("ime set $firstIme")
    }

    private fun open(glosses: Boolean = true) {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        Preferences.save(context, JSONObject().put("editorMode", "chinese").put("learningLanguage", if (glosses) "en" else "off"))
        device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
        device.executeShellCommand("ime enable dev.qingstudy.ime/.PrototypeIme")
        device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
        device.pressHome()
        assertTrue(device.wait(Until.gone(editor), 10000))
        device.executeShellCommand("am start -W -f 0x10008000 -n dev.qingstudy.ime.test/dev.qingstudy.ime.PhoneFixtureActivity --es mode text")
        device.waitForIdle()
        requireNotNull(device.wait(Until.findObject(editor), 15000)).click()
        device.waitForKeyboardGeometry()
    }

    private fun type(text: String) { device.executeShellCommand("input text $text") }
    private fun candidate(word: String) = requireNotNull(device.wait(Until.findObject(
        By.desc(Pattern.compile("候选 ${Pattern.quote(word)}，.*")).enabled(true)), 10000)) { "缺少候选 $word" }
    private fun expect(text: String) = assertTrue("编辑器应为 $text", device.wait(Until.hasObject(editor.text(text)), 5000))

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("glossEvidence") == "true") {
            assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null), "gloss-$name.png")))
        }
    }

    private fun panelAndSwipe(word: String, sense: String, originalButton: String, image: String) {
        val item = candidate(word)
        capture("$image-strip")
        assertTrue(item.contentDescription.toString(), item.contentDescription.toString().substringAfter('，').split(" · ").first() == sense)
        item.longClick()
        assertTrue(device.wait(Until.hasObject(By.text("完整释义")), 5000))
        assertTrue(device.hasObject(By.text(word)))
        assertTrue(device.wait(Until.hasObject(By.text(Pattern.compile(Pattern.quote(sense) + "(; .*)?"))), 4000))
        assertTrue(device.hasObject(By.desc(originalButton)))
        capture("$image-panel")
        device.findObject(By.desc("工具 close")).click()
        drag(word, expectedHint = "松手输入「$sense」") { capture("$image-drag") }
        expect(sense)
        capture("$image-commit")
    }

    private fun openEnglishPrefix() {
        open()
        requireNotNull(device.wait(Until.findObject(By.desc("工具 english").enabled(true)), 5000)).click()
        type("peristal")
        candidate("peristalsis")
        candidate("peristaltic")
        device.findObject(By.desc("展开候选")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("收起候选")), 5000))
        // 展开区一行三列；第三项即使在横向候选栏外，也会在这里暴露。
        val words = device.findObjects(By.descStartsWith("候选 ")).map {
            it.contentDescription.toString().substringBefore('，').removePrefix("候选 ")
        }.toSet()
        assertEquals(setOf("peristalsis", "peristaltic"), words)
        device.findObject(By.desc("收起候选")).click()
    }

    @Test fun localReferenceLookupCanFillAndCommitAnEnglishCandidateAcrossProcesses() {
        val file = "keyboard-regression-${System.nanoTime()}.tsv"
        val installed = ReferenceBooks.importTsv(context, file, "addend\t加数".byteInputStream())
        try {
            open()
            device.findObject(By.desc("工具 english").enabled(true)).click()
            type("addend")
            val translated = By.desc("候选 addend，加数")
            val view = requireNotNull(device.wait(Until.findObject(translated), 12000)) { "离线词表未补充候选" }
            view.longClick()
            assertTrue(device.wait(Until.hasObject(By.text("完整释义")), 5000))
            assertTrue("已补充译词，面板不应继续提示暂无中文释义",
                device.wait(Until.gone(By.text("暂无中文释义")), 4000))
            val panel = device.findObject(By.clazz(android.widget.ScrollView::class.java))
            if (panel != null && !device.hasObject(By.text(file))) {
                panel.scrollUntil(androidx.test.uiautomator.Direction.DOWN, Until.hasObject(By.text(file)))
            }
            assertTrue("完整释义含来源", device.hasObject(By.text(file)))
            capture("addend-source")
            val back = device.wait(Until.findObject(By.desc("工具 close").enabled(true)), 2000)
            assertNotNull("滚动查看词典来源时应能直接返回键盘", back)
            back!!.click()
            drag("addend", expectedHint = "松手输入「加数」")
            expect("加数")
        } finally { ReferenceBooks.remove(context, installed.id) }
    }

    @Test fun installedDictionaryFillsAnInflectionInStripGridAndDetails() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("referencePacks") == "true")
        val pack = context.assets.open("reference/catalog.json").bufferedReader().use {
            ReferenceCatalog.parse(org.json.JSONArray(it.readText()), bundled = true).single { row -> row.id == "wikdict" }
        }
        val old = ReferenceBooks.installed(context).firstOrNull { it.id == pack.id }
        val staged = File.createTempFile("test-wikdict-", ".json.gz", context.cacheDir)
        try {
            if (old == null) {
                File(context.getExternalFilesDir(null), "reference-fixtures/wikdict.json.gz").inputStream().use {
                    ReferenceBooks.stage(pack, it, staged)
                }
                ReferenceDatabase(context).use { ReferenceBooks.importPacked(it, pack, staged) }
            } else if (!old.enabled) ReferenceBooks.setEnabled(context, pack.id, true)
            open()
            device.findObject(By.desc("工具 english").enabled(true)).click()
            type("addends")
            val translated = By.desc("候选 addends，加数")
            assertTrue("词形应补出原形的短译", device.wait(Until.hasObject(translated), 12000))
            device.findObject(By.desc("展开候选")).click()
            val until = SystemClock.uptimeMillis() + 5000
            while (device.findObjects(translated).size < 2 && SystemClock.uptimeMillis() < until) SystemClock.sleep(80)
            assertTrue("网格和候选条应同时补画", device.findObjects(translated).size >= 2)
            device.findObject(By.desc("收起候选")).click()
            assertTrue(device.wait(Until.hasObject(translated), 5000))
            panelAndSwipe("addends", "加数", "输入英文", "addends")
        } finally {
            staged.delete()
            if (old == null) ReferenceBooks.remove(context, pack.id)
            else if (!old.enabled) ReferenceBooks.setEnabled(context, pack.id, false)
        }
    }

    @Test fun irrigationShowsAndCommitsTheChineseCandidatesFirstSense() {
        open()
        type("shuiliguangai")
        panelAndSwipe("水利灌溉", "irrigation", "输入中文", "irrigation")
    }

    @Test fun colloquialPhraseCommitsItsEnglishGloss() {
        open()
        type("kaimai")
        panelAndSwipe("开麦", "turn on the mic", "输入中文", "kaimai")
    }

    @Test fun directionalWordKeepsLiteralGlossAndAllowsColloquialSense() {
        open()
        type("xiatou")
        val word = candidate("下头")
        assertEquals("below", word.contentDescription.toString().substringAfter('，').substringBefore(" · "))
        val bottom = requireNotNull(device.findObject(By.desc("按键 空格"))).visibleBounds.bottom
        word.longClick()
        val close = requireNotNull(device.wait(Until.findObject(By.desc("工具 close")), 5000)).visibleBounds
        val slang = By.desc("输入译词：a turn-off")
        if (!device.hasObject(slang)) device.swipe(close.centerX(), bottom - dp(8), close.centerX(), close.bottom + dp(4), 24)
        requireNotNull(device.wait(Until.findObject(slang), 5000)).click()
        expect("a turn-off")
        capture("xiatou-alternate-commit")
    }

    @Test fun peristalsisPrefixShowsAndCommitsTheNounSense() {
        openEnglishPrefix()
        panelAndSwipe("peristalsis", "蠕动", "输入英文", "peristalsis")
    }

    @Test fun peristalticPrefixShowsAndCommitsTheAdjectiveSense() {
        openEnglishPrefix()
        panelAndSwipe("peristaltic", "蠕动的", "输入英文", "peristaltic")
    }

    @Test fun englishCandidateInMixedInputUsesItsOwnLanguage() {
        open()
        type("peristalsis")
        panelAndSwipe("peristalsis", "蠕动", "输入英文", "mixed")
    }

    private fun drag(word: String, back: Boolean = false, holdFirst: Boolean = false, expectedHint: String,
                     whileArmed: () -> Unit = {}) {
        val start = candidate(word).visibleCenter
        val down = SystemClock.uptimeMillis()
        fun event(action: Int, dy: Int) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, start.x.toFloat(), (start.y + dp(dy)).toFloat(), 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(inst.uiAutomation.injectInputEvent(e, true)) } finally { e.recycle() }
        }
        event(MotionEvent.ACTION_DOWN, 0)
        try {
            if (holdFirst) SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 120L)
            event(MotionEvent.ACTION_MOVE, 32)
            assertTrue(expectedHint, device.wait(Until.hasObject(By.text(expectedHint)), 3000))
            whileArmed()
            if (back) {
                event(MotionEvent.ACTION_MOVE, 0)
                assertTrue(device.wait(Until.hasObject(By.text("松手取消")), 3000))
            }
        } finally { event(MotionEvent.ACTION_UP, if (back) 0 else 32) }
    }

    @Test fun bothLanguagesCommitFromTheTouchedCandidate() {
        open()
        type("mao")
        drag("猫", holdFirst = true, expectedHint = "松手输入「cat」")
        expect("cat")
        requireNotNull(device.wait(Until.findObject(By.desc("工具 english").enabled(true)), 5000)).click()
        type("cat")
        drag("cat", expectedHint = "松手输入「猫」")
        // Some existing spacing preferences insert a space at the English/Chinese boundary.
        val finalText = device.wait(Until.findObject(editor.textEndsWith("猫")), 5000)?.text
        assertTrue(finalText, finalText == "cat猫" || finalText == "cat 猫")
    }

    @Test fun returnAndHorizontalScrollPreserveCompositionThenTapCommitsOriginal() {
        open()
        type("mao")
        drag("毛", back = true, expectedHint = "松手输入「hair」")
        expect("mao")
        val start = candidate("毛").visibleCenter
        val viewport = requireNotNull(device.findObject(By.desc("展开候选"))).visibleBounds.left
        val right = Point(viewport - dp(6), start.y)
        val left = Point(dp(12), start.y)
        assertTrue(device.swipe(right.x, right.y, left.x, left.y, 18))
        expect("mao")
        assertTrue("候选栏应能横向浏览", device.findObject(By.descStartsWith("候选 毛，"))?.visibleCenter?.x != start.x)
        assertTrue(device.swipe(left.x, left.y, right.x, right.y, 18))
        candidate("毛").click()
        expect("毛")
    }

    @Test fun longPressChoosesSecondSense() {
        open()
        type("mao")
        val bottom = requireNotNull(device.findObject(By.desc("按键 空格"))).visibleBounds.bottom
        candidate("毛").longClick()
        val header = requireNotNull(device.wait(Until.findObject(By.desc("工具 close")), 5000)).visibleBounds
        val fur = By.desc("输入译词：fur")
        if (!device.hasObject(fur)) device.swipe(header.centerX(), bottom - dp(8), header.centerX(), header.bottom + dp(4), 24)
        requireNotNull(device.wait(Until.findObject(fur), 5000)).click()
        expect("fur")
    }

    @Test fun missingTranslationDoesNotCommitReadingOrConsumePinyin() {
        open(glosses = false)
        type("nihao")
        drag("你好", expectedHint = "此候选暂无译词")
        expect("nihao")
        candidate("你好").click()
        expect("你好")
    }

    @Test fun candidateReplacedBeforeLiftCannotCommitItsOldTranslation() {
        open()
        type("nihao")
        drag("你好", expectedHint = "松手输入「hello」") {
            type("ma")
            expect("nihaoma")
        }
        expect("nihaoma")
        assertFalse(device.hasObject(By.text("松手输入「hello」")))
    }
}
