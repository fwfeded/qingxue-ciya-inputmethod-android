//! 检查候选基线、下滑译词绘制、键盘热区以及工具的状态切换。
package dev.qingstudy.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardAppearanceRefreshTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val density = context.resources.displayMetrics.density

    private fun visible(view: View): List<View> {
        if (view.visibility != View.VISIBLE) return emptyList()
        return listOf(view) + if (view is ViewGroup)
            (0 until view.childCount).flatMap { visible(view.getChildAt(it)) } else emptyList()
    }

    @Test fun candidateBaselineWidthAndArmedCaptionFollowTheCommittedSense() = inst.runOnMainSync {
        val style = KeyboardAppearance(theme = "qing")
        fun candidate(gloss: String, first: Boolean = false) =
            CandidateView(context, "地址", gloss, appearance = style, first = first).apply { measure(0, 0) }
        val short = candidate("address")
        val blank = candidate("")
        val long = candidate("shipping address; a postal address for deliveries")
        val first = candidate("shipping address; a postal address for deliveries", first = true)
        assertEquals(short.measuredWidth, long.measuredWidth)
        assertTrue(first.measuredWidth > long.measuredWidth && first.measuredWidth <= (168 * density).toInt())
        fun draw(view: CandidateView): Bitmap {
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val withGloss = draw(short)
        val withoutGloss = draw(blank)
        val upperHeight = withGloss.height / 2
        assertTrue("缺少释义时中文行应在同一基线",
            Bitmap.createBitmap(withGloss, 0, 0, withGloss.width, upperHeight)
                .sameAs(Bitmap.createBitmap(withoutGloss, 0, 0, withoutGloss.width, upperHeight)))
        fun armed(view: CandidateView, sense: String): Bitmap {
            view.swipe = CandidateSwipe(view, sense, { _, _ -> }) {}
            view.translationArmed = true
            return draw(view)
        }
        assertTrue("不同摘要下滑后都应显示实际提交的第一义项",
            armed(short, "shipping address").sameAs(armed(long, "shipping address")))
        assertFalse("选择不同译词应立即改变键帽上的译词", armed(short, "shipping address").sameAs(armed(long, "address")))
        short.translationArmed = false
        assertTrue("移回应恢复原释义", withGloss.sameAs(draw(short)))
        assertEquals(7, KeyboardAppearance.fromJson(JSONObject()).keyRadius)
        assertEquals(8, KeyboardAppearance.fromJson(JSONObject().put("keyRadius", 8)).keyRadius)
    }

    @Test fun idleAndComposingShareAllKeyBoundsAndExposeTheirOwnTools() {
        val saved = Preferences.read(context)
        val voiceEntry = VoiceSettings.read(context).optBoolean("entry", true)
        try {
            Preferences.save(context, JSONObject())
            VoiceSettings.save(context, "entry", true)
            inst.runOnMainSync {
                val actions = mutableListOf<Pair<String, String>>()
                val keyboard = KeyboardView(context) { action, argument -> actions.add(action to argument) }
                val idle = Frame("", emptyList(), "", false)
                val composing = Frame("dizhi", listOf("地址" to "address", "地支" to ""), "", false,
                    senses = listOf(listOf("address"), emptyList()))
                fun controls() = visible(keyboard)
                fun button(name: String) = controls().single { it.contentDescription == name }
                fun bounds(): Map<String, Rect> {
                    keyboard.measure(View.MeasureSpec.makeMeasureSpec((360 * density).toInt(), View.MeasureSpec.EXACTLY), 0)
                    keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
                    return controls().filterIsInstance<KeyboardKey>().associate { key ->
                        key.contentDescription.toString() to Rect().also { key.getDrawingRect(it); keyboard.offsetDescendantRectToMyCoords(key, it) }
                    }
                }
                keyboard.render(idle)
                val idleBounds = bounds()
                assertEquals(34, idleBounds.size)
                val height = keyboard.height
                val tools = (button("工具 menu").parent as ViewGroup)
                assertEquals(5, tools.childCount)
                button("工具 details").performClick()
                assertTrue(controls().filterIsInstance<TextView>().any { it.text == "英文释义" })
                button("工具 learning-settings").performClick()
                assertEquals("learning-settings", actions.last().first)
                button("工具 close").performClick()
                keyboard.render(composing)
                assertEquals(idleBounds, bounds())
                assertEquals(height, keyboard.height)
                assertEquals(4, (button("工具 menu").parent as ViewGroup).childCount)
                assertFalse(controls().any { it.contentDescription == "工具 voice" })
                button("工具 details").performClick()
                assertEquals("details" to "0", actions.last())
                button("收起键盘").performClick()
                assertEquals("hide", actions.last().first)
                button("展开候选").performClick()
                assertTrue(controls().any { it.contentDescription == "收起候选" })
                button("收起候选").performClick()
                button("工具 menu").performClick()
                for (name in listOf("settings", "symbols", "numbers", "voice")) button("工具 $name")
                button("工具 settings").performClick()
                assertEquals("settings", actions.last().first)
                keyboard.render(idle)
                VoiceSettings.save(context, "entry", false)
                keyboard.reloadAppearance()
                assertFalse(controls().any { it.contentDescription == "工具 voice" })
                button("工具 menu").performClick()
                assertFalse(controls().any { it.contentDescription == "工具 voice" })
            }
        } finally { Preferences.save(context, saved); VoiceSettings.save(context, "entry", voiceEntry) }
    }
}
