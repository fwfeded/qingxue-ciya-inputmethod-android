//! 在原地升级后，用已安装的 SenseVoice 和 Silero 模型识别固定中文语音及静音样本。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class InstalledVoiceModelTest {
    @Test fun recognizesChineseWithThePreviouslyInstalledModel() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("checkInstalledVoice") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("需在升级前安装并校验离线语音包", VoiceModels.isReady(context))
        val directory = requireNotNull(context.getExternalFilesDir(null))
        val fixture = File(directory, "tts-daily-16khz.pcm")
        val data = fixture.readBytes()
        require(data.size in 2..640000 && data.size % 2 == 0)
        val samples = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val audio = FloatArray(samples.remaining()) { samples.get() / 32768f }
        SenseVoiceTranscriber(VoiceModels.directory(context)).use { transcriber ->
            val result = transcriber.transcribe(audio)
            assertTrue(result, result.contains("天气"))
            assertTrue(result, result.contains("散步"))
            assertEquals("", transcriber.transcribe(FloatArray(16000)))
            File(directory, "installed-voice-evidence.json").writeText(JSONObject()
                .put("sampleRate", 16000).put("samples", audio.size).put("recognized", result)
                .put("silence", "").toString(2))
        }
    }
}
