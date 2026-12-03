//! V6 状态和手势契约：正常英文不被恢复提示干扰，三向动作与原位结束分离。
package dev.qingstudy.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import android.content.Intent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject

class ModeVoiceV6ViewTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun nodes(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) } else emptyList()

    @Test fun unmatchedEnglishOffersRecoveryButNormalEnglishDoesNot() = inst.runOnMainSync {
        val events = mutableListOf<String>()
        val keyboard = KeyboardView(inst.targetContext) { action, _ -> events.add(action) }
        keyboard.render(Frame("jingdong", emptyList(), "", false, english = true))
        assertTrue(nodes(keyboard).any { it.contentDescription == "输入模式 英 · 英文" })
        val recovery = nodes(keyboard).firstOrNull { it.contentDescription == "切回中文，保留拼音" }
        assertNotNull("无英文匹配时应明确提示恢复中文", recovery)
        recovery!!.performClick(); assertEquals("english", events.last())
        keyboard.render(Frame("hello", listOf("hello" to "你好"), "", false, english = true))
        assertFalse(nodes(keyboard).any { it.contentDescription == "切回中文，保留拼音" })
        keyboard.render(Frame("nihao", listOf("你好" to "hello"), "", false))
        assertTrue(nodes(keyboard).any { it.contentDescription == "输入模式 中 · 全拼" })
    }

    @Test fun fanFacesAndGapsMatchPreviewInPortraitAndLandscape() = inst.runOnMainSync {
        val commands = mutableListOf<String>()
        val panel = VoicePanelView(inst.targetContext) { command, _ -> commands.add(command) }
        panel.mode(true, "发送")
        for ((width, height) in listOf(540 to 420, 320 to 194, 800 to 160)) {
            panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, width, height)
            fun hit(x: Int, y: Int) = panel.hover(x * width / 360f, y * height / 235f)
            // 从左到右横穿三片扇面和两道缝，再穿过中片的内外弧。
            assertEquals("cancel", hit(84, 137))
            assertEquals("cancel", hit(126, 122))
            assertEquals("finish", hit(130, 121))
            assertEquals("organize", hit(134, 120))
            assertEquals("organize", hit(180, 116))
            assertEquals("organize", hit(226, 120))
            assertEquals("finish", hit(230, 121))
            assertEquals("newline", hit(234, 122))
            assertEquals("newline", hit(276, 137))
            assertEquals("finish", hit(180, 84))
            assertEquals("organize", hit(180, 88))
            assertEquals("organize", hit(180, 143))
            assertEquals("finish", hit(180, 147))
            assertEquals("finish", hit(15, 30))
            assertEquals("finish", hit(345, 30))
            assertEquals("finish", hit(180, 224))
            assertEquals("finish", hit(-1, 130))
        }
        assertTrue("移动手指不能执行动作", commands.isEmpty())
        val labels = listOf("撤回本次语音", "整理本次语音，先核对原文", "插入换行", "松手结束")
        labels.forEach { label ->
            val button = nodes(panel).single { it.contentDescription == label }
            assertTrue(button.isFocusable && button.isClickable)
            button.performClick()
        }
        assertEquals(listOf("cancel", "organize", "newline", "finish"), commands)
    }

    @Test fun onlySelectedFaceGainsFillAndItsReleaseHint() = inst.runOnMainSync {
        val panel = VoicePanelView(inst.targetContext) { _, _ -> }
        panel.mode(true, "搜索")
        panel.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(235, View.MeasureSpec.EXACTLY))
        panel.layout(0, 0, 360, 235)
        val bitmap = Bitmap.createBitmap(360, 235, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        fun colors(): List<Int> {
            panel.draw(canvas)
            // 在扇面内部、图标文字上方取样。
            return listOf(bitmap.getPixel(84, 120), bitmap.getPixel(180, 99), bitmap.getPixel(276, 120))
        }
        val idle = colors()
        val points = listOf(84f to 137f, 180f to 116f, 276f to 137f)
        val hints = listOf("松手撤回本次语音", "松手整理，先核对原文", "松手插入换行")
        fun hasText(hint: String) = nodes(panel).any { it is TextView && it.text.toString() == hint }
        points.forEachIndexed { selected, (x, y) ->
            panel.hover(x, y)
            assertTrue(hasText(hints[selected]))
            val current = colors()
            assertEquals(listOf(selected), current.indices.filter { current[it] != idle[it] })
        }
        panel.hover(180f, 224f)
        assertTrue(hasText("滑向操作，松手确认"))
        assertEquals(idle, colors())
    }
    @Test fun realEditorModePreferenceAndRecoveryKeepPinyin() {
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val saved = Preferences.read(context)
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        fun key(desc: String) = device.wait(Until.findObject(By.desc(desc).enabled(true)),30000) ?: error(desc)
        fun start() {
            context.startActivity(Intent(context,TryInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.wait(Until.findObject(By.res("dev.qingstudy.ime","test_input")),10000)!!.click()
            key("按键 空格")
        }
        try {
            Preferences.save(context, JSONObject().put("editorMode","chinese"))
            device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            start(); key("工具 english").click()
            device.executeShellCommand("input text jingdong")
            key("切回中文，保留拼音").click()
            assertTrue(device.wait(Until.hasObject(By.desc(java.util.regex.Pattern.compile("候选 京东，.*"))),10000))
            key("按键 空格").click()
            assertEquals("京东",device.findObject(By.res("dev.qingstudy.ime","test_input")).text)
            key("工具 english").click()
            start(); device.executeShellCommand("input text wanshang")
            assertTrue(device.wait(Until.hasObject(By.desc(java.util.regex.Pattern.compile("候选 晚上，.*"))),10000))
            device.pressKeyCode(android.view.KeyEvent.KEYCODE_ESCAPE)
            Preferences.save(context,JSONObject().put("editorMode","remember"))
            key("工具 english").click(); start(); device.executeShellCommand("input text jingdong")
            key("切回中文，保留拼音")
        } finally { Preferences.save(context,saved); device.pressBack() }
    }
}
