package com.rdelbene.limpiagaleria

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.MatrixCursor
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File

/** Acceso a la carpeta Descargas, que necesita el permiso "Acceso a todos los archivos". */
object DownloadsBox {
    fun root(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    fun allowed() = Environment.isExternalStorageManager()
    fun box() = Downloads(root())

    fun askAccess(act: Activity) = act.confirm("Acceso a Descargas",
        "Para ver instaladores, ZIP y PDF, Android pide el permiso \"Acceso a todos los archivos\". La app solo mira la carpeta Descargas y no manda nada a ningún lado. Activalo y volvé.", "Dar acceso") {
        try { act.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + act.packageName))) }
        catch (e: Exception) { act.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    /** Avisa a Android qué archivos cambiaron de lugar, para que las otras apps vean lo mismo. */
    fun tell(ctx: Context, paths: List<File>) {
        if (paths.isNotEmpty()) android.media.MediaScannerConnection.scanFile(ctx.applicationContext, paths.map { it.path }.toTypedArray(), null, null)
    }

    /** Deshace un movimiento entero. */
    fun restoreBatch(ctx: Context, batch: Long): Int {
        val back = box().let { b -> b.restore(b.trashed().filter { it.batch == batch }) }
        tell(ctx, back)
        return back.size
    }

    fun icon(ext: String) = when (ext) {
        "apk", "apks", "xapk", "apkm" -> "📦"
        "zip", "rar", "7z", "tar", "gz" -> "🗂️"
        "pdf" -> "📕"
        "mp3", "m4a", "ogg", "opus", "wav", "flac", "aac" -> "🎵"
        "doc", "docx", "odt", "txt", "rtf", "md" -> "📝"
        "xls", "xlsx", "csv", "ods" -> "📊"
        "ppt", "pptx" -> "📽️"
        else -> "📄"
    }
}

fun archivos(n: Int) = if (n == 1) "1 archivo" else "$n archivos"

/** Descargas pesadas y, con "trash", lo que está en su papelera. */
class FilesActivity : Activity() {
    /** Una fila, venga de Descargas o de la papelera. */
    private class Row(val key: String, val file: File, val name: String, val folder: String, val size: Long, val note: String, val d: DFile?, val t: TrashedFile?)

    private val cat = Cat.DOWNLOADS
    private var inTrash = false
    private var rows: List<Row> = emptyList()
    private val selected = HashSet<String>()
    /** Qué app instala cada APK. */
    private val apps = HashMap<String, String>()
    private lateinit var a: TextView
    private lateinit var b: TextView
    private lateinit var again: TextView
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark()
        inTrash = intent.getBooleanExtra("trash", false)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        root.addView(if (inTrash) header("Papelera de Descargas", "Se borran solas a los ${Downloads.DAYS} días. Al recuperarlas vuelven a su carpeta.")
            else header(cat.title, "Primero los más pesados. Tocá un archivo para ver qué es y decidir. El círculo lo marca."))
        val tools = LinearLayout(this).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        tools.addView(pill("Marcar todos") {
            val before = HashSet(selected); val all = selected.size < rows.size
            if (all) selected.addAll(rows.map { it.key }) else selected.clear()
            refresh()
            undoBar(if (all) "Marcaste ${archivos(rows.size)}" else "Desmarcaste todos") { selected.clear(); selected.addAll(before); refresh() }
        }, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
        again = pill("↻ Buscar de nuevo") { if (inTrash) load() else Research.ask(this, cat) { search() } }
        tools.addView(again, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(tools)
        empty = label("Cargando…", 15f, TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(40), dp(20), 0) }
        root.addView(empty)
        root.addView(ListView(this).apply { adapter = this@FilesActivity.adapter; divider = null; setSelector(android.R.color.transparent) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        a = pill("", if (inTrash) ACCENT else 0xFF2C3238.toInt(), if (inTrash) Color.BLACK else Color.WHITE) { if (inTrash) restore(picked()) else keep(picked()) }
        b = pill("", DANGER, Color.BLACK) { if (inTrash) delete(picked()) else move(picked()) }
        root.addView(LinearLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), dp(14))
            addView(a, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(8) })
            addView(b, LinearLayout.LayoutParams(0, MATCH, 1.4f))
        })
        setContentView(root)
        load()
    }

    private fun picked() = rows.filter { it.key in selected }

    private fun load(done: () -> Unit = {}) {
        if (inTrash) {
            Thread {
                val now = System.currentTimeMillis()
                val l = try { DownloadsBox.box().trashed() } catch (e: Exception) { emptyList() }
                val r = l.map { t ->
                    val left = (Downloads.DAYS - (now - t.batch) / 86_400_000L).coerceAtLeast(0)
                    Row(t.file.path, t.file, t.name, ("Download/" + t.rel.substringBeforeLast('/', "")).trimEnd('/'), t.size, if (left == 1L) "queda 1 día" else "quedan $left días", null, t)
                }
                runOnUiThread { if (!isDestroyed) { show(r); done() } }
            }.start()
        } else Results.load(this) { r -> if (r != null && !isDestroyed) { showFiles(r.files); done() } }
    }

    private fun showFiles(l: List<DFile>) = show(l.map { Row(it.file.path, it.file, it.name, it.folder, it.size, fecha(it.modified).substringBefore(","), it, null) })

    private fun show(l: List<Row>) {
        rows = l; selected.retainAll(l.map { it.key }.toSet())
        refresh()
        val apk = l.filter { it.name.endsWith(".apk", true) && it.key !in apps }
        if (apk.isNotEmpty()) Thread {
            for (r in apk) { val t = about(r.file); runOnUiThread { if (!isDestroyed) { apps[r.key] = t; adapter.notifyDataSetChanged() } } }
        }.start()
    }

    /** "Telegram 10.2 · ya instalada" */
    private fun about(f: File): String = try {
        val i = packageManager.getPackageArchiveInfo(f.path, 0) ?: return ""
        i.applicationInfo?.let { it.sourceDir = f.path; it.publicSourceDir = f.path }
        val name = i.applicationInfo?.loadLabel(packageManager)?.toString() ?: i.packageName
        val here = try { packageManager.getPackageInfo(i.packageName, 0) } catch (e: Exception) { null }
        "Instala $name ${i.versionName ?: ""}" + if (here != null) " · ya instalada" else ""
    } catch (e: Exception) { "" }

    private fun search() {
        again.isEnabled = false
        Research.follow(this, { again.text = it }) { r ->
            again.isEnabled = true; again.text = "↻ Buscar de nuevo"
            if (r == null) return@follow toast("No se pudo leer Descargas")
            selected.clear(); showFiles(r.files)
            toast(if (rows.isEmpty()) "No encontré nada" else "Encontré ${archivos(rows.size)}")
        }
    }

    private fun names(l: List<Row>) = if (l.size == 1) l[0].name else archivos(l.size)

    // Acá Android no pregunta, así que pregunta la app
    private fun move(l: List<Row>) = confirm("¿Mover a la papelera?", "${names(l)} (${l.sumOf { it.size }.human()}). Se puede recuperar durante ${Downloads.DAYS} días; el espacio se libera al vencer o si lo borrás de la papelera.", "Mover") {
        Thread {
            val (batch, ok) = DownloadsBox.box().trash(l.mapNotNull { it.d }, System.currentTimeMillis())
            DownloadsBox.tell(this, ok.map { it.file })
            runOnUiThread {
                if (ok.isEmpty()) { toast("No se pudo mover"); return@runOnUiThread }
                val act = Store.get(this).addAction(true, cat.key, "Moviste ${archivos(ok.size)} a la papelera", listOf(batch to false))
                if (isDestroyed) return@runOnUiThread
                if (ok.size < l.size) toast("${archivos(l.size - ok.size)} no se pudieron mover")
                load { undoBar(act.text) { undo(act) } }
            }
        }.start()
    }

    private fun keep(l: List<Row>) = confirm("¿Conservar ${archivos(l.size)}?", "Se quedan en Descargas y no te los vuelvo a mostrar acá.", "Sí, conservar") {
        val ids = l.mapNotNull { it.d?.id }
        Store.get(this).ignore(ids, cat.key)
        val act = Store.get(this).addAction(false, cat.key, "Conservaste ${archivos(ids.size)}", ids.map { it to false })
        load { undoBar(act.text) { undo(act) } }
    }

    private fun undo(x: Action) = Undo.run(this, TrashFlow(this), x) { load() }

    private fun restore(l: List<Row>) = background({ DownloadsBox.box().restore(l.mapNotNull { it.t }).also { DownloadsBox.tell(this, it) }.size }) { "Recuperado: ${archivos(it)}" }

    private fun delete(l: List<Row>) = confirm("¿Borrar para siempre?", "${names(l)} (${l.sumOf { it.size }.human()}). Esto no se puede deshacer.", "Borrar", true) {
        background({ DownloadsBox.box().delete(l.mapNotNull { it.t }) }) { "Borrado: ${archivos(it)}" }
    }

    private fun background(work: () -> Int, text: (Int) -> String) {
        Thread {
            val n = try { work() } catch (e: Exception) { 0 }
            runOnUiThread { if (!isDestroyed) { toast(if (n == 0) "No se pudo" else text(n)); load() } }
        }.start()
    }

    /** Qué es y qué se puede hacer con un archivo. */
    private fun details(r: Row) {
        val apk = r.name.endsWith(".apk", true)
        val o = ArrayList<Option>()
        if (!inTrash && !apk) o.add(Option("👁", "Abrir", "Para ver qué es antes de decidir", true) { openFile(r) })
        if (inTrash) {
            o.add(Option("↩", "Recuperar", "Vuelve a ${r.folder}", true) { restore(listOf(r)) })
            o.add(Option("🗑", "Borrar para siempre", "No se puede deshacer") { delete(listOf(r)) })
        } else {
            o.add(Option("🗑", "Mover a la papelera", "Se puede recuperar durante ${Downloads.DAYS} días", apk) { move(listOf(r)) })
            o.add(Option("✓", "Conservar", "No te lo vuelvo a mostrar acá") { keep(listOf(r)) })
        }
        choose(r.name, o, "📁 ${r.folder}\n${r.size.human()} · ${r.note}" + (apps[r.key]?.takeIf { it.isNotEmpty() }?.let { "\n$it" } ?: ""))
    }

    private fun openFile(r: Row) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(r.file.extension.lowercase()) ?: "*/*"
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(ShareProvider.uri(r.file), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (e: Exception) { toast("No hay ninguna app para abrir este archivo") }
    }

    private fun refresh() {
        val s = picked(); val bytes = s.sumOf { it.size }.human()
        a.text = if (inTrash) "Recuperar" else "Conservar"
        b.text = if (s.isEmpty()) "Nada marcado" else if (inTrash) "Borrar ${s.size} ($bytes)" else "Mover ${s.size} a la papelera ($bytes)"
        for (x in listOf(a, b)) { x.isEnabled = s.isNotEmpty(); x.alpha = if (s.isEmpty()) 0.4f else 1f }
        empty.text = if (inTrash) "La papelera de Descargas está vacía" else "No queda nada para limpiar acá"
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val r = rows[i]; val on = r.key in selected; val color = if (inTrash) ACCENT else DANGER
            val card = LinearLayout(this@FilesActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(4), dp(10))
                background = pressable(CARD, dpf(16f), if (on) color else 0); setOnClickListener { details(r) }
            }
            card.addView(label(DownloadsBox.icon(r.file.extension.lowercase()), 28f).apply { setPadding(0, 0, dp(12), 0) })
            card.addView(LinearLayout(this@FilesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(r.name, 15f, Color.WHITE, true).apply { maxLines = 3 })
                addView(label(r.folder, 12f, TEXT2))
                addView(label("${r.size.human()} · ${r.note}", 13f, ACCENT, true))
                apps[r.key]?.takeIf { it.isNotEmpty() }?.let { addView(label(it, 12f, TEXT2)) }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            val mark = LinearLayout(this@FilesActivity).apply {
                gravity = Gravity.CENTER; contentDescription = if (on) "Desmarcar" else "Marcar"
                addView(label(if (!on) "" else if (inTrash) "✓" else "✕", 16f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = rounded(if (!on) 0 else if (inTrash) 0xFF00695C.toInt() else 0xFFD32F2F.toInt(), dpf(15f), dp(2), Color.WHITE)
                }, LinearLayout.LayoutParams(dp(30), dp(30)))
                setOnClickListener { if (!selected.remove(r.key)) selected.add(r.key); refresh() }
            }
            card.addView(mark, LinearLayout.LayoutParams(dp(54), dp(54)))
            return LinearLayout(this@FilesActivity).apply { setPadding(dp(16), dp(4), dp(16), dp(4)); addView(card, LinearLayout.LayoutParams(MATCH, WRAP)) }
        }
    }
}

/** Presta un archivo de Descargas, solo para leer, a la app que lo va a abrir. Nadie más puede pedirle nada. */
class ShareProvider : ContentProvider() {
    private fun file(u: Uri): File {
        val f = File(u.path ?: "").canonicalFile
        if (!f.path.startsWith(DownloadsBox.root().canonicalPath + File.separator)) throw SecurityException("fuera de Descargas")
        return f
    }
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("solo lectura")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file(uri).extension.lowercase()) ?: "application/octet-stream"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
        val f = file(uri); addRow(arrayOf<Any>(f.name, f.length()))
    }
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    companion object { fun uri(f: File): Uri = Uri.Builder().scheme("content").authority("com.rdelbene.limpiagaleria.files").path(f.path).build() }
}
