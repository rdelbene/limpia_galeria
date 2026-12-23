package com.rdelbene.limpiagaleria

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media as M
import android.provider.MediaStore.Video.Media as V

/** Lectura de la galería y pedidos a la papelera de Android. */
object Gallery {
    fun uri(p: Photo): Uri = ContentUris.withAppendedId(if (p.video) V.EXTERNAL_CONTENT_URI else M.EXTERNAL_CONTENT_URI, p.id)

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Acceso a TODAS las fotos; el acceso a "algunas" no alcanza para comparar. */
    fun allowed(ctx: Context) = ctx.checkSelfPermission(permissions()[0]) == PackageManager.PERMISSION_GRANTED

    fun videosAllowed(ctx: Context) = Build.VERSION.SDK_INT < 33 && allowed(ctx) ||
        Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED

    fun photos(ctx: Context): List<Photo> = query(ctx, null, false)
    fun videos(ctx: Context): List<Photo> = if (videosAllowed(ctx)) query(ctx, null, true) else emptyList()

    enum class State { HERE, TRASHED, GONE }

    /** Dónde está de verdad un archivo: se pregunta a Android y además se intenta abrirlo. */
    fun state(ctx: Context, p: Photo): State {
        val args = Bundle(); args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        val trashed = ctx.contentResolver.query(uri(p), arrayOf(M.IS_TRASHED), args, null)?.use { c -> if (c.moveToFirst()) c.getInt(0) == 1 else null }
            ?: return State.GONE
        if (trashed) return State.TRASHED
        return try { ctx.contentResolver.openFileDescriptor(uri(p), "r")!!.close(); State.HERE } catch (e: Exception) { State.GONE }
    }

    fun trashed(ctx: Context): List<Pair<Photo, Long>> {
        val exp = HashMap<Long, Long>()
        val l = query(ctx, exp, false) + (if (videosAllowed(ctx)) query(ctx, exp, true) else emptyList())
        return l.map { it to (exp[it.id] ?: 0L) }.sortedByDescending { it.second }
    }

    private fun query(ctx: Context, expires: HashMap<Long, Long>?, video: Boolean): List<Photo> {
        // Los nombres de columna son los mismos para fotos y videos
        val cols = arrayOf(M._ID, M.DISPLAY_NAME, M.RELATIVE_PATH, M.BUCKET_ID, M.BUCKET_DISPLAY_NAME, M.SIZE, M.DATE_TAKEN,
            M.DATE_MODIFIED, M.WIDTH, M.HEIGHT, M.IS_FAVORITE, M.DATE_EXPIRES) +
            (if (video) arrayOf(V.DURATION) else emptyArray())
        val args = Bundle()
        if (expires != null) args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
        args.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(M._ID))
        val out = ArrayList<Photo>()
        ctx.contentResolver.query(if (video) V.EXTERNAL_CONTENT_URI else M.EXTERNAL_CONTENT_URI, cols, args, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: ""; val path = c.getString(2) ?: ""
                out.add(Photo(c.getLong(0), name, path, c.getLong(3), c.getString(4) ?: "(sin carpeta)", c.getLong(5),
                    c.getLong(6), c.getLong(7), c.getInt(8), c.getInt(9), c.getInt(10) == 1, Photo.kindOf(path, name), video, if (video) c.getLong(12) else 0L))
                expires?.put(c.getLong(0), c.getLong(11))
            }
        }
        return out
    }
}

/**
 * Manda fotos a la papelera, las restaura o las borra. Android muestra siempre su propia confirmación:
 * la app no puede borrar nada sin ese paso.
 */
class TrashFlow(private val act: Activity) {
    enum class Op { TRASH, RESTORE, DELETE }

    private var pending: List<List<Photo>> = emptyList()
    private var op = Op.TRASH
    private var done: ((Set<Long>) -> Unit)? = null
    private val ok = HashSet<Long>()

    fun start(items: Collection<Photo>, op: Op, done: (Set<Long>) -> Unit) {
        if (items.isEmpty() || pending.isNotEmpty()) return
        this.op = op; this.done = done; ok.clear()
        pending = items.toList().chunked(1000)
        next()
    }

    private fun next() {
        val chunk = pending.firstOrNull() ?: return finish()
        val uris = chunk.map { Gallery.uri(it) }
        try {
            val r = act.contentResolver
            val pi = when (op) {
                Op.TRASH -> MediaStore.createTrashRequest(r, uris, true)
                Op.RESTORE -> MediaStore.createTrashRequest(r, uris, false)
                Op.DELETE -> MediaStore.createDeleteRequest(r, uris)
            }
            act.startIntentSenderForResult(pi.intentSender, REQ, null, 0, 0, 0)
        } catch (e: Exception) {
            act.toast("Android rechazó el pedido: ${e.message}")
            finish()
        }
    }

    /** Hay que llamarla desde onActivityResult. */
    fun onResult(request: Int, result: Int) {
        if (request != REQ || pending.isEmpty()) return
        if (result != Activity.RESULT_OK) return finish()
        ok.addAll(pending.first().map { it.id }); pending = pending.drop(1)
        next()
    }

    private fun finish() {
        pending = emptyList()
        val d = done; done = null
        d?.invoke(ok.toSet())
    }

    companion object { const val REQ = 71 }
}
