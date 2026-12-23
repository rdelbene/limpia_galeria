package com.rdelbene.limpiagaleria

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/** Miniatura con marca de "se borra", etiqueta abajo y estrella si es favorita. */
class PhotoCell(ctx: Context) : FrameLayout(ctx) {
    val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val shade = android.view.View(ctx)
    private val mark = TextView(ctx).apply { gravity = Gravity.CENTER; textSize = 14f; setTextColor(Color.WHITE) }
    private val tag = TextView(ctx).apply {
        textSize = 11f; setTextColor(Color.WHITE); setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2)); maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    init {
        addView(image, LayoutParams(MATCH, MATCH))
        addView(shade, LayoutParams(MATCH, MATCH))
        addView(mark, LayoutParams(ctx.dp(26), ctx.dp(26), Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(6), ctx.dp(6), 0) })
        addView(tag, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(ctx.dp(4), 0, ctx.dp(4), ctx.dp(4)) })
    }

    fun bind(p: Photo, remove: Boolean, text: String, highlight: Boolean = false) {
        if (image.tag != p.id) Images.thumb(image, p.id)
        shade.background = GradientDrawable().apply {
            setColor(if (remove) 0x66000000 else 0)
            if (remove) setStroke(context.dp(3), DANGER) else if (highlight) setStroke(context.dp(3), ACCENT)
        }
        mark.text = if (p.favorite) "★" else if (remove) "✕" else ""
        mark.background = rounded(if (remove) 0xFFD32F2F.toInt() else 0x88000000.toInt(), context.dpf(13f), context.dp(1), Color.WHITE)
        tag.text = text
        tag.visibility = if (text.isEmpty()) GONE else VISIBLE
        tag.background = rounded(if (highlight) 0xFF00695C.toInt() else 0xAA000000.toInt(), context.dpf(8f))
        contentDescription = p.name + (if (remove) ", para borrar" else ", se conserva")
    }
}
