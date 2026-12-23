package com.rdelbene.limpiagaleria

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Mediciones sobre una versión reducida de la foto (lado mayor de unos 1024 px). */
object ImageMath {
    const val SIG = 24
    private const val TILES = 8
    private const val R = 4 // radio del desenfoque de prueba
    private const val MIN = 12 // escalones más chicos que esto (en octavos) son redondeo o grano, no bordes

    fun gray(px: IntArray): IntArray = IntArray(px.size) {
        val c = px[it]
        ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
    }

    fun analyze(px: IntArray, w: Int, h: Int, fullW: Int = w, fullH: Int = h): Features {
        val g = gray(px)
        var r = 0L; var gr = 0L; var b = 0L; var clipped = 0
        for (i in px.indices) {
            val c = px[i]
            r += c shr 16 and 255; gr += c shr 8 and 255; b += c and 255
            if (g[i] <= 3 || g[i] >= 252) clipped++
        }
        val n = px.size
        val sig = box(g, w, h, SIG, SIG)
        val m = sig.average()
        val std = sqrt(sig.sumOf { (it - m) * (it - m) } / sig.size).toFloat()
        val (blur, detail) = sharpness(g, w, h)
        return Features(
            true, dhash(box(g, w, h, 9, 8), true), dhash(box(g, w, h, 8, 9), false),
            ByteArray(sig.size) { sig[it].toInt().toByte() },
            (r / n).toInt(), (gr / n).toInt(), (b / n).toInt(), std, blur, detail,
            clipped.toFloat() / n, fullW, fullH
        )
    }

    /** Suavizado 3x3 leve contra el grano; devuelve los valores multiplicados por 8 para no perder precisión. */
    private fun smooth(g: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(g.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) { out[i] = g[i] * 8; continue }
            out[i] = (4 * g[i] + 2 * (g[i - 1] + g[i + 1] + g[i - w] + g[i + w]) +
                g[i - w - 1] + g[i - w + 1] + g[i + w - 1] + g[i + w + 1]) / 2
        }
        return out
    }

    /** Achica promediando bloques. */
    fun box(g: IntArray, w: Int, h: Int, ow: Int, oh: Int): DoubleArray {
        val out = DoubleArray(ow * oh)
        for (y in 0 until oh) {
            val y0 = min(h - 1, y * h / oh); val y1 = max(y0 + 1, (y + 1) * h / oh)
            for (x in 0 until ow) {
                val x0 = min(w - 1, x * w / ow); val x1 = max(x0 + 1, (x + 1) * w / ow)
                var s = 0L
                for (yy in y0 until y1) for (xx in x0 until x1) s += g[yy * w + xx]
                out[y * ow + x] = s.toDouble() / ((y1 - y0) * (x1 - x0))
            }
        }
        return out
    }

    private fun dhash(v: DoubleArray, horizontal: Boolean): Long {
        var bits = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            val one = if (horizontal) v[y * 9 + x + 1] > v[y * 9 + x] else v[(y + 1) * 8 + x] > v[y * 8 + x]
            bits = bits shl 1 or (if (one) 1L else 0L)
        }
        return bits
    }

    /**
     * Nitidez por zonas (8x8). En cada zona se compara cuánto cambia la imagen al desenfocarla a propósito:
     * si casi no cambia, ya estaba borrosa. Se mira el 15 % de zonas más nítidas, así un retrato con
     * el fondo desenfocado no cuenta como borroso.
     */
    fun sharpness(raw: IntArray, w: Int, h: Int): Pair<Float, Float> {
        if (w < 80 || h < 80) return -1f to 0f
        val g = smooth(raw, w, h)
        val tw = w / TILES; val th = h / TILES
        val blurs = ArrayList<Float>(); val details = ArrayList<Float>()
        val bh = IntArray(w * h); val bv = IntArray(w * h)
        val k = 2 * R + 1
        for (y in 0 until h) {
            var s = 0; val o = y * w
            for (x in 0 until k) s += g[o + x]
            for (x in R until w - R) {
                bh[o + x] = s
                if (x + R + 1 < w) s += g[o + x + R + 1] - g[o + x - R]
            }
        }
        val cs = IntArray(w)
        for (y in 0 until k) for (x in 0 until w) cs[x] += g[y * w + x]
        for (y in R until h - R) {
            for (x in 0 until w) bv[y * w + x] = cs[x]
            if (y + R + 1 < h) for (x in 0 until w) cs[x] += g[(y + R + 1) * w + x] - g[(y - R) * w + x]
        }
        for (ty in 0 until TILES) for (tx in 0 until TILES) {
            val x0 = max(R + 1, tx * tw); val x1 = min(w - R - 1, (tx + 1) * tw)
            val y0 = max(R + 1, ty * th); val y1 = min(h - R - 1, (ty + 1) * th)
            var dH = 0L; var vH = 0L; var dV = 0L; var vV = 0L; var lap = 0.0; var s = 0L; var s2 = 0L; var n = 0
            for (y in y0 until y1) for (x in x0 until x1) {
                val i = y * w + x; val c = g[i]
                val a = abs(c - g[i - 1]) * k; val ab = abs(bh[i] - bh[i - 1])
                if (a > MIN * k) { dH += a; if (a > ab) vH += a - ab }
                val e = abs(c - g[i - w]) * k; val eb = abs(bv[i] - bv[i - w])
                if (e > MIN * k) { dV += e; if (e > eb) vV += e - eb }
                val l = 4 * raw[i] - raw[i - 1] - raw[i + 1] - raw[i - w] - raw[i + w]
                lap += (l * l).toDouble(); s += c; s2 += c.toLong() * c; n++
            }
            if (n == 0) continue
            details.add((lap / n).toFloat())
            val mean = s.toDouble() / n
            val sd = sqrt(max(0.0, s2.toDouble() / n - mean * mean))
            // Una zona lisa (cielo, pared) no dice nada sobre el foco
            if (sd < 9 * 8) continue
            // Hay contraste pero ningún borde marcado: borrosa del todo
            val few = n * 8L * k / 4
            blurs.add(max(if (dH < few) 1f else 1f - vH.toFloat() / dH, if (dV < few) 1f else 1f - vV.toFloat() / dV))
        }
        details.sortDescending()
        val top = max(1, details.size / 4)
        val detail = details.take(top).average().toFloat()
        if (blurs.size < 5) return -1f to detail
        blurs.sort()
        return blurs[(blurs.size * 0.15f).toInt()] to detail
    }

    /**
     * Nitidez para comparar tomas de la misma escena, sobre una versión de 2048 px.
     * Se divide por el contraste general: una foto más oscura o más apagada no es menos nítida.
     * El grano también parece detalle: se suaviza un poco y se resta lo que hay en las zonas más lisas.
     */
    fun fineDetail(raw: IntArray, w: Int, h: Int): Float {
        if (w < 80 || h < 80) return 0f
        val g = smooth(raw, w, h); val n = 12
        val e = ArrayList<Float>(n * n)
        for (ty in 0 until n) for (tx in 0 until n) {
            var s = 0.0; var c = 0
            for (y in max(2, ty * h / n) until min(h - 2, (ty + 1) * h / n)) for (x in max(2, tx * w / n) until min(w - 2, (tx + 1) * w / n)) {
                val i = y * w + x
                val v = (4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]) / 8.0
                s += v * v; c++
            }
            if (c > 0) e.add((s / c).toFloat())
        }
        e.sort()
        val noise = e.take(e.size / 10 + 1).average()
        val top = e.takeLast(e.size / 4).average()
        return (max(0.0, top - 1.5 * noise) * SCALE / contrast(raw)).toFloat() // algo más que el piso: entre dos igual de nítidas, gana la de menos grano
    }

    /**
     * Luz y color, de 0 a 100: exposición ni oscura ni pasada, contraste, colores vivos y sin zonas quemadas o tapadas.
     * Sirve para comparar tomas de la misma escena; no sabe de gestos, poses ni composición.
     */
    fun look(px: IntArray): Float {
        var s = 0.0; var s2 = 0.0; var a = 0.0; var a2 = 0.0; var b = 0.0; var b2 = 0.0; var clip = 0; var n = 0
        for (i in px.indices step 3) {
            val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val bl = c and 255
            val y = (r * 77 + g * 150 + bl * 29) / 256.0
            val rg = (r - g).toDouble(); val yb = (r + g) / 2.0 - bl
            s += y; s2 += y * y; a += rg; a2 += rg * rg; b += yb; b2 += yb * yb
            if (y <= 4 || y >= 251) clip++
            n++
        }
        if (n == 0) return 0f
        val m = s / n; val sd = sqrt(max(0.0, s2 / n - m * m))
        val va = max(0.0, a2 / n - a / n * (a / n)); val vb = max(0.0, b2 / n - b / n * (b / n))
        val color = sqrt(va + vb) + 0.3 * sqrt(a / n * (a / n) + b / n * (b / n))
        val light = (1 - (abs(m - 118) - 20) / 80).coerceIn(0.0, 1.0)
        val q = 0.45 * light + 0.3 * min(1.0, sd / 62) + 0.25 * min(1.0, color / 60)
        return (100 * q * (1 - min(0.5, 2.5 * clip / n))).toFloat()
    }

    private const val SCALE = 10_000.0

    /** Varianza del brillo; el piso evita dividir por casi nada en una foto lisa. */
    fun contrast(g: IntArray): Double {
        var s = 0L; var s2 = 0L
        for (v in g) { s += v; s2 += (v * v).toLong() }
        val m = s.toDouble() / g.size
        return s2.toDouble() / g.size - m * m + 25
    }

    /** Detalle fino dentro de un rectángulo (para las caras). */
    fun detailIn(g: IntArray, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): Float {
        var s = 0.0; var n = 0
        for (y in max(1, t) until min(h - 1, b)) for (x in max(1, l) until min(w - 1, r)) {
            val i = y * w + x
            val v = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]
            s += (v * v).toDouble(); n++
        }
        return if (n == 0) 0f else (s / n * SCALE / contrast(g)).toFloat()
    }

    fun hamming(a: Features, b: Features) =
        java.lang.Long.bitCount(a.hashH xor b.hashH) + java.lang.Long.bitCount(a.hashV xor b.hashV)

    /** Correlación entre miniaturas: 1 = misma imagen, sin importar un cambio parejo de brillo. */
    fun correlation(a: Features, b: Features): Float {
        val n = a.sig.size
        if (n == 0 || n != b.sig.size) return 0f
        var sa = 0L; var sb = 0L; var aa = 0L; var bb = 0L; var ab = 0L
        for (i in 0 until n) {
            val x = a.sig[i].toInt() and 255; val y = b.sig[i].toInt() and 255
            sa += x; sb += y; aa += x * x; bb += y * y; ab += x * y
        }
        val va = n * aa - sa * sa; val vb = n * bb - sb * sb
        if (va <= 0 || vb <= 0) return if (va == vb) 1f else 0f
        return ((n * ab - sa * sb) / sqrt(va.toDouble() * vb)).toFloat()
    }

    /** La mejor correlación probando pequeños corrimientos: el celular siempre se mueve algo entre dos tomas. */
    fun shiftedCorrelation(a: Features, b: Features, maxShift: Int = 3): Float {
        if (a.sig.size != SIG * SIG || b.sig.size != SIG * SIG) return 0f
        var best = -1f
        for (dy in -maxShift..maxShift) for (dx in -maxShift..maxShift) {
            var n = 0; var sa = 0L; var sb = 0L; var aa = 0L; var bb = 0L; var ab = 0L
            for (y in max(0, -dy) until min(SIG, SIG - dy)) for (x in max(0, -dx) until min(SIG, SIG - dx)) {
                val p = a.sig[y * SIG + x].toInt() and 255
                val q = b.sig[(y + dy) * SIG + x + dx].toInt() and 255
                n++; sa += p; sb += q; aa += p * p; bb += q * q; ab += p * q
            }
            val va = n * aa - sa * sa; val vb = n * bb - sb * sb
            if (va > 0 && vb > 0) best = max(best, ((n * ab - sa * sb) / sqrt(va.toDouble() * vb)).toFloat())
        }
        return best
    }

    fun colorDiff(a: Features, b: Features) = max(abs(a.r - b.r), max(abs(a.g - b.g), abs(a.b - b.b)))

    fun sameShape(a: Features, b: Features, tol: Float = 0.03f): Boolean {
        if (a.w == 0 || b.w == 0) return true
        val x = a.w.toFloat() / a.h; val y = b.w.toFloat() / b.h
        return abs(x - y) / max(x, y) <= tol
    }
}
