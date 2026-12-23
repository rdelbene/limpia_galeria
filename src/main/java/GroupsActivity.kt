package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Parecidas y copias: un grupo por fila, con la que conviene conservar primero. */
class GroupsActivity : Activity() {
    private lateinit var cat: Cat
    private var groups: List<Group> = emptyList()
    private val selected = HashSet<Long>()
    /** Grupos que ya pasaron por la pantalla (por su primera foto). */
    private val seen = HashSet<Long>()
    private lateinit var go: TextView
    private lateinit var again: TextView
    /** Pares "foto" + "foto(1)" que ya se confirmó borrar. */
    private val pairsOk = HashSet<Long>()
    private lateinit var empty: TextView
    private val trash = TrashFlow(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        cat = Cat.valueOf(intent.getStringExtra("cat") ?: Cat.SIMILAR.name)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(header(cat.title, if (cat == Cat.SIMILAR) "Se conserva la más nítida y de mejor calidad de cada grupo. Tocá una foto para verla y comparar; tocá el círculo para marcarla."
            else if (cat == Cat.VIDEO_COPIES) "Los idénticos ya vienen marcados; los que parecen el mismo en otra calidad, no. Tocá un video para verlo."
            else "Las idénticas ya vienen marcadas; las que parecen reenvíos de WhatsApp, no. Tocá una foto para verla; tocá el círculo para marcarla."))
        val tools = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        tools.addView(pill("Marcar sugeridas") { mark("Marcaste las sugeridas") { groups.forEach { suggest(it) } } }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
        tools.addView(pill("Desmarcar todas") { mark("Desmarcaste todas") { selected.clear() } }, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(tools)
        again = pill("↻ Buscar de nuevo") { Research.ask(this, cat) { search() } }
        root.addView(again, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        empty = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty)
        root.addView(ListView(this).apply { adapter = this@GroupsActivity.adapter; divider = null; setSelector(android.R.color.transparent) },
            LinearLayout.LayoutParams(MATCH, 0, 1f))
        go = pill("", DANGER, Color.BLACK) { ask() }
        root.addView(go, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), dp(8), dp(16), dp(14)) })
        setContentView(root)
        Results.current?.let { show(it, true) } ?: Results.load(this) { r -> if (!isDestroyed && r != null) show(r, true) }
    }

    private fun search() {
        again.isEnabled = false
        Research.follow(this, { again.text = it }) { r ->
            again.isEnabled = true; again.text = "↻ Buscar de nuevo"
            if (r == null) return@follow toast("No se pudo leer la galería")
            selected.clear(); seen.clear(); show(r, true)
            toast(if (groups.isEmpty()) "No encontré nada" else if (groups.size == 1) "Encontré 1 grupo" else "Encontré ${groups.size} grupos")
        }
    }

    private fun suggest(g: Group) { selected.removeAll(g.photos.map { it.id }.toSet()); selected.addAll(g.suggested) }

    private fun show(r: Results, first: Boolean) {
        // Los grupos que ya estaban conservan lo marcado a mano; los nuevos o recuperados arrancan con la sugerencia
        val known = groups.map { g -> g.photos.map { it.id }.toSet() }.toSet()
        groups = r.groups[cat].orEmpty()
        groups.filter { g -> first || g.photos.map { it.id }.toSet() !in known }.forEach { if (cat == Cat.SIMILAR || it.exact) suggest(it) }
        refresh()
    }

    private fun refresh() {
        val ph = groups.flatMap { it.photos }.filter { it.id in selected }
        go.text = if (ph.isEmpty()) "Nada marcado" else "Mover ${cuantas(ph)} a la papelera (${ph.sumOf { it.size }.human()})"
        go.isEnabled = ph.isNotEmpty(); go.alpha = if (ph.isEmpty()) 0.4f else 1f
        empty.text = "No queda ningún grupo"
        empty.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun ask() {
        val hit = groups.filter { g -> g.photos.any { it.id in selected } }
        val unseen = hit.filter { it.photos[0].id !in seen }
        val whole = hit.filter { g -> g.photos.all { it.id in selected } }
        val pairs = hit.flatMap { Grouping.lastOfName(it, selected) }.filter { it.id !in pairsOk }
        when {
            whole.isNotEmpty() -> confirm("No va a quedar ninguna", "En ${whole.size} ${if (whole.size == 1) "grupo marcaste" else "grupos marcaste"} todas las copias, por ejemplo \"${whole[0].best.name}\". ¿Las mando igual a la papelera?", "Sí, todas", true) { move(hit) }
            pairs.isNotEmpty() -> choose("Vas a borrar una foto y también su copia", listOf(
                Option("✓", "Dejar una de cada par", if (pairs.size == 1) "Se queda ${pairs[0].name}" else "Se quedan ${pairs.size} archivos", true) {
                    pairs.forEach { selected.remove(it.id) }; refresh(); ask()
                },
                Option("🗑", "Borrar las dos", "Queda la mejor foto de cada grupo") { pairsOk.addAll(pairs.map { it.id }); ask() }),
                "Por ejemplo \"${pairs[0].name}\" y la que tiene un número entre paréntesis.")
            unseen.isNotEmpty() && unseen.size < hit.size -> choose("Hay grupos sin mirar", listOf(
                Option("👁", "Solo los que vi", "${hit.size - unseen.size} grupos", true) { move(hit - unseen.toSet()) },
                Option("🗑", "Todos", "Los ${hit.size} grupos marcados") { move(hit) }),
                "${unseen.size} de los ${hit.size} grupos marcados todavía no pasaron por la pantalla.")
            else -> move(hit)
        }
    }

    private fun move(from: List<Group>) {
        val ids = from.flatMap { it.photos }.map { it.id }.filter { it in selected }.toSet()
        trash.start(from.flatMap { it.photos }.filter { it.id in ids }, TrashFlow.Op.TRASH) { ok ->
            if (ok.isEmpty()) return@start
            // Lo que quedó en un grupo ya revisado no se vuelve a proponer
            val kept = ArrayList<Long>()
            for (g in from) {
                val (gone, left) = g.photos.map { it.id }.partition { it in ok }
                val k = left.filter { it !in selected }
                if (gone.isEmpty() || k.isEmpty()) continue
                Store.get(this).resolve(k, gone, cat.key); kept.addAll(k)
            }
            drop(kept, ok)
            val gone = from.flatMap { it.photos }.filter { it.id in ok }
            val stay = from.filter { g -> g.photos.any { it.id in ok } }.flatMap { it.photos }.filter { it.id !in ok }
            val a = Undo.trashed(this, gone, cat)
            undoBar(a.text + if (stay.size == 1) ". Se conserva ${stay[0].name}" else ". Se conservan ${cuantas(stay)}") { Undo.run(this, trash, a) { reload() } }
            check(stay, a)
        }
    }

    /** Control: lo que tenía que quedar, ¿sigue en la galería? */
    private fun check(stay: List<Photo>, a: Action) {
        Thread {
            val lost = try { Gallery.missing(applicationContext, stay) } catch (e: Exception) { emptyList() }
            if (lost.isNotEmpty()) runOnUiThread {
                if (!isDestroyed) confirm("Falta algo que tenía que quedar", "\"${lost[0].name}\" (${lost[0].folder}) ya no está en la galería. ¿Recupero lo que se movió recién?", "Recuperar") { Undo.run(this, trash, a) { reload() } }
            }
        }.start()
    }

    private fun reload() = Results.load(this) { r -> if (r != null && !isDestroyed) show(r, false) }

    private fun mark(text: String, change: () -> Unit) {
        val before = HashSet(selected)
        change(); refresh()
        undoBar(text) { selected.clear(); selected.addAll(before); refresh() }
    }

    private fun drop(ignore: List<Long>, gone: Set<Long>) {
        selected.removeAll(gone); selected.removeAll(ignore.toSet())
        val ign = ignore.toSet()
        var r = (Results.current ?: return).without(gone)
        r = Results(r.total, r.pending, r.groups.mapValues { (c, gs) -> if (c == cat) gs.filter { g -> g.photos.none { it.id in ign } } else gs }, r.lists)
        Results.current = r
        show(r, false)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        trash.onResult(request, result)
        if (request == CompareActivity.REQ) refresh()
    }

    private fun toggle(p: Photo) {
        if (p.favorite) return toast("Es favorita: está protegida")
        if (!selected.remove(p.id)) selected.add(p.id)
        refresh()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = groups.size
        override fun getItem(i: Int) = groups[i]
        override fun getItemId(i: Int) = groups[i].photos[0].id

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val g = groups[i]
            val row = old as? LinearLayout ?: LinearLayout(this@GroupsActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), 0, dp(12))
                val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(16), dp(4)) }
                top.addView(label("", 13f, TEXT2), LinearLayout.LayoutParams(0, WRAP, 1f))
                top.addView(label("Conservar todas", 13f, ACCENT, true).apply { setPadding(dp(10), dp(10), 0, dp(10)) })
                addView(top)
                addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(LinearLayout(context)) })
            }
            seen.add(g.photos[0].id)
            val top = row.getChildAt(0) as LinearLayout
            (top.getChildAt(0) as TextView).text = "${fecha(g.best.taken)} · ${cuantas(g.photos)}" + when {
                cat == Cat.SIMILAR -> ""; g.exact -> " · idénticos".takeIf { g.best.video } ?: " · idénticas"
                g.best.video -> " · parece el mismo en otra calidad"; else -> " · parece reenviada"
            }
            top.getChildAt(1).setOnClickListener {
                confirm("¿Conservar todas?", "Las ${g.photos.size} de este grupo se quedan en la galería y no te las vuelvo a mostrar en ${cat.title}.", "Sí, conservar") {
                    Store.get(this@GroupsActivity).ignore(g.photos.map { it.id }, cat.key)
                    val a = Undo.kept(this@GroupsActivity, g.photos, cat)
                    drop(g.photos.map { it.id }, emptySet())
                    undoBar(a.text) { Undo.run(this@GroupsActivity, trash, a) { reload() } }
                }
            }
            val scroll = row.getChildAt(1) as HorizontalScrollView
            val strip = scroll.getChildAt(0) as LinearLayout
            if (strip.tag != g.photos[0].id) { scroll.scrollTo(0, 0); strip.tag = g.photos[0].id }
            while (strip.childCount > g.photos.size) strip.removeViewAt(strip.childCount - 1)
            while (strip.childCount < g.photos.size) strip.addView(PhotoCell(this@GroupsActivity), LinearLayout.LayoutParams(dp(172), dp(210)).apply { rightMargin = dp(6) })
            val sharp = if (cat == Cat.SIMILAR) Grouping.sharpness(g.photos) else emptyMap()
            g.photos.forEachIndexed { k, p ->
                val c = strip.getChildAt(k) as PhotoCell
                val sameAsBest = cat == Cat.SIMILAR && p.unit == g.best.unit
                c.bind(p, p.id in selected, when {
                    p.id == g.best.id && cat == Cat.SIMILAR -> if (sharp.values.all { it <= (sharp[p.id] ?: 0) }) "La más nítida" else "La mejor"
                    p.id == g.best.id -> "Conservar"
                    sameAsBest -> "Misma toma"
                    else -> ""
                }, p.size.human() + (sharp[p.id]?.let { " · nitidez $it %" } ?: ""), p.id == g.best.id && p.id !in selected)
                c.onMark { toggle(p) }
                c.setOnClickListener { CompareActivity.open(this@GroupsActivity, cat, g.photos, p, selected) }
            }
            return row
        }
    }
}
