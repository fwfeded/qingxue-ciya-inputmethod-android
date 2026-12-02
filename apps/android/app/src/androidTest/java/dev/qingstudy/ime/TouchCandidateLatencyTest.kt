//! 系统触摸到可访问候选可见的端到端上界；不将 JNI 时间冒充界面延时。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

class TouchCandidateLatencyTest {
    @Test fun physicalTouchesReachCandidatesAndCommitWithoutLostKeys() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val saved = Preferences.read(context)
        val samples = JSONArray()
        // 诊断模式只去掉 UiAutomator 的全窗口空闲等待，不改产品或省略最终上屏断言。
        val noIdle = InstrumentationRegistry.getArguments().getString("touch_no_idle") == "true"
        val config = Configurator.getInstance()
        val savedIdle = config.waitForIdleTimeout
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        try {
            Preferences.save(context, JSONObject().put("editorMode","chinese"))
            device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            for ((keys, expected) in listOf("nihao" to "你好", "shouhuodizhi" to "收货地址", "wanshang" to "晚上", "wojintianxiangqubeijing" to "我今天想去北京", "zhegewentixuyaojiejuee" to "这个问题需要解决")) {
                device.executeShellCommand("am start -W -f 0x10008000 -n dev.qingstudy.ime.test/dev.qingstudy.ime.PhoneFixtureActivity --es mode text")
                device.waitForIdle()
                device.wait(Until.findObject(By.desc("手机测试输入框")),10000)!!.click()
                assertTrue(device.wait(Until.hasObject(By.desc("按键 空格").enabled(true)),30000))
                device.waitForKeyboardGeometry()
                val positions = keys.toSet().associateWith { letter -> device.findObject(By.desc("按键 $letter")).visibleCenter }
                if (noIdle) config.waitForIdleTimeout = 0
                var lastTouch = 0L
                val start = SystemClock.uptimeMillis()
                keys.forEach { letter ->
                    val point = positions.getValue(letter)
                    val down = SystemClock.uptimeMillis()
                    lastTouch = down
                    for (action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,point.x.toFloat(),point.y.toFloat(),0)
                        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        try { assertTrue(inst.uiAutomation.injectInputEvent(event,true)) } finally { event.recycle() }
                    }
                }
                val selector = By.desc(Pattern.compile("候选 ${Pattern.quote(expected)}，.*")).enabled(true)
                val candidate = device.wait(Until.findObject(selector),10000)
                val visible = SystemClock.uptimeMillis()
                config.waitForIdleTimeout = savedIdle
                if (candidate == null) {
                    device.takeScreenshot(File(context.getExternalFilesDir(null),"touch-failed.png"))
                    device.dumpWindowHierarchy(File(context.getExternalFilesDir(null),"touch-failed.xml"))
                    File(context.getExternalFilesDir(null),"touch-failed-coordinates.txt").writeText(positions.toString())
                }
                assertNotNull("$keys 最终候选缺失",candidate)
                samples.put(JSONObject().put("keys",keys).put("touches",keys.length).put("lastDownToObservedCandidateMs",visible-lastTouch).put("wholeSequenceMs",visible-start).put("startUptime",start).put("lastDownUptime",lastTouch).put("observedUptime",visible))
                candidate!!.click()
                assertTrue(device.wait(Until.hasObject(By.desc("手机测试输入框").text(expected)),5000))
            }
        } finally {
            config.waitForIdleTimeout = savedIdle
            File(context.getExternalFilesDir(null),if (noIdle) "touch-latency-no-idle.json" else "touch-latency.json").writeText(samples.toString())
            Preferences.save(context,saved)
        }
    }
}
