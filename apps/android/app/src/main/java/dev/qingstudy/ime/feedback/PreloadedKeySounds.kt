//! 音库在独立音频线程加载，逐键只查内存中已就绪的采样。
package dev.qingstudy.ime

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

internal class PreloadedKeySounds(private val context: Context, private val attributes: AudioAttributes) : AutoCloseable {
    private var pool: SoundPool? = null
    private val samples = mutableMapOf<String, Int>()
    private val loaded = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    fun load() {
        pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build().also { player ->
            player.setOnLoadCompleteListener { _, id, status -> if (status == 0) loaded.add(id) }
            for (tone in FeedbackSettings.tones.keys) {
                if (tone == "system") continue
                val kinds = if (tone.startsWith("switch_")) listOf("letter", "delete", "space", "enter")
                    else listOf("letter", "delete", "action")
                for (kind in kinds) context.assets.openFd("feedback/${tone}_$kind.wav").use {
                    samples["$tone:$kind"] = player.load(it, 1)
                }
            }
        }
    }
    fun play(tone: String, kind: String, gain: Float): Int {
        val sample = if (tone.startsWith("switch_")) {
            if (kind == "action") "enter" else kind
        } else if (kind == "space" || kind == "enter") "action" else kind
        val id = samples["$tone:$sample"] ?: return 0
        if (id !in loaded) return 0
        return pool?.play(id, gain, gain, 1, 0, 1f) ?: 0
    }
    override fun close() { pool?.release(); pool = null; samples.clear(); loaded.clear() }
}
