package com.rdelbene.limpiagaleria

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Algo que se hizo y se puede volver atrás, aunque se haya cerrado la app. */
class Action(val id: Long, val time: Long, val trash: Boolean, val cat: String, val text: String, val items: List<Pair<Long, Boolean>>)

object Undo {
    fun trashed(act: Activity, l: Collection<Photo>, where: Cat): Action =
        Store.get(act).addAction(true, where.key, "Moviste ${cuantas(l)} a la papelera", l.map { it.id to it.video })

    fun kept(act: Activity, l: Collection<Photo>, where: Cat): Action =
        Store.get(act).addAction(false, where.key, if (where == Cat.BEST) "Quitaste ${cuantas(l)} de ${where.title}" else "Conservaste ${cuantas(l)}", l.map { it.id to it.video })

    fun where(a: Action) = Cat.values().firstOrNull { it.key == a.cat }?.title ?: ""

    /** Vuelve atrás [a]. Si había ido a la papelera, Android pide confirmar la recuperación. */
    fun run(act: Activity, flow: TrashFlow, a: Action, done: () -> Unit) {
        val st = Store.get(act)
        if (!a.trash) {
            for ((id, _) in a.items) st.unignore(id, a.cat)
            st.removeAction(a.id); done(); return
        }
        if (a.cat == Cat.DOWNLOADS.key) {
            Thread {
                val n = try { DownloadsBox.restoreBatch(act, a.items[0].first) } catch (e: Exception) { 0 }
                act.runOnUiThread {
                    st.removeAction(a.id)
                    act.toast(if (n == 0) "Ya no están en la papelera" else "Recuperado: ${archivos(n)}")
                    if (!act.isDestroyed) done()
                }
            }.start()
            return
        }
        Thread {
            val ids = a.items.map { it.first }.toSet()
            val still = try { Gallery.trashed(act.applicationContext).map { it.first }.filter { it.id in ids } } catch (e: Exception) { emptyList() }
            act.runOnUiThread {
                if (act.isDestroyed) return@runOnUiThread
                if (still.isEmpty()) { st.removeAction(a.id); act.toast("Ya no están en la papelera"); done(); return@runOnUiThread }
                flow.start(still, TrashFlow.Op.RESTORE) { ok ->
                    if (ok.isEmpty()) return@start
                    st.restored(ok); st.removeAction(a.id)
                    act.toast("Recuperado: ${cuantas(still.filter { it.id in ok })}"); done()
                }
            }
        }.start()
    }

    /** Lista de lo último que se hizo, para elegir qué deshacer. */
    fun history(act: Activity, flow: TrashFlow, done: () -> Unit) {
        val l = Store.get(act).actions()
        if (l.isEmpty()) return act.toast("No hay nada para deshacer")
        act.choose("¿Qué querés deshacer?", l.take(8).mapIndexed { i, a ->
            Option(if (a.trash) "🗑" else "✓", a.text, "${where(a)} · ${fecha(a.time)}", i == 0) { run(act, flow, a, done) }
        })
    }
}

private const val BAR = "undoBar"

/** Barra con botón Deshacer que aparece sobre los botones de abajo durante unos segundos. */
fun Activity.undoBar(text: String, bottom: Int = 82, undo: () -> Unit) {
    val root = findViewById<ViewGroup>(android.R.id.content)
    root.findViewWithTag<android.view.View>(BAR)?.let { root.removeView(it) }
    val bar = LinearLayout(this).apply {
        tag = BAR; gravity = Gravity.CENTER_VERTICAL; isClickable = true
        setPadding(dp(16), dp(6), dp(8), dp(6)); elevation = dpf(8f)
        background = rounded(0xFFECEFF1.toInt(), dpf(16f))
    }
    bar.addView(label(text, 14f, 0xFF15181B.toInt()).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
    bar.addView(label("DESHACER", 14f, 0xFF00695C.toInt(), true).apply {
        gravity = Gravity.CENTER; setPadding(dp(12), dp(14), dp(12), dp(14))
        background = pressable(0, dpf(12f)); setOnClickListener { root.removeView(bar); undo() }
    })
    root.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(bottom)) })
    bar.postDelayed({ if (bar.parent != null) root.removeView(bar) }, 9000)
}
