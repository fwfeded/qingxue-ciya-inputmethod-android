package dev.qingstudy.ime

import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max

/** Own one strip press until release, or hand a horizontal drag back to the scrolling strip. */
internal class CandidateSwipe(
    private val view: CandidateView,
    val translation: String?,
    private val hint: (String?, String?) -> Unit,
    val commit: () -> Unit
) {
    private enum class Phase { IDLE, TAP, MOVED, TRANSLATE, CANCELLED }
    private var phase = Phase.IDLE
    val tracking: Boolean get() = phase != Phase.IDLE
    private var originX = 0f
    private var originY = 0f
    private val density = view.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
    private var held = false
    private var armed = false
    private var shownHint: String? = null
    private val hold = Runnable {
        if (phase == Phase.TAP) {
            held = true
            show(if (translation == null) "松手查看完整释义" else "松手查看完整释义，或下滑输入译词")
        }
    }

    fun touch(event: MotionEvent): Boolean {
        if (!view.isEnabled) { cancel(); return true }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                phase = Phase.TAP
                originX = event.rawX
                originY = event.rawY
                view.isPressed = true
                view.parent?.requestDisallowInterceptTouchEvent(true)
                view.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> track(event)
            MotionEvent.ACTION_UP -> {
                track(event)
                val release = phase
                val translate = armed
                val details = held
                cancel()
                when {
                    release == Phase.TAP && details -> view.performLongClick()
                    release == Phase.TAP -> view.performClick()
                    release == Phase.TRANSLATE && translate -> commit()
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancel()
        }
        return true
    }

    private fun track(event: MotionEvent) {
        if (phase == Phase.IDLE || phase == Phase.CANCELLED) return
        val dx = abs(event.rawX - originX)
        val dy = event.rawY - originY
        if (phase == Phase.TAP && max(dx, abs(dy)) > slop) {
            phase = Phase.MOVED
            view.removeCallbacks(hold)
            view.isPressed = false
            show(null)
        }
        if (phase == Phase.MOVED) {
            when {
                dx > 12 * density && dx > abs(dy) * 1.25f -> {
                    phase = Phase.CANCELLED
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                dy > 20 * density && dy > dx * 1.25f -> phase = Phase.TRANSLATE
                dy < -16 * density -> phase = Phase.CANCELLED
            }
        }
        if (phase == Phase.TRANSLATE) {
            armed = translation != null && dy >= 18 * density && dx < 60 * density
            view.translationArmed = armed
            show(when {
                armed -> "松手输入「$translation」"
                translation == null -> "此候选暂无译词"
                else -> "松手取消"
            })
        }
    }

    private fun show(message: String?) {
        if (shownHint != message) { shownHint = message; hint(message, if (armed) translation else null) }
    }

    fun cancel() {
        if (phase == Phase.IDLE) return
        phase = Phase.IDLE
        view.removeCallbacks(hold)
        view.parent?.requestDisallowInterceptTouchEvent(false)
        view.isPressed = false
        view.translationArmed = false
        held = false
        armed = false
        show(null)
    }
}
