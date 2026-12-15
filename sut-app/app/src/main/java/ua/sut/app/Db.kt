package ua.sut.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "sut.db", null, 10) {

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

    /**
     * Що відомо про авторів у кожній групі: скільки повідомлень, скільки без назви СЕЕМ на початку,
     * з якого СЕЕМ починались (head) і які СЕЕМ згадували взагалі (any).
     */
    private fun createSenders(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS senders")
        db.execSQL("CREATE TABLE IF NOT EXISTS who(chat_key TEXT NOT NULL, sender TEXT NOT NULL, n INTEGER NOT NULL DEFAULT 0, nohead INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(chat_key, sender))")
        db.execSQL("CREATE TABLE IF NOT EXISTS who_branch(chat_key TEXT NOT NULL, sender TEXT NOT NULL, branch TEXT NOT NULL, head INTEGER NOT NULL DEFAULT 0, mentions INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(chat_key, sender, branch))")
        db.execSQL("CREATE TABLE IF NOT EXISTS notif_log(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, chat TEXT NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, result TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS said(chat_key TEXT NOT NULL, sender TEXT NOT NULL, branch TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY(chat_key, sender))")
    }

    /** До 4-ї версії була інша (шкільна) схема — починаємо з чистого аркуша. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion in 4..9) {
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
        // Та сама група з трохи іншою назвою (емодзі, пробіли, регістр) — не плодимо дубль
        val n = norm(title)
        val key = chats().firstOrNull { it.key == chatKey(app, title) }?.key
            ?: chats().firstOrNull { it.app == app && n.isNotEmpty() && norm(it.title) == n }?.key
            ?: chatKey(app, title)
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

    /** Журнал отриманих сповіщень (останні 60) — щоб бачити, що дійшло і що з ним сталося. */
    fun log(chat: String, sender: String, text: String, result: String) {
        val db = writableDatabase
        db.insert("notif_log", null, ContentValues().apply {
            put("ts", System.currentTimeMillis()); put("chat", chat); put("sender", sender)
            put("text", text.take(160)); put("result", result)
        })
        db.execSQL("DELETE FROM notif_log WHERE id NOT IN (SELECT id FROM notif_log ORDER BY id DESC LIMIT 60)")
    }

    class Log(val ts: Long, val chat: String, val sender: String, val text: String, val result: String)

    fun logs(): List<Log> = readableDatabase.rawQuery("SELECT ts, chat, sender, text, result FROM notif_log ORDER BY id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(Log(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4))) }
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
        writableDatabase.delete("who", null, null)
        writableDatabase.delete("who_branch", null, null)
        writableDatabase.delete("said", null, null)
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

    /** Враховує одне повідомлення автора. */
    fun learnSender(db: SQLiteDatabase, chat: String, sender: String, head: String?, mentioned: Set<String>) {
        db.execSQL("INSERT OR IGNORE INTO who(chat_key, sender) VALUES(?, ?)", arrayOf(chat, sender))
        db.execSQL("UPDATE who SET n=n+1, nohead=nohead+? WHERE chat_key=? AND sender=?", arrayOf<Any>(if (head == null) 1 else 0, chat, sender))
        for (b in mentioned + listOfNotNull(head)) {
            db.execSQL("INSERT OR IGNORE INTO who_branch(chat_key, sender, branch) VALUES(?, ?, ?)", arrayOf(chat, sender, b))
            db.execSQL("UPDATE who_branch SET head=head+?, mentions=mentions+? WHERE chat_key=? AND sender=? AND branch=?",
                arrayOf<Any>(if (b == head) 1 else 0, if (b in mentioned) 1 else 0, chat, sender, b))
        }
    }

    class Who(val n: Int, val nohead: Int, val heads: List<Pair<String, Int>>, val mentioned: Int) {
        /** Координатор: зазвичай пише без назви СЕЕМ і згадує щонайменше 4 різні СЕЕМ. */
        val coordinator get() = n >= 5 && nohead * 10 >= n * 6 && mentioned >= 4
        /** Звичний СЕЕМ: щонайменше 5 повідомлень з назвою на початку, і 90% з них — з одного СЕЕМ. */
        val usual: String? get() {
            if (coordinator) return null
            val total = heads.sumOf { it.second }
            val top = heads.maxByOrNull { it.second } ?: return null
            return if (total >= 5 && top.second * 10 >= total * 9) top.first else null
        }
    }

    fun who(db: SQLiteDatabase, chat: String, sender: String): Who {
        val (n, nohead) = db.rawQuery("SELECT n, nohead FROM who WHERE chat_key=? AND sender=?", arrayOf(chat, sender)).use { c ->
            if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 0 to 0
        }
        val rows = db.rawQuery("SELECT branch, head, mentions FROM who_branch WHERE chat_key=? AND sender=?", arrayOf(chat, sender)).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getInt(1), c.getInt(2))) }
        }
        return Who(n, nohead, rows.filter { it.second > 0 }.map { it.first to it.second }, rows.count { it.third > 0 })
    }

    /** Про який СЕЕМ автор писав востаннє і коли. */
    fun said(db: SQLiteDatabase, chat: String, sender: String): Pair<String, Long>? =
        db.rawQuery("SELECT branch, ts FROM said WHERE chat_key=? AND sender=?", arrayOf(chat, sender)).use { c ->
            if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null
        }

    fun setSaid(db: SQLiteDatabase, chat: String, sender: String, branch: String, ts: Long) {
        db.execSQL("INSERT OR REPLACE INTO said(chat_key, sender, branch, ts) VALUES(?, ?, ?, ?)", arrayOf<Any>(chat, sender, branch, ts))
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

    /** Продовження того ж повідомлення: дописуємо текст до події. */
    fun append(db: SQLiteDatabase, id: Long, text: String, ts: Long) {
        db.execSQL("UPDATE events SET text=text || ? , last_ts=MAX(last_ts, ?) WHERE id=?", arrayOf<Any>("\n" + text, ts, id))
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
