//! 发行包真实麦克风路径的手势冒烟；录音内容不作为断言，不启用 WAV 回放入口。
package dev.qingstudy.ime

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VoiceReleaseEntryTest {
    @org.junit.Before fun visibleInputWindows() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        UiDevice.getInstance(inst).setOrientationNatural()
    }
    @Test fun landscapeVoiceEditorKeepsTextAndControlsVisible() {
        val inst = InstrumentationRegistry.getInstrumentation(); val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        val settings = VoiceSettings.read(context).toString()
        val previous = device.executeShellCommand("settings get secure default_input_method").trim()
        val appearance = KeyboardAppearance.read(context)
        fun key(name: String) = device.wait(Until.findObject(By.desc(name).enabled(true)), 20000) ?: error(name)
        try {
            assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
            VoiceSettings.save(context, "provider", "offline")
            KeyboardAppearance.save(context, appearance.copy(landscapeHeight = 30))
            device.executeShellCommand("pm grant dev.qingstudy.ime android.permission.RECORD_AUDIO")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            device.setOrientationLeft()
            context.startActivity(Intent(context, TryInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.wait(Until.findObject(By.res("dev.qingstudy.ime", "test_input")), 15000)!!.click()
            key("按键 空格"); device.waitForKeyboardGeometry()
            key("工具 voice").click()
            val textBounds = key("语音编辑文字").visibleBounds
            assertTrue("最矮横屏键盘仍须提供可见文本区域", textBounds.height() >= 32 * context.resources.displayMetrics.density)
            for (action in listOf("pause", "delete", "undo", "organize", "finish")) {
                val button = device.wait(Until.findObject(By.desc("语音 $action")), 10000)!!
                val bounds = button.visibleBounds
                assertTrue(bounds.top >= textBounds.bottom)
                assertTrue(bounds.bottom <= device.displayHeight && bounds.width() > 0 && bounds.height() > 0)
            }
            device.takeScreenshot(File(context.getExternalFilesDir(null), "release-voice-landscape.png"))
            key("语音 keyboard").click(); key("按键 空格")
        } finally {
            device.pressHome(); device.setOrientationNatural(); device.unfreezeRotation()
            KeyboardAppearance.save(context, appearance)
            File(context.filesDir, "voice-settings.json").writeText(settings)
            device.executeShellCommand("ime set $previous")
        }
    }
    @Test fun realMicrophoneEntryMoveReturnCancelThenType() {
        val inst = InstrumentationRegistry.getInstrumentation(); val context = inst.targetContext
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        val device = UiDevice.getInstance(inst)
        val settings = VoiceSettings.read(context).toString()
        val idle = Configurator.getInstance().waitForIdleTimeout
        val previous = device.executeShellCommand("settings get secure default_input_method").trim()
        var down = 0L; var x = 0f; var y = 0f
        fun event(action: Int) { MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0).also {
            it.source=InputDevice.SOURCE_TOUCHSCREEN;inst.uiAutomation.injectInputEvent(it,true);it.recycle()
        } }
        fun key(name: String) = device.wait(Until.findObject(By.desc(name).enabled(true)), 30000) ?: run {
            device.takeScreenshot(File(context.getExternalFilesDir(null), "release-voice-missing.png"))
            device.dumpWindowHierarchy(File(context.getExternalFilesDir(null), "release-voice-missing.xml"))
            error(name)
        }
        fun move(px: Float, py: Float) {
            val ox=x;val oy=y
            for(i in 1..10) { x=ox+(px-ox)*i/10;y=oy+(py-oy)*i/10;event(MotionEvent.ACTION_MOVE);SystemClock.sleep(16) }
            SystemClock.sleep(240)
        }
        fun side(name: String) { val b=key("语音 $name").visibleBounds;move(b.centerX().toFloat(),b.centerY().toFloat()) }
        fun shot(name: String) { device.takeScreenshot(File(context.getExternalFilesDir(null),"release-voice-$name.png")) }
        try {
            VoiceSettings.save(context,"provider","offline")
            device.executeShellCommand("pm grant dev.qingstudy.ime android.permission.RECORD_AUDIO")
            device.executeShellCommand("ime set com.android.inputmethod.latin/.LatinIME")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            context.startActivity(Intent(context,TryInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val field=device.wait(Until.findObject(By.res("dev.qingstudy.ime","test_input")),10000)!!
            field.click();field.text="保留原文"
            key("按键 空格");device.waitForKeyboardGeometry()
            val b=key("按键 空格").visibleBounds
            Configurator.getInstance().waitForIdleTimeout=0
            x=b.centerX().toFloat();y=b.centerY().toFloat();val sx=x;val sy=y
            down=SystemClock.uptimeMillis();event(MotionEvent.ACTION_DOWN)
            key("语音 cancel");shot("entered")
            side("cancel");shot("left")
            move(sx,sy);shot("return")
            side("newline");shot("right")
            side("cancel");event(MotionEvent.ACTION_UP)
            key("按键 空格")
            assertEquals("保留原文",device.findObject(By.res("dev.qingstudy.ime","test_input")).text)
            "nihao".forEach { key("按键 $it").click() }
            assertTrue(device.wait(Until.hasObject(By.desc(java.util.regex.Pattern.compile("候选 你好，.*hello.*"))),10000))
            shot("typing")
        } finally {
            event(MotionEvent.ACTION_CANCEL);device.pressHome()
            Configurator.getInstance().waitForIdleTimeout=idle
            File(context.filesDir,"voice-settings.json").writeText(settings)
            device.executeShellCommand("ime set $previous")
        }
    }
}
