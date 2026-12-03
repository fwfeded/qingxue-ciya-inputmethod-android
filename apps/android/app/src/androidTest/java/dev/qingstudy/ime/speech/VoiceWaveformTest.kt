//! 对比真实绘制像素，确保实际音量能改变波形且停止后回到静态基线。
package dev.qingstudy.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceWaveformTest {
    @Test fun baselineHasFourGroupsOfFiveAndIgnoresInputAfterRelease() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = VoiceWaveformView(instrumentation.targetContext, Color.BLUE)
            view.layout(0, 0, 450, 112)
            val idle = draw(view)
            val starts = (1 until idle.width).filter { x ->
                Color.alpha(idle.getPixel(x, 56)) > 0 && Color.alpha(idle.getPixel(x - 1, 56)) == 0
            }
            assertEquals(20, starts.size)
            starts.zipWithNext().forEachIndexed { i, (left, right) ->
                assertEquals(if ((i + 1) % 5 == 0) 30 else 20, right - left)
            }
            view.level(.8f, .9f)
            view.active(false)
            view.level(.8f, .7f)
            val stopped = draw(view)
            assertTrue(idle.sameAs(stopped))
            view.active(true)
            val fresh = draw(view)
            assertTrue(idle.sameAs(fresh))
            idle.recycle(); stopped.recycle(); fresh.recycle()
        }
    }

    @Test fun pitchChangesHueAtEqualHeightAndRmsAloneKeepsThemeHue() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            for (theme in listOf("qing", "mocha")) {
                val palette = KeyboardPalette(context, KeyboardAppearance(theme = theme))
                val view = VoiceWaveformView(context, palette.muted, palette)
                view.layout(0, 0, 450, 112)
                fun sample(level: Float, pitch: Float = Float.NaN): Bitmap {
                    view.level(0f)
                    view.level(level, pitch)
                    return draw(view)
                }
                val low = sample(.7f, 0f)
                val high = sample(.7f, 1f)
                val quiet = sample(.2f)
                val loud = sample(.8f)
                fun height(b: Bitmap) = (0 until b.height).count { y -> Color.alpha(b.getPixel(430, y)) != 0 }
                fun hsv(b: Bitmap) = FloatArray(3).also { Color.colorToHSV(b.getPixel(430, 56), it) }
                assertEquals(height(low), height(high))
                assertEquals(36f, hsv(high)[0] - hsv(low)[0], 3f)
                assertTrue(height(loud) > height(quiet))
                assertEquals(hsv(quiet)[0], hsv(loud)[0], 3f)
                assertTrue(hsv(loud)[2] > hsv(quiet)[2])
                low.recycle(); high.recycle(); quiet.recycle(); loud.recycle()
            }
        }
    }

    private fun draw(view: VoiceWaveformView) = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        .also { view.draw(Canvas(it)) }

    @Test fun audioLevelChangesPixelsAndSilenceResetsTheWaveform() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = VoiceWaveformView(instrumentation.targetContext, android.graphics.Color.BLUE)
            view.layout(0, 0, 160, 60)
            fun pixels(): Bitmap = Bitmap.createBitmap(160, 60, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            val silent = pixels()
            view.level(.8f)
            val speaking = pixels()
            assertFalse("音量输入必须改变实际画面", silent.sameAs(speaking))
            view.level(0f)
            val stopped = pixels()
            assertTrue("停止后不能保留虚假的说话波形", silent.sameAs(stopped))
            silent.recycle(); speaking.recycle(); stopped.recycle()
        }
    }
}
