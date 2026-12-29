package com.rdelbene.limpiagaleria

/* Datos y reglas sin nada de Android, para poder probarlos en una computadora. */

enum class Kind { NORMAL, SCREENSHOT, WHATSAPP }

/** Lo que se mide una sola vez por foto y queda guardado. */
class Features(
    val ok: Boolean,
    val hashH: Long = 0, val hashV: Long = 0,
    /** Miniatura gris de 24x24. */
    val sig: ByteArray = ByteArray(0),
    val r: Int = 0, val g: Int = 0, val b: Int = 0,
    val std: Float = 0f,
    /** 0 = nítida, 1 = borrosa, -1 = sin zonas con detalle para juzgar. */
    val blur: Float = -1f,
    /** Energía de detalle fino de las mejores zonas. */
    val detail: Float = 0f,
    /** Fracción de píxeles quemados o en negro total. */
    val clip: Float = 0f,
    val w: Int = 0, val h: Int = 0
) {
    val mean get() = (r * 77 + g * 150 + b * 29) shr 8
}

class Photo(
    val id: Long, val name: String, val path: String,
    val bucketId: Long, val bucket: String,
    val size: Long, val taken: Long, val modified: Long,
    val width: Int, val height: Int, val favorite: Boolean, val kind: Kind,
    val video: Boolean = false, /** Duración en ms (videos). */ val duration: Long = 0
) {
    var feat: Features? = null
    var sha: String? = null
    /** De un video solo se mide un cuadro, y solo si hay otro que dura lo mismo. */
    val frameMissing get() = feat == null || feat!!.w == NOT_TRIED
    fun length(): String { val s = duration / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
    /** Cantidad de caras (-1 = sin medir) y nitidez dentro de ellas. */
    var faces = -1
    var faceDetail = 0f
    /** Nitidez medida a mayor resolución, solo en fotos con parecidas (-1 = sin medir). */
    var fine = -1f
    /** Para "Las mejores": lo técnico, y la belleza de 1 a 10 (-1 = sin medir). */
    var tech: Tech? = null
    var aes = -1f
    /** Luz y color, de 0 a 100. */
    var look = 0f

    /** Original + copia de Nivel HDR (_HDRx2.5), o JPG + DNG de la misma toma: son una sola foto. */
    val unit: String by lazy { "$bucketId/" + unitName(name) }
    /** Fecha para mostrar: la de la toma o, si falta, la del archivo. */
    val date get() = if (taken > 0) taken else modified * 1000
    val folder get() = path.trimEnd('/').ifEmpty { bucket }
    val pixels get() = width.toLong() * height

    companion object {
        const val NOT_TRIED = -1
        private val HDR = Regex("_HDRx\\d+([.,]\\d+)?")
        private val NUMBERED = Regex("[ _]?\\(\\d+\\)$")
        private val TYPES = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "dng", "mp4", "mov", "3gp", "mkv", "webm", "avi", "m4v")

        /** Terminación conocida, o "" si no tiene (en "IMG_HDRx2.5" lo que sigue al punto no lo es). */
        fun type(name: String) = name.substringAfterLast('.', "").lowercase().takeIf { it in TYPES } ?: ""
        private fun stem(name: String): String { val t = type(name); return if (t.isEmpty()) name else name.dropLast(t.length + 1) }

        /**
         * Qué archivos son una misma toma: solo la foto con su copia de Nivel HDR, y el JPG con su RAW.
         * "foto.jpg", "foto", "foto(1).jpg" y "foto.jpg(1)" son archivos distintos.
         */
        fun unitName(name: String): String {
            val t = type(name); val b = stem(name)
            val clean = if (HDR.containsMatchIn(b)) b.replace(NUMBERED, "").replace(HDR, "") else b
            return clean.lowercase() + "." + if (t == "dng" || t == "jpeg" && HDR.containsMatchIn(b)) "jpg" else t
        }

        /** El nombre sin número de copia ni terminación. */
        fun baseName(name: String) = stem(stem(name).replace(NUMBERED, "")).lowercase()
        /** Nombre de copia, como "foto(1)", "foto (2).jpg" o "foto.jpg(1)". */
        fun isNumbered(name: String) = NUMBERED.containsMatchIn(stem(name))
        /** Entre archivos iguales, cuál nombre conviene dejar: primero el normal, después el que no tiene terminación, último el numerado. */
        fun nameRank(name: String) = if (isNumbered(name)) 2 else if (type(name).isEmpty()) 1 else 0

        fun kindOf(path: String, name: String): Kind {
            val p = path.lowercase()
            return when {
                "whatsapp" in p -> Kind.WHATSAPP
                "screenshot" in p || "capturas de pantalla" in p || name.startsWith("screenshot", true) -> Kind.SCREENSHOT
                else -> Kind.NORMAL
            }
        }
    }
}

/** Un grupo de fotos equivalentes. [suggested] = ids que convendría borrar. */
class Group(val photos: List<Photo>, val best: Photo, val suggested: Set<Long>, val exact: Boolean = false)

fun Long.human(): String = when {
    this >= 1L shl 30 -> String.format(java.util.Locale("es", "AR"), "%.1f GB", this / 1073741824.0)
    this >= 1L shl 20 -> "${this / 1048576} MB"
    else -> "${this / 1024} KB"
}
