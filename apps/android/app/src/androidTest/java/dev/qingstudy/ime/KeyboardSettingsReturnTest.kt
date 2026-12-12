//! 保留应用设置任务时，从另一应用键盘打开设置，返回仍回到原输入框。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.widget.ScrollView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KeyboardSettingsReturnTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private lateinit var originalIme: String
    private var retainedTaskId = -1
    @Before fun prepare() {
        originalIme = device.executeShellCommand("settings get secure default_input_method").trim()
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        device.executeShellCommand("ime enable dev.qingstudy.ime/.PrototypeIme")
        device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        device.wait(Until.findObject(By.text("输入方案")), 10000)!!.click()
        assertTrue(device.wait(Until.hasObject(By.desc("输入方案")), 10000))
        retainedTaskId = context.getSystemService(ActivityManager::class.java).appTasks
            .first { it.taskInfo.baseIntent.component?.className == MainActivity::class.java.name }.taskInfo.taskId
        context.startActivity(Intent().setComponent(ComponentName("dev.qingstudy.ime.test", "dev.qingstudy.ime.PhoneFixtureActivity"))
            .putExtra("mode", "text").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        device.wait(Until.findObject(By.desc("手机测试输入框")), 10000)!!.click()
        assertTrue(device.wait(Until.hasObject(By.desc("按键 q").enabled(true)), 20000))
    }
    @After fun restoreIme() { device.executeShellCommand("ime set $originalIme") }
    private fun checkReturned() {
        assertTrue("不能返回后台遗留的青学设置页", device.wait(Until.hasObject(By.desc("手机测试输入框")), 10000))
        assertTrue(device.wait(Until.hasObject(By.desc("按键 q").enabled(true)), 10000))
        val tasks = context.getSystemService(ActivityManager::class.java).appTasks
        assertTrue("关闭后不残留临时设置任务", tasks.none { it.taskInfo.baseIntent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0 })
        tasks.first { it.taskInfo.taskId == retainedTaskId }.moveToFront()
        assertTrue("原应用任务及分类页必须保留", device.wait(Until.hasObject(By.desc("输入方案")), 10000))
    }
    private fun menu(key: String, label: String) {
        device.findObject(By.desc("工具 menu")).click()
        // 工具菜单在输入法窗口。旧版 UiScrollable 只搜索前台编辑器，找不到键盘里的滚动区域。
        val panel = requireNotNull(device.wait(Until.findObject(
            By.clazz(ScrollView::class.java).hasDescendant(By.desc("工具 settings"))
        ), 5000)) { "未找到键盘工具菜单" }
        val target = By.desc("工具 $key").text(label).enabled(true)
        if (!device.hasObject(target)) panel.scrollUntil(Direction.DOWN, Until.hasObject(target))
        device.waitForIdle()
        requireNotNull(device.wait(Until.findObject(target), 5000)) { "工具菜单缺少 $label" }.click()
    }
    @Test fun settingsBackReturnsToEditorWithExistingAppTask() {
        menu("settings", "全部设置")
        assertTrue(device.wait(Until.hasObject(By.desc("搜索设置")), 10000))
        device.pressBack()
        checkReturned()
    }
    @Test fun keyboardShortcutHeaderBackReturnsToEditor() {
        menu("input-settings", "输入方案")
        assertTrue(device.wait(Until.hasObject(By.desc("输入方案")), 10000))
        device.findObject(By.desc("返回上一级")).click()
        checkReturned()
    }
    @Test fun appearanceHeaderBackReturnsToEditor() {
        menu("appearance", "大小与字体")
        assertTrue(device.wait(Until.hasObject(By.text("键盘与外观")), 10000))
        device.findObject(By.desc("返回上一级")).click()
        checkReturned()
    }
    @Test fun voiceSettingsBackReturnsToEditor() {
        menu("voice-settings", "语音设置")
        assertTrue(device.wait(Until.hasObject(By.text("识别来源")), 10000))
        device.pressBack()
        checkReturned()
    }
}
