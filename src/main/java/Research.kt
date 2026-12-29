package com.rdelbene.limpiagaleria

import android.app.Activity
import android.os.Handler
import android.os.Looper

/** "Buscar de nuevo", para todo (cat null) o para un solo ítem. */
object Research {
    fun ask(act: Activity, cat: Cat?, start: () -> Unit) {
        if (Scanner.running) return act.toast("Ya hay una búsqueda en marcha")
        val st = Store.get(act)
        val kept = if (cat == null) st.ignoredCount() else st.ignored(cat.key).size
        val o = ArrayList<Option>()
        o.add(Option("↻", "Buscar cambios", "Lo nuevo y lo recuperado. Respeta lo que elegiste conservar.", true) { go(act, cat, start) })
        if (kept > 0) o.add(Option("👁", if (cat == Cat.BEST) "Volver a incluir las que quité" else "Mostrar también lo que conservé", if (cat == Cat.BEST) "Vuelven a competir por un puesto" else "Vuelve a proponer ${if (kept == 1) "el archivo que elegiste" else "los $kept archivos que elegiste"} conservar.") {
            if (cat == Cat.BEST) { st.clearIgnored(cat); go(act, cat, start); return@Option }
            act.confirm("¿Volver a mostrarlo?", "Se olvida lo que elegiste conservar${if (cat == null) "" else " en ${cat.title}"} y te lo vuelvo a proponer. No se borra ningún archivo.", "Sí, mostrar") { st.clearIgnored(cat); go(act, cat, start) }
        })
        if (cat == null) o.add(Option("⟲", "Analizar todo desde cero", "Mide otra vez cada foto y video. Tarda como la primera vez.") {
            act.confirm("¿Analizar todo desde cero?", "Puede tardar varios minutos. No se borra ningún archivo ni se olvida lo que conservaste.", "Sí, analizar") { st.clearMeasured(); go(act, null, start) }
        })
        if (o.size == 1) o[0].run() else act.choose(if (cat == null) "Buscar todo de nuevo" else "Buscar de nuevo en ${cat.title}", o)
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
