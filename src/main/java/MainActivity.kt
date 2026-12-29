package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Inicio: analizar y ver cuánto se puede liberar en cada categoría. */
class MainActivity : Activity() {
    private lateinit var box: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var seen = -1
    /** Lo que quedó sin analizar después de la última búsqueda (cancelada o ilegible): no se reintenta solo. */
    private var settled = 0
    private var lastFinished = Scanner.finished
    private var loading = false
    private var stale = false
    private var failed = false
    private val trash = TrashFlow(this)
    private var drawnRunning = false
    private var drawnUpdate = ""
    private var updateText: TextView? = null
    private lateinit var barTitle: TextView
    private lateinit var barCount: TextView
    private lateinit var bar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(box) })
    }

    override fun onResume() {
        super.onResume()
        if (intent.getBooleanExtra("updated", false)) { intent.removeExtra("updated"); toast("Actualizada a la ${Updater.versionName(this)}") }
        Updater.resumed()
        draw()
        if (Gallery.allowed(this)) reload()
        Updater.removeOldJob(this)
        Updater.check(this, false) { _, _ -> if (!isDestroyed) draw() }
        ui.post(tick)
    }

    override fun onPause() { super.onPause(); ui.removeCallbacks(tick) }

    private val tick = object : Runnable {
        override fun run() {
            if (seen >= 0 && seen != Scanner.finished) reload()
            seen = Scanner.finished
            if (updateKey() != drawnUpdate) draw()
            else if (Scanner.running != drawnRunning) draw() else if (Scanner.running) progress()
            updateText?.text = Updater.status ?: ""
            ui.postDelayed(this, 600)
        }
    }

    private fun reload() {
        // Si llega un pedido mientras se está leyendo, se lee otra vez al terminar
        if (loading) { stale = true; return }
        loading = true; stale = false
        Results.load(this) { r ->
            loading = false; failed = r == null
            if (isDestroyed) return@load
            if (stale) { reload(); return@load }
            // Después del primer análisis, lo nuevo se mira solo al abrir la app
            if (r != null && !Scanner.running) {
                settled = if (lastFinished != Scanner.finished && (!Scanner.partial || Scanner.cancel)) r.pending else minOf(settled, r.pending)
                lastFinished = Scanner.finished
            }
            if (r != null && r.pending > settled && Prefs(this).analyzed && !Scanner.running) {
                scan()
            }
            draw()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        trash.onResult(request, result)
    }

    private fun searchUpdate() {
        if (Updater.checking) return
        Updater.check(this, true) { r, e ->
            if (isDestroyed) return@check
            draw()
            if (e != null) toast("No se pudo buscar. Revisá la conexión.") else if (r == null) toast("Ya tenés la última versión")
        }
        draw()
    }

    private fun scan() {
        try { ScanService.start(this) } catch (e: Exception) { toast("No se pudo empezar: ${e.message}") }
        ui.postDelayed({ draw() }, 300)
    }

    private fun draw() {
        box.removeAllViews()
        drawnRunning = Scanner.running; drawnUpdate = updateKey()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val name = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        name.addView(label("Limpia Galería", 28f, Color.WHITE, true))
        // La versión: se toca para buscar una nueva en el momento
        name.addView(label("Versión " + Updater.versionName(this) + when {
            Updater.checking -> " · buscando…"
            Updater.available != null -> " · hay una nueva"
            Updater.checked -> " · al día ✓"
            else -> " · buscar nueva"
        }, 13f, ACCENT, true).apply {
            setPadding(0, dp(6), dp(16), dp(10)); background = pressable(0, dpf(10f))
            contentDescription = "$text. Tocar para buscar una versión nueva"
            setOnClickListener { searchUpdate() }
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        head.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_settings); setPadding(dp(12), dp(12), dp(12), dp(12))
            background = pressable(CARD, dpf(24f)); contentDescription = "Ajustes"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(head)
        drawUpdate()
        if (!Gallery.allowed(this)) return drawPermission()

        val r = Results.current
        box.addView(label(when {
            r == null && failed -> "No se pudo leer la galería. Cerrá la app y volvé a abrirla."
            r == null -> "Leyendo la galería…"
            r.pending > 0 -> "${fotos(r.total)} · ${r.pending} archivos sin analizar"
            else -> "${fotos(r.total)}, todo analizado"
        }, 14f, TEXT2).apply { setPadding(0, dp(4), 0, dp(14)) })

        if (Scanner.running) drawProgress()
        else if (r == null || r.pending > 0) {
            box.addView(pill(if (Prefs(this).analyzed) "Analizar fotos nuevas" else "Analizar la galería", ACCENT, Color.BLACK) { scan() }, row(dp(6)))
            if (!Prefs(this).analyzed) box.addView(label("La primera vez tarda. Podés salir de la app: sigue en segundo plano.", 13f, TEXT2), row(dp(12)))
        }
        if (!Scanner.running && r != null && Prefs(this).analyzed)
            box.addView(pill("↻ Buscar todo de nuevo") { Research.ask(this, null) { ui.postDelayed({ draw() }, 300) } }, row(dp(12)))
        Scanner.error?.let { box.addView(label("El último análisis falló: $it", 13f, DANGER), row(dp(12))) }
        if (r != null) {
            val p = Prefs(this)
            card(r, Cat.SIMILAR, "🖼️", "Tomas repetidas de la misma escena")
            val q = r.lists[Cat.QUICK].orEmpty()
            entry("⚡", "Modo rápido", "Una foto por vez: deslizás para conservar o borrar", if (q.isEmpty()) "Ya repasaste todas" else "${fotos(q.size)} sin repasar", q.isNotEmpty(), Cat.QUICK) { quick(q) }
            entry("🏆", Cat.BEST.title, "Por nitidez, luz, color, contraste, sombras y belleza", if (!p.bestOn) "Tocá para buscarlas" else "Las ${p.bestCount} mejores de tu galería", true, if (p.bestOn) Cat.BEST else null) { startActivity(Intent(this, BestActivity::class.java)) }
            if (Gallery.videosAllowed(this)) {
                card(r, Cat.VIDEOS, "🎬", "Videos de ${p.videoMb} MB o más")
                card(r, Cat.SHORT_VIDEOS, "⏱️", "Grabaciones de menos de ${p.shortSec} segundos")
                card(r, Cat.VIDEO_COPIES, "🎞️", "El mismo video guardado más de una vez")
            } else entry("🎬", "Videos", "Los más pesados y los repetidos", "Tocá para dar acceso a los videos", true) { requestPermissions(Gallery.permissions(), 2) }
            card(r, Cat.COPIES, "📑", "La misma foto guardada más de una vez")
            card(r, Cat.BLURRY, "🌫️", "Movidas o fuera de foco")
            card(r, Cat.SHOTS, "📱", "Capturas de pantalla de más de ${p.shotDays} días")
            card(r, Cat.WHATSAPP, "💬", "Fotos recibidas hace más de ${p.waDays} días")
            if (DownloadsBox.allowed()) card(r, Cat.DOWNLOADS, "⬇️", "Instaladores, ZIP, PDF y otros de ${p.downMb} MB o más")
            else entry("⬇️", Cat.DOWNLOADS.title, "Instaladores, ZIP y PDF olvidados", "Tocá para dar acceso", true) { DownloadsBox.askAccess(this) }
        }
        Store.get(this).actions().firstOrNull()?.let { a ->
            entry("↩️", "Deshacer", "Tocá para volver atrás esto u otra acción anterior", "${a.text} · ${Undo.where(a)}", true) {
                Undo.history(this, trash) { draw(); reload() }
            }
        }
        entry("🗑️", "Papelera", "Ver y recuperar lo que mandaste a la papelera") { startActivity(Intent(this, TrashActivity::class.java)) }
    }

    private fun quick(q: List<Photo>) {
        if (q.isEmpty()) return toast("Ya repasaste todas")
        fun start(l: List<Photo>) = QuickActivity.open(this, Cat.QUICK, l)
        choose("¿Por dónde empezamos?", listOf(
            Option("🆕", "Las más nuevas", "De hoy hacia atrás", true) { start(q) },
            Option("🕰️", "Las más viejas", "Desde la primera foto que tenés") { start(q.reversed()) },
            Option("🔀", "Mezcladas", "En cualquier orden") { start(q.shuffled()) }))
    }

    /** Lo que obliga a rearmar el aviso; el porcentaje se actualiza aparte. */
    private fun updateKey() = "${Updater.checking}/${Updater.available?.build}/${Updater.status != null}/${Updater.error}"

    private fun drawUpdate() {
        updateText = null
        val r = Updater.available ?: return
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14)); background = rounded(0xFF123B36.toInt(), dpf(16f), dp(1), ACCENT)
        }
        c.addView(label("Hay una versión nueva: 1.0.${r.build}", 17f, Color.WHITE, true))
        if (r.notes.isNotEmpty()) c.addView(label(r.notes.take(400), 13f, TEXT2).apply { setPadding(0, dp(4), 0, 0) })
        Updater.error?.let { c.addView(label(it, 13f, DANGER).apply { setPadding(0, dp(6), 0, 0) }) }
        if (Updater.status != null) {
            updateText = label(Updater.status ?: "", 14f, ACCENT, true).apply { setPadding(0, dp(10), 0, 0) }
            c.addView(updateText)
        } else c.addView(pill("Actualizar (${r.size.human()})", ACCENT, Color.BLACK) { Updater.install(this); draw() },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        box.addView(c, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12); bottomMargin = dp(4) })
    }

    private fun drawPermission() {
        box.addView(label("Para comparar las fotos necesito acceso a todas, no solo a algunas. Se analizan en el celular y no se mandan a ningún lado.", 15f, TEXT2)
            .apply { setPadding(0, dp(14), 0, dp(14)) })
        box.addView(pill("Dar acceso a las fotos", ACCENT, Color.BLACK) { requestPermissions(Gallery.permissions(), 1) }, row(dp(8)))
        box.addView(pill("Abrir los permisos de Android") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }, row(0))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code == 2 && !Gallery.videosAllowed(this)) toast("Faltó el acceso a los videos. Se puede dar desde los permisos de Android.")
        if (Gallery.allowed(this)) { settled = 0; draw(); reload() }
        else toast("Elegí \"Permitir todas\". Si no aparece, usá el botón de permisos de Android.")
    }

    private fun drawProgress() {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14)); background = rounded(CARD, dpf(16f))
        }
        barTitle = label("", 16f, Color.WHITE, true)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        barCount = label("", 13f, TEXT2).apply { setPadding(0, dp(4), 0, dp(8)) }
        c.addView(barTitle)
        c.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        c.addView(barCount)
        progress()
        c.addView(pill("Detener") { Scanner.cancel = true; progress() })
        box.addView(c, row(dp(12)))
    }

    /** Actualiza el avance sin rearmar la pantalla, para no perder un toque a mitad de camino. */
    private fun progress() {
        barTitle.text = if (Scanner.cancel) "Deteniendo…" else Scanner.phase
        bar.isIndeterminate = Scanner.total == 0
        bar.max = Scanner.total; bar.progress = Scanner.done
        barCount.text = if (Scanner.total == 0) "Preparando…" else "${Scanner.done} de ${Scanner.total}"
    }

    private fun card(r: Results, c: Cat, icon: String, sub: String) {
        val (n, bytes) = r.summary(c)
        val groups = r.groups[c]?.size
        val line = when {
            n > 0 && r.groups[c]?.firstOrNull()?.best?.video == true -> "Sobran ${videos(n)} en $groups grupos · ${bytes.human()}"
            c == Cat.DOWNLOADS && n > 0 -> "${archivos(n)} · ${bytes.human()}"
            (c == Cat.VIDEOS || c == Cat.SHORT_VIDEOS) && n > 0 -> "${videos(n)} · ${bytes.human()}"
            n == 0 && groups != null && groups > 0 -> "$groups grupos para mirar"
            n == 0 -> "Nada para limpiar"
            groups != null -> "Sobran ${fotos(n)} en $groups grupos · ${bytes.human()}"
            else -> "${fotos(n)} · ${bytes.human()}"
        }
        entry(icon, c.title, sub, line, n > 0, c) {
            startActivity(Intent(this, if (c == Cat.DOWNLOADS) FilesActivity::class.java else if (groups != null) GroupsActivity::class.java else GridActivity::class.java).putExtra("cat", c.name))
        }
    }

    private fun entry(icon: String, title: String, sub: String, line: String? = null, strong: Boolean = false, again: Cat? = null, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14)); background = pressable(CARD, dpf(16f))
            setOnClickListener { onClick() }
        }
        row.addView(label(icon, 28f).apply { setPadding(0, 0, dp(14), 0); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(label(title, 18f, Color.WHITE, true))
        if (line != null) t.addView(label(line, 14f, if (strong) ACCENT else TEXT2, strong))
        t.addView(label(sub, 13f, TEXT2))
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (again != null && !Scanner.running) row.addView(label("↻", 24f, ACCENT, true).apply {
            gravity = Gravity.CENTER; contentDescription = "Buscar de nuevo en $title"
            setOnClickListener { Research.ask(this@MainActivity, again) { ui.postDelayed({ draw() }, 300) } }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(row, row(dp(10)))
    }

    private fun row(bottom: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = bottom }
}
