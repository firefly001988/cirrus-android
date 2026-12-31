package dev.cirrus.port.data

import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Files in cacheDir are disposable. A missing or damaged index means "unknown", never "not in AMLL". */
internal class AmllCache(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    data class Info(val entries: Int = 0, val songs: Int = 0, val synced: Long = 0L,
                    val origin: String = "", val etag: String = "")
    data class Lookup(val xml: String?, val missing: Boolean, val info: Info)

    private val day = TimeUnit.DAYS.toMillis(1)
    fun fresh(info: Info) = info.entries > 0 && now() - info.synced in 0 until day

    // Short-lived handles let Android reclaim the cache and let Clear Cache
    // remove the database without holding a connection for the player's lifetime.
    @Synchronized private fun <T> db(block: (SQLiteDatabase) -> T): T {
        return SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            if (db.version != 1) db.transaction {
                execSQL("CREATE TABLE IF NOT EXISTS catalog (id INTEGER PRIMARY KEY, version INTEGER NOT NULL)")
                execSQL("CREATE TABLE IF NOT EXISTS sync (id INTEGER PRIMARY KEY, synced INTEGER, origin TEXT, etag TEXT)")
                execSQL("CREATE TABLE IF NOT EXISTS lyrics (id INTEGER PRIMARY KEY, saved INTEGER, xml TEXT, bytes INTEGER)")
                version = 1
            }
            block(db)
        }
    }

    private fun SQLiteDatabase.count(table: String): Int =
        rawQuery("SELECT count(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    private fun SQLiteDatabase.info(): Info {
        val songs = count("lyrics")
        return rawQuery("SELECT synced, origin, etag FROM sync WHERE id=1", null).use {
            if (!it.moveToFirst()) Info(songs = songs)
            else Info(count("catalog"), songs, it.getLong(0), it.getString(1), it.getString(2))
        }
    }

    fun info(): Info = db { it.info() }

    fun lookup(id: Long): Lookup = db { db ->
        val meta = db.info()
        val params = arrayOf(id.toString())
        val xml = db.rawQuery("SELECT saved, xml FROM lyrics WHERE id=?", params).use {
            if (it.moveToFirst() && now() - it.getLong(0) in 0 until 7 * day) it.getString(1) else null
        }
        val missing = xml == null && fresh(meta) &&
            db.rawQuery("SELECT 1 FROM catalog WHERE id=?", params).use { !it.moveToFirst() }
        Lookup(xml, missing, meta)
    }

    fun put(id: Long, xml: String) = db { db ->
        db.transaction {
            execSQL("INSERT OR REPLACE INTO lyrics VALUES(?,?,?,?)", arrayOf(id, now(), xml, xml.toByteArray().size))
            execSQL("DELETE FROM lyrics WHERE saved < ?", arrayOf(now() - 7 * day))
            // Keep the most recently fetched files within a 16 MiB budget.
            val used = rawQuery("SELECT sum(bytes) FROM lyrics", null).use { it.moveToFirst(); it.getLong(0) }
            if (used > 16L * 1024 * 1024) {
                var excess = used - 16L * 1024 * 1024
                val expired = mutableListOf<Long>()
                rawQuery("SELECT id, bytes FROM lyrics ORDER BY saved", null).use {
                    while (excess > 0 && it.moveToNext()) {
                        expired += it.getLong(0)
                        excess -= it.getLong(1)
                    }
                }
                for (old in expired) execSQL("DELETE FROM lyrics WHERE id=?", arrayOf(old))
            }
        }
        db.info()
    }

    /** The upstream JSONL includes all historical submissions. Keep just the
     * latest revision for each NetEase ID, not the other services' metadata. */
    fun replaceIndex(jsonl: String, origin: String, etag: String): Info {
        val catalog = HashMap<Long, Long>()
        for (line in jsonl.lineSequence()) {
            if (line.isBlank()) continue
            val record = JSONObject(line)
            val revision = record.getString("rawLyricFile").substringBefore('-').toLong()
            val fields = record.getJSONArray("metadata")
            for (i in 0 until fields.length()) {
                val field = fields.getJSONArray(i)
                if (field.optString(0) != "ncmMusicId") continue
                val ids = field.getJSONArray(1)
                for (j in 0 until ids.length()) {
                    val id = ids.optString(j).toLongOrNull()?.takeIf { it > 0 } ?: continue
                    catalog[id] = maxOf(catalog[id] ?: 0L, revision)
                }
            }
        }
        require(catalog.isNotEmpty())
        return db { db ->
            db.transaction {
                // A truncated download must not invalidate a working snapshot.
                require(catalog.size * 4 >= count("catalog") * 3)
                execSQL("CREATE TEMP TABLE incoming (id INTEGER PRIMARY KEY, version INTEGER NOT NULL)")
                compileStatement("INSERT INTO incoming VALUES(?,?)").use { stmt ->
                    for ((id, version) in catalog) {
                        stmt.bindLong(1, id)
                        stmt.bindLong(2, version)
                        stmt.executeInsert()
                    }
                }
                execSQL("DELETE FROM lyrics WHERE id IN (SELECT a.id FROM catalog a LEFT JOIN incoming b ON a.id=b.id WHERE b.id IS NULL OR a.version<>b.version)")
                execSQL("DELETE FROM catalog")
                execSQL("INSERT INTO catalog SELECT * FROM incoming")
                execSQL("DROP TABLE incoming")
                execSQL("INSERT OR REPLACE INTO sync VALUES(1,?,?,?)", arrayOf(now(), origin, etag))
            }
            db.info()
        }
    }

    fun revalidated() = db { db ->
        db.execSQL("UPDATE sync SET synced=? WHERE id=1", arrayOf(now()))
        db.info()
    }

    @Synchronized fun clear() { SQLiteDatabase.deleteDatabase(file) }
}
