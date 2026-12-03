//! 从实际按键和位图检查键帽质感、绘制位移、减少动画以及设置预览。
package dev.qingstudy.ime

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KeycapRenderingTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val density = context.resources.displayMetrics.density

    private fun bitmap(width: Int, height: Int, draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun face(drawable: Drawable): Bitmap {
        val w = (56 * density).toInt()
        val h = (52 * density).toInt()
        drawable.setBounds(0, 0, w, h)
        return bitmap(w, h, drawable::draw)
    }

    @Test fun fillsKeepTheirThemeColorsAndRespectFlatModeRadiusAndGap() = inst.runOnMainSync {
        for (theme in KeyboardThemes.names.keys) {
            val style = KeyboardAppearance(theme = theme)
            val palette = KeyboardPalette(context, style)
            for (color in listOf(palette.key, palette.function, palette.accent)) {
                val cap = palette.keycap(color)
                val idle = face(cap)
                val x = idle.width / 2
                val y = idle.height / 2
                assertEquals(color, idle.getPixel(x, y))
                cap.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
                val pressed = face(cap)
                assertEquals(color, pressed.getPixel(x, y))
                assertFalse("按下轮廓应可见：$theme", idle.sameAs(pressed))
            }
            val flat = KeyboardPalette(context, style.copy(keyBorders = false))
            val flatKey = face(flat.keycap(flat.key))
            assertEquals(flat.background, flatKey.getPixel(flatKey.width / 2, flatKey.height / 2))
            assertTrue(flatKey.sameAs(face(flat.surface(flat.key, true))))
        }
        fun shape(radius: Int, gap: Int): Bitmap {
            val p = KeyboardPalette(context, KeyboardAppearance(keyRadius = radius, keyGap = gap))
            return face(p.keycap(p.key))
        }
        val narrow = shape(4, 3)
        val round = shape(12, 3)
        val wide = shape(4, 7)
        val corner = (3.2f * density).toInt()
        assertTrue(Color.alpha(narrow.getPixel(corner, corner)) > Color.alpha(round.getPixel(corner, corner)))
        val edge = (2.5f * density).toInt()
        assertTrue(Color.alpha(narrow.getPixel(edge, narrow.height / 2)) > Color.alpha(wide.getPixel(edge, wide.height / 2)))
        assertEquals(7, KeyboardAppearance.fromJson(JSONObject()).keyRadius)
        assertEquals(6, KeyboardAppearance.fromJson(JSONObject().put("keyRadius", 6)).keyRadius)
    }

    private fun event(key: KeyboardKey, action: Int) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, .5f, key.height / 2f, 0)
        try { key.onTouchEvent(event) } finally { event.recycle() }
    }

    @Test fun pressMovesTheDrawnLabelAndKeepsFullHitAreaOrUsesStaticOutline() = inst.runOnMainSync {
        for (motion in listOf(true, false)) {
            val cap = KeycapDrawable(Color.WHITE, Color.BLACK, Color.BLACK, 3f, 8, 21f) { motion }
            var clicks = 0
            val key = KeyboardKey(context).apply {
                stateListAnimator = null
                text = "A"; setTextColor(Color.MAGENTA)
                background = cap
                setPadding(0, 0, 0, 0)
                setOnClickListener { clicks++ }
                val spec = View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY)
                measure(spec, spec); layout(0, 0, measuredWidth, measuredHeight)
            }
            fun draw() = bitmap(key.width, key.height, key::draw)
            fun glyphTop(b: Bitmap) = (0 until b.height).first { y ->
                (0 until b.width).any { x -> b.getPixel(x, y) == Color.MAGENTA }
            }
            val hit = Rect().also { key.getHitRect(it) }
            val idle = draw()
            event(key, MotionEvent.ACTION_DOWN)
            val pressed = draw()
            assertFalse(idle.sameAs(pressed))
            assertEquals(if (motion) 3 else 0, glyphTop(pressed) - glyphTop(idle))
            assertEquals(hit, Rect().also { key.getHitRect(it) })
            assertEquals(0f, key.translationY, 0f)
            event(key, MotionEvent.ACTION_UP)
            assertEquals(1, clicks)
            if (motion) cap.jumpToCurrentState()
            assertTrue(idle.sameAs(draw()))
        }
    }

    @Test fun attachedKeyReboundsNaturallyAfterRapidRepress() {
        assumeTrue("需要打开系统动画以验证自然回弹", ValueAnimator.areAnimatorsEnabled())
        ActivityScenario.launch(AppearanceActivity::class.java).use { scenario ->
            val laidOut = CountDownLatch(1)
            val pressedAgain = CountDownLatch(1)
            lateinit var key: KeyboardKey
            lateinit var cap: KeycapDrawable
            lateinit var idle: Bitmap
            lateinit var down: Bitmap
            fun draw() = bitmap(key.width, key.height, key::draw)
            scenario.onActivity { activity ->
                val palette = KeyboardPalette(activity, KeyboardAppearance(theme = "nord"))
                key = KeyboardKey(activity).apply {
                    stateListAnimator = null
                    text = "Q"; setTextColor(palette.ink); isFocusable = false
                    cap = palette.keycap(palette.key) as KeycapDrawable
                    background = cap
                    setPadding(0, 0, 0, 0)
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> laidOut.countDown() }
                }
                activity.setContentView(key, ViewGroup.LayoutParams((54 * density).toInt(), (52 * density).toInt()))
            }
            assertTrue("键帽应在真实窗口内完成布局", laidOut.await(5, TimeUnit.SECONDS))
            scenario.onActivity {
                assertTrue(key.isAttachedToWindow && key.isShown)
                idle = draw()
                event(key, MotionEvent.ACTION_DOWN)
                down = draw()
                assertFalse(idle.sameAs(down))
                event(key, MotionEvent.ACTION_UP)
                assertTrue("松手后应从下沉状态开始回弹", cap.offsetY > 0f)
                key.postOnAnimation {
                    event(key, MotionEvent.ACTION_DOWN)
                    pressedAgain.countDown()
                }
            }
            assertTrue("应在下一帧处理再按", pressedAgain.await(5, TimeUnit.SECONDS))
            scenario.onActivity {
                assertEquals(density, cap.offsetY, .001f)
                assertTrue("再按应立即恢复完整下沉键帽和主字", down.sameAs(draw()))
                event(key, MotionEvent.ACTION_UP)
                assertTrue(cap.offsetY > 0f)
            }
            // 系统动画倍率和模拟器掉帧都会影响回调时刻，只要求最终自行归位。
            val deadline = SystemClock.uptimeMillis() + 5_000
            var restored = false
            while (!restored && SystemClock.uptimeMillis() < deadline) {
                inst.runOnMainSync { restored = cap.offsetY == 0f }
                if (!restored) SystemClock.sleep(16)
            }
            assertTrue("松手后绘制位移应自行归零", restored)
            scenario.onActivity { assertTrue("回弹完成后键帽和主字应逐像素复原", idle.sameAs(draw())) }
        }
    }

    @Test fun realLettersNumbersSymbolsAndAppearancePreviewShareTheFace() {
        val saved = Preferences.read(context)
        try {
            val style = KeyboardAppearance(theme = "nord")
            KeyboardAppearance.save(context, style)
            inst.runOnMainSync {
                val target = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT; screenWidthDp = 360; fontScale = 1f
                })
                val keyboard = KeyboardView(target) { _, _ -> }
                val idle = Frame("", emptyList(), "", false)
                fun keys(view: View): List<KeyboardKey> = when (view) {
                    is KeyboardKey -> listOf(view)
                    is ViewGroup -> (0 until view.childCount).flatMap { keys(view.getChildAt(it)) }
                    else -> emptyList()
                }
                fun key(root: View, name: String) = keys(root).single { it.contentDescription == name }
                keyboard.render(idle)
                val q = key(keyboard, "按键 q")
                val feedback = KeyboardFeedback(target)
                val preview = try { AppearancePreview(target, feedback).apply { update(style) } } finally { feedback.close() }
                val sample = key(preview, "预览按键 Q")
                val width = View.MeasureSpec.makeMeasureSpec((35 * density).toInt(), View.MeasureSpec.EXACTLY)
                val height = View.MeasureSpec.makeMeasureSpec((52 * density).toInt(), View.MeasureSpec.EXACTLY)
                fun render(view: KeyboardKey): Bitmap {
                    view.measure(width, height); view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                    return bitmap(view.width, view.height, view::draw)
                }
                assertEquals("1", q.secondary)
                assertTrue("预览和实键应显示相同主字、副标和键帽", render(q).sameAs(render(sample)))
                keyboard.setNumberLayout(true)
                for (name in listOf("按键 1", "数字符号 %", "按键 ⌫", "按键 回车"))
                    assertTrue(name, key(keyboard, name).background is KeycapDrawable)
                assertEquals("tnum", key(keyboard, "按键 1").fontFeatureSettings)
                keyboard.render(idle.copy(panel = "符号", panelSections = listOf("常用"), candidates = listOf("。" to "句号")))
                for (name in listOf("符号 。，句号", "按键 ABC", "按键 回车"))
                    assertTrue(name, key(keyboard, name).background is KeycapDrawable)
            }
        } finally { Preferences.save(context, saved) }
    }
}
