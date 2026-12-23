package com.rdelbene.limpiagaleria

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object Images {
    private val ui = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<Long, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount / 1024
    }
    // Lo último pedido se carga primero: al deslizar rápido no se espera a lo que ya pasó
    private val queue = object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable) = super.offerFirst(e)
    }
    private val exec = ThreadPoolExecutor(3, 3, 5, TimeUnit.SECONDS, queue)

    fun thumb(v: ImageView, p: Photo) {
        val id = p.id
        v.tag = id
        cache.get(id)?.let { v.setImageBitmap(it); return }
        v.setImageDrawable(ColorDrawable(CARD))
        val r = v.context.applicationContext.contentResolver
        exec.execute {
            if (v.tag != id) return@execute
            val b = try { r.loadThumbnail(Gallery.uri(p), Size(384, 384), null) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            if (b != null) {
                cache.put(id, b)
                ui.post { if (v.tag == id) v.setImageBitmap(b) }
            }
        }
    }

    /** Para mirar: la foto, o un cuadro si es un video. */
    fun big(ctx: Context, p: Photo, maxSide: Int): Bitmap =
        if (p.video) ctx.contentResolver.loadThumbnail(Gallery.uri(p), Size(1280, 1280), null) else decode(ctx, p, maxSide, false)

    /** Foto derecha (respeta el giro del EXIF) con el lado mayor de hasta [maxSide] px. */
    fun decode(ctx: Context, p: Photo, maxSide: Int, readable: Boolean, onSize: (Int, Int) -> Unit = { _, _ -> }): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, Gallery.uri(p))) { d, info, _ ->
            val w = info.size.width; val h = info.size.height
            onSize(w, h)
            val s = maxSide.toFloat() / maxOf(w, h)
            if (s < 1f) d.setTargetSize(maxOf(1, (w * s).toInt()), maxOf(1, (h * s).toInt()))
            if (readable) {
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
        }
}
