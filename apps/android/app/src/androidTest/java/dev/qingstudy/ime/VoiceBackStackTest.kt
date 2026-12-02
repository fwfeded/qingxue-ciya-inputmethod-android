//! 语音设置的直达入口与内部入口应返回各自来源，旋转不改变入口。
package dev.qingstudy.ime

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceBackStackTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun startSettings() {
        device.setOrientationNatural()
        context.startActivity(Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue(device.wait(Until.hasObject(By.desc("搜索设置")), 5000))
    }
    private fun tap(text: String) {
        device.wait(Until.findObject(By.text(text).clazz("android.widget.TextView")), 5000)!!.click()
        device.waitForIdle()
    }
    @After fun restoreOrientation() { device.setOrientationNatural(); device.unfreezeRotation() }
    @Test fun directModelsReturnToSearchAfterRotation() {
        startSettings()
        device.findObject(By.desc("搜索设置")).text = "语音包"
        tap("离线语音包")
        assertTrue(device.wait(Until.hasObject(By.desc("离线包状态")), 5000))
        device.setOrientationLeft()
        assertTrue(device.wait(Until.hasObject(By.desc("离线包状态")), 5000))
        device.setOrientationNatural(); device.waitForIdle(); device.pressBack()
        assertTrue("搜索直达语音包应返回搜索，不应插入语音设置页", device.wait(Until.hasObject(By.desc("搜索设置")), 5000))
        assertEquals("语音包", device.findObject(By.desc("搜索设置")).text)
    }
    @Test fun internalModelsReturnToVoiceSettings() {
        startSettings(); tap("语音输入")
        assertTrue(device.wait(Until.hasObject(By.text("识别来源")), 5000))
        tap("离线语音包")
        assertTrue(device.wait(Until.hasObject(By.desc("离线包状态")), 5000))
        device.findObject(By.desc("返回上一级")).click()
        assertTrue(device.wait(Until.hasObject(By.text("识别来源")), 5000))
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.desc("搜索设置")), 5000))
    }
    @Test fun directServerReturnsToCaller() {
        startSettings()
        context.startActivity(Intent(context, VoiceSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("open_voice_server", true))
        assertTrue(device.wait(Until.hasObject(By.desc("语音服务器地址")), 5000))
        device.findObject(By.desc("返回上一级")).click()
        assertTrue("服务器直达入口返回调用页", device.wait(Until.hasObject(By.desc("搜索设置")), 5000))
    }
    @Test fun internalServerPreservesVoiceScrollAfterRotation() {
        startSettings(); tap("语音输入")
        assertTrue(device.wait(Until.hasObject(By.text("识别来源")), 5000))
        // 先等 Activity 切换完成，再慢滚动；不能操作已被新页面替换的旧 ScrollView。
        device.waitForIdle()
        val bounds = device.findObject(By.scrollable(true)).visibleBounds
        device.swipe(bounds.centerX(), bounds.bottom - bounds.height() / 4,
            bounds.centerX(), bounds.bottom - bounds.height() / 2, 60)
        android.os.SystemClock.sleep(600)
        device.waitForIdle()
        val before = device.findObject(By.text("电脑语音服务")).visibleBounds.centerY()
        tap("电脑语音服务")
        val opened = device.wait(Until.hasObject(By.desc("语音服务器地址")), 5000)
        if (!opened) {
            device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "voice-back-scroll-failure.xml"))
            device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "voice-back-scroll-failure.png"))
        }
        assertTrue("从滚动后的语音设置进入服务器页", opened)
        device.setOrientationLeft()
        assertTrue(device.wait(Until.hasObject(By.desc("语音服务器地址")), 5000))
        device.setOrientationNatural(); device.waitForIdle(); device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.text("电脑语音服务")), 5000))
        device.waitForIdle()
        assertEquals("返回语音设置后保留原滚动位置", before, device.findObject(By.text("电脑语音服务")).visibleBounds.centerY())
    }
}
