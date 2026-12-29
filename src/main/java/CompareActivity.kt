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
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView
import java.util.concurrent.Executors

/**
 * Foto en grande, con las acciones del menú desde donde se abrió. Deslizar pasa a la siguiente.
 * En un grupo, al cambiar de foto se mantienen el zoom y el lugar, que es la forma más fácil de comparar nitidez.
 */
class CompareActivity : Activity() {
    private lateinit var view: ZoomView
    private lateinit var info: TextView
    private lateinit var leftBtn: TextView
    private lateinit var rightBtn: TextView
    private lateinit var stage: FrameLayout
    private lateinit var play: TextView
    /** Sobre la foto grande: si se conserva o se borra. */
    private lateinit var badge: TextView
    private var player: VideoView? = null
    private var controls: MediaController? = null
    private val strip = ArrayList<PhotoCell>()
    private var stripScroll: HorizontalScrollView? = null
    private val exec = Executors.newSingleThreadExecutor()
    private val cache = LruCache<Long, Bitmap>(3)
    private lateinit var s: Session
    private var photos: List<Photo> = emptyList()
    private var sharp: Map<Long, Int> = emptyMap()
    private var score: Map<Long, Int> = emptyMap()
    private var at = 0
    private val flow = TrashFlow(this)
    private val grouped get() = s.cat == Cat.SIMILAR || s.cat == Cat.COPIES || s.cat == Cat.VIDEO_COPIES
    private val now get() = photos[at]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        // Android cerró la app mientras estaba en segundo plano: se vuelve a la lista
        s = session ?: run { finish(); return }
        photos = s.photos; at = photos.indexOf(s.first).coerceAtLeast(0)
        if (s.cat == Cat.SIMILAR) { sharp = Grouping.sharpness(photos); score = Grouping.scores(photos) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        info = label("", 13f, TEXT2).apply { setPadding(dp(14), dp(10), dp(14), dp(8)); setTextIsSelectable(true) }
        root.addView(info)
        view = ZoomView(this).apply { onSwipe = { go(at + it) } }
        stage = FrameLayout(this)
        stage.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        play = label("▶", 40f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = rounded(0x99000000.toInt(), dpf(42f)); contentDescription = "Reproducir"
            setOnClickListener { playVideo() }
        }
        stage.addView(play, FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER))
        badge = label("", 15f, Color.WHITE, true).apply { setPadding(dp(14), dp(7), dp(14), dp(7)); elevation = dpf(4f) }
        stage.addView(badge, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
        root.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (grouped && photos.size > 1) {
            val l = LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), 0) }
            photos.forEachIndexed { i, _ ->
                val c = PhotoCell(this, true); strip.add(c)
                c.isClickable = true; c.setOnClickListener { go(i) }; c.onMark { go(i) }
                l.addView(c, LinearLayout.LayoutParams(dp(72), dp(72)).apply { rightMargin = dp(4) })
            }
            stripScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(l) }
            root.addView(stripScroll)
        }
        leftBtn = pill("") { onLeft() }; rightBtn = pill("") { onRight() }
        root.addView(LinearLayout(this).apply {
            setPadding(dp(14), dp(10), dp(14), dp(14))
            addView(leftBtn, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
            addView(rightBtn, LinearLayout.LayoutParams(0, MATCH, 1f))
            if (s.lookOnly) visibility = View.GONE
        })
        setContentView(root)
        show()
    }

    private fun go(i: Int) {
        if (i !in photos.indices) return
        at = i; stopVideo()
        if (!grouped) view.reset()
        show()
    }

    private fun playVideo() {
        stopVideo()
        val v = VideoView(this)
        val swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (kotlin.math.abs(vx) > 600 && kotlin.math.abs(vx) > kotlin.math.abs(vy) * 1.5f) go(at + if (vx < 0) 1 else -1)
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean { controls?.let { if (it.isShowing) it.hide() else it.show() }; return true }
        })
        controls = MediaController(this).also { it.setAnchorView(v); v.setMediaController(it) }
        v.setOnTouchListener { _, e -> swipe.onTouchEvent(e); true }
        v.setOnErrorListener { _, _, _ -> toast("No se pudo reproducir"); stopVideo(); show(); true }
        v.setOnCompletionListener { stopVideo(); show() }
        stage.addView(v, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        player = v; play.visibility = View.GONE
        v.setVideoURI(Gallery.uri(now)); v.start()
    }

    private fun stopVideo() {
        controls?.hide(); controls = null
        player?.let { it.stopPlayback(); stage.removeView(it) }
        player = null
    }

    override fun onPause() { super.onPause(); if (player != null) { stopVideo(); show() } }

    private fun onLeft() {
        val p = now
        when {
            s.cat == null -> flow.start(listOf(p), TrashFlow.Op.RESTORE) { ok -> if (ok.isNotEmpty()) { Store.get(this).restored(ok); toast("Recuperada"); gone(p) } }
            grouped -> { // dejar solo esta
                val before = HashSet(s.selected)
                s.selected.addAll(photos.filter { it.id != p.id && !it.favorite && !(s.cat == Cat.SIMILAR && it.unit == p.unit) }.map { it.id })
                photos.filter { it.id == p.id || (s.cat == Cat.SIMILAR && it.unit == p.unit) }.forEach { s.selected.remove(it.id) }
                show()
                undoBar("Se conserva esta y se marcan las demás") { s.selected.clear(); s.selected.addAll(before); show() }
            }
            else -> {
                Store.get(this).ignore(listOf(p.id), s.cat!!.key)
                val a = Undo.kept(this, listOf(p), s.cat!!); val pos = at; val was = p.id in s.selected
                // La última: se cierra el visor y se deshace desde el inicio
                gone(p)
                if (!isFinishing) undoBar(if (s.cat == Cat.BEST) "Quitaste ${p.name} de la lista" else "Conservaste ${p.name}") {
                    Undo.run(this, flow, a) {
                        s.done?.remove(p.id); if (was) s.selected.add(p.id)
                        photos = photos.toMutableList().apply { add(pos.coerceAtMost(size), p) }
                        go(pos)
                    }
                }
            }
        }
    }

    private fun onRight() {
        val p = now
        if (s.cat == null) {
            confirm("¿Borrar para siempre?", "${p.name} se va a borrar definitivamente. Esto no se puede deshacer.", "Borrar", true) {
                flow.start(listOf(p), TrashFlow.Op.DELETE) { ok -> if (ok.isNotEmpty()) { toast("Borrada"); gone(p) } }
            }
            return
        }
        if (p.favorite && s.cat != Cat.BEST) return toast("Es favorita: está protegida")
        if (s.selected.remove(p.id)) return show()
        s.selected.add(p.id)
        // En las listas largas, al marcar se pasa sola a la siguiente
        if (!grouped && at < photos.size - 1) go(at + 1) else show()
    }

    /** La foto ya se resolvió: sale de la lista y se muestra la que sigue. */
    private fun gone(p: Photo) {
        s.done?.add(p.id); s.selected.remove(p.id)
        stopVideo()
        photos = photos.filter { it.id != p.id }
        if (photos.isEmpty()) { finish(); return }
        at = at.coerceAtMost(photos.size - 1)
        view.reset(); show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        flow.onResult(request, result)
    }

    private fun show() {
        val p = now; val del = p.id in s.selected
        if (player == null) play.visibility = if (p.video) View.VISIBLE else View.GONE
        info.text = (if (photos.size > 1) "${at + 1} de ${photos.size} · " else "") + "${p.name}\n📁 ${p.folder}\n${fecha(p.date)} · ${p.width}×${p.height} · ${p.size.human()}" + (if (p.video) " · ${p.length()}" else "") +
            (if (s.cat == Cat.BEST) p.tech?.let { t -> "\nPuntaje ${"%.1f".format(ES, Best.score(p))}: belleza ${Best.beauty(p).toInt()}, nitidez ${Best.sharp(p.feat!!).toInt()}, luz ${t.light.toInt()}, color ${t.color.toInt()}, contraste ${t.contrast.toInt()}, sombras ${t.shadows.toInt()}" } ?: "" else "") +
            (sharp[p.id]?.let { "\nPuntaje ${score[p.id]} · nitidez $it % · luz y color ${p.look.toInt()} de 100" } ?: "")
        when {
            s.cat == null -> { leftBtn.text = "Recuperar"; rightBtn.text = "Borrar para siempre" }
            grouped -> { leftBtn.text = "Dejar solo esta"; rightBtn.text = if (p.favorite) "★ Protegida" else if (del) "Marcada ✕\nTocá para conservar" else "Se conserva\nTocá para marcar" }
            s.cat == Cat.BEST -> { leftBtn.text = "Quitar de la lista"; rightBtn.text = if (del) "Elegida ✓\nTocá para soltarla" else "Elegir" }
            else -> { leftBtn.text = "Conservar"; rightBtn.text = if (del) "Marcada ✕\nTocá para desmarcar" else "Marcar para borrar" }
        }
        val decided = s.cat != null && !s.lookOnly && (del || grouped)
        badge.visibility = if (decided) View.VISIBLE else View.GONE
        badge.text = if (s.cat == Cat.BEST) "✓ ELEGIDA" else if (del) "✕ MARCADA PARA BORRAR" else "✓ SE CONSERVA"
        badge.background = rounded(if (del && s.cat != Cat.BEST) 0xFFD32F2F.toInt() else 0xFF00695C.toInt(), dpf(18f))
        stage.foreground = if (decided && del && s.cat != Cat.BEST) android.graphics.drawable.GradientDrawable().apply { setStroke(dp(4), 0xFFE53935.toInt()) } else null
        leftBtn.background = rounded(0xFF00695C.toInt(), dpf(22f))
        rightBtn.background = rounded(if (s.cat == Cat.BEST) (if (del) 0xFF00695C.toInt() else 0xFF2C3238.toInt()) else if (del || s.cat == null) 0xFFB71C1C.toInt() else 0xFF2C3238.toInt(), dpf(22f))
        photos.forEachIndexed { i, q -> strip.getOrNull(i)?.bind(q, q.id in s.selected, "", highlight = i == at) }
        strip.getOrNull(at)?.let { c -> stripScroll?.post { stripScroll?.smoothScrollTo((c.left - dp(120)).coerceAtLeast(0), 0) } }
        load(p, true)
        photos.getOrNull(at + 1)?.let { load(it, false) } // la siguiente queda lista
    }

    private fun load(p: Photo, visible: Boolean) {
        val hit = cache.get(p.id)
        if (hit != null) { if (visible) view.set(hit); return }
        if (visible && !grouped) view.set(null)
        exec.execute {
            // Ya se pasó de largo
            if (isDestroyed || (photos.getOrNull(at)?.id != p.id && photos.getOrNull(at + 1)?.id != p.id)) return@execute
            val b = cache.get(p.id) ?: try { Images.big(this, p, 3000) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (b != null) cache.put(p.id, b)
                if (photos.getOrNull(at)?.id == p.id) { if (b != null) view.set(b) else toast("No se pudo abrir la foto") }
            }
        }
    }

    override fun onDestroy() { super.onDestroy(); exec.shutdownNow() }

    private class Session(val cat: Cat?, val photos: List<Photo>, val first: Photo, val selected: MutableSet<Long>, val done: MutableSet<Long>?, val lookOnly: Boolean = false)

    companion object {
        const val REQ = 72
        private var session: Session? = null

        /** Solo mirar, sin botones (desde el modo rápido). */
        fun look(act: Activity, p: Photo) {
            session = Session(Cat.QUICK, listOf(p), p, HashSet(), null, true)
            act.startActivity(Intent(act, CompareActivity::class.java))
        }

        /**
         * [cat] null = papelera. [selected] es el conjunto de la pantalla que llama: lo que se marca acá queda marcado allá.
         * En [done] quedan las que ya se resolvieron en el visor (conservadas, recuperadas o borradas).
         */
        fun open(act: Activity, cat: Cat?, photos: List<Photo>, first: Photo, selected: MutableSet<Long>, done: MutableSet<Long>? = null) {
            session = Session(cat, photos, first, selected, done)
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

    /** Deslizar con la foto entera a la vista: +1 siguiente, -1 anterior. */
    var onSwipe: (Int) -> Unit = {}

    fun set(b: Bitmap?) { bmp = b; clamp(); invalidate() }
    fun reset() { zoom = 1f; cx = 0.5f; cy = 0.5f }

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
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (zoom < 1.05f && kotlin.math.abs(vx) > kotlin.math.abs(vy) * 1.5f && kotlin.math.abs(vx) > 600) onSwipe(if (vx < 0) 1 else -1)
            return true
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
