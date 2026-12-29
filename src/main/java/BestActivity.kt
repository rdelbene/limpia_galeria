package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView

/** Las mejores fotos de toda la galería. Acá no se borra nada: sirve para guardarlas como favoritas o compartirlas. */
class BestActivity : Activity() {
    private var best: List<Ranked> = emptyList()
    private val selected = HashSet<Long>()
    private val removed = HashSet<Long>()
    private lateinit var p: Prefs
    private lateinit var count: TextView
    private lateinit var again: TextView
    private lateinit var state: TextView
    private lateinit var main: TextView
    private lateinit var fav: TextView
    private lateinit var share: TextView
    private var tried = false
    /** Lo que se está por marcar (o desmarcar) como favorito, mientras Android pregunta. */
    private var asked: Pair<List<Photo>, Boolean>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        p = Prefs(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(header(Cat.BEST.title, "Por nitidez, luz, color, contraste, sombras y belleza. De cada escena entra una sola. Tocá una foto para verla; el círculo la elige."))
        val tools = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        count = pill("", 0xFF123B36.toInt()) { howMany() }
        tools.addView(count, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
        again = pill("↻ Buscar de nuevo") { Research.ask(this, Cat.BEST) { follow() } }
        tools.addView(again, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(tools)
        state = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(14)) }
        root.addView(state)
        main = pill("", ACCENT, Color.BLACK) { if (Scanner.running) Scanner.cancel = true else search() }
        root.addView(main, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(24), 0, dp(24), dp(10)) })
        root.addView(GridView(this).apply {
            numColumns = 2; horizontalSpacing = dp(3); verticalSpacing = dp(3); adapter = this@BestActivity.adapter
            setSelector(android.R.color.transparent)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fav = pill("", 0xFF2C3238.toInt()) { favorite(target().filter { !it.favorite }, true) }
        share = pill("", ACCENT, Color.BLACK) { send(target()) }
        root.addView(LinearLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), dp(14))
            addView(fav, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
            addView(share, LinearLayout.LayoutParams(0, MATCH, 1f))
        })
        setContentView(root)
        refresh()
        if (Scanner.running) follow() else load()
    }

    private fun load() = Results.load(this) { r ->
        if (r == null || isDestroyed) return@load
        best = r.best; selected.retainAll(best.map { it.photo.id }.toSet())
        refresh()
        // Hay fotos nuevas, o se pidió una cantidad más grande: se mide lo que falta, una sola vez por entrada
        if (p.bestOn && r.bestPending > 0 && !tried && !Scanner.running) { tried = true; search() }
    }

    private fun search() {
        p.bestOn = true
        try { ScanService.start(this, Cat.BEST); follow() } catch (e: Exception) { toast("No se pudo empezar: ${e.message}") }
    }

    private fun follow() {
        again.isEnabled = false; again.alpha = 0.4f
        state.visibility = View.VISIBLE; main.visibility = View.VISIBLE; main.text = "Detener"
        Research.follow(this, { state.text = (if (Scanner.phase.isEmpty()) "Buscando" else Scanner.phase) + "\n" + if (Scanner.total > 0) "${Scanner.done} de ${Scanner.total}" else "Preparando…" }) { r ->
            again.isEnabled = true; again.alpha = 1f
            if (r != null) best = r.best
            if (Scanner.cancel) toast("Lo medido queda guardado: podés seguir después")
            refresh()
        }
    }

    private fun howMany() = choose("¿Cuántas querés ver?", listOf(10, 20, 50, 100).map { n ->
        Option(if (n == p.bestCount) "✓" else "🏆", "Las $n mejores", "", n == p.bestCount) { p.bestCount = n; tried = false; refresh(); load() }
    }, "Si dos fotos empatan, queda antes la más nítida; después cuentan belleza, luz, sombras, contraste, color y resolución. Si todo es igual, la más nueva.")

    private fun target() = best.map { it.photo }.filter { selected.isEmpty() || it.id in selected }

    private fun refresh() {
        count.text = "🏆 Las ${p.bestCount} mejores ▾"
        val t = target(); val which = if (selected.isEmpty()) "todas" else "${t.size}"
        fav.text = "★ Favoritas: $which"; share.text = "Compartir $which"
        for (b in listOf(fav, share)) { b.isEnabled = t.isNotEmpty(); b.alpha = if (t.isEmpty()) 0.4f else 1f }
        if (!Scanner.running) {
            state.visibility = if (best.isEmpty()) View.VISIBLE else View.GONE; main.visibility = state.visibility
            main.text = if (p.bestOn) "Seguir buscando" else "Buscar las mejores"
            state.text = if (p.bestOn) "Todavía no hay fotos medidas" else "La primera vez mira todas tus fotos y tarda. Podés salir: sigue en segundo plano. Después solo mira las nuevas."
        }
        adapter.notifyDataSetChanged()
    }

    /** Android muestra su propia confirmación. */
    private fun favorite(l: List<Photo>, on: Boolean) {
        if (l.isEmpty()) return toast("Ya son favoritas")
        try {
            asked = l to on
            startIntentSenderForResult(MediaStore.createFavoriteRequest(contentResolver, l.map { Gallery.uri(it) }, on).intentSender, FAV, null, 0, 0, 0)
        } catch (e: Exception) { asked = null; toast("Android rechazó el pedido: ${e.message}") }
    }

    private fun send(l: List<Photo>) {
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(l.map { Gallery.uri(it) }))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(Intent.createChooser(i, "Compartir ${fotos(l.size)}")) } catch (e: Exception) { toast("No se pudo compartir: ${e.message}") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == CompareActivity.REQ) { if (removed.isNotEmpty()) { removed.clear(); load() } else refresh() }
        if (request == FAV) {
            val (l, on) = asked ?: return; asked = null
            if (result != RESULT_OK) return
            load()
            if (on) undoBar("${fotos(l.size)} en favoritas. Quedan protegidas: la app no propone borrarlas.") { favorite(l, false) } else toast("Listo, ya no son favoritas")
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = best.size
        override fun getItem(i: Int) = best[i]
        override fun getItemId(i: Int) = best[i].photo.id
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val c = old as? PhotoCell ?: PhotoCell(this@BestActivity).apply { layoutParams = AbsListView.LayoutParams(MATCH, dp(230)) }
            val r = best[i]; val x = r.photo
            c.bind(x, x.id in selected, "${r.place}.ª" + if (x.favorite) " ★" else "",
                "Puntaje ${"%.1f".format(ES, Best.score(x))}" + if (r.tie.isEmpty()) "" else "\n${r.tie}", highlight = r.place == 1, danger = false)
            c.onMark { if (!selected.remove(x.id)) selected.add(x.id); refresh() }
            c.setOnClickListener { CompareActivity.open(this@BestActivity, Cat.BEST, best.map { it.photo }, x, selected, removed) }
            return c
        }
    }

    companion object { private const val FAV = 74 }
}

val ES = java.util.Locale("es", "AR")
