package com.rdelbene.limpiagaleria

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast

/* Ayudas de interfaz compartidas: todo se arma por código, sin XML de pantallas. */

const val BG = 0xFF121417.toInt()
const val CARD = 0xFF1E2226.toInt()
const val ACCENT = 0xFF4DB6AC.toInt()
const val DANGER = 0xFFE57373.toInt()
const val TEXT2 = 0xFFB0B4B8.toInt()

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

/** Botón chato con fondo redondeado. */
fun Context.pill(text: String, bg: Int = 0xFF2C3238.toInt(), fg: Int = Color.WHITE, onClick: () -> Unit): TextView =
    TextView(this).apply {
        this.text = text
        setTextColor(fg)
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = rounded(bg, dpf(22f))
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.label(text: String, size: Float = 14f, color: Int = Color.WHITE, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT

fun android.app.Activity.dark() { window.statusBarColor = BG; window.navigationBarColor = BG }

fun fecha(ms: Long): String =
    if (ms <= 0) "sin fecha" else java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale("es", "AR")).format(java.util.Date(ms))

fun fotos(n: Int) = if (n == 1) "1 foto" else "$n fotos"
fun videos(n: Int) = if (n == 1) "1 video" else "$n videos"

/** "3 fotos", "2 videos" o "5 archivos" si hay de los dos. */
fun cuantas(l: Collection<Photo>): String {
    val v = l.count { it.video }
    return when (v) { 0 -> fotos(l.size); l.size -> videos(v); else -> "${l.size} archivos" }
}

/** Encabezado con título y, abajo, una línea de explicación. */
fun Context.header(title: String, sub: String): android.widget.LinearLayout = android.widget.LinearLayout(this).apply {
    orientation = android.widget.LinearLayout.VERTICAL
    setPadding(dp(16), dp(16), dp(16), dp(10))
    addView(label(title, 24f, Color.WHITE, true))
    addView(label(sub, 13f, TEXT2).apply { setPadding(0, dp(4), 0, 0) })
}
