package com.rdelbene.limpiagaleria

import java.io.File
import java.security.MessageDigest

/* Descargas y su papelera. Sin nada de Android, para poder probarlo en una computadora. */

/** Un archivo de Descargas. [rel] es la ruta dentro de esa carpeta. */
class DFile(val file: File, val rel: String, val size: Long, val modified: Long) {
    val name: String get() = file.name
    val folder: String get() = ("Download/" + rel.substringBeforeLast('/', "")).trimEnd('/')
    val ext: String get() = name.substringAfterLast('.', "").lowercase()
    /** Número estable a partir de la ruta, para recordar lo que se eligió conservar. */
    val id: Long by lazy {
        val d = MessageDigest.getInstance("SHA-256").digest(rel.toByteArray())
        (0 until 8).fold(0L) { a, i -> a shl 8 or (d[i].toLong() and 255) }
    }
}

/** Un archivo en la papelera propia. [batch] es el momento en que se movió, y agrupa lo que se movió junto. */
class TrashedFile(val file: File, val rel: String, val batch: Long) {
    val name: String get() = file.name
    val size: Long get() = file.length()
}

/**
 * Papelera de Descargas: Android solo tiene papelera para fotos y videos.
 * Los archivos se mueven a Download/.limpia_papelera/<momento>/<ruta original>. No hay ninguna lista aparte:
 * de la ruta sale de dónde vino y cuándo, así que se puede recuperar aunque se reinstale la app.
 */
class Downloads(private val root: File) {
    private val bin = File(root, BIN)

    fun scan(minBytes: Long, now: Long): List<DFile> {
        val out = ArrayList<DFile>()
        fun walk(d: File, rel: String) {
            for (f in d.listFiles() ?: return) {
                if (f.name.startsWith(".")) continue
                val r = if (rel.isEmpty()) f.name else "$rel/${f.name}"
                if (f.isDirectory) { walk(f, r); continue }
                if (!f.isFile || f.length() < minBytes) continue
                // Fotos y videos ya tienen sus propios ítems; y una descarga a medio bajar no se toca
                if (Photo.type(f.name).isNotEmpty() || PARTIAL.any { f.name.endsWith(it, true) } || now - f.lastModified() < 60_000) continue
                out.add(DFile(f, r, f.length(), f.lastModified()))
            }
        }
        walk(root, "")
        return out.sortedByDescending { it.size }
    }

    /** Mueve a la papelera. Devuelve el momento que identifica el movimiento y lo que se pudo mover. */
    fun trash(files: List<DFile>, now: Long): Pair<Long, List<DFile>> {
        var batch = now
        while (File(bin, "$batch").exists()) batch++
        val ok = files.filter { f ->
            val to = File(bin, "$batch/${f.rel}")
            to.parentFile!!.mkdirs()
            !to.exists() && f.file.renameTo(to)
        }
        if (bin.isDirectory) File(bin, ".nomedia").let { if (!it.exists()) try { it.createNewFile() } catch (e: java.io.IOException) { } }
        clean()
        return batch to ok
    }

    fun trashed(): List<TrashedFile> {
        val out = ArrayList<TrashedFile>()
        for (b in bin.listFiles() ?: return out) {
            val at = b.name.toLongOrNull() ?: continue
            b.walkTopDown().filter { it.isFile }.forEach { out.add(TrashedFile(it, it.relativeTo(b).path, at)) }
        }
        return out.sortedByDescending { it.batch }
    }

    /** Vuelve a su lugar. Si ya hay otro con ese nombre, no lo pisa: agrega un número. Devuelve dónde quedó cada uno. */
    fun restore(l: List<TrashedFile>): List<File> {
        val out = l.mapNotNull { t ->
            val want = File(root, t.rel); want.parentFile!!.mkdirs()
            var to = want; var n = 1
            while (to.exists()) to = File(want.parentFile, want.nameWithoutExtension + " (${n++})" + (if (want.extension.isEmpty()) "" else "." + want.extension))
            if (t.file.renameTo(to)) to else null
        }
        clean()
        return out
    }

    fun delete(l: List<TrashedFile>): Int = l.count { inside(it.file) && it.file.delete() }.also { clean() }

    /** Borra definitivamente lo que lleva más de [DAYS] días. */
    fun purge(now: Long): Int = delete(trashed().filter { now - it.batch > DAYS * 86_400_000L })

    private fun inside(f: File) = f.canonicalPath.startsWith(bin.canonicalPath + File.separator)

    /** Saca las carpetas que quedaron vacías dentro de la papelera. */
    private fun clean() {
        for (b in bin.listFiles() ?: return) if (b.isDirectory) b.walkBottomUp().forEach { if (it.isDirectory) it.delete() }
    }

    companion object {
        const val BIN = ".limpia_papelera"
        const val DAYS = 30
        private val PARTIAL = listOf(".crdownload", ".part", ".partial", ".tmp", ".download")
    }
}
