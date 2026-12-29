package com.rdelbene.limpiagaleria

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Lo medido de cada foto, para no analizarla dos veces, y lo que se pidió no volver a mostrar. */
class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "fotos.db", null, 6) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE f(id INTEGER PRIMARY KEY, size INTEGER, modified INTEGER, ok INTEGER, hh INTEGER, hv INTEGER, sig BLOB, " +
            "r INTEGER, g INTEGER, b INTEGER, std REAL, blur REAL, detail REAL, clip REAL, w INTEGER, h INTEGER, sha TEXT, faces INTEGER DEFAULT -1, fdetail REAL DEFAULT 0, fine REAL DEFAULT -1, look REAL DEFAULT 0" + BEST.joinToString("") { ", $it REAL DEFAULT -1" } + ")")
        db.execSQL("CREATE TABLE ignored(id INTEGER, cat TEXT, PRIMARY KEY(id, cat))")
        db.execSQL(RESOLVED); db.execSQL(ACTIONS)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // Sin perder lo ya analizado
        if (old < 2) db.execSQL("ALTER TABLE f ADD COLUMN fine REAL DEFAULT -1")
        if (old < 3) db.execSQL(RESOLVED)
        if (old < 4) db.execSQL(ACTIONS)
        // Cambió la medida de nitidez: se rehace, solo para las fotos con parecidas
        if (old < 5) db.execSQL("ALTER TABLE f ADD COLUMN look REAL DEFAULT 0")
        if (old < 5) db.execSQL("UPDATE f SET fine=-1, faces=-1")
        if (old < 6) for (c in BEST) db.execSQL("ALTER TABLE f ADD COLUMN $c REAL DEFAULT -1")
    }

    /** Completa cada foto con lo guardado, si el archivo no cambió desde entonces. */
    fun fill(photos: List<Photo>) {
        val byId = photos.associateBy { it.id }
        readableDatabase.rawQuery("SELECT id,size,modified,ok,hh,hv,sig,r,g,b,std,blur,detail,clip,w,h,sha,faces,fdetail,fine,look,color,contrast,shadows,light,aes FROM f", null).use { c ->
            while (c.moveToNext()) {
                val p = byId[c.getLong(0)] ?: continue
                if (p.size != c.getLong(1) || p.modified != c.getLong(2)) continue
                p.feat = Features(c.getInt(3) == 1, c.getLong(4), c.getLong(5), c.getBlob(6) ?: ByteArray(0),
                    c.getInt(7), c.getInt(8), c.getInt(9), c.getFloat(10), c.getFloat(11), c.getFloat(12), c.getFloat(13), c.getInt(14), c.getInt(15))
                p.sha = c.getString(16); p.faces = c.getInt(17); p.faceDetail = c.getFloat(18); p.fine = c.getFloat(19); p.look = c.getFloat(20)
                if (c.getFloat(21) >= 0) p.tech = Tech(c.getFloat(21), c.getFloat(22), c.getFloat(23), c.getFloat(24))
                p.aes = c.getFloat(25)
            }
        }
    }

    fun save(photos: List<Photo>) = tx { db ->
        for (p in photos) {
            val f = p.feat ?: continue
            db.insertWithOnConflict("f", null, ContentValues().apply {
                put("id", p.id); put("size", p.size); put("modified", p.modified); put("ok", if (f.ok) 1 else 0)
                put("hh", f.hashH); put("hv", f.hashV); put("sig", f.sig); put("r", f.r); put("g", f.g); put("b", f.b)
                put("std", f.std); put("blur", f.blur); put("detail", f.detail); put("clip", f.clip); put("w", f.w); put("h", f.h)
                put("sha", p.sha); put("faces", p.faces); put("fdetail", p.faceDetail); put("fine", p.fine); put("look", p.look); put("aes", p.aes)
                p.tech?.let { put("color", it.color); put("contrast", it.contrast); put("shadows", it.shadows); put("light", it.light) }
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun ignored(cat: String): Set<Long> = HashSet<Long>().apply {
        readableDatabase.rawQuery("SELECT id FROM ignored WHERE cat=?", arrayOf(cat)).use { while (it.moveToNext()) add(it.getLong(0)) }
    }

    fun ignore(ids: Collection<Long>, cat: String) = tx { db ->
        for (i in ids) db.insertWithOnConflict("ignored", null, ContentValues().apply { put("id", i); put("cat", cat) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun unignore(id: Long, cat: String) { writableDatabase.delete("ignored", "id=? AND cat=?", arrayOf(id.toString(), cat)) }

    /** Olvida lo conservado, de un ítem o de todos. */
    fun clearIgnored(cat: Cat? = null) = tx { db ->
        for (t in listOf("ignored", "resolved")) if (cat == null) db.delete(t, null, null) else db.delete(t, "cat=?", arrayOf(cat.key))
    }

    fun ignoredCount(): Int = readableDatabase.rawQuery("SELECT COUNT(DISTINCT id) FROM ignored", null).use { it.moveToFirst(); it.getInt(0) }

    fun clearMeasured() { writableDatabase.delete("f", null, null) }

    /** Las que quedaron de un grupo se ocultan, pero recordando por cuáles: si una vuelve de la papelera, el grupo reaparece. */
    fun resolve(kept: Collection<Long>, gone: Collection<Long>, cat: String) {
        ignore(kept, cat)
        tx { db -> for (k in kept) for (g in gone) db.insert("resolved", null, ContentValues().apply { put("id", k); put("cat", cat); put("gone", g) }) }
    }

    fun restored(ids: Collection<Long>) = tx { db ->
        for (g in ids) {
            db.execSQL("DELETE FROM ignored WHERE EXISTS(SELECT 1 FROM resolved r WHERE r.gone=? AND r.id=ignored.id AND r.cat=ignored.cat)", arrayOf<Any>(g))
            db.delete("resolved", "gone=?", arrayOf(g.toString()))
        }
    }

    fun addAction(trash: Boolean, cat: String, text: String, items: List<Pair<Long, Boolean>>): Action {
        val now = System.currentTimeMillis()
        val id = writableDatabase.insert("actions", null, ContentValues().apply {
            put("time", now); put("trash", if (trash) 1 else 0); put("cat", cat); put("text", text)
            put("items", items.joinToString(",") { (if (it.second) "v" else "f") + it.first })
        })
        writableDatabase.execSQL("DELETE FROM actions WHERE id NOT IN (SELECT id FROM actions ORDER BY id DESC LIMIT 30)")
        return Action(id, now, trash, cat, text, items)
    }

    fun actions(): List<Action> = ArrayList<Action>().apply {
        readableDatabase.rawQuery("SELECT id,time,trash,cat,text,items FROM actions ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) add(Action(c.getLong(0), c.getLong(1), c.getInt(2) == 1, c.getString(3), c.getString(4),
                c.getString(5).split(",").filter { it.length > 1 }.map { it.substring(1).toLong() to (it[0] == 'v') }))
        }
    }

    fun removeAction(id: Long) { writableDatabase.delete("actions", "id=?", arrayOf(id.toString())) }

    private fun tx(body: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { body(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    companion object {
        private const val ACTIONS = "CREATE TABLE actions(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, trash INTEGER, cat TEXT, text TEXT, items TEXT)"
        /** Columnas de "Las mejores". */
        private val BEST = listOf("color", "contrast", "shadows", "light", "aes")
        private const val RESOLVED = "CREATE TABLE resolved(id INTEGER, cat TEXT, gone INTEGER)"
        @Volatile private var one: Store? = null
        fun get(ctx: Context): Store = one ?: synchronized(this) { one ?: Store(ctx.applicationContext).also { one = it } }
    }
}
