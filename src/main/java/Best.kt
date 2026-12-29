package com.rdelbene.limpiagaleria

import kotlin.math.abs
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

    /** Reduce a 224x224 promediando, como espera el modelo. */
    fun square(px: IntArray, w: Int, h: Int): IntArray {
        val n = Nima.SIDE
        return IntArray(n * n) { i ->
            val x0 = i % n * w / n; val x1 = max(x0 + 1, (i % n + 1) * w / n); val y0 = i / n * h / n; val y1 = max(y0 + 1, (i / n + 1) * h / n)
            var r = 0; var g = 0; var b = 0; val k = (x1 - x0) * (y1 - y0)
            for (y in y0 until y1) for (x in x0 until x1) { val c = px[y * w + x]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
            (255 shl 24) or (r / k shl 16) or (g / k shl 8) or (b / k)
        }
    }

    /** Nitidez comparable entre fotos distintas: sale de cuánto cambia la imagen al desenfocarla a propósito. */
    fun sharp(f: Features): Float = if (f.blur < 0) 25f else (100 * (0.72f - f.blur) / (0.72f - 0.34f)).coerceIn(0f, 100f)

    /** Puntaje del modelo (en la práctica va de 3,5 a 6,5) llevado a 0 a 100. */
    fun beauty(p: Photo): Float = if (p.aes < 0) 0f else ((p.aes - 3.5f) / 3f * 100).coerceIn(0f, 100f)

    /** Parte técnica: nitidez 25 %, luz, color y sombras 20 % cada una, contraste 15 %. */
    fun technical(p: Photo): Float {
        val t = p.tech ?: return 0f
        return 0.25f * sharp(p.feat ?: return 0f) + 0.20f * t.light + 0.20f * t.color + 0.15f * t.contrast + 0.20f * t.shadows
    }

    /** Puntaje final con un decimal: mitad técnica y mitad belleza. */
    fun score(p: Photo): Float = Math.round((technical(p) + beauty(p)) * 5) / 10f

    /** Las que pueden entrar: con buena técnica, sin las borrosas. La belleza tarda más en medirse, y solo se mide en estas. */
    fun candidates(photos: List<Photo>, count: Int): List<Photo> = photos
        .filter { it.tech != null && it.feat?.ok == true && !Grouping.isBlurry(it.feat!!, 1) && min(it.width, it.height) >= 700 }
        .sortedByDescending { technical(it) }.take(max(400, count * 8))

    /** Criterios de desempate, en orden. */
    private val TIES: List<Pair<String, (Photo) -> Float>> = listOf(
        "más nítida" to { p -> Math.round(sharp(p.feat!!)).toFloat() },
        "más bella" to { p -> Math.round(beauty(p)).toFloat() },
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
        for (p in candidates(photos, count).filter { it.aes >= 0 }.sortedWith(ORDER)) {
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
