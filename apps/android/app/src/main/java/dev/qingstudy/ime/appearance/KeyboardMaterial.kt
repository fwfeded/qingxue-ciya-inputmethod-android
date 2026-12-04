//! 预览与原生界面共用的六张材质，纹理仅绘制在键沿、功能键肩部和卡片边框。
package dev.qingstudy.ime

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.LruCache

internal enum class KeyboardMaterial(val id: String, val title: String, val art: Int, val widthDp: Int,
    val heightDp: Int, val lip: Int, val corner: Int) {
    GLASS("glass", "琉璃", R.drawable.grain_glass, 148, 59, 4, 7),
    CELADON("celadon", "天青", R.drawable.grain_celadon, 159, 60, 3, 8),
    PEARL("pearl", "贝母", R.drawable.grain_pearl, 132, 54, 4, 9),
    LACQUER("lacquer", "玄金", R.drawable.grain_lacquer, 127, 54, 3, 5),
    CARMINE("carmine", "胭脂", R.drawable.grain_carmine, 139, 53, 4, 7),
    COBALT("cobalt", "青花", R.drawable.grain_cobalt, 171, 64, 3, 6);

    fun painter(context: Context): MaterialPainter {
        val image = synchronized(images) { images.get(art) ?: BitmapFactory.decodeResource(context.resources, art).also { images.put(art, it) } }
        return MaterialPainter(image, this, context.resources.displayMetrics.density)
    }
    companion object {
        private val images = LruCache<Int, Bitmap>(6)
        val byId = entries.associateBy { it.id }
    }
}

internal class MaterialPainter(image: Bitmap, val material: KeyboardMaterial, private val d: Float) {
    private val grain = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(image, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setLocalMatrix(Matrix().apply { setScale(material.widthDp*d/image.width, material.heightDp*d/image.height) })
        }
    }
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inner = RectF()
    private val bevel = Path()

    fun draw(canvas: Canvas, bounds: RectF, radius: Float, color: Int, shoulders: Boolean = false,
        space: Boolean = false, panel: Boolean = false, depth: Float = 0f, alpha: Int = 255) {
        if (bounds.isEmpty) return
        grain.alpha = alpha
        paper.color = color
        paper.alpha = alpha
        canvas.drawRoundRect(bounds, radius, radius, grain)
        val rim = material.lip*d
        inner.set(bounds.left + (if (panel) 6 else 1)*d, bounds.top + (if (panel) 3 else 1)*d,
            bounds.right - (if (panel) 3 else 1)*d, bounds.bottom - (rim*(1-depth) + d*depth))
        val r = (radius-d).coerceAtLeast(0f)
        if (shoulders) {
            val w = minOf(inner.width()*.23f, 15*d)
            val h = minOf(inner.height()*.27f, 12*d)
            bevel.rewind()
            bevel.moveTo(inner.left+w, inner.top)
            bevel.lineTo(inner.right, inner.top)
            bevel.lineTo(inner.right, inner.bottom-h)
            bevel.quadTo(inner.right-w*.45f, inner.bottom-h*.85f, inner.right-w, inner.bottom)
            bevel.lineTo(inner.left,inner.bottom)
            bevel.lineTo(inner.left,inner.top+h)
            bevel.quadTo(inner.left+w*.5f,inner.top+h*.85f,inner.left+w,inner.top)
            bevel.close()
            canvas.save()
            canvas.clipPath(bevel)
            canvas.drawRoundRect(inner,r,r,paper)
            canvas.restore()
        } else canvas.drawRoundRect(inner,r,r,paper)
        if (space) {
            val cx = inner.centerX()
            canvas.drawRoundRect(cx-inner.width()*.2f, inner.bottom-5*d, cx+inner.width()*.2f, inner.bottom-3*d, 2*d, 2*d, grain)
        }
        if (panel && inner.width() > 140*d) {
            val size = minOf(inner.width()*.15f, 52*d)
            bevel.rewind()
            bevel.moveTo(inner.right-size, inner.top)
            bevel.lineTo(inner.right-r, inner.top)
            bevel.quadTo(inner.right,inner.top,inner.right,inner.top+r)
            bevel.lineTo(inner.right,inner.top+12*d)
            bevel.quadTo(inner.right-size*.45f,inner.top+13*d,inner.right-size,inner.top)
            bevel.close()
            grain.alpha = alpha*2/3
            canvas.drawPath(bevel,grain)
        }
    }

    fun panel(fill: Int, radius: Float): Drawable = object : Drawable() {
        private val area = RectF()
        private var opacity = 255
        override fun onBoundsChange(bounds: Rect) { area.set(bounds) }
        override fun draw(canvas: Canvas) = this@MaterialPainter.draw(canvas,area,radius,fill,panel=true,alpha=opacity)
        override fun getOutline(outline: Outline) { outline.setRoundRect(bounds,radius) }
        override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
