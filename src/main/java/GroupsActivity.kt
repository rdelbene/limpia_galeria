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
    private lateinit var list: ListView
    private var moved: Moved? = null
    private var movedAt = 0
    private val trash = TrashFlow(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        cat = Cat.valueOf(intent.getStringExtra("cat") ?: Cat.SIMILAR.name)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(header(cat.title, if (cat == Cat.SIMILAR) "Ordenadas de mejor a peor. El puntaje combina nitidez, que pesa más, con luz y color. Se conserva la primera. Tocá una foto para verla y comparar; tocá el círculo para marcarla."
            else if (cat == Cat.VIDEO_COPIES) "Los idénticos ya vienen marcados; los que parecen el mismo en otra calidad, no. Tocá un video para verlo."
            else "Las idénticas ya vienen marcadas; las que parecen reenvíos de WhatsApp, no. Tocá una foto para verla; tocá el círculo para marcarla."))
        val tools = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        tools.addView(pill(if (cat == Cat.VIDEO_COPIES) "Marcar sugeridos" else "Marcar sugeridas") { mark("Marcaste lo sugerido") { groups.forEach { suggest(it) } } }, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
        tools.addView(pill(if (cat == Cat.VIDEO_COPIES) "Desmarcar todos" else "Desmarcar todas") { mark("Desmarcaste todo") { selected.clear() } }, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(tools)
        again = pill("↻ Buscar de nuevo") { Research.ask(this, cat) { search() } }
        root.addView(again, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        empty = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty)
        list = ListView(this).apply { adapter = this@GroupsActivity.adapter; divider = null; setSelector(android.R.color.transparent) }
        root.addView(list,
            LinearLayout.LayoutParams(MATCH, 0, 1f))
        go = pill("", DANGER, Color.BLACK) { ask(groups) }
        root.addView(go, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), dp(8), dp(16), dp(14)) })
        setContentView(root)
        Results.current?.let { show(it, true) } ?: Results.load(this) { r -> if (!isDestroyed && r != null) show(r, true) }
    }

    private fun search() {
        again.isEnabled = false
        Research.follow(this, { again.text = it }) { r ->
            again.isEnabled = true; again.text = "↻ Buscar de nuevo"
            if (r == null) return@follow toast("No se pudo leer la galería")
            moved = null; selected.clear(); seen.clear(); show(r, true)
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
        go.text = if (ph.isEmpty()) "Nada marcado" else if (groups.count { g -> g.photos.any { it.id in selected } } < 2) "Mover ${cuantas(ph)} a la papelera (${ph.sumOf { it.size }.human()})" else "Mover lo marcado en todos: ${cuantas(ph)} (${ph.sumOf { it.size }.human()})"
        go.isEnabled = ph.isNotEmpty(); go.alpha = if (ph.isEmpty()) 0.4f else 1f
        empty.text = "No queda ningún grupo"
        empty.visibility = if (groups.isEmpty() && moved == null) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    /** [scope]: un solo grupo (su botón) o todos (el botón de abajo). */
    private fun ask(scope: List<Group>) {
        val hit = scope.filter { g -> g.photos.any { it.id in selected } }
        val unseen = hit.filter { it.photos[0].id !in seen }
        val whole = hit.filter { g -> g.photos.all { it.id in selected } }
        val pairs = hit.flatMap { Grouping.lastOfName(it, selected) }.filter { it.id !in pairsOk }
        when {
            whole.isNotEmpty() -> confirm("No va a quedar ninguna", "En ${whole.size} ${if (whole.size == 1) "grupo marcaste" else "grupos marcaste"} todas las copias, por ejemplo \"${whole[0].best.name}\". ¿Las mando igual a la papelera?", "Sí, todas", true) { move(hit) }
            pairs.isNotEmpty() -> choose("Vas a borrar una foto y también su copia", listOf(
                Option("✓", "Dejar una de cada par", if (pairs.size == 1) "Se queda ${pairs[0].name}" else "Se quedan ${pairs.size} archivos", true) {
                    pairs.forEach { selected.remove(it.id) }; refresh(); ask(scope)
                },
                Option("🗑", "Borrar las dos", "Queda la mejor foto de cada grupo") { pairsOk.addAll(pairs.map { it.id }); ask(scope) }),
                "Por ejemplo \"${pairs[0].name}\" y otra con el mismo nombre.")
            unseen.isNotEmpty() && unseen.size < hit.size -> choose("Hay grupos sin mirar", listOf(
                Option("👁", "Solo los que vi", "${hit.size - unseen.size} grupos", true) { move(hit - unseen.toSet()) },
                Option("🗑", "Todos", "Los ${hit.size} grupos marcados") { move(hit) }),
                "${unseen.size} de los ${hit.size} grupos marcados todavía no pasaron por la pantalla.")
            else -> move(hit)
        }
    }

    private fun move(from: List<Group>) {
        val ids = from.flatMap { it.photos }.map { it.id }.filter { it in selected }.toSet()
        // La tarjeta con el resultado va en el lugar del grupo, para no perder por dónde ibas
        val place = if (from.size == 1) groups.indexOf(from[0]).coerceAtLeast(0) else 0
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
            moved = Moved(gone, stay, a)
            movedAt = place
            if (from.size > 1) list.setSelection(0)
            refresh()
            check(moved!!, 400); check(moved!!, 5000)
        }
    }

    /** Lo último que se movió: queda a la vista, con lo que se conservó y su comprobación. */
    private class Moved(val gone: List<Photo>, val stay: List<Photo>, val action: Action) {
        var checks = 0
        var states: Map<Long, Gallery.State> = emptyMap()
        val lost get() = stay.filter { states[it.id].let { s -> s != null && s != Gallery.State.HERE } }
        /** En la primera comprobación estaban y después no: los movió otra app. */
        var later = false
    }

    /** Control: lo que tenía que quedar, ¿sigue en la galería? Se repite a los pocos segundos por si otra app lo mueve después. */
    private fun check(m: Moved, delay: Long) {
        list.postDelayed({
            if (isDestroyed || moved !== m) return@postDelayed
            Thread {
                val st = try { m.stay.associate { it.id to Gallery.state(applicationContext, it) } } catch (e: Exception) { return@Thread }
                runOnUiThread {
                    if (isDestroyed || moved !== m) return@runOnUiThread
                    val before = m.lost.size
                    m.states = st
                    if (m.checks > 0 && before == 0 && m.lost.isNotEmpty()) m.later = true
                    m.checks++
                    refresh()
                }
            }.start()
        }, delay)
    }

    override fun onResume() { super.onResume(); moved?.let { if (it.checks > 0) check(it, 200) } }

    private fun movedRow(m: Moved): View {
        val one = m.stay.size == 1; val v = m.stay.firstOrNull()?.video == true
        val bad = m.lost
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(14))
            background = rounded(if (bad.isEmpty()) 0xFF123B36.toInt() else 0xFF4A1F1F.toInt(), dpf(18f), dp(1), if (bad.isEmpty()) ACCENT else DANGER)
        }
        c.addView(label("Se movió a la papelera: " + if (m.gone.size == 1) m.gone[0].name else cuantas(m.gone), 15f, Color.WHITE, true))
        if (m.stay.isNotEmpty()) c.addView(label(when {
            m.checks == 0 -> "Comprobando lo que quedó…"
            bad.isEmpty() -> if (one) "✓ Comprobado: ${if (v) "este video sigue" else "esta foto sigue"} en la galería" else "✓ Comprobado: siguen en la galería ${cuantas(m.stay)}"
            else -> "⚠ ${bad[0].name} tenía que quedar y " + (if (m.states[bad[0].id] == Gallery.State.TRASHED) "también está en la papelera. " else "ya no está. ") +
                if (m.later) "Seguía acá apenas se movió el otro: lo movió otra app." else "La app no pidió moverlo."
        }, 14f, if (bad.isEmpty()) ACCENT else DANGER, true).apply { setPadding(0, dp(4), 0, dp(10)) })
        val strip = LinearLayout(this)
        for (p in m.stay.take(20)) strip.addView(PhotoCell(this).apply {
            val st = m.states[p.id]
            bind(p, false, when (st) { null -> "Quedó"; Gallery.State.HERE -> "✓ Quedó"; Gallery.State.TRASHED -> "En la papelera"; else -> "No está" }, highlight = st == Gallery.State.HERE, pickable = false)
            setOnClickListener { CompareActivity.look(this@GroupsActivity, p) }
        }, LinearLayout.LayoutParams(dp(172), dp(190)).apply { rightMargin = dp(6) })
        if (m.stay.isNotEmpty()) c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
        val b = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        b.addView(pill(if (bad.isEmpty()) "Deshacer" else "Recuperar todo") {
            // Si se fue algo de más, se recupera junto con lo que se movió
            val a = m.action
            val all = Action(a.id, a.time, true, a.cat, a.text, a.items + bad.map { it.id to it.video })
            Undo.run(this, trash, all) { moved = null; reload() }
        }, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
        b.addView(pill("Listo", ACCENT, Color.BLACK) { moved = null; refresh() }, LinearLayout.LayoutParams(0, MATCH, 1f))
        c.addView(b)
        return LinearLayout(this).apply { setPadding(dp(16), dp(6), dp(16), dp(12)); addView(c, LinearLayout.LayoutParams(MATCH, WRAP)) }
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
        r = Results(r.total, r.pending, r.groups.mapValues { (c, gs) -> if (c == cat) gs.filter { g -> g.photos.none { it.id in ign } } else gs }, r.lists, r.files)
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
        /** Posición de la tarjeta de lo movido, o -1. */
        private val card get() = if (moved == null) -1 else movedAt.coerceAtMost(groups.size)
        private fun group(i: Int) = groups[if (card in 0 until i) i - 1 else i]
        override fun getCount() = groups.size + if (moved == null) 0 else 1
        override fun getItem(i: Int): Any = if (i == card) moved!! else group(i)
        override fun getItemId(i: Int) = if (i == card) -1L else group(i).photos[0].id
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (i == card) 1 else 0

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            if (i == card) return movedRow(moved!!)
            val g = group(i)
            val row = old as? LinearLayout ?: LinearLayout(this@GroupsActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), 0, dp(12))
                val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(16), dp(4)) }
                top.addView(label("", 13f, TEXT2), LinearLayout.LayoutParams(0, WRAP, 1f))
                top.addView(label("Conservar todas", 13f, ACCENT, true).apply { setPadding(dp(10), dp(10), 0, dp(10)) })
                addView(top)
                addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(LinearLayout(context)) })
                addView(pill("") {}, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8); rightMargin = dp(16) })
                addView(View(context).apply { setBackgroundColor(0xFF2C3238.toInt()) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(16); rightMargin = dp(16) })
            }
            seen.add(g.photos[0].id)
            val mine = g.photos.filter { it.id in selected }
            (row.getChildAt(2) as TextView).apply {
                text = if (mine.isEmpty()) "Nada marcado en este grupo" else "🗑 Mover solo ${if (mine.size == 1) (if (g.best.video) "este" else "esta") else (if (g.best.video) "estos" else "estas") + " ${mine.size}"} (${mine.sumOf { it.size }.human()})"
                background = pressable(if (mine.isEmpty()) 0xFF1B1E22.toInt() else 0xFF3A2224.toInt(), dpf(22f), if (mine.isEmpty()) 0 else DANGER)
                setTextColor(if (mine.isEmpty()) TEXT2 else 0xFFFFB4AB.toInt())
                isEnabled = mine.isNotEmpty()
                setOnClickListener { ask(listOf(g)) }
            }
            val head = row.getChildAt(0) as LinearLayout
            (head.getChildAt(0) as TextView).text = "${fecha(g.best.date)} · ${cuantas(g.photos)}" + when {
                cat == Cat.SIMILAR -> ""; g.exact -> " · idénticos".takeIf { g.best.video } ?: " · idénticas"
                g.best.video -> " · parece el mismo en otra calidad"; else -> " · parece reenviada"
            }
            (head.getChildAt(1) as TextView).text = if (g.best.video) "Conservar todos" else "Conservar todas"
            head.getChildAt(1).setOnClickListener {
                confirm(if (g.best.video) "¿Conservar todos?" else "¿Conservar todas?", "${cuantas(g.photos)} de este grupo se quedan en la galería y no te los vuelvo a mostrar en ${cat.title}.", "Sí, conservar") {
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
            val score = if (cat == Cat.SIMILAR) Grouping.scores(g.photos) else emptyMap()
            g.photos.forEachIndexed { k, p ->
                val c = strip.getChildAt(k) as PhotoCell
                val sameAsBest = cat == Cat.SIMILAR && p.unit == g.best.unit
                c.bind(p, p.id in selected, when {
                    p.id == g.best.id && cat == Cat.SIMILAR -> "La mejor"
                    p.id == g.best.id -> "Conservar"
                    sameAsBest -> "Misma toma"
                    cat == Cat.SIMILAR -> "${g.photos.map { it.unit }.distinct().indexOf(p.unit) + 1}.ª"
                    else -> ""
                }, p.size.human() + (sharp[p.id]?.let { "\nPuntaje ${score[p.id]} · nitidez $it % · luz ${p.look.toInt()}" } ?: ""), p.id == g.best.id && p.id !in selected)
                c.onMark { toggle(p) }
                c.setOnClickListener { CompareActivity.open(this@GroupsActivity, cat, g.photos, p, selected) }
            }
            return row
        }
    }
}
