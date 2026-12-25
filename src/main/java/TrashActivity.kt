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

/** La papelera de Android (la comparten todas las apps de galería). */
class TrashActivity : Activity() {
    private var items: List<Pair<Photo, Long>> = emptyList()
    private val selected = HashSet<Long>()
    private val viewed = HashSet<Long>()
    private lateinit var restore: TextView
    private lateinit var delete: TextView
    private lateinit var empty: TextView
    private lateinit var files: TextView
    private val flow = TrashFlow(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(header("Papelera", "Android las borra solo cuando vence el plazo; ahí se libera el espacio. También aparecen las que mandaron otras apps. Tocá una foto para verla; tocá el círculo para elegirla."))
        files = pill("", 0xFF123B36.toInt()) { startActivity(Intent(this, FilesActivity::class.java).putExtra("trash", true)) }
        root.addView(files, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), 0, dp(16), dp(10)) })
        files.visibility = View.GONE
        empty = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty)
        root.addView(GridView(this).apply {
            numColumns = 2; horizontalSpacing = dp(3); verticalSpacing = dp(3); adapter = this@TrashActivity.adapter
            setSelector(android.R.color.transparent)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val bar = LinearLayout(this).apply { setPadding(dp(16), dp(8), dp(16), dp(14)) }
        restore = pill("", ACCENT, Color.BLACK) {
            val t = target()
            fun run() = flow.start(t, TrashFlow.Op.RESTORE) { Store.get(this).restored(it); after(it, "recuperado") }
            if (selected.isEmpty()) confirm("¿Recuperar todo?", "Vuelven a la galería ${cuantas(t)}. Si querés solo algunas, tocá antes su círculo.", "Recuperar todo") { run() } else run()
        }
        delete = pill("", DANGER, Color.BLACK) {
            val t = target()
            confirm("¿Borrar para siempre?", "Vas a borrar definitivamente ${cuantas(t)}. Esto no se puede deshacer.", "Borrar", true) {
                flow.start(t, TrashFlow.Op.DELETE) { after(it, "borrado") }
            }
        }
        bar.addView(restore, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(8) })
        bar.addView(delete, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(bar)
        setContentView(root)
        load()
    }

    override fun onResume() {
        super.onResume()
        if (!DownloadsBox.allowed()) return
        Thread {
            val l = try { DownloadsBox.box().trashed() } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                files.visibility = if (l.isEmpty()) View.GONE else View.VISIBLE
                files.text = "⬇️ De Descargas: ${archivos(l.size)} (${l.sumOf { it.size }.human()})  ›"
            }
        }.start()
    }

    private fun target() = items.map { it.first }.filter { selected.isEmpty() || it.id in selected }

    private fun after(ok: Set<Long>, what: String) {
        if (ok.isEmpty()) return
        toast("${cuantas(items.map { it.first }.filter { it.id in ok })}: $what"); load()
    }

    private fun load() {
        Thread {
            val l = try { Gallery.trashed(applicationContext) } catch (e: Exception) { emptyList() }
            runOnUiThread { if (!isDestroyed) { items = l; selected.clear(); refresh() } }
        }.start()
    }

    private fun refresh() {
        val bytes = target().sumOf { it.size }
        val which = if (selected.isEmpty()) "todo" else "${selected.size}"
        restore.text = "Recuperar $which"
        delete.text = "Borrar $which (${bytes.human()})"
        for (b in listOf(restore, delete)) { b.isEnabled = items.isNotEmpty(); b.alpha = if (items.isEmpty()) 0.4f else 1f }
        empty.text = "No hay fotos ni videos en la papelera"
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        flow.onResult(request, result)
        if (request == CompareActivity.REQ) { if (viewed.isNotEmpty()) { viewed.clear(); load() } else refresh() }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = items[i].first.id
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val c = old as? PhotoCell ?: PhotoCell(this@TrashActivity).apply { layoutParams = AbsListView.LayoutParams(MATCH, dp(210)) }
            val (p, exp) = items[i]
            val days = ((exp * 1000 - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
            c.bind(p, p.id in selected, if (exp > 0) (if (days == 1L) "Queda 1 día" else "Quedan $days días") else "", danger = false)
            c.onMark { if (!selected.remove(p.id)) selected.add(p.id); refresh() }
            c.setOnClickListener { CompareActivity.open(this@TrashActivity, null, items.map { it.first }, p, selected, viewed) }
            return c
        }
    }
}
