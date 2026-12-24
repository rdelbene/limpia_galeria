package com.rdelbene.limpiagaleria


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

    /** Nitidez comparable entre las fotos de un grupo. Si en todas hay las mismas caras, cuenta también que estén nítidas ellas. */
    private fun sharp(p: Photo, fine: Boolean, faces: Boolean): Float = when {
        !fine -> p.feat?.let { it.detail * 10_000 / (it.std * it.std + 25) } ?: 0f
        faces -> kotlin.math.sqrt(p.fine * p.faceDetail)
        else -> p.fine
    }

    /** Nitidez de cada foto respecto de la más nítida del grupo, de 0 a 100. */
    fun sharpness(photos: List<Photo>): Map<Long, Int> = exact(photos).mapValues { kotlin.math.round(it.value).toInt() }

    private fun exact(photos: List<Photo>): Map<Long, Double> {
        val fine = photos.all { it.fine >= 0 }
        val faces = photos.map { it.faces }.distinct().let { it.size == 1 && it[0] > 0 } && photos.any { it.faceDetail > 0 }
        val top = photos.maxOf { sharp(it, fine, faces) }
        if (top <= 0f) return emptyMap()
        return photos.associate { it.id to 100 * kotlin.math.sqrt(sharp(it, fine, faces).toDouble() / top) }
    }

    /** Por debajo de esta nitidez una foto va siempre después de las que la superan. */
    private const val MIN_SHARP = 60

    /**
     * Puntaje de cada foto: luz y color, menos un descuento por falta de nitidez que crece rápido
     * (90 % resta 11, 80 % resta 22, 60 % resta 51). Comparado con ordenar por nitidez en escalones y después por luz,
     * en 5200 grupos simulados de 2 a 6 fotos acertó 95 % contra 90 %.
     */
    fun scores(photos: List<Photo>): Map<Long, Int> {
        val pct = exact(photos)
        return photos.associate { it.id to kotlin.math.round(points(it, pct)).toInt().coerceAtLeast(0) }
    }

    private fun points(p: Photo, pct: Map<Long, Double>) =
        p.look + 100 * kotlin.math.ln((pct[p.id] ?: 100.0).coerceAtLeast(1.0) / 100)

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
        val pct = exact(units.flatten())
        // Si todo empata: resolución, y el nombre sin "(1)". Una favorita queda protegida igual, pero no cambia el orden.
        val order = units.sortedWith(compareByDescending<List<Photo>> { u -> u.any { (pct[it.id] ?: 100.0) >= MIN_SHARP } }
            .thenByDescending { u -> u.maxOf { points(it, pct) } }
            .thenByDescending { u -> u.maxOf { it.pixels } }
            .thenBy { Photo.nameRank(it[0].name) })
        val best = order[0]; val rest = order.drop(1)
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
        photos.filter { !it.sha.isNullOrEmpty() }.groupBy { it.sha }.values.filter { it.size >= 2 }.map { g ->
            val s = g.sortedWith(compareBy({ keepOrder(it) }, { Photo.nameRank(it.name) }, { it.taken }, { it.id }))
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

    private const val SAME_LENGTH = 500L

    /** Videos que duran casi lo mismo que otro: los únicos que vale la pena comparar. */
    fun sameLength(videos: List<Photo>): List<Photo> {
        val s = videos.filter { it.duration >= 2000 }.sortedBy { it.duration }
        return s.filterIndexed { i, v ->
            (i > 0 && v.duration - s[i - 1].duration <= SAME_LENGTH) || (i < s.size - 1 && s[i + 1].duration - v.duration <= SAME_LENGTH)
        }
    }

    /** El mismo video en otra calidad (reenviado o comprimido). Es una sospecha: no se preselecciona. */
    fun videoCopies(videos: List<Photo>, skip: Set<Long>): List<Group> {
        val groups = ArrayList<ArrayList<Photo>>()
        val byQuality = sameLength(videos.filter { it.id !in skip }).filter { it.feat?.ok == true && it.feat!!.std >= 6 }
            .sortedWith(compareByDescending<Photo> { it.pixels }.thenByDescending { it.size })
        for (v in byQuality) {
            val home = groups.firstOrNull { g ->
                val h = g[0]
                kotlin.math.abs(h.duration - v.duration) <= SAME_LENGTH && ImageMath.sameShape(h.feat!!, v.feat!!) &&
                    ImageMath.colorDiff(h.feat!!, v.feat!!) <= 20 && ImageMath.correlation(h.feat!!, v.feat!!) >= 0.96f
            }
            if (home != null) home.add(v) else groups.add(arrayListOf(v))
        }
        return groups.filter { it.size > 1 }.map { g -> Group(g, g[0], g.drop(1).filter { !it.favorite }.map { it.id }.toSet()) }
    }

    /** De cada "foto" + "foto(1)" en que se borrarían todas, la que convendría dejar. */
    fun lastOfName(g: Group, selected: Set<Long>): List<Photo> =
        g.photos.groupBy { "${it.bucketId}/" + Photo.baseName(it.name) }.values
            .filter { l -> l.distinctBy { it.unit }.size > 1 && l.all { it.id in selected } }
            .map { l -> l.sortedBy { Photo.nameRank(it.name) }.first() }

    /** Límite de la medida de borrosidad: 0 solo las muy borrosas, 1 normal, 2 más exigente. */
    val BLUR_LIMIT = floatArrayOf(0.80f, 0.72f, 0.64f)

    fun isBlurry(f: Features, level: Int) =
        f.ok && (f.blur >= BLUR_LIMIT[level] || (f.std < 5 && f.mean < 14)) // o casi negra (lente tapada)
}
