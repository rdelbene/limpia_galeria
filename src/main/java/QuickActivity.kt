package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Modo rápido: una foto por vez. A la derecha se conserva, a la izquierda se marca para borrar.
 * Nada va a la papelera hasta tocar el botón de abajo y aceptar la confirmación de Android.
 */
class QuickActivity : Activity() {
    private lateinit var cat: Cat
    private var queue: List<Photo> = emptyList()
    private var at = 0
    private val marked = LinkedHashMap<Long, Photo>()
    /** Lo decidido, para deshacer: true = conservada. */
    private val history = ArrayList<Pair<Photo, Boolean>>()
    private val kept = HashSet<Long>()
    private lateinit var top: SwipeCard
    private lateinit var back: SwipeCard
    private lateinit var info: TextView
    private lateinit var go: TextView
    private lateinit var undo: TextView
    private lateinit var end: TextView
    private val exec = Executors.newSingleThreadExecutor()
    private val cache = LruCache<Long, Bitmap>(4)
    private val trash = TrashFlow(this)
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        val s = session ?: run { finish(); return }
        cat = s.first; queue = s.second
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        info = label("", 13f, TEXT2).apply { setPadding(dp(16), dp(12), dp(16), dp(8)); minLines = 3 }
        root.addView(info)
        val stage = FrameLayout(this).apply { clipChildren = false }
        back = SwipeCard(this); top = SwipeCard(this)
        end = label("No queda nada para repasar", 17f, TEXT2).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        stage.addView(end, FrameLayout.LayoutParams(MATCH, MATCH))
        for (c in listOf(back, top)) stage.addView(c, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(dp(12), 0, dp(12), 0) })
        top.onDecide = { keep -> decide(keep) }
        top.onTap = { queue.getOrNull(at)?.let { CompareActivity.look(this, it) } }
        root.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        undo = pill("Deshacer") { undo() }
        root.addView(LinearLayout(this).apply {
            setPadding(dp(12), dp(10), dp(12), 0)
            addView(pill("← Borrar", 0xFFB71C1C.toInt()) { swipe(false) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(undo, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(8), 0, dp(8), 0) })
            addView(pill("Conservar →", 0xFF00695C.toInt()) { swipe(true) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        go = pill("", DANGER, Color.BLACK) { move(false) }
        root.addView(go, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(12), dp(10), dp(12), dp(14)) })
        setContentView(root)
        show()
    }

    private fun swipe(keep: Boolean) { if (!busy && at < queue.size) { busy = true; top.fly(keep) } }

    /** La llama la tarjeta cuando terminó de salir de la pantalla. */
    private fun decide(keep: Boolean) {
        busy = false
        val p = queue.getOrNull(at) ?: return
        if (keep) { Store.get(this).ignore(listOf(p.id), cat.key); kept.add(p.id) } else marked[p.id] = p
        history.add(p to keep); at++
        show()
    }

    private fun undo() {
        if (busy || history.isEmpty()) return
        val (p, keep) = history.removeAt(history.size - 1)
        if (keep) { Store.get(this).unignore(p.id, cat.key); kept.remove(p.id) } else marked.remove(p.id)
        at--
        show()
    }

    private fun show() {
        val p = queue.getOrNull(at)
        info.text = if (p == null) "" else "${at + 1} de ${queue.size} · ${p.name}\n📁 ${p.folder}\n${fecha(p.taken)} · ${p.size.human()}" +
            if (p.video) " · ${p.length()} · tocá para verlo" else ""
        top.reset()
        top.visibility = if (p == null) View.GONE else View.VISIBLE
        val n = queue.getOrNull(at + 1)
        back.visibility = if (n == null) View.GONE else View.VISIBLE
        end.visibility = if (p == null) View.VISIBLE else View.GONE
        if (p != null) fill(top, p)
        if (n != null) fill(back, n)
        queue.getOrNull(at + 2)?.let { fetch(it) {} }
        undo.isEnabled = history.isNotEmpty(); undo.alpha = if (history.isEmpty()) 0.4f else 1f
        go.isEnabled = marked.isNotEmpty(); go.alpha = if (marked.isEmpty()) 0.4f else 1f
        go.text = if (marked.isEmpty()) "Nada marcado" else "Mover ${cuantas(marked.values)} a la papelera (${marked.values.sumOf { it.size }.human()})"
    }

    private fun fill(c: SwipeCard, p: Photo) {
        c.tag = p.id
        val b = cache.get(p.id)
        c.image.setImageBitmap(b)
        c.play.visibility = if (p.video) View.VISIBLE else View.GONE
        if (b == null) fetch(p) { if (c.tag == p.id) c.image.setImageBitmap(it) }
    }

    private fun fetch(p: Photo, done: (Bitmap) -> Unit) {
        if (cache.get(p.id) != null) return
        exec.execute {
            val i = queue.indexOf(p)
            if (isDestroyed || i < at || i > at + 2) return@execute
            val b = cache.get(p.id) ?: try { Images.big(this, p, 1600) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            if (b != null) runOnUiThread { cache.put(p.id, b); if (!isDestroyed) done(b) }
        }
    }

    private fun move(leaving: Boolean) {
        val gone = marked.values.toList()
        trash.start(gone, TrashFlow.Op.TRASH) { ok ->
            if (ok.isNotEmpty()) {
                val a = Undo.trashed(this, marked.values.filter { it.id in ok }, cat)
                if (!leaving) undoBar(a.text, 136) { Undo.run(this, trash, a) {
                    // Vuelven al principio de lo que falta repasar
                    val back = gone.filter { it.id in ok }
                    queue = back + queue.drop(at); at = 0; history.clear(); show()
                } }
                Results.current = Results.current?.without(ok)
                // Lo que ya se movió no se puede deshacer desde acá
                history.clear()
                ok.forEach { marked.remove(it) }
                queue = queue.drop(at); at = 0
            }
            if (marked.isEmpty() && (leaving || queue.isEmpty())) finish() else show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (marked.isEmpty()) { finish(); return }
        choose("Tenés ${cuantas(marked.values)} para borrar", listOf(
            Option("🗑", "Mover a la papelera", "Después se pueden recuperar", true) { move(true) },
            Option("↩", "Salir sin borrar", "Se quedan en la galería") { finish() }), "Todavía no se movieron a la papelera.")
    }

    override fun onPause() {
        super.onPause()
        if (kept.isNotEmpty()) { Undo.kept(this, history.filter { it.second && it.first.id in kept }.map { it.first }, cat); Results.current = Results.current?.hide(cat, kept.toSet()); kept.clear() }
    }

    override fun onDestroy() { super.onDestroy(); exec.shutdownNow() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        trash.onResult(request, result)
    }

    companion object {
        const val REQ = 73
        private var session: Pair<Cat, List<Photo>>? = null
        fun open(act: Activity, cat: Cat, photos: List<Photo>) {
            session = cat to photos
            act.startActivityForResult(Intent(act, QuickActivity::class.java), REQ)
        }
    }
}

/** Tarjeta que se arrastra hacia los costados. */
class SwipeCard(ctx: Context) : FrameLayout(ctx) {
    val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    val play = ctx.label("▶", 34f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = rounded(0x99000000.toInt(), ctx.dpf(36f)); visibility = GONE }
    private val yes = stamp("CONSERVAR", 0xFF00695C.toInt())
    private val no = stamp("BORRAR", 0xFFB71C1C.toInt())
    var onDecide: (Boolean) -> Unit = {}
    var onTap: () -> Unit = {}
    private var x0 = 0f
    private var y0 = 0f
    private var leaving = false
    private var vel: VelocityTracker? = null

    init {
        background = rounded(0xFF0B0D0F.toInt(), ctx.dpf(16f)); clipToOutline = true
        addView(image, LayoutParams(MATCH, MATCH))
        addView(play, LayoutParams(ctx.dp(72), ctx.dp(72), Gravity.CENTER))
        addView(yes, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(ctx.dp(18), ctx.dp(18), 0, 0) })
        addView(no, LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(18), ctx.dp(18), 0) })
    }

    private fun stamp(t: String, c: Int) = context.label(t, 22f, Color.WHITE, true).apply {
        setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8)); background = rounded(c, context.dpf(12f)); alpha = 0f
    }

    /** Que arrastrar desde el borde mueva la tarjeta y no dispare el gesto de volver (Android permite hasta 200 dp de alto). */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val m = height / 2; val h = context.dp(100)
        systemGestureExclusionRects = listOf(android.graphics.Rect(0, m - h, width, m + h))
    }

    fun reset() { animate().cancel(); leaving = false; place(0f) }

    private fun place(dx: Float) {
        translationX = dx
        rotation = if (width == 0) 0f else dx / width * 8
        val a = if (width == 0) 0f else (abs(dx) / (width * 0.25f)).coerceAtMost(1f)
        yes.alpha = if (dx > 0) a else 0f; no.alpha = if (dx < 0) a else 0f
    }

    fun fly(keep: Boolean) {
        if (leaving) return
        leaving = true
        yes.alpha = if (keep) 1f else 0f; no.alpha = if (keep) 0f else 1f
        animate().translationX((if (keep) 1.3f else -1.3f) * width).rotation(if (keep) 10f else -10f).setDuration(200)
            .withEndAction { onDecide(keep) }.start()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (leaving) return true
        // La tarjeta se mueve con el dedo: hay que medir en coordenadas de la pantalla
        val dx = e.rawX - x0
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; animate().cancel(); vel = VelocityTracker.obtain(); track(e) }
            MotionEvent.ACTION_MOVE -> { track(e); place(dx) }
            MotionEvent.ACTION_UP -> {
                track(e)
                vel?.computeCurrentVelocity(1000); val v = vel?.xVelocity ?: 0f
                end()
                when {
                    abs(dx) < context.dp(8) && abs(e.rawY - y0) < context.dp(8) -> { settle(); onTap() }
                    abs(dx) > width * 0.3f || (abs(v) > context.dp(900) && v * dx > 0 && abs(dx) > context.dp(40)) -> fly(dx > 0)
                    else -> settle()
                }
            }
            MotionEvent.ACTION_CANCEL -> { end(); settle() }
        }
        return true
    }

    private fun track(e: MotionEvent) {
        val c = MotionEvent.obtain(e); c.setLocation(e.rawX, e.rawY); vel?.addMovement(c); c.recycle()
    }
    private fun end() { vel?.recycle(); vel = null }
    private fun settle() { yes.alpha = 0f; no.alpha = 0f; animate().translationX(0f).rotation(0f).setDuration(150).withEndAction(null).start() }
}
