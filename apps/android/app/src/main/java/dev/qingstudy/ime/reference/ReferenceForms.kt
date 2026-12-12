//! 在词典工作线程查 ESDB 核实过的英文原形。单份只读索引，不解析为数万个常驻对象。
package dev.qingstudy.ime

import android.content.Context

internal data class ReferenceForm(val lemma: String, val part: String)

internal class ReferenceForms(context: Context) {
    private val rows = context.assets.open("reference/inflections.tsv").use { it.readBytes() }
    private val starts = IntArray(rows.count { it == LF } + 1).also { offsets ->
        var next = 1
        for (i in rows.indices) if (rows[i] == LF) offsets[next++] = i + 1
        check(offsets.last() == rows.size)
    }

    // 只比较首列 ASCII 词头。二分过程不为每个被比较的词头分配临时字符串。
    fun find(key: String): ReferenceForm? {
        var low = 0
        var high = starts.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            val start = starts[mid]
            var i = 0
            while (i < key.length && rows[start + i].toInt() == key[i].code) i++
            val diff = rows[start + i].toInt() - if (i == key.length) 9 else key[i].code
            when {
                diff < 0 -> low = mid + 1
                diff > 0 -> high = mid
                else -> {
                    val begin = start + i + 1
                    val lf = starts[mid + 1] - 1
                    val end = lf - if (rows[lf - 1].toInt() == 13) 3 else 2
                    return ReferenceForm(String(rows, begin, end - begin, Charsets.US_ASCII),
                        rows[end + 1].toInt().toChar().toString())
                }
            }
        }
        return null
    }

    private companion object {
        const val LF: Byte = 10
    }
}
