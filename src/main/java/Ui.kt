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

/** Una opción de [Activity.choose]: ícono, título y explicación. */
class Option(val icon: String, val title: String, val sub: String, val main: Boolean = false, val run: () -> Unit)

/** Pregunta antes de algo delicado. */
fun android.app.Activity.confirm(title: String, message: String, yes: String, danger: Boolean = false, run: () -> Unit) =
    panel(title, message) { box, d ->
        val bar = android.widget.LinearLayout(this)
        bar.addView(pill("Cancelar") { d.dismiss() }, android.widget.LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(10) })
        bar.addView(pill(yes, if (danger) DANGER else ACCENT, Color.BLACK) { d.dismiss(); run() }, android.widget.LinearLayout.LayoutParams(0, MATCH, 1f))
        box.addView(bar)
    }

/** Una tarjeta por opción. */
fun android.app.Activity.choose(title: String, options: List<Option>, message: String = "") = panel(title, message) { box, d ->
    for (o in options) {
        val row = android.widget.LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = pressable(if (o.main) 0xFF123B36.toInt() else 0xFF262B31.toInt(), dpf(18f), if (o.main) ACCENT else 0xFF3A4148.toInt())
            setOnClickListener { d.dismiss(); o.run() }
        }
        row.addView(label(o.icon, 20f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = rounded(if (o.main) 0xFF00695C.toInt() else 0xFF3A4148.toInt(), dpf(22f))
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, android.widget.LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) })
        row.addView(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(label(o.title, 16f, Color.WHITE, true))
            if (o.sub.isNotEmpty()) addView(label(o.sub, 13f, TEXT2).apply { setPadding(0, dp(2), 0, 0) })
        }, android.widget.LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(label("›", 26f, if (o.main) ACCENT else TEXT2).apply { setPadding(dp(10), 0, 0, dp(3)) })
        box.addView(row, android.widget.LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
    }
    box.addView(pill("Cancelar", 0, TEXT2) { d.dismiss() }, android.widget.LinearLayout.LayoutParams(MATCH, WRAP))
}

/** Panel que sube desde abajo. */
private fun android.app.Activity.panel(title: String, message: String, fill: (android.widget.LinearLayout, android.app.Dialog) -> Unit) {
    val d = android.app.Dialog(this)
    d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    val box = android.widget.LinearLayout(this).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(dp(16), dp(10), dp(16), dp(16))
        val r = dpf(26f)
        background = GradientDrawable().apply { setColor(0xFF181B1F.toInt()); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
    }
    box.addView(android.view.View(this).apply { background = rounded(0xFF4A5157.toInt(), dpf(2f)) },
        android.widget.LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })
    box.addView(label(title, 20f, Color.WHITE, true).apply { setPadding(dp(4), 0, dp(4), dp(if (message.isEmpty()) 14 else 6)) })
    if (message.isNotEmpty()) box.addView(label(message, 15f, TEXT2).apply { setPadding(dp(4), 0, dp(4), dp(18)) })
    fill(box, d)
    d.setContentView(android.widget.ScrollView(this).apply { addView(box) })
    d.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        setLayout(MATCH, WRAP); setGravity(Gravity.BOTTOM)
        setWindowAnimations(android.R.style.Animation_InputMethod)
        navigationBarColor = 0xFF181B1F.toInt()
    }
    d.show()
}

/** Fondo redondeado que se ilumina al tocarlo. */
fun pressable(color: Int, radius: Float, border: Int = 0): android.graphics.drawable.RippleDrawable =
    android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44FFFFFF),
        rounded(color, radius, if (border != 0) 2 else 0, border), rounded(Color.WHITE, radius))
