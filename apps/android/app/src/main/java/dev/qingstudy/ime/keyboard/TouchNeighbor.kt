//! 从实际字母行的键位和本次按下位置找近邻，适应交错排布、缩放和横屏。
package dev.qingstudy.ime

import android.widget.LinearLayout

internal fun KeyboardKey.neighborAtDown(rows: LinearLayout): Char? {
    val point = tapOrigin ?: return null
    if (width <= 0 || height <= 0) return null
    val localX = point.x / width
    val localY = point.y / height
    if (localX in 0.18f..0.82f && localY in 0.18f..0.82f) return null
    val row = parent as? LinearLayout ?: return null
    val x = row.left + left + point.x
    val y = row.top + top + point.y
    fun distance(dx: Float, dy: Float) = dx * dx + dy * dy
    val ownDistance = distance(localX - .5f, localY - .5f)
    var best = minOf(.66f, ownDistance + .33f)
    var letter: Char? = null
    for (i in 0 until rows.childCount) {
        val otherRow = rows.getChildAt(i) as? LinearLayout ?: continue
        for (j in 0 until otherRow.childCount) {
            val other = otherRow.getChildAt(j) as? KeyboardKey ?: continue
            val key = other.tag as? Char ?: continue
            if (other === this) continue
            val dx = (otherRow.left + other.left + other.width * .5f - x) / width
            val dy = (otherRow.top + other.top + other.height * .5f - y) / height
            val score = distance(dx, dy)
            if (score < best) {
                best = score
                letter = key
            }
        }
    }
    return letter
}
