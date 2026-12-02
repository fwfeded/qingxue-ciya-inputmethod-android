//! 同一键盘内，已经松开的普通字母等前面的触点确定手势后，依次提交。
package dev.qingstudy.ime

internal class LetterPressOrder {
    private val presses = ArrayDeque<Press>()
    private var generation = 0L

    inner class Press internal constructor(private val started: Long) {
        internal var click: (() -> Unit)? = null

        fun tap(action: () -> Unit) {
            if (started != generation) return
            if (this in presses) {
                click = action
                drain()
            } else {
                // 已超过长按时限的手指仍可在抬起时点击，期间其他字母无需等它。
                action()
            }
        }

        fun leave() {
            if (presses.remove(this)) drain()
        }
    }

    fun down(): Press = Press(generation).also { presses.addLast(it) }

    fun beforeOtherAction(): Boolean {
        // 空格、退格、符号等生效前，先提交已确认的字母；仍按住的手指之间继续保留顺序。
        val started = generation
        while (generation == started) {
            val ready = presses.indexOfFirst { it.click != null }
            if (ready < 0) return true
            presses.removeAt(ready).click?.invoke()
        }
        return false
    }

    fun clear() {
        generation++
        presses.clear()
    }

    private fun drain() {
        while (true) {
            val action = presses.firstOrNull()?.click ?: return
            presses.removeFirst()
            // 点击回调可以同步切换编辑器或重建键盘，每次重新从有效队列取下一项。
            action()
        }
    }
}
