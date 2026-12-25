package com.rdelbene.limpiagaleria

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import android.widget.RemoteViews

/** Widget: cuánto espacio se puede liberar. Se actualiza al usar la app, cada 6 horas y con su botón. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = refresh(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == REFRESH) refresh(ctx, "Buscando…") else super.onReceive(ctx, intent)
    }

    private fun refresh(ctx: Context, busy: String? = null) {
        draw(ctx, busy)
        if (!Gallery.allowed(ctx)) return
        // Leer la galería lleva un momento: Android espera hasta que se avise que terminó
        val wait = goAsync()
        Results.load(ctx) { if (it == null) draw(ctx, null); wait?.finish() }
    }

    companion object {
        private const val REFRESH = "com.rdelbene.limpiagaleria.WIDGET"
        private fun ids(ctx: Context) = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, Widget::class.java))

        /** Guarda el resumen y redibuja, si hay algún widget puesto. */
        fun save(ctx: Context, r: Results) {
            if (ids(ctx).isEmpty()) return
            val parts = r.cleanable()
            Prefs(ctx).widget = r.cleanableBytes().toString() + "\n" + parts.take(2).joinToString("\n") { "${it.first.title}: ${it.second.human()}" }
            draw(ctx, null)
        }

        fun draw(ctx: Context, busy: String?) {
            val m = AppWidgetManager.getInstance(ctx); val all = ids(ctx)
            if (all.isEmpty()) return
            val p = Prefs(ctx); val s = p.widget.split("\n"); val bytes = s[0].toLongOrNull()
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val (big, sub) = when {
                !Gallery.allowed(ctx) || !p.analyzed -> "Sin analizar" to "Tocá para empezar"
                bytes == null -> "…" to "Calculando"
                bytes < 1048576L -> "Todo limpio" to "No hay nada para borrar"
                else -> bytes.human() to "para limpiar"
            }
            v.setTextViewText(R.id.w_big, busy ?: big)
            v.setTextViewText(R.id.w_sub, sub)
            val free = try { StatFs(Environment.getDataDirectory().path).let { "Libre: ${it.availableBytes.human()} de ${it.totalBytes.human()}" } } catch (e: Exception) { "" }
            v.setTextViewText(R.id.w_lines, (if (p.analyzed && (bytes ?: 0) >= 1048576L) s.drop(1).filter { it.isNotEmpty() } + free else listOf(free)).joinToString("\n"))
            v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
            v.setOnClickPendingIntent(R.id.w_again, PendingIntent.getBroadcast(ctx, 11, Intent(ctx, Widget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE))
            m.updateAppWidget(all, v)
        }

        /** Le pide a la pantalla de inicio que lo agregue. */
        fun add(act: Activity) {
            val m = AppWidgetManager.getInstance(act)
            if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(act, Widget::class.java), null, null))
                act.toast("Mantené apretada la pantalla de inicio, entrá a Widgets y buscá Limpia Galería")
        }
    }
}
