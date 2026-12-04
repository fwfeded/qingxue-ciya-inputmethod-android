//! 验证新增四类采样能由设备端实际解码、播放，并保留历史音色。
package dev.qingstudy.ime

import android.media.AudioAttributes
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialSoundsTest {
    @Test fun allSwitchSamplesLoadAndPlayAndOldLowToneStillWorks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val saved = Preferences.read(context)
        val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
        try {
            PreloadedKeySounds(context, music).use { bank ->
                bank.load()
                val ids = FeedbackSettings.tones.keys.filter { it.startsWith("switch_") }
                assertEquals(6, ids.size)
                for (tone in ids + "low") {
                    FeedbackSettings.save(context, FeedbackSettings(sound = true, tone = tone))
                    assertEquals(tone, FeedbackSettings.read(context).tone)
                    for (kind in listOf("letter","delete","space","enter")) {
                        val deadline = SystemClock.uptimeMillis() + 2500
                        var stream = 0
                        while (stream == 0 && SystemClock.uptimeMillis() < deadline) {
                            stream = bank.play(tone, kind, .15f)
                            if (stream == 0) SystemClock.sleep(10)
                        }
                        assertTrue("$tone/$kind", stream > 0)
                        SystemClock.sleep(65)
                    }
                }
            }
        } finally { Preferences.save(context, saved) }
    }
}
