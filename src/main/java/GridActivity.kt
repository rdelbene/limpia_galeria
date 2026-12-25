package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView

/** Borrosas, capturas y WhatsApp: una grilla donde no viene nada marcado. */
class GridActivity : Activity() {
    private lateinit var cat: Cat
    private var photos: List<Photo> = emptyList()
    private val selected = HashSet<Long>()
    private val viewed = HashSet<Long>()
    private lateinit var go: TextView
    private lateinit var again: TextView
    private lateinit var keep: TextView
    private lateinit var empty: TextView
    private lateinit var grid: GridView
    private val trash = TrashFlow(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        cat = Cat.valueOf(intent.getStringExtra("cat") ?: Cat.BLURRY.name)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(header(cat.title, when (cat) {
            Cat.BLURRY -> "Primero las más borrosas. La app se puede equivocar: tocá una foto para verla y decidir. El círculo la marca."
            Cat.VIDEOS -> "Primero los más pesados. Tocá un video para verlo y decidir. El círculo lo marca."
            Cat.SHORT_VIDEOS -> "Suelen ser un toque sin querer. Primero los más nuevos. Tocá un video para verlo y decidir. El círculo lo marca."
            else -> "Primero las más pesadas. Tocá una foto para verla y decidir. El círculo la marca."
        }))
        val tools = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        tools.addView(pill(if (isVideo()) "Marcar todos" else "Marcar todas") {
            val before = HashSet(selected); val all = selected.size < photos.size
            if (all) selected.addAll(photos.map { it.id }) else selected.clear()
            refresh()
            undoBar(if (all) "Marcaste ${cuantas(photos)}" else "Desmarcaste todo") { selected.clear(); selected.addAll(before); refresh() }
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
        keep = pill("Conservar") {
            val l = photos.filter { it.id in selected }
            confirm("¿Conservar ${cuantas(l)}?", "Se quedan en la galería y no te las vuelvo a mostrar en ${cat.title}.", "Sí, conservar") {
                Store.get(this).ignore(l.map { it.id }, cat.key)
                val a = Undo.kept(this, l, cat)
                remove(l.map { it.id }.toSet(), false)
                undoBar(a.text) { Undo.run(this, trash, a) { reload() } }
            }
        }
        tools.addView(keep, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(tools)
        val more = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        more.addView(pill(if (isVideo()) "⚡ Repasar de a uno" else "⚡ Repasar de a una", 0xFF123B36.toInt()) {
            if (photos.isNotEmpty()) QuickActivity.open(this, cat, photos)
        }, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
        again = pill("↻ Buscar de nuevo") { Research.ask(this, cat) { search() } }
        more.addView(again, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(more)
        empty = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty)
        grid = GridView(this).apply {
            numColumns = 2; horizontalSpacing = dp(3); verticalSpacing = dp(3); adapter = this@GridActivity.adapter
            setSelector(android.R.color.transparent)
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        go = pill("", DANGER, Color.BLACK) {
            trash.start(photos.filter { it.id in selected }, TrashFlow.Op.TRASH) { ok ->
                if (ok.isNotEmpty()) {
                    val a = Undo.trashed(this, photos.filter { it.id in ok }, cat)
                    remove(ok, true)
                    undoBar(a.text) { Undo.run(this, trash, a) { reload() } }
                }
            }
        }
        root.addView(go, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), dp(8), dp(16), dp(14)) })
        setContentView(root)
        Results.current?.let { show(it) } ?: Results.load(this) { r -> if (!isDestroyed && r != null) show(r) }
    }

    private fun isVideo() = cat == Cat.VIDEOS || cat == Cat.SHORT_VIDEOS

    private fun search() {
        again.isEnabled = false
        Research.follow(this, { again.text = it }) { r ->
            again.isEnabled = true; again.text = "↻ Buscar de nuevo"
            if (r == null) return@follow toast("No se pudo leer la galería")
            selected.clear(); show(r)
            toast(if (photos.isEmpty()) "No encontré nada" else "Encontré ${cuantas(photos)}")
        }
    }

    private fun reload() = Results.load(this) { r -> if (r != null && !isDestroyed) show(r) }

    private fun show(r: Results) { photos = r.lists[cat].orEmpty(); refresh() }

    private fun remove(ids: Set<Long>, gone: Boolean) {
        selected.removeAll(ids)
        val r = Results.current ?: return
        val n = if (gone) r.without(ids) else r.hide(cat, ids)
        Results.current = n
        show(n)
    }

    private fun refresh() {
        val s = photos.filter { it.id in selected }
        go.text = if (s.isEmpty()) "Nada marcado" else "Mover ${cuantas(s)} a la papelera (${s.sumOf { it.size }.human()})"
        go.isEnabled = s.isNotEmpty(); go.alpha = if (s.isEmpty()) 0.4f else 1f
        keep.isEnabled = s.isNotEmpty(); keep.alpha = go.alpha
        empty.text = "No queda nada para limpiar acá"
        empty.visibility = if (photos.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        trash.onResult(request, result)
        if (request == QuickActivity.REQ) { selected.clear(); Results.current?.let { show(it) } }
        if (request == CompareActivity.REQ) {
            // Las que se eligió conservar en el visor ya no se muestran
            if (viewed.isNotEmpty()) { remove(viewed.toSet(), false); viewed.clear() } else refresh()
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = photos.size
        override fun getItem(i: Int) = photos[i]
        override fun getItemId(i: Int) = photos[i].id
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val c = old as? PhotoCell ?: PhotoCell(this@GridActivity).apply { layoutParams = AbsListView.LayoutParams(MATCH, dp(210)) }
            val p = photos[i]
            c.bind(p, p.id in selected, "", p.size.human() + " · " + fecha(p.date).substringBefore(","))
            c.onMark { if (!selected.remove(p.id)) selected.add(p.id); refresh() }
            c.setOnClickListener { CompareActivity.open(this@GridActivity, cat, photos, p, selected, viewed) }
            return c
        }
    }
}
