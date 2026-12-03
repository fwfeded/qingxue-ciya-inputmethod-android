//! 滚动设置列表后，定位可点击的整行，等惯性结束再用实际触摸坐标点击。
package dev.qingstudy.ime

import android.graphics.Rect
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector

internal fun UiDevice.settingsRowBounds(title: String): Rect? {
    return try {
        var node: UiObject2? = findObject(By.text(title).clazz("android.widget.TextView"))
        while (node != null && !node.isClickable) node = node.parent
        node?.visibleBounds
    } catch (_: StaleObjectException) { null }
}

internal fun UiDevice.stableSettingsRow(title: String): Rect {
    val selector = By.text(title).clazz("android.widget.TextView")
    val scroller = UiScrollable(UiSelector().scrollable(true))
    if (!hasObject(selector)) check(scroller.scrollIntoView(UiSelector().text(title))) { "无法滚动到$title" }
    val deadline = SystemClock.uptimeMillis() + 6000
    var previous = Rect()
    var stableSince = 0L
    var adjusted = false
    while (SystemClock.uptimeMillis() < deadline) {
        val bounds = settingsRowBounds(title)
        val viewport = findObject(By.scrollable(true))?.visibleBounds
        if (bounds != null && !bounds.isEmpty && viewport != null && !viewport.isEmpty) {
            val margin = viewport.height() / 10
            val y = bounds.centerY()
            if (!adjusted && (y < viewport.top + margin || y > viewport.bottom - margin)) {
                // UIAutomator 把只露出一条边的行也算可见；向视口内部移动后再定位。
                val distance = viewport.height() / 3
                val target = if (y < viewport.centerY()) viewport.centerY() + distance else viewport.centerY() - distance
                swipe(viewport.centerX(), viewport.centerY(), viewport.centerX(), target, 50)
                adjusted = true
            } else if (previous != bounds) {
                previous = Rect(bounds)
                stableSince = SystemClock.uptimeMillis()
            } else if (SystemClock.uptimeMillis() - stableSince >= 450) {
                return bounds
            }
        } else {
            previous.setEmpty()
        }
        SystemClock.sleep(70)
    }
    error("设置行仍未稳定：$title，最近位置 $previous")
}
