//! 真机同一路径：按住一行不污染相邻行，点击图标或箭头都应进入该行并返回原位。
package dev.qingstudy.ime

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTouchTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val routes = listOf(
        "语音输入" to By.text("识别来源"),
        "离线语音包" to By.desc("离线包状态"),
        "智能文字整理" to By.desc("整理原文"),
        "离线文字包" to By.text("Qwen2.5 1.5B · Q4_K_M"),
        "手机电脑互传" to By.text("手机电脑，复制粘贴文字"),
        "关于青学词芽" to By.text("检查更新")
    )

    private fun launch(): Activity {
        val activity = inst.startActivitySync(Intent(inst.targetContext, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        device.waitForIdle()
        return activity
    }

    private fun changedPercent(before: Bitmap, during: Bitmap, rect: Rect): Int {
        var pixels = 0
        var changed = 0
        for (x in rect.left + 3 until rect.right - 3 step 5) {
            for (y in rect.top + 3 until rect.bottom - 3 step 5) {
                pixels++
                if (before.getPixel(x, y) != during.getPixel(x, y)) changed++
            }
        }
        check(pixels > 0)
        return changed * 100 / pixels
    }

    private fun checkHighlight(target: String, neighbor: String) {
        launch()
        val row = device.stableSettingsRow(target)
        val sibling = checkNotNull(device.settingsRowBounds(neighbor))
        val before = inst.uiAutomation.takeScreenshot()
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                row.exactCenterX(), row.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { inst.sendPointerSync(event) } finally { event.recycle() }
        }
        touch(MotionEvent.ACTION_DOWN)
        val during = try {
            SystemClock.sleep(480)
            inst.uiAutomation.takeScreenshot()
        } finally { touch(MotionEvent.ACTION_CANCEL) }
        try {
            val highlight = changedPercent(before, during, row)
            val bleed = changedPercent(before, during, sibling)
            android.util.Log.i("SettingsTouch", "$target=$highlight%, $neighbor=$bleed%")
            assertTrue("$target 本行缺少反馈 ($highlight%)", highlight > 50)
            assertTrue("按住$target 时，$neighbor 被覆盖 $bleed%", bleed < 2)
        } finally {
            before.recycle()
            during.recycle()
        }
        assertEquals(row, device.settingsRowBounds(target))
    }

    @Test fun voiceFeedbackStaysWithinTheTappedRow() {
        checkHighlight("离线语音包", "语音输入")
    }

    @Test fun deviceFeedbackStaysWithinTheTappedRow() {
        checkHighlight("关于青学词芽", "手机电脑互传")
    }

    @Test fun aQueuedSecondRowCannotCoverTheOpenedPage() {
        val activity = launch()
        device.stableSettingsRow("离线语音包")
        fun collect(view: View, rows: MutableMap<String, View>) {
            if (view is TextView && view.text.toString() in setOf("离线语音包", "智能文字整理")) {
                var row: View = view
                while (!row.isClickable) row = row.parent as View
                rows[view.text.toString()] = row
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), rows)
        }
        // 确定性复现：系统切到子页前，主线程队列已含两个不同入口的点击。
        inst.runOnMainSync {
            val rows = mutableMapOf<String, View>()
            collect(activity.window.decorView, rows)
            rows.getValue("离线语音包").performClick()
            rows.getValue("智能文字整理").performClick()
        }
        device.waitForIdle()
        assertTrue("应停留在首次点击的语音包页", device.wait(Until.hasObject(By.desc("离线包状态")), 4500))
        device.wait(Until.findObject(By.desc("返回上一级")), 4500)!!.click()
        assertTrue("一次返回应直接回首页", device.wait(Until.hasObject(By.text("离线语音包")), 4500))
    }

    @Test fun iconsAndArrowsReachAllSixDestinationsAndReturnInPlace() {
        launch()
        val inset = (22 * inst.targetContext.resources.displayMetrics.density).toInt()
        for ((title, destination) in routes) {
            val row = device.stableSettingsRow(title)
            for (x in listOf(row.left + inset, row.right - inset)) {
                device.click(x, row.centerY())
                assertTrue("点击 $title ($x) 应打开对应页", device.wait(Until.hasObject(destination), 10000))
                device.wait(Until.findObject(By.desc("返回上一级")), 6000)!!.click()
                assertTrue("返回 $title", device.wait(Until.gone(By.desc("返回上一级")), 6000))
                device.waitForIdle()
                assertEquals("返回后 $title 不应位移", row, device.settingsRowBounds(title))
            }
        }
    }
}
