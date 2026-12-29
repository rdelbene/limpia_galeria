package com.rdelbene.limpiagaleria

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Lo que se mide de cada foto para "Las mejores", de 0 a 100. */
class Tech(val color: Float, val contrast: Float, val shadows: Float, val light: Float)

/** Una foto elegida, con su puesto y, si empató, cómo se resolvió. */
class Ranked(val photo: Photo, val place: Int, val tie: String)

/* Elige las mejores fotos de toda la galería. Sin nada de Android, para poder probarlo en una computadora. */
object Best {
    fun tech(px: IntArray): Tech {
        val hist = IntArray(256); var a = 0.0; var a2 = 0.0; var b = 0.0; var b2 = 0.0; var n = 0
        for (i in px.indices step 2) {
            val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val bl = c and 255
            hist[(r * 77 + g * 150 + bl * 29) shr 8]++
            val rg = (r - g).toDouble(); val yb = (r + g) / 2.0 - bl
            a += rg; a2 += rg * rg; b += yb; b2 += yb * yb; n++
        }
        if (n == 0) return Tech(0f, 0f, 0f, 0f)
        fun upTo(v: Int): Double { var s = 0; for (i in 0..v) s += hist[i]; return s.toDouble() / n }
        fun pct(p: Double): Int { var s = 0; for (i in 0..255) { s += hist[i]; if (s >= p * n) return i }; return 255 }
        var m = 0.0; var m2 = 0.0
        for (i in 0..255) { m += i.toDouble() * hist[i]; m2 += i.toDouble() * i * hist[i] }
        m /= n; val sd = sqrt(max(0.0, m2 / n - m * m))
        val va = max(0.0, a2 / n - a / n * (a / n)); val vb = max(0.0, b2 / n - b / n * (b / n))
        val chroma = sqrt(va + vb) + 0.3 * sqrt(a / n * (a / n) + b / n * (b / n))
        // Colores vivos suman, pero pasados de saturación restan
        val color = min(1.0, chroma / 50) - max(0.0, min(0.4, (chroma - 110) / 100))
        val contrast = 0.5 * min(1.0, (pct(0.97) - pct(0.03)) / 205.0) + 0.5 * min(1.0, sd / 62)
        // Sombras: que lo oscuro tenga detalle y no sea una mancha negra
        val black = upTo(7); val dark = upTo(60)
        val shadows = if (dark < 0.02) 0.75 else 0.5 * (1 - min(1.0, black / 0.12)) + 0.5 * (1 - black / dark)
        val burnt = 1 - upTo(250)
        val light = (1 - max(0.0, abs(m - 115) - 25) / 80).coerceIn(0.0, 1.0) * (1 - min(0.7, 5 * burnt))
        return Tech((100 * color).toFloat(), (100 * contrast).toFloat(), (100 * shadows).toFloat(), (100 * light).toFloat())
    }

    /** Nitidez comparable entre fotos distintas: sale de cuánto cambia la imagen al desenfocarla a propósito. */
    fun sharp(f: Features): Float = if (f.blur < 0) 25f else (100 * (0.72f - f.blur) / (0.72f - 0.34f)).coerceIn(0f, 100f)

    /**
     * Puntaje final, con un decimal. Mismo criterio que en Parecidas: luz (30 %), color (25 %), sombras (25 %) y contraste (20 %),
     * menos un descuento por falta de nitidez: 90 % resta 3, 80 % resta 7, 60 % resta 15, 40 % resta 27.
     * Es más suave que en Parecidas porque entre escenas distintas la nitidez se compara con menos precisión.
     */
    fun score(p: Photo): Float {
        val t = p.tech ?: return 0f; val f = p.feat ?: return 0f
        val base = 0.30f * t.light + 0.25f * t.color + 0.25f * t.shadows + 0.20f * t.contrast
        return (Math.round((base + 30 * ln(max(1f, sharp(f)) / 100)) * 10) / 10f).coerceAtLeast(0f)
    }

    /** Las que pueden entrar: medidas, sin las borrosas ni las muy chicas. */
    private fun eligible(photos: List<Photo>) = photos
        .filter { it.tech != null && it.feat?.ok == true && !Grouping.isBlurry(it.feat!!, 1) && min(it.width, it.height) >= 700 }

    /** Criterios de desempate, en orden. */
    private val TIES: List<Pair<String, (Photo) -> Float>> = listOf(
        "más nítida" to { p -> Math.round(sharp(p.feat!!)).toFloat() },
        "mejor luz" to { p -> Math.round(p.tech!!.light).toFloat() },
        "mejores sombras" to { p -> Math.round(p.tech!!.shadows).toFloat() },
        "mejor contraste" to { p -> Math.round(p.tech!!.contrast).toFloat() },
        "mejor color" to { p -> Math.round(p.tech!!.color).toFloat() },
        "más resolución" to { p -> p.pixels.toFloat() })

    private val ORDER: Comparator<Photo> = TIES.fold(compareByDescending<Photo> { score(it) }) { c, t -> c.thenByDescending { t.second(it) } }
        .thenByDescending { it.date }.thenByDescending { it.id }

    /** ¿Es la misma escena? Tomas seguidas parecidas, o casi la misma imagen en cualquier momento. */
    private fun sameScene(a: Photo, b: Photo): Boolean {
        if (a.unit == b.unit) return true
        val near = a.taken > 0 && b.taken > 0 && abs(a.taken - b.taken) < 30 * 60_000L
        return if (near) Grouping.similar(a.feat!!, b.feat!!, 2)
        else ImageMath.sameShape(a.feat!!, b.feat!!) && ImageMath.colorDiff(a.feat!!, b.feat!!) < 20 && ImageMath.shiftedCorrelation(a.feat!!, b.feat!!, 2) > 0.95f
    }

    fun top(photos: List<Photo>, count: Int): List<Ranked> {
        val picked = ArrayList<Photo>()
        for (p in eligible(photos).sortedWith(ORDER)) {
            if (picked.size == count) break
            // De cada escena entra solo la mejor
            if (picked.none { sameScene(it, p) }) picked.add(p)
        }
        return picked.mapIndexed { i, p ->
            val next = picked.getOrNull(i + 1)
            val why = if (next == null || score(next) != score(p)) "" else
                "Empata con la ${i + 2}.ª; queda antes por " + (TIES.firstOrNull { it.second(p) != it.second(next) }?.first ?: "ser más nueva")
            Ranked(p, i + 1, why)
        }
    }
}
