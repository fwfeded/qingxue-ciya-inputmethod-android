//! 跨系统输入法窗口注入两指触屏事件，在宿主编辑框读取最终拼音。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Point
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRolloverWindowTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)

    @Test fun bothLiftOrdersReachTheHostAsAs() {
        val context = inst.targetContext
        val saved = Preferences.read(context)
        val ime = device.executeShellCommand("settings get secure default_input_method").trim()
        val editor = By.desc("手机测试输入框")
        val info = inst.uiAutomation.serviceInfo
        val originalFlags = info.flags
        try {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            inst.uiAutomation.serviceInfo = info
            Preferences.save(context, JSONObject().put("editorMode", "chinese").put("learning", false))
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            device.executeShellCommand("am start -W -f 0x10008000 -n dev.qingstudy.ime.test/dev.qingstudy.ime.PhoneFixtureActivity --es mode text")
            requireNotNull(device.wait(Until.findObject(editor), 15000)).click()
            device.waitForKeyboardGeometry()
            fun center(key: String) = requireNotNull(device.findObject(By.desc("按键 $key").enabled(true))).visibleCenter
            val points = listOf(center("a"), center("s"))
            var expected = ""
            for (reverse in listOf(false, true, false, true)) {
                val start = SystemClock.uptimeMillis()
                send(start, MotionEvent.ACTION_DOWN, listOf(0), points)
                send(start, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(0, 1), points)
                val firstUp = if (reverse) 1 else 0
                send(start, MotionEvent.ACTION_POINTER_UP or (firstUp shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(0, 1), points)
                send(start, MotionEvent.ACTION_UP, listOf(1 - firstUp), points)
                expected += "as"
                assertTrue("宿主应显示 $expected，实际 ${device.findObject(editor)?.text}",
                    device.wait(Until.hasObject(By.desc("手机测试输入框").text(expected)), 5000))
            }
        } finally {
            Preferences.save(context, saved)
            device.executeShellCommand("ime set $ime")
            info.flags = originalFlags
            inst.uiAutomation.serviceInfo = info
        }
    }

    private fun send(start: Long, action: Int, ids: List<Int>, points: List<Point>) {
        val properties = ids.map { id -> MotionEvent.PointerProperties().apply {
            this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER
        } }.toTypedArray()
        val coords = ids.map { id -> MotionEvent.PointerCoords().apply {
            x = points[id].x.toFloat(); y = points[id].y.toFloat(); pressure = 1f; size = 1f
        } }.toTypedArray()
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, ids.size,
            properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { assertTrue(inst.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        SystemClock.sleep(18)
    }
}
