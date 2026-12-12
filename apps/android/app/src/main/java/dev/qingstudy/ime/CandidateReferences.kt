//! 已安装的释义词典在独立线程查询，过期输入帧不再补画或上屏。
package dev.qingstudy.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import org.json.JSONArray
import java.util.concurrent.Executors

internal class CandidateReferences(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stripTicket = 0

    fun invalidate() { stripTicket++ }

    fun supplement(frame: Frame, indexes: List<Int>, receive: (Map<Int, String>) -> Unit) {
        val missing = indexes.filter { index ->
            frame.candidates.getOrNull(index)?.second?.isBlank() == true &&
                frame.senses.getOrNull(index).isNullOrEmpty() && !frame.custom.getOrElse(index) { false } &&
                (frame.isEnglishCandidate(index) || frame.englishGlossEnabled)
        }
        lookup(missing.map { frame.candidates[it].first }, true) { result ->
            receive(buildMap {
                for (index in missing) {
                    val hits = result[frame.candidates[index].first].orEmpty()
                    shortTranslation(hits, frame.isEnglishCandidate(index))?.let { put(index, it) }
                }
            })
        }
    }

    fun lookup(words: List<String>, strip: Boolean, receive: (Map<String, List<ReferenceHit>>) -> Unit) {
        val ticket = if (strip) ++stripTicket else stripTicket
        if (words.isEmpty()) return
        worker.execute {
            fun stale() = strip && ticket != stripTicket
            if (stale()) return@execute
            val result = runCatching {
                if (app.getSystemService(UserManager::class.java)?.isUserUnlocked != true ||
                    !ReferenceBooks.hasEnabled(app)) return@execute
                val hits = mutableMapOf<String, List<ReferenceHit>>()
                for (word in words.distinct()) {
                    if (stale()) return@execute
                    val found = ReferenceBooks.lookup(app, word)
                    if (found.isNotEmpty()) hits[word] = found
                }
                hits
            }.getOrNull() ?: return@execute
            if (result.isNotEmpty()) main.post { if (!stale()) receive(result) }
        }
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        private val chinese = Regex("[\\p{IsHan}·]{1,20}")
        private val english = Regex("[A-Za-z][A-Za-z’'-]*(?: [A-Za-z][A-Za-z’'-]*){0,4}")
        fun shortTranslation(hits: List<ReferenceHit>, englishCandidate: Boolean): String? {
            val pattern = if (englishCandidate) chinese else english
            val sources = if (englishCandidate) listOf("wikdict", "cow") else listOf("cedict")
            return hits.asSequence().filter { it.bookId.startsWith("local/") || it.bookId in sources }
                .sortedWith(compareBy<ReferenceHit> { it.fromLemma }
                    .thenBy { if (it.bookId.startsWith("local/")) -1 else sources.indexOf(it.bookId) })
                .flatMap { it.senses.asSequence() }
                .firstOrNull { it.length <= 64 && pattern.matches(it) }
        }
        fun selection(frame: Frame, index: Int, text: String): String = JSONArray()
            .put(index).put(frame.input).put(frame.candidates[index].first).put(text).toString()
    }
}
