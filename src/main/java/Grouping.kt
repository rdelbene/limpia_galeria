package com.rdelbene.limpiagaleria

import kotlin.math.ln
import kotlin.math.max

/** Decide qué fotos van juntas y cuál conviene conservar. */
object Grouping {

    private val SIMILAR = floatArrayOf(0.94f, 0.83f, 0.76f)

    /** Sensibilidad: 0 estricta, 1 normal, 2 amplia. */
    fun similar(a: Features, b: Features, level: Int): Boolean {
        if (!a.ok || !b.ok || !ImageMath.sameShape(a, b)) return false
        if (ImageMath.colorDiff(a, b) > intArrayOf(18, 28, 40)[level]) return false
        if (a.std < 6 && b.std < 6) return ImageMath.colorDiff(a, b) < 6
        return ImageMath.shiftedCorrelation(a, b) >= SIMILAR[level]
    }

    /** Puntaje para elegir la mejor del grupo. */
    fun score(p: Photo, maxFaces: Int): Double {
        val f = p.feat ?: return -99.0
        var s = ln(1.0 + f.detail)
        if (maxFaces > 0) {
            // Con gente, lo que importa es que se vean las caras y que estén nítidas
            s = 0.4 * s + 0.6 * ln(1.0 + p.faceDetail) - 0.5 * (maxFaces - max(0, p.faces))
        }
        s -= 2.5 * f.clip
        s += 0.15 * ln(max(1L, p.pixels).toDouble())
        return s
    }

    /** Parecidas: misma carpeta, sacadas con poca diferencia de tiempo. */
    fun similarGroups(photos: List<Photo>, windowMs: Long, level: Int): List<Group> {
        val out = ArrayList<List<List<Photo>>>()
        for ((_, inBucket) in photos.filter { it.feat?.ok == true && it.taken > 0 }.groupBy { it.bucketId }) {
            val units = inBucket.groupBy { it.unit }.values
                .map { u -> u.sortedByDescending { it.pixels } }.sortedBy { u -> u.minOf { it.taken } }
            val open = ArrayList<ArrayList<List<Photo>>>()
            for (u in units) {
                val t = u.minOf { it.taken }; val f = u[0].feat!!
                val closed = open.filter { g -> t - g.last().minOf { it.taken } > windowMs }
                out.addAll(closed); open.removeAll(closed.toSet())
                val home = open.lastOrNull { g ->
                    g.takeLast(3).any { similar(it[0].feat!!, f, level) } &&
                        // contra la primera también, para que una caminata no termine toda en un grupo
                        similar(g[0][0].feat!!, f, minOf(2, level + 1))
                }
                if (home != null) home.add(u) else open.add(arrayListOf(u))
            }
            out.addAll(open)
        }
        return out.filter { it.size >= 2 }.map { rank(it) }.sortedByDescending { g -> g.photos.maxOf { it.taken } }
    }

    fun rank(units: List<List<Photo>>): Group {
        val maxFaces = units.maxOf { u -> u.maxOf { it.faces } }
        val best = units.maxWithOrNull(compareBy<List<Photo>>({ u -> u.any { it.favorite } }, { u -> u.maxOf { score(it, maxFaces) } }))!!
        val rest = units.filter { it !== best }
        return Group(best + rest.flatten(), best[0],
            rest.flatten().filter { !it.favorite }.map { it.id }.toSet())
    }

    private fun keepOrder(p: Photo): Int = when {
        p.favorite -> 0
        p.path.startsWith("DCIM", true) -> 1
        p.kind != Kind.WHATSAPP -> 2
        else -> 3
    }

    /** Copias idénticas byte a byte, en cualquier carpeta. */
    fun exactGroups(photos: List<Photo>): List<Group> =
        photos.filter { it.sha != null }.groupBy { it.sha }.values.filter { it.size >= 2 }.map { g ->
            val s = g.sortedWith(compareBy({ keepOrder(it) }, { it.taken }, { it.id }))
            Group(s, s[0], s.drop(1).filter { !it.favorite }.map { it.id }.toSet(), true)
        }

    /** Misma imagen recomprimida por WhatsApp. Es una sospecha: no se preselecciona. */
    fun whatsappCopies(photos: List<Photo>, skip: Set<Long>): List<Group> {
        val usable = photos.filter { it.id !in skip && it.feat?.ok == true && it.feat!!.std >= 10 }
        val heads = ArrayList(usable.filter { it.kind != Kind.WHATSAPP })
        var hh = LongArray(heads.size + 16); var hv = LongArray(heads.size + 16)
        heads.forEachIndexed { i, p -> hh[i] = p.feat!!.hashH; hv[i] = p.feat!!.hashV }
        val groups = LinkedHashMap<Long, ArrayList<Photo>>()
        for (p in usable.filter { it.kind == Kind.WHATSAPP }.sortedByDescending { it.pixels }) {
            val f = p.feat!!
            var best = -1; var bestC = 0.99f
            for (i in heads.indices) {
                if (java.lang.Long.bitCount(hh[i] xor f.hashH) + java.lang.Long.bitCount(hv[i] xor f.hashV) > 8) continue
                val o = heads[i].feat!!
                if (!ImageMath.sameShape(o, f, 0.015f) || ImageMath.colorDiff(o, f) > 8) continue
                val c = ImageMath.correlation(o, f)
                if (c > bestC) { bestC = c; best = i }
            }
            if (best >= 0) groups.getOrPut(heads[best].id) { arrayListOf(heads[best]) }.add(p)
            else {
                val n = heads.size
                if (n == hh.size) { hh = hh.copyOf(n * 2); hv = hv.copyOf(n * 2) }
                hh[n] = f.hashH; hv[n] = f.hashV; heads.add(p)
            }
        }
        return groups.values.map { g -> Group(g, g[0], g.drop(1).filter { !it.favorite }.map { it.id }.toSet()) }
    }

    /** Límite de la medida de borrosidad: 0 solo las muy borrosas, 1 normal, 2 más exigente. */
    val BLUR_LIMIT = floatArrayOf(0.80f, 0.72f, 0.64f)

    fun isBlurry(f: Features, level: Int) =
        f.ok && (f.blur >= BLUR_LIMIT[level] || (f.std < 5 && f.mean < 14)) // o casi negra (lente tapada)
}
