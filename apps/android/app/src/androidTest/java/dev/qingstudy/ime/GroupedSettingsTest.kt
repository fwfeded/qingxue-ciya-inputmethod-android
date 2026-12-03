//! 从真实设置首页验证分组顺序、旧关键字、空结果恢复，以及十个目的地。
package dev.qingstudy.ime

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupedSettingsTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private fun launch(): Activity = inst.startActivitySync(Intent(inst.targetContext, SettingsActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).also { inst.waitForIdleSync() }

    private fun labels(activity: Activity): List<String> {
        val labels = mutableListOf<String>()
        fun collect(view: View) {
            if (view is TextView && view !is EditText) labels.add(view.text.toString())
            if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
        }
        inst.runOnMainSync { collect(activity.window.decorView) }
        return labels
    }

    @Test fun homeGroupsAndKeywordResults() {
        val activity = launch()
        val expected = listOf("键盘与输入", "键盘与外观", "输入与候选", "词库与短语", "释义与学习", "学习与隐私",
            "语音与文字", "语音输入", "离线语音包", "智能文字整理", "离线文字包", "设备与应用", "手机电脑互传", "关于青学词芽")
        assertEquals(expected, labels(activity).filter { it in expected })
        fun search(query: String): List<String> {
            device.findObject(By.desc("搜索设置")).text = query
            inst.waitForIdleSync()
            return labels(activity)
        }
        assertTrue(search("字体").containsAll(listOf("键盘与外观", "尺寸与文字")))
        assertTrue(search("释义").contains("学习与隐私"))
        assertTrue(search("模型").containsAll(listOf("离线语音包", "离线文字包")))
        assertTrue(search("振动").contains("按键反馈"))
        assertTrue(search("恢复").contains("学习记录备份"))
        val empty = search("找不到这样的设置")
        assertTrue(empty.any { it.startsWith("没有匹配的设置") })
        assertFalse(empty.any { it in expected })
        assertEquals(expected, search("").filter { it in expected })
    }

    @Test fun allTenHomeRowsOpenRealPages() {
        launch()
        val destinations = listOf(
            "键盘与外观" to By.desc("完整试打"),
            "输入与候选" to By.desc("输入方案"),
            "词库与短语" to By.text("内置领域词库"),
            "学习与隐私" to By.text("中文候选英文释义"),
            "语音输入" to By.text("识别来源"),
            "离线语音包" to By.desc("离线包状态"),
            "智能文字整理" to By.desc("整理原文"),
            "离线文字包" to By.text("Qwen2.5 1.5B · Q4_K_M"),
            "手机电脑互传" to By.text("手机电脑，复制粘贴文字"),
            "关于青学词芽" to By.text("检查更新")
        )
        for ((title, control) in destinations) {
            val item = By.text(title).clazz("android.widget.TextView")
            val row = device.stableSettingsRow(title)
            device.click(row.centerX(), row.centerY())
            assertTrue("从首页打开$title", device.wait(Until.hasObject(control), 5000))
            device.wait(Until.findObject(By.desc("返回上一级")), 5000)!!.click()
            assertTrue("关闭$title 的详情", device.wait(Until.gone(By.desc("返回上一级")), 5000))
            assertTrue("回到原分类行$title", device.wait(Until.hasObject(item), 5000))
            device.waitForIdle()
        }
    }
}
