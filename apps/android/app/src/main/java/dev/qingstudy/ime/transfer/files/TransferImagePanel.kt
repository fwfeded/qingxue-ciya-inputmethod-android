//! 原键区图片预览；只解码有界缩略图，插入能力由当前宿主声明决定。
package dev.qingstudy.ime

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

internal class TransferImagePanel(context: Context, item: JSONObject, supported: Boolean, action: (String) -> Unit) : LinearLayout(context) {
    private var bitmap: android.graphics.Bitmap? = null
    private var alive = true
    init {
        val palette = KeyboardPalette(context, KeyboardAppearance.read(context)); orientation = VERTICAL
        setBackgroundColor(palette.background)
        fun button(text: String, key: String) = Button(context).apply {
            this.text = text; textSize = 13f; isAllCaps = false; setTextColor(palette.highlight); background = palette.surface(palette.key)
            setOnClickListener { action(key) }
        }
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
        addView(button("‹ 返回互传", "back"), LayoutParams(-1, dp(44)))
        val image = ImageView(context).apply { contentDescription = "接收图片预览"; scaleType = ImageView.ScaleType.FIT_CENTER }
        addView(image, LayoutParams(-1, 0, 1f))
        addView(TextView(context).apply { text = if (supported) item.getString("name") else "当前输入框不支持图片，可复制或保存"; textSize = 12f; setTextColor(palette.muted) })
        val row = LinearLayout(context)
        row.addView(button("复制图片", "copy"), LayoutParams(0, dp(48), 1f))
        row.addView(button("保存图片", "save"), LayoutParams(0, dp(48), 1f))
        if (supported) row.addView(button("插入图片", "insert"), LayoutParams(0, dp(48), 1f))
        addView(row)
        Thread({
            val result = runCatching {
                val file = TransferFiles.data(context, item.getString("id"))
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                check(options.outWidth > 0 && options.outHeight > 0 && options.outWidth.toLong() * options.outHeight <= 32_000_000)
                options.inJustDecodeBounds = false; options.inSampleSize = 1
                while (options.outWidth / options.inSampleSize > 640 || options.outHeight / options.inSampleSize > 640) options.inSampleSize *= 2
                BitmapFactory.decodeFile(file.path, options)
            }.getOrNull()
            post { if (alive) { bitmap = result; image.setImageBitmap(result) } else result?.recycle() }
        }, "transfer-thumbnail").start()
    }
    override fun onDetachedFromWindow() { alive = false; bitmap?.recycle(); bitmap = null; super.onDetachedFromWindow() }
}
