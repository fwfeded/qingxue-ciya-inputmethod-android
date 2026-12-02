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
