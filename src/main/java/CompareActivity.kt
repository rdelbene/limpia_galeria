package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Foto en grande. Al tocar otra del grupo cambia la imagen pero se mantienen el zoom y el lugar,
 * que es la forma más fácil de ver cuál está más nítida.
 */
class CompareActivity : Activity() {
    private lateinit var view: ZoomView
    private lateinit var info: TextView
    private lateinit var action: TextView
    private val strip = ArrayList<PhotoCell>()
    private val exec = Executors.newSingleThreadExecutor()
    private val cache = LruCache<Long, Bitmap>(3)
    private var photos: List<Photo> = emptyList()
    private lateinit var selected: MutableSet<Long>
    private lateinit var now: Photo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        val s = session
        // Android cerró la app mientras estaba en segundo plano: se vuelve a la lista
        if (s == null) { finish(); return }
        photos = s.photos; selected = s.selected; now = s.first
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        info = label("", 13f, TEXT2).apply { setPadding(dp(14), dp(10), dp(14), dp(8)) }
        root.addView(info)
        view = ZoomView(this)
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (photos.size > 1) {
            val l = LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), 0) }
            for (p in photos) {
                val c = PhotoCell(this); strip.add(c)
                c.setOnClickListener { now = p; show() }
                l.addView(c, LinearLayout.LayoutParams(dp(72), dp(72)).apply { rightMargin = dp(4) })
            }
            root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(l) })
        }
        action = pill("") {
            if (now.favorite) toast("Es favorita: está protegida")
            else { if (!selected.remove(now.id)) selected.add(now.id); show() }
        }
        root.addView(action, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(14), dp(10), dp(14), dp(14)) })
        setContentView(root)
        show()
    }

    private fun show() {
        val p = now
        info.text = "${p.name}\n${fecha(p.taken)} · ${p.width}×${p.height} · ${p.size.human()} · ${p.bucket}"
        val del = p.id in selected
        action.text = if (p.favorite) "★ Favorita, protegida" else if (del) "Marcada para borrar · tocá para conservar" else "Se conserva · tocá para marcarla"
        action.background = rounded(if (del) 0xFFB71C1C.toInt() else 0xFF00695C.toInt(), dpf(22f))
        photos.forEachIndexed { i, q -> strip.getOrNull(i)?.bind(q, q.id in selected, "", q.id == p.id) }
        val hit = cache.get(p.id)
        if (hit != null) { view.set(hit); return }
        exec.execute {
            if (now.id != p.id) return@execute
            val b = try { Images.decode(this, p.id, 3000, false) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (b == null) toast("No se pudo abrir la foto")
                else { cache.put(p.id, b); if (now.id == p.id) view.set(b) }
            }
        }
    }

    override fun onDestroy() { super.onDestroy(); exec.shutdownNow() }

    private class Session(val photos: List<Photo>, val first: Photo, val selected: MutableSet<Long>)

    companion object {
        const val REQ = 72
        private var session: Session? = null
        /** [selected] es el conjunto de la pantalla que llama: lo que se marca acá queda marcado allá. */
        fun open(act: Activity, photos: List<Photo>, first: Photo, selected: MutableSet<Long>) {
            session = Session(photos, first, selected)
            act.startActivityForResult(Intent(act, CompareActivity::class.java), REQ)
        }
    }
}

/** Imagen con zoom. El centro se guarda como fracción de la foto, así sirve para otra de distinto tamaño. */
class ZoomView(ctx: Context) : View(ctx) {
    private var bmp: Bitmap? = null
    private var zoom = 1f
    private var cx = 0.5f
    private var cy = 0.5f
    private val m = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun set(b: Bitmap) { bmp = b; clamp(); invalidate() }

    private fun fit(b: Bitmap) = minOf(width.toFloat() / b.width, height.toFloat() / b.height)

    private fun clamp() {
        val b = bmp ?: return
        if (width == 0) return
        val s = fit(b) * zoom
        val hx = width / 2f / (b.width * s); val hy = height / 2f / (b.height * s)
        cx = if (hx >= 0.5f) 0.5f else cx.coerceIn(hx, 1 - hx)
        cy = if (hy >= 0.5f) 0.5f else cy.coerceIn(hy, 1 - hy)
    }

    private fun zoomTo(z: Float, fx: Float, fy: Float) {
        val b = bmp ?: return
        val old = fit(b) * zoom
        zoom = z.coerceIn(1f, 12f)
        val new = fit(b) * zoom
        // El punto bajo los dedos queda quieto
        cx += (fx - width / 2f) * (1 / old - 1 / new) / b.width
        cy += (fy - height / 2f) * (1 / old - 1 / new) / b.height
        clamp(); invalidate()
    }

    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(zoom * d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            val b = bmp ?: return true
            val s = fit(b) * zoom
            cx += dx / (b.width * s); cy += dy / (b.height * s)
            clamp(); invalidate(); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomTo(if (zoom > 1.5f) 1f else 4f, e.x, e.y); return true }
    })

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) gestures.onTouchEvent(e)
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = clamp()

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        val s = fit(b) * zoom
        m.setScale(s, s)
        m.postTranslate(width / 2f - cx * b.width * s, height / 2f - cy * b.height * s)
        c.drawBitmap(b, m, paint)
    }
}
