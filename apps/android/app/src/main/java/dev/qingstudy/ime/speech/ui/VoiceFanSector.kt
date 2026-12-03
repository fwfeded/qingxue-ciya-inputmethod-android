//! C 版扇面的预览坐标。绘制和滑动命中共用同一条带圆角的闭合路径。
package dev.qingstudy.ime

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Region
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

internal enum class VoiceFanSector(
    val command: String,
    val label: String,
    val description: String,
    val hint: String,
    angle: Float
) {
    CANCEL("cancel", "撤回", "撤回本次语音", "松手撤回本次语音", -32f),
    ORGANIZE("organize", "整理", "整理本次语音，先核对原文", "松手整理，先核对原文", 0f),
    NEWLINE("newline", "换行", "插入换行", "松手插入换行", 32f);

    val anchor = fanPoint(181f, 135f, angle)
    private val lo = angle - 15.2f
    private val hi = angle + 15.2f
    private val outer = RectF(180f - 217f, 251f - 165f, 180f + 217f, 251f + 165f)
    private val inner = RectF(180f - 146f, 251f - 106f, 180f + 146f, 251f + 106f)
    val face = Path().apply {
        // Android 从正右方起算角度；预览以正上方为零度。
        arcTo(outer, lo + 1f - 90f, hi - lo - 2f, true)
        corner(fanPoint(217f, 165f, hi), fanPoint(213f, 162f, hi))
        fanPoint(150f, 109f, hi).let { lineTo(it.x, it.y) }
        corner(fanPoint(146f, 106f, hi), fanPoint(146f, 106f, hi - 1f))
        arcTo(inner, hi - 1f - 90f, lo - hi + 2f)
        corner(fanPoint(146f, 106f, lo), fanPoint(150f, 109f, lo))
        fanPoint(213f, 162f, lo).let { lineTo(it.x, it.y) }
        corner(fanPoint(217f, 165f, lo), fanPoint(217f, 165f, lo + 1f))
        close()
    }
    val rim = Path().apply { addArc(outer, lo + 1.8f - 90f, hi - lo - 3.6f) }
    private val hitRegion = Region().apply {
        // Region 使用整数格；放大同一条绘制路径，让弧边和两侧窄缝都保留亚像素精度。
        val enlarged = Path()
        face.transform(Matrix().apply { setScale(HIT_SCALE, HIT_SCALE) }, enlarged)
        setPath(enlarged, Region(0, 0, (FAN_WIDTH * HIT_SCALE).toInt(), (FAN_HEIGHT * HIT_SCALE).toInt()))
    }

    fun contains(x: Float, y: Float): Boolean =
        hitRegion.contains(floor(x * HIT_SCALE).toInt(), floor(y * HIT_SCALE).toInt())

    val glyph = Path().apply {
        when (command) {
            "cancel" -> {
                moveTo(8f, 10f); lineTo(3f, 15f); lineTo(8f, 20f)
                moveTo(4f, 15f); lineTo(14f, 15f); arcTo(8f, 3f, 20f, 15f, 90f, -180f, false)
            }
            "organize" -> {
                moveTo(4f, 14f); lineTo(12f, 6f); lineTo(17f, 11f)
                lineTo(9f, 19f); lineTo(3f, 20f); close()
                moveTo(14f, 4f); lineTo(16f, 2f); lineTo(21f, 7f); lineTo(19f, 9f)
                moveTo(4f, 5f); lineTo(4f, 9f)
                moveTo(2f, 7f); lineTo(6f, 7f)
            }
            "newline" -> {
                moveTo(20f, 4f); lineTo(20f, 14f); lineTo(5f, 14f)
                moveTo(10f, 9f); lineTo(5f, 14f); lineTo(10f, 19f)
            }
        }
    }
}

internal const val FAN_WIDTH = 360f
internal const val FAN_HEIGHT = 235f
private const val HIT_SCALE = 8f

private fun fanPoint(rx: Float, ry: Float, angle: Float): PointF {
    val radians = Math.toRadians(angle.toDouble())
    return PointF(180f + rx * sin(radians).toFloat(), 251f - ry * cos(radians).toFloat())
}

private fun Path.corner(control: PointF, end: PointF) = quadTo(control.x, control.y, end.x, end.y)
