//! 仅在用户请求整理后回读宿主；不完整、超长或不一致的编辑器快照一律拒绝替换。
package dev.qingstudy.ime

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import org.json.JSONObject

internal object EditorTextSnapshot {
    fun read(connection: InputConnection?, session: Long): JSONObject? = runCatching {
        val extracted = connection?.getExtractedText(ExtractedTextRequest().apply {
            hintMaxChars = 32768; hintMaxLines = 1000
        }, 0) ?: return null
        val text = extracted.text?.toString() ?: return null
        if (extracted.startOffset != 0 || extracted.partialStartOffset != -1 ||
            extracted.partialEndOffset != -1 || text.length > 32768) return null
        val start = extracted.selectionStart; val end = extracted.selectionEnd
        if (start !in 0..text.length || end !in 0..text.length) return null
        if (start != end && connection.getSelectedText(0)?.toString() != text.substring(minOf(start, end), maxOf(start, end))) return null
        JSONObject().put("session", session).put("text", text).put("start", start).put("end", end)
    }.getOrNull()

    fun same(a: JSONObject?, b: JSONObject?): Boolean = a != null && b != null &&
        a.optLong("session") == b.optLong("session") && a.optString("text") == b.optString("text") &&
        a.optInt("start") == b.optInt("start") && a.optInt("end") == b.optInt("end")
}
