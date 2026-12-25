package com.rdelbene.limpiagaleria

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView

/** Ajustes. Cambiarlos no obliga a analizar de nuevo: solo se rehacen los grupos. */
class SettingsActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var p: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        p = Prefs(this)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(20), dp(18), dp(24)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(box) })
    }

    override fun onResume() { super.onResume(); draw() }

    private fun draw() {
        box.removeAllViews()
        box.addView(label("Ajustes", 26f, Color.WHITE, true).apply { setPadding(0, 0, 0, dp(12)) })
        val lev = listOf("Estricta", "Normal", "Amplia")
        choice("Qué tan parecidas", "Amplia junta más fotos, pero se puede equivocar más", lev, listOf(0, 1, 2), p.similarLevel) { p.similarLevel = it }
        choice("Tiempo entre fotos parecidas", "Solo se comparan fotos sacadas con menos de esta diferencia", listOf("1 minuto", "2 minutos", "5 minutos", "15 minutos"), listOf(1, 2, 5, 15), p.windowMin) { p.windowMin = it }
        choice("Borrosas", "Cuánto tiene que notarse para aparecer", listOf("Solo muy borrosas", "Normal", "Apenas borrosas también"), listOf(0, 1, 2), p.blurLevel) { p.blurLevel = it }
        val days = listOf(7, 30, 90, 180, 365); val dn = days.map { "Más de $it días" }
        choice("Capturas viejas", "", dn, days, p.shotDays) { p.shotDays = it }
        choice("WhatsApp viejas", "", dn, days, p.waDays) { p.waDays = it }
        choice("Videos pesados", "", listOf("Desde 10 MB", "Desde 50 MB", "Desde 100 MB", "Desde 500 MB"), listOf(10, 50, 100, 500), p.videoMb) { p.videoMb = it }
        choice("Videos cortitos", "", listOf("Menos de 2 segundos", "Menos de 3 segundos", "Menos de 5 segundos", "Menos de 10 segundos"), listOf(2, 3, 5, 10), p.shortSec) { p.shortSec = it }
        choice("Descargas pesadas", "", listOf("Desde 1 MB", "Desde 5 MB", "Desde 20 MB", "Desde 100 MB"), listOf(1, 5, 20, 100), p.downMb) { p.downMb = it }
        item("Agregar el widget", "Muestra en la pantalla de inicio cuánto espacio podés liberar") { Widget.add(this) }
        val ex = p.excluded
        item("Carpetas", if (ex.isEmpty()) "Se revisan todas" else "Sin revisar: ${ex.size}") { folders() }
        item("Volver a mostrar lo que conservé", "Olvida los \"Conservar\"") {
            confirm("¿Volver a mostrarlo todo?", "Los grupos y fotos que elegiste conservar van a aparecer de nuevo. No se borra ningún archivo.", "Sí, mostrar") {
                Store.get(this).clearIgnored(); Results.current = null; toast("Listo")
            }
        }
        item("Reabrir la app al actualizar", if (Updater.canReopen(this)) "Activado" else "Desactivado. Tocá para activarlo.") { Updater.askReopen(this) }
        item("Buscar actualización", "Versión instalada: ${Updater.versionName(this)}. También se busca sola al abrir la app.") {
            toast("Buscando…")
            Updater.check(this, true) { r, e ->
                if (isDestroyed) return@check
                if (e != null) toast("No se pudo buscar: ${e.message}")
                else if (r == null) toast("Ya tenés la última versión")
                else { toast("Hay una versión nueva: 1.0.${r.build}"); finish() }
            }
        }
    }

    private fun item(title: String, sub: String, onClick: () -> Unit) {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(CARD, dpf(14f)); setOnClickListener { onClick() }
        }
        c.addView(label(title, 16f, Color.WHITE, true)); c.addView(label(sub, 13f, TEXT2))
        box.addView(c, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
    }

    private fun choice(title: String, help: String, names: List<String>, values: List<Int>, now: Int, set: (Int) -> Unit) {
        val i = values.indexOf(now)
        item(title, (names.getOrNull(i) ?: "") + if (help.isEmpty()) "" else "\n$help") {
            AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names.toTypedArray(), i) { d, k ->
                set(values[k]); Results.current = null; d.dismiss(); draw()
            }.setNegativeButton("Cancelar", null).show()
        }
    }

    private fun folders() {
        if (!Gallery.allowed(this)) return toast("Primero dale acceso a las fotos")
        Thread {
            val all = try { (Gallery.photos(applicationContext) + Gallery.videos(applicationContext)).groupBy { it.path }.entries.sortedByDescending { it.value.size } } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val ex = p.excluded.toMutableSet()
                AlertDialog.Builder(this).setTitle("Carpetas a revisar")
                    .setMultiChoiceItems(all.map { "${it.key.trimEnd('/')} (${it.value.size})" }.toTypedArray(), BooleanArray(all.size) { all[it].key !in ex }) { _, i, on ->
                        if (on) ex.remove(all[i].key) else ex.add(all[i].key)
                    }
                    .setPositiveButton("Guardar") { _, _ -> p.excluded = ex; Results.current = null; draw() }
                    .setNegativeButton("Cancelar", null).show()
            }
        }.start()
    }
}
