package com.rdelbene.limpiagaleria

import android.content.Context

/** Ajustes de la app. */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    private fun int(k: String, d: Int) = p.getInt(k, d)
    private fun put(k: String, v: Int) = p.edit().putInt(k, v).apply()

    var similarLevel get() = int("similar", 1); set(v) = put("similar", v)
    var windowMin get() = int("window", 2); set(v) = put("window", v)
    var blurLevel get() = int("blur", 1); set(v) = put("blur", v)
    var shotDays get() = int("shotDays", 30); set(v) = put("shotDays", v)
    var waDays get() = int("waDays", 90); set(v) = put("waDays", v)
    var videoMb get() = int("videoMb", 50); set(v) = put("videoMb", v)
    var shortSec get() = int("shortSec", 3); set(v) = put("shortSec", v)
    var downMb get() = int("downMb", 5); set(v) = put("downMb", v)
    /** Lo último que mostró el widget: bytes y un renglón por ítem. */
    var widget get() = p.getString("widget", "")!!; set(v) { p.edit().putString("widget", v).apply() }
    var bestCount get() = int("bestCount", 20); set(v) = put("bestCount", v)
    /** Se pidió alguna vez "Las mejores": desde ahí se miden también las fotos nuevas. */
    var bestOn get() = p.getBoolean("bestOn", false); set(v) { p.edit().putBoolean("bestOn", v).apply() }
    var excluded: Set<String>
        get() = p.getStringSet("excluded", emptySet())!!.toSet()
        set(v) { p.edit().putStringSet("excluded", v).apply() }
    /** Cuándo se pidió la última actualización desde la app. Se guarda en el momento, porque Android la cierra enseguida. */
    @get:android.annotation.SuppressLint("ApplySharedPref")
    var updateAsked get() = p.getLong("updAsked", 0); set(v) { p.edit().putLong("updAsked", v).commit() }
    var reopenAsked get() = p.getBoolean("reopenAsked", false); set(v) { p.edit().putBoolean("reopenAsked", v).apply() }
    /** Ya se hizo un análisis completo: los siguientes arrancan solos y miran solo lo nuevo. */
    var analyzed get() = p.getBoolean("analyzed", false); set(v) { p.edit().putBoolean("analyzed", v).apply() }
}
