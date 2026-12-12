//! 记录每帧首绘时的视口与锚点；检查主题切换、系统跟随和分页不会重建固定区域。
package dev.qingstudy.ime

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppearanceStabilityTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val context = inst.targetContext
    private lateinit var saved: JSONObject
    private lateinit var decor: View
    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(all(view.getChildAt(i)))
    }
    private fun scroller() = all(decor).filterIsInstance<ScrollView>().first()
    private fun named(label: String) = all(decor).first {
        it.contentDescription == label || it is TextView && it.text.toString() == label
    }
    private fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
    private fun tap(label: String) {
        var rect = Rect()
        inst.runOnMainSync { rect = bounds(named(label)) }
        assertTrue("$label 应可点", !rect.isEmpty)
        device.click(rect.centerX(), rect.centerY())
        device.waitForIdle()
        inst.waitForIdleSync()
    }
    @Before fun setUp() {
        saved = Preferences.read(context)
        KeyboardAppearance.save(context, KeyboardAppearance(theme = "system"))
        val activity = inst.startActivitySync(Intent(context, AppearanceActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        decor = activity.window.decorView
        device.waitForIdle()
    }
    @After fun restore() { Preferences.save(context, saved) }

    private fun checkFrames(label: String) {
        lateinit var viewport: ScrollView
        lateinit var anchor: View
        lateinit var preview: View
        val frames = mutableListOf<Pair<Int, Rect>>()
        val listener = ViewTreeObserver.OnPreDrawListener {
            frames.add(scroller().scrollY to bounds(named(label)))
            true
        }
        inst.runOnMainSync {
            viewport = scroller()
            anchor = named(label)
            preview = named("固定键盘预览")
            frames.add(viewport.scrollY to bounds(anchor))
            decor.viewTreeObserver.addOnPreDrawListener(listener)
        }
        try {
            tap(label)
            inst.runOnMainSync { frames.add(scroller().scrollY to bounds(named(label))) }
        } finally { inst.runOnMainSync { decor.viewTreeObserver.removeOnPreDrawListener(listener) } }
        android.util.Log.i("AppearanceStability", "$label " + frames.distinct())
        assertTrue("$label 的检查范围应在已滚动区域", frames.first().first > 0)
        assertTrue("$label 切换时位置变化 ${frames.distinct()}", frames.distinct().size == 1)
        assertSame("应使用原滚动页", viewport, scroller())
        assertSame("固定预览应原地更新", preview, named("固定键盘预览"))
        if (label.startsWith("主题 ")) {
            assertSame("应保留当前卡片", anchor, named(label))
            assertTrue(anchor.isSelected)
            if (Build.VERSION.SDK_INT >= 30) assertEquals("已选中", anchor.stateDescription)
        }
    }

    @Test fun materialAndDarkThemesUpdateInPlace() {
        inst.runOnMainSync { scroller().scrollTo(0, (255 * context.resources.displayMetrics.density).toInt()) }
        device.waitForIdle()
        for (id in listOf("glass", "mocha", "celadon", "celadon")) {
            checkFrames("主题 " + KeyboardThemes.name(id))
            assertEquals(id, KeyboardAppearance.read(context).theme)
            assertEquals(1, all(decor).count { it.contentDescription?.startsWith("主题 ") == true && it.isSelected })
        }
    }

    @Test fun hidingDayNightPickersKeepsTheSwitchUnderTheFinger() {
        inst.runOnMainSync { scroller().apply { scrollTo(0, getChildAt(0).height) } }
        device.waitForIdle()
        checkFrames("跟随系统深浅色")
        assertTrue(KeyboardAppearance.read(context).theme != "system")
        val y = scroller().scrollY
        tap("按键反馈")
        tap("主题")
        assertEquals("收起日夜选择器后，切页回来不应跳到不同位置", y, scroller().scrollY)
        checkFrames("跟随系统深浅色")
        assertEquals("system", KeyboardAppearance.read(context).theme)
    }

    @Test fun scrollingBackAfterPickingAThemeDoesNotRelayoutTheGridOnEveryMove() {
        inst.runOnMainSync { scroller().scrollTo(0, (255 * context.resources.displayMetrics.density).toInt()) }
        device.waitForIdle()
        tap("主题 琉璃")
        val layouts = java.util.concurrent.atomic.AtomicInteger()
        val listener = ViewTreeObserver.OnGlobalLayoutListener { layouts.incrementAndGet() }
        inst.runOnMainSync { decor.viewTreeObserver.addOnGlobalLayoutListener(listener) }
        try {
            repeat(6) {
                inst.runOnMainSync { scroller().scrollBy(0, -25) }
                inst.waitForIdleSync()
            }
        } finally { inst.runOnMainSync { decor.viewTreeObserver.removeOnGlobalLayoutListener(listener) } }
        android.util.Log.i("AppearanceStability", "回滚 6 步，布局 ${layouts.get()} 次")
        assertTrue("主题列表滚动触发 ${layouts.get()} 次全局布局", layouts.get() < 3)
    }

    @Test fun resizingPreviewAfterScrollingKeepsTheActiveSliderInPlace() {
        tap("尺寸与文字")
        val scroll = scroller()
        val corner = named("按键圆角")
        val candidate = named("中文候选字号")
        fun changeSlider(view: View) {
            var rect = Rect()
            inst.runOnMainSync { rect = bounds(view) }
            assertTrue("滑块应在屏幕内", !rect.isEmpty)
            device.swipe(rect.centerX(), rect.centerY(), rect.right - 2, rect.centerY(), 20)
            device.waitForIdle()
            inst.waitForIdleSync()
        }
        // 先改不影响预览高度的选项。滚动后再改字号，不能沿用上一次操作时的坐标。
        inst.runOnMainSync { scroll.scrollTo(0, corner.top - scroll.height / 2) }
        device.waitForIdle()
        changeSlider(corner)
        assertEquals(12, KeyboardAppearance.read(context).keyRadius)
        inst.runOnMainSync { scroll.scrollTo(0, scroll.getChildAt(0).height) }
        device.waitForIdle()
        val before = bounds(candidate)
        val oldTop = scroll.top
        changeSlider(candidate)
        assertEquals(30, KeyboardAppearance.read(context).candidateSize)
        assertTrue("本轮应实际改变预览高度", scroll.top > oldTop)
        val after = bounds(candidate)
        android.util.Log.i("AppearanceStability", "候选字号 " + before + " -> " + after)
        assertEquals("调整字号时滑块不应跳到其他位置", before, after)
    }

    @Test fun tabsKeepFixedPreviewAndRestoreEachOffset() {
        val preview = named("固定键盘预览")
        val offsets = linkedMapOf("主题" to 130, "按键反馈" to 200, "尺寸与文字" to 90)
        for (name in offsets.keys.toList()) {
            tap(name)
            inst.runOnMainSync { scroller().scrollTo(0, offsets.getValue(name)) }
            device.waitForIdle()
            offsets[name] = scroller().scrollY
            assertSame(preview, named("固定键盘预览"))
        }
        for ((name, y) in offsets) {
            tap(name)
            assertEquals(name, y, scroller().scrollY)
            assertSame(preview, named("固定键盘预览"))
        }
    }
}
