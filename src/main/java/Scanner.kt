package com.rdelbene.limpiagaleria

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.FaceDetector
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Analiza las fotos que todavía no se midieron. */
object Scanner {
    @Volatile var running = false
    @Volatile var cancel = false
    /** La última búsqueda fue de un solo ítem. */
    @Volatile var partial = false
    @Volatile var phase = ""
    @Volatile var done = 0
    @Volatile var total = 0
    @Volatile var error: String? = null
    /** Cambia cada vez que termina un análisis. */
    @Volatile var finished = 0

    /** Con [only], hace solo los pasos que necesita ese ítem. */
    fun run(ctx: Context, only: Cat? = null) {
        error = null; partial = only != null
        fun needs(vararg c: Cat) = only == null || only in c
        try {
            phase = "Leyendo la galería"; done = 0; total = 0
            val store = Store.get(ctx)
            val all = Results.library(ctx)

            if (needs(Cat.SIMILAR, Cat.COPIES, Cat.BLURRY, Cat.BEST)) {
            // 1. Medidas de cada foto, empezando por las más nuevas
            step("Analizando fotos", all.filter { it.feat == null }.sortedByDescending { it.taken }, store) { it.feat = measure(ctx, it) }

            }

            if (needs(Cat.COPIES)) {
            // 2. Copias idénticas: solo se leen enteras las que pesan exactamente lo mismo que otra
            val same = all.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
            step("Buscando copias idénticas", same.filter { it.sha == null && it.feat?.ok == true }, store) { it.sha = sha(ctx, it) ?: "" }

            }

            if (needs(Cat.SIMILAR)) {
            // 3. Nitidez fina y caras, solo en las fotos que tienen alguna parecida
            val inGroups = Results.similar(ctx, all).flatMap { it.photos }
            step("Eligiendo las mejores", inGroups.filter { it.fine < 0 }, store) { fine(ctx, it) }

            }

            if (needs(Cat.VIDEO_COPIES)) {
            // 4. Videos: un cuadro de los que duran lo mismo que otro, y la lectura completa de los que pesan igual
            val vids = Results.videos(ctx)
            step("Comparando videos", Grouping.sameLength(vids).filter { it.frameMissing }, store) { it.feat = frame(ctx, it) }
            step("Buscando videos idénticos", Results.sameSize(vids).filter { it.sha == null }, store) {
                if (it.feat == null) it.feat = Features(false, w = Photo.NOT_TRIED)
                it.sha = sha(ctx, it) ?: ""
            }

            }

            // 5. Las mejores, solo si alguna vez se pidieron
            if (only == Cat.BEST || (only == null && Prefs(ctx).bestOn)) {
                step("Midiendo luz, color y sombras", Results.bestMissing(all), store) { p ->
                    p.tech = try { val b = Images.decode(ctx, p, 1024, true); Best.tech(pixels(b)).also { b.recycle() } }
                    catch (e: Exception) { NOTHING } catch (e: OutOfMemoryError) { NOTHING }
                }
                val left = Best.candidates(all.filter { it.kind == Kind.NORMAL }, Prefs(ctx).bestCount).filter { it.aes < 0 }
                if (left.isNotEmpty() && !cancel) {
                    val model = Nima(ctx.assets.open("nima.bin"))
                    step("Buscando las más bellas", left, store) { p ->
                        p.aes = try { val b = Images.decode(ctx, p, 1024, true); model.score(Best.square(pixels(b), b.width, b.height)).also { b.recycle() } }
                        catch (e: Exception) { 1f } catch (e: OutOfMemoryError) { 1f }
                    }
                }
            }

            if (!cancel && only == null) Prefs(ctx).analyzed = true
        } catch (e: Exception) {
            Log.e("LimpiaGaleria", "análisis", e)
            error = e.message ?: e.javaClass.simpleName
        }
    }

    private val NOTHING = Tech(0f, 0f, 0f, 0f)

    private fun step(name: String, list: List<Photo>, store: Store, work: (Photo) -> Unit) {
        if (cancel || list.isEmpty()) return
        phase = name; done = 0; total = list.size
        val pool = Executors.newFixedThreadPool(3)
        try {
            // De a tandas: si se corta, lo hecho queda guardado
            for (chunk in list.chunked(24)) {
                if (cancel) return
                pool.invokeAll(chunk.map { p ->
                    Callable { if (!cancel) work(p); done0() }
                }).forEach {
                    try { it.get() } catch (e: java.util.concurrent.ExecutionException) { if (!cancel) throw e }
                }
                store.save(chunk)
            }
        } finally { pool.shutdown() }
    }

    @Synchronized private fun done0() { done++ }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private fun measure(ctx: Context, p: Photo): Features = try {
        var fw = 0; var fh = 0
        val b = Images.decode(ctx, p, 1024, true) { w, h -> fw = w; fh = h }
        val px = pixels(b)
        val f = ImageMath.analyze(px, b.width, b.height, fw, fh)
        p.tech = Best.tech(px)
        b.recycle(); f
    } catch (e: Exception) { Log.w("LimpiaGaleria", "no se pudo leer ${p.name}: $e"); Features(false) }
    catch (e: OutOfMemoryError) { Features(false) }

    /** El cuadro del medio del video. */
    private fun frame(ctx: Context, p: Photo): Features {
        val m = android.media.MediaMetadataRetriever()
        return try {
            m.setDataSource(ctx, Gallery.uri(p))
            val b = m.getScaledFrameAtTime(p.duration * 500, android.media.MediaMetadataRetriever.OPTION_CLOSEST, 512, 512)
                ?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
            if (b == null) Features(false) else ImageMath.analyze(pixels(b), b.width, b.height)
        } catch (e: Exception) { Log.w("LimpiaGaleria", "video ${p.name}: $e"); Features(false) }
        catch (e: OutOfMemoryError) { Features(false) }
        finally { try { m.release() } catch (e: Exception) { } }
    }

    private fun sha(ctx: Context, p: Photo): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        ctx.contentResolver.openInputStream(Gallery.uri(p))?.use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                // Un video puede pesar varios GB: que Detener no tenga que esperar
                if (cancel) throw java.util.concurrent.CancellationException()
                val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: Exception) { null }

    /** Caras: el detector que ya trae Android encuentra las de frente, no sabe si los ojos están cerrados. */
    private fun fine(ctx: Context, p: Photo) {
        try {
            val b = Images.decode(ctx, p, 2048, true)
            val px = pixels(b); val g = ImageMath.gray(px); val bw = b.width; val bh = b.height
            p.look = ImageMath.look(px)
            p.fine = ImageMath.fineDetail(g, bw, bh)
            val k = minOf(1f, 1024f / maxOf(bw, bh))
            val w = (bw * k).toInt() and 1.inv(); val h = (bh * k).toInt()
            val rgb = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false)
            val found = arrayOfNulls<FaceDetector.Face>(8)
            FaceDetector(w, h, 8).findFaces(rgb, found)
            val good = found.filterNotNull().filter { it.confidence() > 0.5f }
            val mid = android.graphics.PointF()
            p.faceDetail = if (good.isEmpty()) 0f else good.map { f ->
                f.getMidPoint(mid); val d = f.eyesDistance() / k; val x = mid.x / k; val y = mid.y / k
                ImageMath.detailIn(g, bw, bh, (x - d).toInt(), (y - d * 0.7f).toInt(), (x + d).toInt(), (y + d * 1.5f).toInt())
            }.average().toFloat()
            p.faces = good.size
        } catch (e: Exception) { Log.w("LimpiaGaleria", "nitidez de ${p.name}: $e") } catch (e: OutOfMemoryError) { }
        // Si falló, no se vuelve a intentar en cada apertura
        if (p.fine < 0) p.fine = 0f
        if (p.faces < 0) p.faces = 0
    }
}

/** Mantiene el análisis andando con la app cerrada o la pantalla apagada. */
class ScanService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { Scanner.cancel = true; if (!Scanner.running) stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Análisis de la galería", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, note())
        if (Scanner.running) return START_NOT_STICKY
        Scanner.running = true; Scanner.cancel = false
        val only = intent?.getStringExtra("cat")?.let { Cat.valueOf(it) }
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "limpia:analisis")
        wake.acquire(3 * 3600_000L)
        Thread {
            val t = Thread { try { while (true) { Thread.sleep(1500); nm.notify(1, note()) } } catch (e: InterruptedException) { } }
            t.start()
            try { Scanner.run(applicationContext, only) } finally {
                t.interrupt(); t.join()
                if (wake.isHeld) wake.release()
                Scanner.running = false; Scanner.finished++
                stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ScanService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_note)
            .setContentTitle(Scanner.phase.ifEmpty { "Analizando la galería" })
            .setContentText(if (Scanner.total > 0) "${Scanner.done} de ${Scanner.total}" else "Preparando…")
            .setProgress(Scanner.total, Scanner.done, Scanner.total == 0)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Detener", stop).build()).build()
    }

    companion object {
        private const val CH = "scan"
        fun start(ctx: Context, only: Cat? = null) {
            ctx.startForegroundService(Intent(ctx, ScanService::class.java).apply { if (only != null) putExtra("cat", only.name) })
        }
    }
}
