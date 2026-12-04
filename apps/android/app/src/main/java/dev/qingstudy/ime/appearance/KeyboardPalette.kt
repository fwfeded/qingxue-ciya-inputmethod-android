// 键盘共享颜色与按下反馈，每个控件使用独立 Drawable。
package dev.qingstudy.ime

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable

class KeyboardPalette(context: Context, private val appearance: KeyboardAppearance) {
    val themeId = if (appearance.theme == "system") {
        if (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            appearance.nightTheme else appearance.dayTheme
    } else appearance.theme
    internal val material = KeyboardMaterial.byId[themeId]
    internal val grain by lazy(LazyThreadSafetyMode.NONE) { material?.painter(context) }
    val dark = if (material != null) material == KeyboardMaterial.LACQUER else themeId !in listOf("qing", "light", "latte")
    private val colors = KeyboardThemes.colors(themeId)
    val background = colors[0]
    val key = colors[1]
    val function = colors[2]
    val accent = colors[3]
    val ink = colors[4]
    val muted = colors[5]
    val onAccent = colors[6]
    val pressed = colors[7]
    val highlight = when (themeId) {
        "qing", "light" -> onAccent
        "latte" -> ink // 紫色高亮只用于底色；浅灰上的小字使用正文色保证对比度。
        "dark" -> 0xFFB3E1BD.toInt()
        else -> accent
    }
    private val density = context.resources.displayMetrics.density
    internal fun toolSurface() = surface(if (material != null) function else background, inset = material != null)
    internal fun panelSurface(radius: Int) = grain?.panel(key, radius*density)
    internal val candidateColor get() = if (material == null) accent else run {
        android.graphics.Color.rgb(
            (android.graphics.Color.red(key)*2 + android.graphics.Color.red(function))/3,
            (android.graphics.Color.green(key)*2 + android.graphics.Color.green(function))/3,
            (android.graphics.Color.blue(key)*2 + android.graphics.Color.blue(function))/3)
    }
    internal val candidateInk get() = if (material == null) onAccent else ink

    fun keycap(color: Int, space: Boolean = false): android.graphics.drawable.Drawable {
        if (!appearance.keyBorders) return surface(color, inset = true)
        return KeycapDrawable(color, pressed, if (color == accent) onAccent else ink,
            density, (appearance.keyGap * density / 2).toInt(), ((appearance.keyRadius + (material?.corner ?: 7) - 7).coerceAtLeast(2)) * density,
            material = grain, shoulders = color == function || color == accent, space = space)
    }
    fun surface(color: Int, inset: Boolean = false, outline: Int? = null): android.graphics.drawable.Drawable {
        val fill = if (inset && !appearance.keyBorders && color == key) background else color
        val shape = GradientDrawable().apply {
            setColor(fill); cornerRadius = (if (inset) appearance.keyRadius else 6) * density
            if (outline != null) setStroke((1.5f * density).toInt().coerceAtLeast(1), outline)
        }
        val ripple = RippleDrawable(ColorStateList.valueOf((pressed and 0xFFFFFF) or 0x99000000.toInt()), shape, null)
        return if (inset) InsetDrawable(ripple, (appearance.keyGap * density / 2).toInt()) else ripple
    }
}
