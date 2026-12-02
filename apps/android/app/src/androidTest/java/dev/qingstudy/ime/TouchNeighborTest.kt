//! 真实输入框使用键内相对坐标回放，验证邻键候选对应的英文释义与实际提交。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

class TouchNeighborTest {
    @Test fun nearMFromNOffersMomAndPreservesTheTypedLetters() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val prefs = Preferences.read(context)
        val firstIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val editor = By.desc("手机测试输入框")
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        try {
            Preferences.save(context, JSONObject().put("editorMode", "chinese").put("learning", false))
            device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            device.pressHome()
            assertTrue(device.wait(Until.gone(editor), 10000))
            device.executeShellCommand("am start -W -f 0x10008000 -n dev.qingstudy.ime.test/dev.qingstudy.ime.PhoneFixtureActivity --es mode text")
            device.waitForIdle()
            requireNotNull(device.wait(Until.findObject(editor), 15000)).click()
            assertTrue(device.wait(Until.hasObject(By.desc("按键 空格").enabled(true)), 30000))
            device.waitForKeyboardGeometry()
            fun tap(key: Char, xFraction: Float = 0.5f) {
                val rect = device.findObject(By.desc("按键 $key")).visibleBounds
                assertTrue(device.click(rect.left + (rect.width() * xFraction).toInt(), rect.centerY()))
            }
            tap('n', 0.95f)
            "ama".forEach { tap(it) }
            assertTrue(device.wait(Until.hasObject(By.desc("手机测试输入框").text("nama")), 5000))
            val mom = By.desc(Pattern.compile("候选 妈妈，.*mom.*")).enabled(true)
            device.wait(Until.findObject(mom), 5000)!!.click()
            assertTrue(device.wait(Until.hasObject(By.desc("手机测试输入框").text("妈妈")), 5000))
            "nihao".forEach { tap(it) }
            val hello = By.desc(Pattern.compile("候选 你好，.*hello.*")).enabled(true)
            device.wait(Until.findObject(hello), 5000)!!.click()
            assertTrue(device.wait(Until.hasObject(By.desc("手机测试输入框").text("妈妈你好")), 5000))
        } finally {
            Preferences.save(context, prefs)
            device.executeShellCommand("ime set $firstIme")
        }
    }
}
