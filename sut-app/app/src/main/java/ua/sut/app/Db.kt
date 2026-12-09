package ua.sut.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "sut.db", null, 7) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(c.applicationContext).also { inst = it }
        }

        fun chatKey(app: String, title: String) = "$app:$title"

        private val nonWord = Regex("[^\\p{L}\\p{N}]+")
        fun norm(s: String) = s.lowercase().replace(nonWord, "")

        fun hash(s: String): String {
            val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
            return d.joinToString("") { "%02x".format(it) }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE chats(key TEXT PRIMARY KEY, app TEXT NOT NULL, title TEXT NOT NULL,
               enabled INTEGER NOT NULL DEFAULT 0, last_seen INTEGER NOT NULL DEFAULT 0,
               profile TEXT NOT NULL DEFAULT 'mech', notify INTEGER NOT NULL DEFAULT 1)"""
        )
        db.execSQL("CREATE TABLE seen(hash TEXT PRIMARY KEY, ts INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, chat_key TEXT NOT NULL,
               category TEXT NOT NULL, branch TEXT NOT NULL DEFAULT '', sender TEXT NOT NULL DEFAULT '',
               text TEXT NOT NULL, ts INTEGER NOT NULL, last_ts INTEGER NOT NULL,
               done INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL("CREATE INDEX ev_ts ON events(ts, last_ts)")
        createSenders(db)
    }

    /** З якого СЕЕМ зазвичай пише людина: скільки разів її повідомлення починалось з назви СЕЕМ. */
    private fun createSenders(db: SQLiteDatabase) = db.execSQL(
        "CREATE TABLE IF NOT EXISTS senders(sender TEXT NOT NULL, branch TEXT NOT NULL, n INTEGER NOT NULL, PRIMARY KEY(sender, branch))"
    )

    /** До 4-ї версії була інша (шкільна) схема — починаємо з чистого аркуша. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion in 4..6) {
            if (oldVersion == 4) db.execSQL("ALTER TABLE chats ADD COLUMN notify INTEGER NOT NULL DEFAULT 1")
            // окремі «Відновлено» більше не показуємо
            if (oldVersion <= 5) db.execSQL("DELETE FROM events WHERE category='resolved'")
            createSenders(db)
            return
        }
        listOf("messages", "items", "chats", "seen", "events").forEach { db.execSQL("DROP TABLE IF EXISTS $it") }
        onCreate(db)
    }

    // ---------- групи ----------

    fun upsertChat(app: String, title: String, profile: String?, enabled: Boolean? = null): Chat {
        val key = chatKey(app, title)
        val db = writableDatabase
        val exists = db.rawQuery("SELECT 1 FROM chats WHERE key=?", arrayOf(key)).use { it.moveToFirst() }
        val cv = ContentValues().apply {
            put("last_seen", System.currentTimeMillis())
            if (profile != null) put("profile", profile)
            if (enabled != null) put("enabled", if (enabled) 1 else 0)
        }
        if (exists) db.update("chats", cv, "key=?", arrayOf(key))
        else {
            cv.put("key", key); cv.put("app", app); cv.put("title", title)
            if (profile == null) {
                val g = Profiles.guess(title)
                cv.put("profile", g ?: Profiles.MECH)
                if (enabled == null) cv.put("enabled", if (g != null) 1 else 0)
            }
            db.insert("chats", null, cv)
        }
        return chat(key)!!
    }

    fun chat(key: String): Chat? = chats().firstOrNull { it.key == key }

    fun chats(): List<Chat> {
        val out = ArrayList<Chat>()
        readableDatabase.rawQuery(
            "SELECT key, app, title, enabled, last_seen, profile, notify FROM chats ORDER BY enabled DESC, last_seen DESC", null
        ).use { c ->
            while (c.moveToNext()) out += Chat(c.getString(0), c.getString(1), c.getString(2), c.getInt(3) == 1, c.getLong(4), c.getString(5), c.getInt(6) == 1)
        }
        return out
    }

    fun setEnabled(key: String, on: Boolean) {
        writableDatabase.update("chats", ContentValues().apply { put("enabled", if (on) 1 else 0) }, "key=?", arrayOf(key))
    }

    fun setNotify(key: String, on: Boolean) {
        writableDatabase.update("chats", ContentValues().apply { put("notify", if (on) 1 else 0) }, "key=?", arrayOf(key))
    }

    /** Видаляє всі події і памʼять про вже бачені повідомлення — щоб історію можна було завантажити заново. */
    fun deleteAllEvents() {
        writableDatabase.delete("events", null, null)
        writableDatabase.delete("seen", null, null)
        writableDatabase.delete("senders", null, null)
    }

    fun setProfile(key: String, profile: String) {
        writableDatabase.update("chats", ContentValues().apply { put("profile", profile) }, "key=?", arrayOf(key))
    }

    fun deleteChat(key: String, withEvents: Boolean) {
        writableDatabase.delete("chats", "key=?", arrayOf(key))
        if (withEvents) writableDatabase.delete("events", "chat_key=?", arrayOf(key))
    }

    fun eventCount(key: String): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM events WHERE chat_key=?", arrayOf(key)
    ).use { it.moveToFirst(); it.getInt(0) }

    // ---------- вже бачені повідомлення ----------

    /** true, якщо повідомлення нове (і запамʼятовує його). */
    fun firstSeen(db: SQLiteDatabase, h: String, ts: Long): Boolean =
        db.insertWithOnConflict("seen", null, ContentValues().apply { put("hash", h); put("ts", ts) },
            SQLiteDatabase.CONFLICT_IGNORE) != -1L

    fun wasSeen(db: SQLiteDatabase, h: String): Boolean =
        db.rawQuery("SELECT 1 FROM seen WHERE hash=?", arrayOf(h)).use { it.moveToFirst() }

    fun learnSender(db: SQLiteDatabase, sender: String, branch: String) {
        db.execSQL("INSERT OR IGNORE INTO senders(sender, branch, n) VALUES(?, ?, 0)", arrayOf(sender, branch))
        db.execSQL("UPDATE senders SET n=n+1 WHERE sender=? AND branch=?", arrayOf(sender, branch))
    }

    /** Звичний СЕЕМ автора: щонайменше 3 повідомлення і 60% з них — з одного СЕЕМ. */
    fun usualBranch(db: SQLiteDatabase, sender: String): String? {
        val rows = db.rawQuery("SELECT branch, n FROM senders WHERE sender=? ORDER BY n DESC", arrayOf(sender)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
        }
        val top = rows.firstOrNull() ?: return null
        val total = rows.sumOf { it.second }
        return if (top.second >= 3 && top.second * 10 >= total * 6) top.first else null
    }

    fun cleanupSeen() {
        writableDatabase.delete("seen", "ts<?", arrayOf((System.currentTimeMillis() - 30 * 86_400_000L).toString()))
    }

    // ---------- події ----------

    private val select = """SELECT e.id, e.chat_key, COALESCE(c.title, e.chat_key), COALESCE(c.profile, 'mech'),
        e.category, e.branch, e.sender, e.text, e.ts, e.last_ts, e.done, e.note
        FROM events e LEFT JOIN chats c ON c.key=e.chat_key"""

    private fun read(db: SQLiteDatabase, sql: String, args: Array<String>?): List<Event> {
        val out = ArrayList<Event>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out += Event(
                c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5),
                c.getString(6), c.getString(7), c.getLong(8), c.getLong(9), c.getInt(10) == 1, c.getString(11),
            )
        }
        return out
    }

    /** Події, що зачіпають проміжок [from, to] (включно з тими, що тривали). */
    fun events(from: Long, to: Long, profile: String? = null): List<Event> {
        val args = arrayListOf(to.toString(), from.toString())
        var where = "e.ts<=? AND e.last_ts>=?"
        if (profile != null) { where += " AND COALESCE(c.profile,'mech')=?"; args += profile }
        return read(readableDatabase, "$select WHERE $where ORDER BY e.last_ts DESC", args.toTypedArray())
    }

    fun event(id: Long): Event? = read(readableDatabase, "$select WHERE e.id=?", arrayOf(id.toString())).firstOrNull()

    /** Нещодавні події чату (для склеювання повторів і «відновлено»). */
    fun recent(db: SQLiteDatabase, chatKey: String, since: Long): List<Event> =
        read(db, "$select WHERE e.chat_key=? AND e.last_ts>=? ORDER BY e.last_ts DESC", arrayOf(chatKey, since.toString()))

    fun addEvent(db: SQLiteDatabase, chatKey: String, cat: String, branch: String, sender: String, text: String, ts: Long): Long =
        db.insert("events", null, ContentValues().apply {
            put("chat_key", chatKey); put("category", cat); put("branch", branch); put("sender", sender)
            put("text", text); put("ts", ts); put("last_ts", ts)
        })

    fun touch(db: SQLiteDatabase, id: Long, ts: Long) {
        db.execSQL("UPDATE events SET last_ts=MAX(last_ts, ?) WHERE id=?", arrayOf<Any>(ts, id))
    }

    fun resolve(db: SQLiteDatabase, id: Long, note: String) {
        db.update("events", ContentValues().apply { put("done", 1); put("note", note) }, "id=?", arrayOf(id.toString()))
    }

    fun setDone(id: Long, done: Boolean) {
        writableDatabase.update("events", ContentValues().apply { put("done", if (done) 1 else 0) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteEvent(id: Long) {
        writableDatabase.delete("events", "id=?", arrayOf(id.toString()))
    }
}
