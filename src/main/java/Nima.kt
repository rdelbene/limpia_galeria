package com.rdelbene.limpiagaleria

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Belleza de una foto según un modelo entrenado con puntajes que puso gente (NIMA sobre MobileNet, de idealo,
 * licencia Apache 2.0; ver assets/NIMA-LICENSE.txt). Está escrito a mano para no sumar librerías:
 * corre en el celular y no usa internet.
 */
class Nima(input: InputStream) {
    /** Pesos por canal de salida, ya combinados con la normalización de cada capa. */
    private class Layer(val out: Int, val per: Int, val w: FloatArray, val bias: FloatArray)

    private val layers: List<Layer>

    init {
        val b = ByteBuffer.wrap(input.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(8); b.get(magic)
        require(String(magic, 0, 5, Charsets.US_ASCII) == "NIMA2") { "modelo inválido" }
        layers = (0 until 28).map {
            val n = b.int; val per = b.int
            val scale = FloatArray(n) { b.float }; val bias = FloatArray(n) { b.float }
            Layer(n, per, FloatArray(n * per) { i -> b.short * scale[i / per] }, bias)
        }
    }

    /** [px]: imagen de 224x224 en ARGB. Devuelve el puntaje medio, de 1 a 10. */
    fun score(px: IntArray): Float {
        val s = SIDE; val n0 = s * s
        require(px.size == n0)
        var x = FloatArray(3 * n0)
        for (i in 0 until n0) {
            val c = px[i]
            x[i] = (c shr 16 and 255) / 127.5f - 1f; x[n0 + i] = (c shr 8 and 255) / 127.5f - 1f; x[2 * n0 + i] = (c and 255) / 127.5f - 1f
        }
        x = first(x, s, layers[0]); var side = s / 2
        for (k in 0 until 13) {
            val stride = STRIDES[k]
            x = depthwise(x, side, stride, layers[1 + 2 * k]); side /= stride
            x = pointwise(x, side * side, layers[2 + 2 * k])
        }
        val area = side * side; val d = layers[27]
        val avg = FloatArray(d.per) { c -> var t = 0f; for (i in 0 until area) t += x[c * area + i]; t / area }
        val z = DoubleArray(d.out) { o -> var t = d.bias[o].toDouble(); for (c in 0 until d.per) t += d.w[o * d.per + c] * avg[c]; t }
        val top = z.maxOf { it }; val e = DoubleArray(z.size) { Math.exp(z[it] - top) }; val sum = e.sum()
        return e.indices.sumOf { (it + 1) * e[it] / sum }.toFloat()
    }

    private fun clip(o: FloatArray, from: Int, to: Int, bias: Float) {
        for (i in from until to) { val v = o[i] + bias; o[i] = if (v < 0f) 0f else if (v > 6f) 6f else v }
    }

    /** Suma k * (la fila de entrada corrida) sobre una fila de salida, con un borde de ceros (así se entrenó el modelo). */
    private fun conv3(x: FloatArray, inAt: Int, s: Int, stride: Int, w: FloatArray, wAt: Int, wStep: Int, o: FloatArray, outAt: Int) {
        val os = s / stride
        for (ky in 0 until 3) for (kx in 0 until 3) {
            val k = w[wAt + (ky * 3 + kx) * wStep]
            for (y in 0 until os) {
                val sy = y * stride + ky - 1
                if (sy < 0 || sy >= s) continue
                val dx = kx - 1; val row = inAt + sy * s + dx; val to = outAt + y * os
                val a = if (dx < 0) 1 else 0
                var b = os; while (b > 0 && (b - 1) * stride + dx >= s) b--
                if (stride == 1) for (i in a until b) o[to + i] += k * x[row + i]
                else for (i in a until b) o[to + i] += k * x[row + 2 * i]
            }
        }
    }

    private fun first(x: FloatArray, s: Int, l: Layer): FloatArray {
        val area = s * s / 4; val o = FloatArray(l.out * area)
        for (c in 0 until l.out) {
            for (i in 0 until 3) conv3(x, i * s * s, s, 2, l.w, c * l.per + i, 3, o, c * area)
            clip(o, c * area, (c + 1) * area, l.bias[c])
        }
        return o
    }

    private fun depthwise(x: FloatArray, s: Int, stride: Int, l: Layer): FloatArray {
        val area = (s / stride) * (s / stride); val o = FloatArray(l.out * area)
        for (c in 0 until l.out) {
            conv3(x, c * s * s, s, stride, l.w, c * l.per, 1, o, c * area)
            clip(o, c * area, (c + 1) * area, l.bias[c])
        }
        return o
    }

    private fun pointwise(x: FloatArray, area: Int, l: Layer): FloatArray {
        val o = FloatArray(l.out * area); val w = l.w
        for (c in 0 until l.out) {
            val to = c * area; val at = c * l.per; var i = 0
            // De a cuatro canales: es donde se va casi todo el tiempo
            while (i < l.per) {
                val a = w[at + i]; val b = w[at + i + 1]; val d = w[at + i + 2]; val e = w[at + i + 3]
                val p = i * area; val q = p + area; val r = q + area; val t = r + area
                for (k in 0 until area) o[to + k] += a * x[p + k] + b * x[q + k] + d * x[r + k] + e * x[t + k]
                i += 4
            }
            clip(o, to, to + area, l.bias[c])
        }
        return o
    }

    companion object {
        const val SIDE = 224
        private val STRIDES = intArrayOf(1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 1, 2, 1)
    }
}
