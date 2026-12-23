package com.rdelbene.limpiagaleria

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Lo medido de cada foto, para no analizarla dos veces, y lo que se pidió no volver a mostrar. */
class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "fotos.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE f(id INTEGER PRIMARY KEY, size INTEGER, modified INTEGER, ok INTEGER, hh INTEGER, hv INTEGER, sig BLOB, " +
            "r INTEGER, g INTEGER, b INTEGER, std REAL, blur REAL, detail REAL, clip REAL, w INTEGER, h INTEGER, sha TEXT, faces INTEGER DEFAULT -1, fdetail REAL DEFAULT 0, fine REAL DEFAULT -1)")
        db.execSQL("CREATE TABLE ignored(id INTEGER, cat TEXT, PRIMARY KEY(id, cat))")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // Sin perder lo ya analizado
        if (old < 2) db.execSQL("ALTER TABLE f ADD COLUMN fine REAL DEFAULT -1")
    }

    /** Completa cada foto con lo guardado, si el archivo no cambió desde entonces. */
    fun fill(photos: List<Photo>) {
        val byId = photos.associateBy { it.id }
        readableDatabase.rawQuery("SELECT id,size,modified,ok,hh,hv,sig,r,g,b,std,blur,detail,clip,w,h,sha,faces,fdetail,fine FROM f", null).use { c ->
            while (c.moveToNext()) {
                val p = byId[c.getLong(0)] ?: continue
                if (p.size != c.getLong(1) || p.modified != c.getLong(2)) continue
                p.feat = Features(c.getInt(3) == 1, c.getLong(4), c.getLong(5), c.getBlob(6) ?: ByteArray(0),
                    c.getInt(7), c.getInt(8), c.getInt(9), c.getFloat(10), c.getFloat(11), c.getFloat(12), c.getFloat(13), c.getInt(14), c.getInt(15))
                p.sha = c.getString(16); p.faces = c.getInt(17); p.faceDetail = c.getFloat(18); p.fine = c.getFloat(19)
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
                put("sha", p.sha); put("faces", p.faces); put("fdetail", p.faceDetail); put("fine", p.fine)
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

    fun clearIgnored(): Int = writableDatabase.delete("ignored", null, null)

    private fun tx(body: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { body(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    companion object {
        @Volatile private var one: Store? = null
        fun get(ctx: Context): Store = one ?: synchronized(this) { one ?: Store(ctx.applicationContext).also { one = it } }
    }
}
