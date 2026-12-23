package com.rdelbene.limpiagaleria

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Busca versiones nuevas en las releases de GitHub y las instala encima, sin perder los ajustes ni el análisis.
 * Es lo único de la app que usa internet: consulta el número de versión y baja el APK; no manda nada.
 */
object Updater {
    private const val API = "https://api.github.com/repos/rdelbene/limpia_galeria/releases/latest"
    private const val DOWNLOADS = "https://github.com/rdelbene/limpia_galeria/releases/download/"
    const val ACTION = "com.rdelbene.limpiagaleria.INSTALL"
    private const val CHANNEL = "update"
    private const val TAG = "LimpiaGaleria"

    class Release(val build: Long, val notes: String, val url: String, val size: Long, val sha256: String?)

    /** Versión más nueva que la instalada, si se encontró. */
    @Volatile var available: Release? = null
    /** Qué se está haciendo ahora, o null. */
    @Volatile var status: String? = null
    @Volatile var error: String? = null
    @Volatile private var busy = false
    /** Solo en memoria: si Android cerró la app, al abrirla hay que volver a preguntar. */
    @Volatile private var lastCheck = 0L
    private val ui = Handler(Looper.getMainLooper())

    fun installed(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    fun versionName(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Consulta GitHub. No llamar desde el hilo de la pantalla. */
    fun fetch(ctx: Context): Release? {
        val c = open(API)
        val j = try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        val r = parse(j)?.takeIf { it.build > installed(ctx) }
        available = r
        lastCheck = System.currentTimeMillis()
        return r
    }

    private fun parse(j: JSONObject): Release? {
        val build = Regex("^build-(\\d+)$").find(j.optString("tag_name"))?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val a = j.optJSONArray("assets") ?: return null
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i); val url = o.optString("browser_download_url")
            if (!o.optString("name").endsWith(".apk") || !url.startsWith(DOWNLOADS)) continue
            val sha = o.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            return Release(build, j.optString("body").trim(), url, o.optLong("size"), sha)
        }
        return null
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "LimpiaGaleria")
        if (c.responseCode != 200) { val n = c.responseCode; c.disconnect(); throw java.io.IOException("GitHub respondió $n") }
        return c
    }

    /** Busca en segundo plano. Sin [force], como mucho una vez cada 30 minutos. */
    fun check(ctx: Context, force: Boolean, done: (Release?, Exception?) -> Unit) {
        val app = ctx.applicationContext
        val since = System.currentTimeMillis() - lastCheck
        if (busy || (!force && since in 0..30 * 60_000L)) return
        Thread {
            var r: Release? = null; var e: Exception? = null
            try { r = fetch(app) } catch (x: Exception) { Log.w(TAG, "buscar versión: $x"); e = x }
            ui.post { done(r, e) }
        }.start()
    }

    /** Baja, revisa e instala. Android pide la confirmación final. */
    fun install(act: Activity) {
        val r = available ?: return
        if (busy) return
        if (Scanner.running) return act.toast("Esperá a que termine el análisis, o detenelo")
        if (!act.packageManager.canRequestPackageInstalls()) {
            act.toast("Activá \"Permitir de esta fuente\", volvé y tocá Actualizar otra vez")
            act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            return
        }
        val app = act.applicationContext
        busy = true; error = null; status = "Descargando…"
        Thread {
            val f = File(app.cacheDir, "update.apk")
            try {
                download(r, f)
                status = "Revisando…"
                val info = app.packageManager.getPackageArchiveInfo(f.path, 0)
                if (info == null || info.packageName != app.packageName || info.longVersionCode <= installed(app))
                    throw IllegalStateException("el archivo no es una versión nueva de esta app")
                status = "Esperando tu confirmación…"
                commit(app, f)
            } catch (e: Exception) {
                Log.e(TAG, "actualizar", e)
                error = "No se pudo actualizar: ${e.message}"; status = null
            } finally { f.delete(); busy = false }
        }.start()
    }

    private fun download(r: Release, f: File) {
        val md = MessageDigest.getInstance("SHA-256")
        val c = open(r.url)
        try {
            var n = 0L
            c.inputStream.use { s -> f.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val k = s.read(buf); if (k < 0) break
                    o.write(buf, 0, k); md.update(buf, 0, k); n += k
                    if (r.size > 0) status = "Descargando… ${n * 100 / r.size} %"
                }
            } }
            if (r.size > 0 && n != r.size) throw java.io.IOException("la descarga quedó incompleta")
        } finally { c.disconnect() }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (r.sha256 != null && !sha.equals(r.sha256, true)) throw java.io.IOException("la descarga llegó dañada")
    }

    private fun commit(app: Context, f: File) {
        val pi = app.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(app.packageName)
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            // Android completa este aviso con el resultado, por eso tiene que ser modificable
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val i = Intent(app, InstallReceiver::class.java).setAction(ACTION)
            s.commit(PendingIntent.getBroadcast(app, id, i, flags).intentSender)
        }
    }

    /** Se volvió a la app sin confirmar: que se pueda tocar Actualizar de nuevo. */
    fun resumed() { if (!busy) status = null }

    fun notify(ctx: Context, r: Release) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Versiones nuevas", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(2, Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_note)
            .setContentTitle("Hay una versión nueva de Limpia Galería").setContentText("Tocá para actualizar a la 1.0.${r.build}")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    /** Una revisión por día, con conexión, aunque la app esté cerrada. */
    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(1) != null) return
        js.schedule(JobInfo.Builder(1, ComponentName(ctx, UpdateJob::class.java))
            .setPeriodic(24 * 3600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }
}

/** Recibe de Android el pedido de confirmación y el resultado de la instalación. */
class InstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Updater.ACTION) return
        when (val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (ask != null) try { ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { Updater.status = null; Updater.error = "Android no mostró la confirmación. Probá otra vez con la app abierta." }
            }
            PackageInstaller.STATUS_SUCCESS -> { Updater.status = null; Updater.available = null }
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.status = null // el usuario canceló
            else -> {
                Updater.status = null
                Updater.error = "Android no la instaló (código $st): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "sin detalle"}"
            }
        }
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                val r = Updater.fetch(applicationContext); val p = Prefs(this)
                // Un solo aviso por versión
                if (r != null && p.updateNotified < r.build) { Updater.notify(applicationContext, r); p.updateNotified = r.build }
            } catch (e: Exception) { Log.w("LimpiaGaleria", "revisión diaria: $e") }
            jobFinished(params, false)
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = false
}
