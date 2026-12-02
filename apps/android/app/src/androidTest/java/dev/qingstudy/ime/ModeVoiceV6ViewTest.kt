//! V6 状态和手势契约：正常英文不被恢复提示干扰，三向动作与原位结束分离。
package dev.qingstudy.ime

import android.view.View
import android.view.ViewGroup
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

    @Test fun centreRequiresUpwardIntentAndRightNeverUsesHostSend() = inst.runOnMainSync {
        val panel = VoicePanelView(inst.targetContext) { _, _ -> }
        panel.mode(true, "发送")
        panel.measure(View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY))
        panel.layout(0, 0, 540, 420)
        assertEquals("cancel", panel.hover(40f, 80f))
        assertEquals("organize", panel.hover(270f, 200f))
        assertEquals("finish", panel.hover(270f, 405f))
        assertEquals("newline", panel.hover(500f, 80f))
        assertEquals("finish", panel.hover(270f, 405f))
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
