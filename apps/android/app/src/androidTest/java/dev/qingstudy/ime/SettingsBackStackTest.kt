//! 验证真实入口的返回路径、搜索和滚动恢复，不修改用户设置。
package dev.qingstudy.ime

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsBackStackTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun start(activity: Class<*>) {
        device.setOrientationNatural()
        InstrumentationRegistry.getInstrumentation().startActivitySync(
            Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // 首次显示可能超过一秒，整屏放得下时也不会有可滚动的容器。
        val ready = if (activity == MainActivity::class.java) By.text("打中文，也认识一个英文词。") else By.desc("搜索设置")
        assertTrue("等待目标页显示", device.wait(Until.hasObject(ready), 10000))
        device.waitForIdle()
    }
    private fun tap(text: String) {
        val selector = By.text(text).clazz("android.widget.TextView")
        if (!device.wait(Until.hasObject(selector), 1000))
            UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(text))
        device.wait(Until.findObject(selector), 5000)!!.click()
        device.waitForIdle()
    }
    private fun search(value: String) {
        device.wait(Until.findObject(By.desc("搜索设置")), 5000)!!.text = value
        device.waitForIdle()
    }
    private fun expectSearch(value: String) {
        assertTrue("返回应恢复搜索结果，而非跳到未经访问的分类", device.wait(Until.hasObject(By.desc("搜索设置")), 5000))
        val actual = device.findObject(By.desc("搜索设置")).text
        if (value.isEmpty()) assertTrue(actual.isEmpty() || actual == "搜索设置")
        else assertEquals(value, actual)
    }
    @After fun restoreOrientation() { device.setOrientationNatural(); device.unfreezeRotation() }

    @Test fun homeShortcutBackReturnsHome() {
        start(MainActivity::class.java)
        tap("输入方案")
        assertTrue(device.wait(Until.hasObject(By.desc("输入方案")), 5000))
        device.pressBack()
        assertTrue("从首页直达输入方案，返回应到首页", device.wait(Until.hasObject(By.text("打中文，也认识一个英文词。")), 5000))
    }
    @Test fun searchInternalPageRestoresQueryAfterRotation() {
        start(SettingsActivity::class.java)
        search("模糊音"); tap("模糊音")
        assertTrue(device.wait(Until.hasObject(By.text("z / zh")), 5000))
        device.setOrientationLeft()
        assertTrue(device.wait(Until.hasObject(By.text("z / zh")), 5000))
        device.setOrientationNatural(); device.waitForIdle()
        device.pressBack()
        expectSearch("模糊音")
    }
    @Test fun externalAppearanceRestoresQuery() {
        start(SettingsActivity::class.java)
        search("按键反馈"); tap("按键反馈")
        assertTrue(device.wait(Until.hasObject(By.text("按键音效")), 5000))
        device.findObject(By.desc("返回上一级")).click()
        expectSearch("按键反馈")
    }
    @Test fun internalCategoryRestoresScrollAndHeaderBack() {
        start(SettingsActivity::class.java)
        UiScrollable(UiSelector().scrollable(true)).scrollToEnd(5)
        val before = device.stableSettingsRow("关于青学词芽")
        device.click(before.centerX(), before.centerY())
        assertTrue("应已进入关于详情", device.wait(Until.hasObject(By.text("检查更新")), 5000))
        device.findObject(By.desc("返回上一级")).click()
        assertTrue(device.wait(Until.gone(By.desc("返回上一级")), 5000))
        device.waitForIdle()
        assertTrue(device.wait(Until.hasObject(By.text("关于青学词芽")), 5000))
        assertEquals("返回后分类列表保持原滚动位置", before, device.settingsRowBounds("关于青学词芽"))
    }
    @Test fun nestedCategoryReturnsAlongVisitedPages() {
        start(SettingsActivity::class.java)
        tap("输入与候选"); tap("模糊音")
        device.findObject(By.desc("返回上一级")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("输入方案")), 5000))
        device.pressBack(); expectSearch("")
    }
}
