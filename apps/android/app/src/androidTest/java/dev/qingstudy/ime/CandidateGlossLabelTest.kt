//! 使用无释义候选帧检查横栏、展开区与详情的语言标签。
package dev.qingstudy.ime

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.FutureTask

class CandidateGlossLabelTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun nodes(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) } else emptyList()

    private fun verify(englishMode: Boolean, englishWord: Boolean, glossEnabled: Boolean, expected: String) {
        val word = if (englishWord) "glosstestword" else "测试词"
        val item = JSONObject().put("text", word).put("gloss", "").put("senses", JSONArray())
        val frame = JSONObject().put("input", "test").put("commit", "").put("delete", false)
            .put("candidates", JSONArray().put(item)).put("english", englishMode)
            .put("englishCandidates", if (englishWord) JSONArray().put(0) else JSONArray())
            .put("englishGlossEnabled", glossEnabled)
        val checks = FutureTask<Unit> {
            val keyboard = KeyboardView(inst.targetContext) { _, _ -> }
            keyboard.render(Frame.parse(frame.toString()))
            val description = "候选 $word，$expected"
            assertEquals(1, nodes(keyboard).count { it.contentDescription == description })
            nodes(keyboard).single { it.contentDescription == "展开候选" }.performClick()
            assertEquals(2, nodes(keyboard).count { it.contentDescription == description })
            keyboard.showDetails(0)
            val details = nodes(keyboard)
            assertTrue(details.filterIsInstance<TextView>().any { it.text == expected })
            assertTrue(details.any { it.contentDescription == if (englishWord) "输入英文" else "输入中文" })
            assertTrue(details.none { it.contentDescription?.startsWith("输入译词：") == true })
        }
        inst.runOnMainSync(checks)
        checks.get()
    }

    @Test fun englishModeExplainsMissingChineseSense() =
        verify(englishMode = true, englishWord = true, glossEnabled = true, expected = "暂无中文释义")

    @Test fun mixedEnglishWordExplainsMissingChineseSenseWithEnglishGlossesDisabled() =
        verify(englishMode = false, englishWord = true, glossEnabled = false, expected = "暂无中文释义")

    @Test fun chineseWordDistinguishesMissingFromTurnedOff() {
        verify(englishMode = false, englishWord = false, glossEnabled = true, expected = "暂无英文释义")
        verify(englishMode = false, englishWord = false, glossEnabled = false, expected = "英文释义已关闭")
    }
}
