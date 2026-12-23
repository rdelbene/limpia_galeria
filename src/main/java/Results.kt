package com.rdelbene.limpiagaleria

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

enum class Cat(val key: String, val title: String) {
    SIMILAR("sim", "Parecidas"), COPIES("dup", "Copias"), BLURRY("blur", "Borrosas"),
    VIDEOS("vid", "Videos pesados"), VIDEO_COPIES("vdup", "Videos repetidos"), QUICK("quick", "Modo rápido"),
    SHOTS("shot", "Capturas viejas"), WHATSAPP("wa", "WhatsApp viejas")
}

/** Lo encontrado en cada categoría. Se rehace en un momento a partir de lo ya medido. */
class Results(
    val total: Int, val pending: Int,
    val groups: Map<Cat, List<Group>>, val lists: Map<Cat, List<Photo>>
) {
    fun without(ids: Set<Long>) = Results(total - ids.size, pending,
        groups.mapValues { (c, gs) -> gs.mapNotNull { g -> shrink(c, g, ids) } },
        lists.mapValues { (_, l) -> l.filter { it.id !in ids } })

    /** Saca de una lista lo que se eligió conservar. */
    fun hide(cat: Cat, ids: Set<Long>) = Results(total, pending, groups, lists.mapValues { (c, l) -> if (c == cat) l.filter { it.id !in ids } else l })

    private fun shrink(c: Cat, g: Group, ids: Set<Long>): Group? {
        if (g.photos.none { it.id in ids }) return g
        val left = g.photos.filter { it.id !in ids }
        if (c == Cat.SIMILAR) {
            val units = left.groupBy { it.unit }.values.toList()
            return if (units.size < 2) null else Grouping.rank(units)
        }
        return if (left.size < 2) null else Group(left, left[0], left.drop(1).filter { !it.favorite }.map { it.id }.toSet(), g.exact)
    }

    /** Cantidad y bytes de lo que se sugiere borrar (o de todo, en las listas simples). */
    fun summary(c: Cat): Pair<Int, Long> {
        groups[c]?.let { gs ->
            val s = gs.flatMap { g -> g.photos.filter { it.id in g.suggested } }
            return s.size to s.sumOf { it.size }
        }
        val l = lists[c].orEmpty()
        return l.size to l.sumOf { it.size }
    }

    companion object {
        @Volatile var current: Results? = null
        private val exec = Executors.newSingleThreadExecutor()
        private val ui = Handler(Looper.getMainLooper())

        fun load(ctx: Context, done: (Results?) -> Unit) {
            val app = ctx.applicationContext
            exec.execute {
                val r = try { compute(app) } catch (e: Exception) { android.util.Log.e("LimpiaGaleria", "resultados", e); null }
                if (r != null) current = r
                ui.post { done(r) }
            }
        }

        fun library(ctx: Context): List<Photo> {
            val ex = Prefs(ctx).excluded
            return Gallery.photos(ctx).filter { it.path !in ex }.also { Store.get(ctx).fill(it) }
        }

        fun videos(ctx: Context): List<Photo> {
            val ex = Prefs(ctx).excluded
            return Gallery.videos(ctx).filter { it.path !in ex }.also { Store.get(ctx).fill(it) }
        }

        fun sameSize(l: List<Photo>) = l.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten()

        fun similar(ctx: Context, all: List<Photo>): List<Group> {
            val p = Prefs(ctx); val ign = Store.get(ctx).ignored(Cat.SIMILAR.key)
            return Grouping.similarGroups(all.filter { it.kind == Kind.NORMAL && it.id !in ign }, p.windowMin * 60_000L, p.similarLevel)
        }

        private fun compute(ctx: Context): Results {
            val p = Prefs(ctx); val st = Store.get(ctx); val all = library(ctx)
            val now = System.currentTimeMillis()
            fun age(x: Photo) = now - (if (x.taken > 0) x.taken else x.modified * 1000)
            fun old(kind: Kind, days: Int, cat: Cat): List<Photo> {
                val ign = st.ignored(cat.key)
                return all.filter { it.kind == kind && !it.favorite && it.id !in ign && age(it) > days * 86_400_000L }.sortedByDescending { it.size }
            }
            val ignDup = st.ignored(Cat.COPIES.key); val forDup = all.filter { it.id !in ignDup }
            val exact = Grouping.exactGroups(forDup)
            val wa = Grouping.whatsappCopies(forDup, exact.flatMap { it.suggested }.toSet())
            val ignBlur = st.ignored(Cat.BLURRY.key)
            val blurry = all.filter { it.kind == Kind.NORMAL && !it.favorite && it.path.startsWith("DCIM", true) && it.id !in ignBlur &&
                it.feat?.let { f -> Grouping.isBlurry(f, p.blurLevel) } == true }.sortedByDescending { it.feat!!.blur }
            val sim = similar(ctx, all)
            val vids = videos(ctx)
            val ignV = st.ignored(Cat.VIDEOS.key); val ignVd = st.ignored(Cat.VIDEO_COPIES.key); val ignQ = st.ignored(Cat.QUICK.key)
            val heavy = vids.filter { !it.favorite && it.id !in ignV && it.size >= p.videoMb * 1048576L }.sortedByDescending { it.size }
            val forVd = vids.filter { it.id !in ignVd }
            val vExact = Grouping.exactGroups(forVd)
            val vCopies = Grouping.videoCopies(forVd, vExact.flatMap { it.suggested }.toSet())
            val vPending = Grouping.sameLength(vids).filter { it.frameMissing }.map { it.id }.toSet() + sameSize(vids).filter { it.sha == null }.map { it.id }
            val quick = all.filter { !it.favorite && it.id !in ignQ }.sortedByDescending { if (it.taken > 0) it.taken else it.modified * 1000 }
            return Results(all.size, vPending.size + all.count { it.feat == null } + sim.sumOf { g -> g.photos.count { it.fine < 0 } },
                mapOf(Cat.SIMILAR to sim, Cat.COPIES to exact + wa, Cat.VIDEO_COPIES to vExact + vCopies),
                mapOf(Cat.VIDEOS to heavy, Cat.QUICK to quick, Cat.BLURRY to blurry, Cat.SHOTS to old(Kind.SCREENSHOT, p.shotDays, Cat.SHOTS), Cat.WHATSAPP to old(Kind.WHATSAPP, p.waDays, Cat.WHATSAPP)))
        }
    }
}
