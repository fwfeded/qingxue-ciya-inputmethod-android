//! 音量由真实样本计算，静音、非数值及异常幅度不得生成虚假波形。
package dev.qingstudy.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VoiceLevelTest {
    @Test fun pcmSilenceIsZeroAndLouderSamplesIncreaseTheLevel() {
        assertEquals(0f, VoiceLevel.fromPcm(FloatArray(640), 640), 0f)
        val quiet = VoiceLevel.fromPcm(floatArrayOf(.01f, -.01f), 2)
        val loud = VoiceLevel.fromPcm(floatArrayOf(.3f, -.3f), 2)
        assertTrue(quiet > 0f)
        assertTrue(loud > quiet)
        assertTrue(loud <= 1f)
    }
    @Test fun pcmOnlyUsesTheReadRegionAndHandlesInvalidSamples() {
        assertEquals(0f, VoiceLevel.fromPcm(floatArrayOf(0f, 0f, 1f), 2), 0f)
        assertEquals(0f, VoiceLevel.fromPcm(floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY), 2), 0f)
        assertEquals(1f, VoiceLevel.fromPcm(floatArrayOf(10f, -10f), 2), 0f)
    }
    @Test fun providerDbIsBoundedAndPreservesSignalOrder() {
        assertEquals(0f, VoiceLevel.fromRmsDb(Float.NaN), 0f)
        assertEquals(0f, VoiceLevel.fromRmsDb(-10f), 0f)
        assertTrue(VoiceLevel.fromRmsDb(8f) > VoiceLevel.fromRmsDb(2f))
        assertEquals(1f, VoiceLevel.fromRmsDb(100f), 0f)
    }

    @Test fun equallyLoudTonesHaveDifferentPitchButTheSameLevel() {
        fun tone(hz: Int) = FloatArray(640) { (.2 * sin(2 * PI * hz * it / 16000)).toFloat() }
        val low = tone(100)
        val high = tone(300)
        val lowLevel = VoiceLevel.fromPcm(low, low.size)
        val highLevel = VoiceLevel.fromPcm(high, high.size)
        assertEquals(lowLevel, highLevel, .001f)
        val lowPitch = VoiceLevel.pitchFromPcm(low, low.size, lowLevel)
        val highPitch = VoiceLevel.pitchFromPcm(high, high.size, highLevel)
        assertTrue(lowPitch in .08f.. .14f)
        assertTrue(highPitch in .74f.. .81f)
    }

    @Test fun silenceDcNoiseAndShortReadsHaveNoPitch() {
        val noise = java.util.Random(5149)
        val samples = FloatArray(640) { noise.nextFloat() * .2f - .1f }
        fun pitch(data: FloatArray, count: Int = data.size) =
            VoiceLevel.pitchFromPcm(data, count, VoiceLevel.fromPcm(data, count))
        assertTrue(pitch(FloatArray(640)).isNaN())
        assertTrue(pitch(FloatArray(640) { .2f }).isNaN())
        assertTrue(pitch(samples).isNaN())
        val tone = FloatArray(640) { (.2 * sin(2 * PI * 200 * it / 16000)).toFloat() }
        assertTrue(pitch(tone, 100).isNaN())
    }
}
