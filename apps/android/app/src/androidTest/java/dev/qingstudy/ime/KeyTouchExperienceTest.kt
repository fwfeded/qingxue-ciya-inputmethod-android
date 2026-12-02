//! 普通点击的边缘容差及双指交错；不会更改副符号或语音手势。
package dev.qingstudy.ime

import android.os.SystemClock
import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KeyTouchExperienceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun event(key: KeyboardKey, action: Int, x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        MotionEvent.obtain(time, time, action, x, y, 0).also { key.onTouchEvent(it); it.recycle() }
    }
    @Test fun smallEdgeDriftStillClicksButDragAwayCancels() = inst.runOnMainSync {
        val key = KeyboardKey(inst.targetContext)
        key.layout(0, 0, 100, 100)
        var clicks = 0
        key.setOnClickListener { clicks++ }
        val drift = ViewConfiguration.get(inst.targetContext).scaledTouchSlop / 2f
        event(key, MotionEvent.ACTION_DOWN, 98f, 60f)
        event(key, MotionEvent.ACTION_MOVE, 100f + drift, 60f)
        event(key, MotionEvent.ACTION_UP, 100f + drift, 60f)
        assertEquals("轻微滑出边缘仍是原按键点击",1,clicks)
        event(key, MotionEvent.ACTION_DOWN, 98f, 60f)
        event(key, MotionEvent.ACTION_MOVE, 180f, 60f)
        event(key, MotionEvent.ACTION_UP, 98f, 60f)
        assertEquals("移远后不能重新误触",1,clicks)
    }
    @Test fun fastLiftOutsideWithoutMoveIsNotAnAccidentalClick() = inst.runOnMainSync {
        val key = KeyboardKey(inst.targetContext)
        key.layout(0,0,100,100)
        var clicks = 0
        key.setOnClickListener { clicks++ }
        event(key,MotionEvent.ACTION_DOWN,50f,50f)
        event(key,MotionEvent.ACTION_UP,180f,50f)
        assertEquals("抬起事件也须检查边界",0,clicks)
    }
    @Test fun swipeAndCancelNeverAlsoInsertLetter() = inst.runOnMainSync {
        val key = KeyboardKey(inst.targetContext)
        key.layout(0,0,100,100)
        var clicks = 0; var symbols = 0
        key.setOnClickListener { clicks++ }; key.onSwipe = { symbols++ }
        event(key,MotionEvent.ACTION_DOWN,50f,80f)
        event(key,MotionEvent.ACTION_MOVE,50f,0f)
        event(key,MotionEvent.ACTION_UP,50f,0f)
        assertEquals(1,symbols); assertEquals(0,clicks)
        event(key,MotionEvent.ACTION_DOWN,50f,50f)
        event(key,MotionEvent.ACTION_CANCEL,50f,50f)
        event(key,MotionEvent.ACTION_UP,50f,50f)
        assertEquals(0,clicks)
    }
    private inner class Touches(english: Boolean = false) {
        val actions = mutableListOf<String>()
        val keyboard = KeyboardView(inst.targetContext) { key, value ->
            actions.add(if (key == "letter") value else key)
        }.apply {
            render(Frame("", emptyList(), "", false, english = english))
            measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), 0)
            layout(0, 0, measuredWidth, measuredHeight)
        }
        private val fingers = linkedMapOf<Int, Rect>()
        private var start = 0L

        fun key(label: String): KeyboardKey {
            val views = arrayListOf<View>()
            keyboard.findViewsWithText(views, "按键 $label", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            return views.filterIsInstance<KeyboardKey>().first { it.contentDescription == "按键 $label" }
        }
        fun down(id: Int, label: String) {
            val key = key(label)
            val rect = Rect(0, 0, key.width, key.height)
            keyboard.offsetDescendantRectToMyCoords(key, rect)
            fingers[id] = rect
            if (fingers.size == 1) start = SystemClock.uptimeMillis()
            send(if (fingers.size == 1) MotionEvent.ACTION_DOWN else indexed(MotionEvent.ACTION_POINTER_DOWN, id))
        }
        fun up(id: Int) {
            send(if (fingers.size == 1) MotionEvent.ACTION_UP else indexed(MotionEvent.ACTION_POINTER_UP, id))
            fingers.remove(id)
        }
        fun cancel() { send(MotionEvent.ACTION_CANCEL); fingers.clear() }
        private fun indexed(action: Int, id: Int) = action or (fingers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        private fun send(action: Int) {
            val props = fingers.keys.map { id -> MotionEvent.PointerProperties().apply {
                this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER
            } }.toTypedArray()
            val coords = fingers.values.map { rect -> MotionEvent.PointerCoords().apply {
                x = rect.exactCenterX(); y = rect.exactCenterY(); pressure = 1f; size = 1f
            } }.toTypedArray()
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, fingers.size, props,
                coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { keyboard.dispatchTouchEvent(e) } finally { e.recycle() }
        }
    }

    @Test fun twoAndThreeThumbsKeepPressOrderInChineseAndEnglish() = inst.runOnMainSync {
        for (english in listOf(false, true)) {
            val taps = Touches(english)
            taps.down(7, "a"); taps.down(3, "s"); taps.up(7)
            assertEquals(listOf("a"), taps.actions)
            taps.up(3)
            taps.down(7, "a"); taps.down(3, "s"); taps.up(3); taps.up(7)
            taps.down(7, "q"); taps.down(3, "s"); taps.down(12, "c")
            taps.up(12); taps.up(3); taps.up(7)
            assertEquals(listOf("a", "s", "a", "s", "q", "s", "c"), taps.actions)
        }
    }

    @Test fun canceledStreamOrNewEditorDiscardsQueuedLetters() = inst.runOnMainSync {
        val taps = Touches()
        taps.down(0, "a"); taps.down(1, "s"); taps.up(1); taps.cancel()
        taps.down(0, "a"); taps.down(1, "s"); taps.up(1)
        taps.keyboard.editor(android.view.inputmethod.EditorInfo())
        taps.up(0)
        taps.down(0, "d"); taps.up(0)
        assertEquals(listOf("d"), taps.actions)
    }

    @Test fun completedLettersPrecedeBackspaceWhileEarlierThumbIsStillDown() = inst.runOnMainSync {
        val taps = Touches()
        taps.down(0, "a"); taps.down(1, "s"); taps.up(1)
        taps.down(1, "⌫"); taps.up(1)
        assertEquals(listOf("s", "delete"), taps.actions)
        taps.up(0)
        assertEquals(listOf("s", "delete", "a"), taps.actions)
        taps.down(0, "a"); taps.down(1, "s"); taps.down(2, "⌫"); taps.up(2); taps.up(1); taps.up(0)
        assertEquals(listOf("s", "delete", "a", "delete", "a", "s"), taps.actions)
    }

    @Test fun deferredClicksKeepTheirOwnOriginAndFeedback() = inst.runOnMainSync {
        val taps = Touches()
        val key = taps.key("s")
        val origins = mutableListOf<Float?>()
        var feedback = 0
        key.onFeedback = { feedback++ }
        key.setOnClickListener { origins.add(key.tapOrigin?.x) }
        taps.down(0, "a")
        for (x in listOf(12f, 22f)) {
            event(key, MotionEvent.ACTION_DOWN, x, 20f)
            event(key, MotionEvent.ACTION_UP, x + 2f, 22f)
        }
        assertTrue(origins.isEmpty())
        taps.up(0)
        assertEquals(listOf(12f, 22f), origins)
        assertEquals(2, feedback)
        key.performClick()
        assertEquals(null, origins.last())
        assertEquals(3, feedback)
    }

    @Test fun swipeAndDragAwayReleaseWaitingLetters() = inst.runOnMainSync {
        val taps = Touches()
        val a = taps.key("a")
        a.onSwipe = { taps.actions.add("symbol") }
        for (swipe in listOf(true, false)) {
            event(a, MotionEvent.ACTION_DOWN, 20f, 70f)
            taps.key("s").let {
                event(it, MotionEvent.ACTION_DOWN, it.width / 2f, it.height / 2f)
                event(it, MotionEvent.ACTION_UP, it.width / 2f, it.height / 2f)
            }
            event(a, MotionEvent.ACTION_MOVE, if (swipe) 20f else -400f, if (swipe) -100f else 70f)
            event(a, MotionEvent.ACTION_UP, 20f, 70f)
        }
        assertEquals(listOf("s", "symbol", "s"), taps.actions)
    }

    @Test fun heldThumbUnblocksTapsWithAndWithoutLongPressSymbols() {
        ActivityScenario.launch(AppearanceActivity::class.java).use { scenario ->
            for (longPress in listOf(true, false)) {
                val ready = CountDownLatch(1)
                lateinit var taps: Touches
                scenario.onActivity { activity ->
                    taps = Touches()
                    activity.setContentView(taps.keyboard)
                }
                inst.waitForIdleSync()
                scenario.onActivity {
                    val a = taps.key("a")
                    a.setOnLongClickListener { taps.actions.add("hold"); true }
                    a.isLongClickable = longPress
                    taps.key("s").setOnClickListener { taps.actions.add("s"); ready.countDown() }
                    taps.down(0, "a"); taps.down(1, "s"); taps.up(1)
                }
                assertTrue("后指应在前指松开前出字", ready.await(ViewConfiguration.getLongPressTimeout() + 1500L, TimeUnit.MILLISECONDS))
                scenario.onActivity {
                    taps.up(0)
                    assertEquals(if (longPress) listOf("s", "hold") else listOf("s", "a"), taps.actions)
                }
            }
        }
    }
}
