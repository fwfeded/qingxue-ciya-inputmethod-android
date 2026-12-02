//! 普通点击的边缘容差及双指交错；不会更改副符号或语音手势。
package dev.qingstudy.ime

import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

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
    @Test fun twoThumbRolloverOnSeparateKeysKeepsBothLetters() = inst.runOnMainSync {
        val root = android.widget.FrameLayout(inst.targetContext)
        root.isMotionEventSplittingEnabled = true
        val letters = StringBuilder()
        for ((index, letter) in listOf("a","s").withIndex()) {
            root.addView(KeyboardKey(inst.targetContext).apply { setOnClickListener { letters.append(letter) } },
                android.widget.FrameLayout.LayoutParams(100,100).apply { leftMargin=index*110 })
        }
        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(220,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(100,android.view.View.MeasureSpec.EXACTLY))
        root.layout(0,0,220,100)
        val start=SystemClock.uptimeMillis()
        fun send(action:Int,ids:List<Int>) {
            val props=ids.map { id -> MotionEvent.PointerProperties().apply { this.id=id; toolType=MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
            val coords=ids.map { id -> MotionEvent.PointerCoords().apply { x=50f+id*110; y=50f; pressure=1f; size=1f } }.toTypedArray()
            val e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,ids.size,props,coords,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
            try { root.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        send(MotionEvent.ACTION_DOWN,listOf(0))
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(0,1))
        send(MotionEvent.ACTION_POINTER_UP,listOf(0,1))
        send(MotionEvent.ACTION_UP,listOf(1))
        assertEquals("as",letters.toString())
    }
}
