//! 宿主能力边界；不完整提取和相互矛盾的选区不能获得写入计划。
package dev.qingstudy.ime

import android.view.inputmethod.*
import org.junit.Test
import org.junit.Assert.*

class EditorTextSnapshotTest {
    private fun connection(offset: Int = 0, partial: Int = -1, selected: String? = "好") = object : BaseInputConnection(
        android.view.View(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext), false) {
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int) = ExtractedText().apply {
            text = "你好"; startOffset = offset; partialStartOffset = partial; partialEndOffset = partial
            selectionStart = 1; selectionEnd = 2
        }
        override fun getSelectedText(flags: Int): CharSequence? = selected
    }
    @Test fun completeSnapshotPreservesUtf16RangeAndEditorIdentity() {
        val snapshot = EditorTextSnapshot.read(connection(), 7)!!
        assertEquals("你好", snapshot.getString("text")); assertEquals(1, snapshot.getInt("start"))
        assertEquals(7, snapshot.getLong("session")); assertFalse(EditorTextSnapshot.same(snapshot, EditorTextSnapshot.read(connection(), 8)))
    }
    @Test fun partialUnsupportedAndContradictoryHostsAreRejected() {
        assertNull(EditorTextSnapshot.read(null, 1))
        assertNull(EditorTextSnapshot.read(connection(offset = 100), 1))
        assertNull(EditorTextSnapshot.read(connection(partial = 0), 1))
        assertNull(EditorTextSnapshot.read(connection(selected = "你"), 1))
        assertNull(EditorTextSnapshot.read(connection(selected = null), 1))
    }
}
