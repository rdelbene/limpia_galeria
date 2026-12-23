package com.rdelbene.limpiagaleria

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Miniatura con nombre y carpeta. Tocar la foto la abre; tocar el círculo la marca.
 * [compact] es la versión chica de la tira de abajo del visor, sin textos.
 */
class PhotoCell(ctx: Context, private val compact: Boolean = false) : FrameLayout(ctx) {
    private val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val shade = android.view.View(ctx)
    private val mark = TextView(ctx).apply { gravity = Gravity.CENTER; textSize = if (compact) 10f else 16f; setTextColor(Color.WHITE) }
    /** Zona de toque más grande que el círculo que se ve. */
    private val markArea = FrameLayout(ctx)
    private val tag = text(11f, true)
    private val name = text(11f, true).apply { maxLines = 3 }
    private val folder = text(10f, false).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.START }
    private val extra = text(10f, false).apply { maxLines = 2 }

    private fun text(size: Float, bold: Boolean) = context.label("", size, Color.WHITE, bold)

    init {
        addView(image, LayoutParams(MATCH, MATCH))
        addView(shade, LayoutParams(MATCH, MATCH))
        val d = ctx.dp(if (compact) 16 else 30)
        markArea.addView(mark, LayoutParams(d, d, Gravity.TOP or Gravity.END).apply { val g = ctx.dp(if (compact) 8 else 6); setMargins(0, g, g, 0) })
        val a = if (compact) d + ctx.dp(12) else ctx.dp(52)
        addView(markArea, LayoutParams(a, a, Gravity.TOP or Gravity.END))
        if (!compact) {
            tag.setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
            addView(tag, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(ctx.dp(5), ctx.dp(8), ctx.dp(44), 0) })
            val cap = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundColor(0xB8000000.toInt())
                setPadding(ctx.dp(7), ctx.dp(4), ctx.dp(7), ctx.dp(5))
                addView(name); addView(folder); addView(extra)
            }
            addView(cap, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        }
    }

    fun onMark(f: () -> Unit) = markArea.setOnClickListener { f() }

    /** [remove] = marcada; [danger] pinta la marca como borrado (en la papelera solo es una selección). */
    fun bind(p: Photo, remove: Boolean, label: String, more: String = p.size.human(), highlight: Boolean = false, danger: Boolean = true, pickable: Boolean = true) {
        if (image.tag != p.id) Images.thumb(image, p)
        val color = if (danger) DANGER else ACCENT
        shade.background = GradientDrawable().apply {
            setColor(if (remove) 0x55000000 else 0)
            if (remove) setStroke(context.dp(3), color) else if (highlight) setStroke(context.dp(3), if (compact) Color.WHITE else ACCENT)
        }
        if (compact) {
            // La actual: más grande, sin atenuar y con marco blanco por fuera. Si además está marcada, el rojo va por dentro.
            scaleX = if (highlight) 1f else 0.84f; scaleY = scaleX
            alpha = if (highlight) 1f else 0.6f
            val red = GradientDrawable().apply { setColor(if (remove) 0x40D32F2F else 0); if (remove) setStroke(context.dp(3), 0xFFE53935.toInt()) }
            val white = GradientDrawable().apply { if (highlight) setStroke(context.dp(4), Color.WHITE) }
            shade.background = android.graphics.drawable.LayerDrawable(arrayOf(red, white)).apply { if (highlight) setLayerInset(0, context.dp(4), context.dp(4), context.dp(4), context.dp(4)) }
        }
        mark.text = if (p.favorite && danger) "★" else if (remove) (if (danger) "✕" else "✓") else ""
        mark.background = rounded(if (remove) (if (danger) 0xFFD32F2F.toInt() else 0xFF00695C.toInt()) else 0x66000000, context.dpf(15f), context.dp(if (compact) 1 else 2), Color.WHITE)
        mark.visibility = if (compact && !remove && !p.favorite) INVISIBLE else VISIBLE
        val t = if (p.video) "▶ ${p.length()}" + (if (label.isEmpty()) "" else " · $label") else label
        markArea.visibility = if (pickable) VISIBLE else GONE
        tag.text = t
        tag.visibility = if (t.isEmpty()) GONE else VISIBLE
        tag.background = rounded(if (highlight) 0xFF00695C.toInt() else 0xAA000000.toInt(), context.dpf(8f))
        name.text = p.name; folder.text = p.folder
        extra.text = (if (Photo.type(p.name).isEmpty()) "⚠ nombre sin terminación · " else "") + more
        contentDescription = "${p.name}, carpeta ${p.folder}" + if (remove) ", marcada" else ""
        markArea.contentDescription = if (remove) "Desmarcar" else "Marcar"
    }
}
