//! 真实音频的归一化显示音量；不生成与麦克风无关的随机波形。
package dev.qingstudy.ime

import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.sqrt

internal object VoiceLevel {
    const val DISPLAY_INTERVAL_MS = 38L

    fun fromPcm(samples: FloatArray, count: Int): Float {
        val size = count.coerceIn(0, samples.size)
        if (size == 0) return 0f
        var power = 0.0
        for (index in 0 until size) {
            val value = samples[index]
            if (value.isFinite()) { val bounded = value.coerceIn(-1f, 1f).toDouble(); power += bounded * bounded }
        }
        val rms = sqrt(power / size)
        if (rms < .003) return 0f
        return ((20 * log10(rms) + 55) / 48).toFloat().coerceIn(0f, 1f)
    }

    // 两条 PCM 来源都提供 16 kHz 单声道。找第一个可信周期；返回对数色阶，清辅音等无周期信号返回 NaN。
    fun pitchFromPcm(samples: FloatArray, count: Int, level: Float): Float {
        val size = count.coerceIn(0, samples.size)
        val maxLag = 229 // 约 70 Hz
        val window = minOf(384, size - maxLag - 1)
        if (!(level > 0f) || window < 160) return Float.NaN
        val points = (window + 1) / 2
        var sum = 0.0
        var energy = 0.0
        for (i in 0 until window step 2) {
            val a = samples[i].toDouble()
            sum += a
            energy += a * a
        }
        val variance = energy - sum * sum / points
        if (!(variance > points * 0.000009)) return Float.NaN
        var before = 1.0
        var previous = 1.0
        var fell = false
        for (lag in 1..maxLag + 1) {
            var xy = 0.0
            var yy = 0.0
            var sy = 0.0
            for (i in 0 until window step 2) {
                val b = samples[i + lag].toDouble()
                sy += b
                yy += b * b
                xy += samples[i] * b
            }
            val denominator = sqrt(variance * (yy - sy * sy / points))
            val correlation = if (denominator > 0) (xy - sum * sy / points) / denominator else 0.0
            if (correlation < .4) fell = true
            if (fell && previous > .80 && previous > before && previous >= correlation) {
                val hz = 16000.0 / (lag - 1)
                if (hz !in 69.5..485.0) return Float.NaN
                return (log2(hz / 85.0) / 2.35).toFloat().coerceIn(0f, 1f)
            }
            before = previous
            previous = correlation
        }
        return Float.NaN
    }

    // 提供方的 dB 尺度可能不同，此区间仅用于有界显示，不当作声压测量。
    fun fromRmsDb(rmsDb: Float): Float = if (rmsDb.isFinite()) ((rmsDb + 2f) / 12f).coerceIn(0f, 1f) else 0f
}
