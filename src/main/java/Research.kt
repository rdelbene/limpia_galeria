package com.rdelbene.limpiagaleria

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper

/** "Buscar de nuevo", para todo (cat null) o para un solo ítem. */
object Research {
    fun ask(act: Activity, cat: Cat?, start: () -> Unit) {
        if (Scanner.running) return act.toast("Ya hay una búsqueda en marcha")
        val st = Store.get(act)
        val kept = if (cat == null) st.ignoredCount() else st.ignored(cat.key).size
        val names = ArrayList<String>(); val acts = ArrayList<() -> Unit>()
        names.add("Buscar cambios\nMira lo nuevo y lo recuperado. Respeta lo que elegiste conservar."); acts.add { go(act, cat, start) }
        if (kept > 0) {
            names.add("Mostrar también lo que conservé ($kept)\nOlvida esas decisiones y vuelve a proponerlas."); acts.add { st.clearIgnored(cat); go(act, cat, start) }
        }
        if (cat == null) {
            names.add("Analizar todo desde cero\nMide otra vez cada foto y video. Tarda como la primera vez."); acts.add { st.clearMeasured(); go(act, null, start) }
        }
        if (names.size == 1) return acts[0]()
        AlertDialog.Builder(act).setTitle(if (cat == null) "Buscar todo de nuevo" else "Buscar de nuevo: ${cat.title}")
            .setItems(names.toTypedArray()) { _, i -> acts[i]() }.setNegativeButton("Cancelar", null).show()
    }

    private fun go(act: Activity, cat: Cat?, start: () -> Unit) {
        try { ScanService.start(act, cat); start() } catch (e: Exception) { act.toast("No se pudo empezar: ${e.message}") }
    }

    /** Espera a que termine la búsqueda y avisa. [progress] recibe el avance para mostrarlo. */
    fun follow(act: Activity, progress: (String) -> Unit, done: (Results?) -> Unit) {
        val from = Scanner.finished; val ui = Handler(Looper.getMainLooper())
        ui.post(object : Runnable {
            override fun run() {
                if (act.isDestroyed) return
                if (Scanner.finished != from) { Results.load(act) { if (!act.isDestroyed) done(it) }; return }
                progress(if (Scanner.total > 0) "Buscando… ${Scanner.done} de ${Scanner.total}" else "Buscando…")
                ui.postDelayed(this, 300)
            }
        })
    }
}
