package ua.sut.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "sut.db", null, 3) {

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

        // processed: 0 — чекає аналізу, 1 — оброблено, 2 — група вимкнена (текст не зберігаємо)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE chats(key TEXT PRIMARY KEY, app TEXT NOT NULL, title TEXT NOT NULL,
               enabled INTEGER NOT NULL DEFAULT 0, last_seen INTEGER NOT NULL DEFAULT 0,
               day TEXT, day_count INTEGER NOT NULL DEFAULT 0, manual INTEGER NOT NULL DEFAULT 0,
               profile TEXT NOT NULL DEFAULT 'school', note TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL(
            """CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, chat_key TEXT NOT NULL,
               sender TEXT NOT NULL DEFAULT '', text TEXT NOT NULL, ts INTEGER NOT NULL,
               hash TEXT NOT NULL UNIQUE, processed INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX msg_pending ON messages(processed, chat_key)")
        db.execSQL(
            """CREATE TABLE items(id INTEGER PRIMARY KEY AUTOINCREMENT, chat_key TEXT NOT NULL,
               category TEXT NOT NULL, title TEXT NOT NULL, details TEXT NOT NULL DEFAULT '',
               deadline TEXT, created_at INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0,
               reminded TEXT)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE chats ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE chats ADD COLUMN profile TEXT NOT NULL DEFAULT 'school'")
            db.execSQL("ALTER TABLE chats ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        }
    }

    // ---------- чати ----------

    /** Група, додана вручну до того, як з неї прийшло сповіщення. Одразу увімкнена. */
    fun addManual(app: String, title: String, profile: String = Profiles.SCHOOL): String? {
        val t = title.trim()
        if (t.isEmpty()) return null
        val key = chatKey(app, t)
        writableDatabase.insertWithOnConflict("chats", null, ContentValues().apply {
            put("key", key); put("app", app); put("title", t); put("enabled", 1); put("manual", 1)
            put("last_seen", 0L); put("profile", profile)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        writableDatabase.update("chats", ContentValues().apply { put("enabled", 1) }, "key=?", arrayOf(key))
        return key
    }

    fun setProfile(key: String, profile: String, note: String) {
        writableDatabase.update("chats", ContentValues().apply {
            put("profile", profile); put("note", note.trim())
        }, "key=?", arrayOf(key))
    }

    fun chat(key: String): Chat? = chats().firstOrNull { it.key == key }

    /**
     * Шукає вручну додану групу, яка відповідає назві зі сповіщення
     * (без урахування регістру, пробілів, розділових знаків і емодзі).
     */
    private fun findManual(db: SQLiteDatabase, app: String, title: String): String? {
        val n = norm(title)
        if (n.isEmpty()) return null
        var partial: String? = null
        db.rawQuery("SELECT key, title FROM chats WHERE app=? AND manual=1", arrayOf(app)).use { c ->
            while (c.moveToNext()) {
                val m = norm(c.getString(1))
                if (m == n) return c.getString(0)
                if (partial == null && m.length >= 4 && (n.contains(m) || m.contains(n))) partial = c.getString(0)
            }
        }
        return partial
    }

    // ---------- приймання повідомлень ----------

    /** Записує повідомлення з чату. Повертає кількість нових (не дублікатів). */
    @Synchronized
    fun ingest(app: String, title: String, msgs: List<Triple<String, String, Long>>): Int {
        val db = writableDatabase
        val key = chatKey(app, title)
        val today = Dates.today().toString()
        var added = 0
        db.beginTransaction()
        try {
            // Нова назва, але є вручну додана група з такою ж назвою — привʼязуємо її до справжньої
            if (db.rawQuery("SELECT 1 FROM chats WHERE key=?", arrayOf(key)).use { !it.moveToFirst() }) {
                findManual(db, app, title)?.let { old ->
                    db.execSQL("UPDATE chats SET key=?, title=?, manual=0 WHERE key=?", arrayOf(key, title, old))
                    db.execSQL("UPDATE items SET chat_key=? WHERE chat_key=?", arrayOf(key, old))
                    db.execSQL("UPDATE messages SET chat_key=? WHERE chat_key=?", arrayOf(key, old))
                }
            }
            val cur = db.rawQuery("SELECT enabled, day, day_count FROM chats WHERE key=?", arrayOf(key))
            var enabled = false
            var day: String? = null
            var count = 0
            val exists = cur.moveToFirst()
            if (exists) {
                enabled = cur.getInt(0) == 1
                day = cur.getString(1)
                count = cur.getInt(2)
            }
            cur.close()
            if (day != today) count = 0

            for ((sender, text, ts) in msgs) {
                val h = hash("$key|$sender|$text|${ts / 1000}")
                val cv = ContentValues().apply {
                    put("chat_key", key)
                    put("sender", if (enabled) sender else "")
                    put("text", if (enabled) text else "")
                    put("ts", ts)
                    put("hash", h)
                    put("processed", if (enabled) 0 else 2)
                }
                val id = db.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                if (id != -1L) added++
            }

            val cv = ContentValues().apply {
                put("key", key); put("app", app); put("title", title)
                put("last_seen", System.currentTimeMillis())
                put("day", today); put("day_count", count + added)
            }
            if (exists) db.update("chats", cv, "key=?", arrayOf(key))
            else db.insert("chats", null, cv)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    fun chats(): List<Chat> {
        val today = Dates.today().toString()
        val out = ArrayList<Chat>()
        readableDatabase.rawQuery(
            "SELECT key, app, title, enabled, last_seen, day, day_count, manual, profile, note FROM chats ORDER BY manual DESC, last_seen DESC", null
        ).use { c ->
            while (c.moveToNext()) out += Chat(
                c.getString(0), c.getString(1), c.getString(2), c.getInt(3) == 1, c.getLong(4),
                if (c.getString(5) == today) c.getInt(6) else 0, c.getInt(7) == 1,
                c.getString(8) ?: Profiles.SCHOOL, c.getString(9) ?: "",
            )
        }
        return out
    }

    fun setEnabled(key: String, on: Boolean) {
        writableDatabase.update("chats", ContentValues().apply { put("enabled", if (on) 1 else 0) }, "key=?", arrayOf(key))
        if (!on) {
            // Не тримаємо тексти з вимкнених груп
            writableDatabase.execSQL(
                "UPDATE messages SET text='', sender='', processed=2 WHERE chat_key=? AND processed=0", arrayOf(key)
            )
        }
    }

    fun deleteChat(key: String) {
        writableDatabase.delete("messages", "chat_key=?", arrayOf(key))
        writableDatabase.delete("chats", "key=?", arrayOf(key))
    }

    // ---------- повідомлення ----------

    /** Необроблені повідомлення увімкнених груп, по чатах. */
    fun pending(): Map<Chat, List<Msg>> {
        val chats = chats().filter { it.enabled }.associateBy { it.key }
        val out = LinkedHashMap<Chat, MutableList<Msg>>()
        readableDatabase.rawQuery(
            "SELECT id, chat_key, sender, text, ts FROM messages WHERE processed=0 ORDER BY ts", null
        ).use { c ->
            while (c.moveToNext()) {
                val chat = chats[c.getString(1)] ?: continue
                out.getOrPut(chat) { ArrayList() } += Msg(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))
            }
        }
        return out
    }

    fun pendingCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM messages m JOIN chats c ON c.key=m.chat_key WHERE m.processed=0 AND c.enabled=1", null
    ).use { it.moveToFirst(); it.getInt(0) }

    fun markProcessed(ids: List<Long>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.chunked(500).forEach { part ->
                db.execSQL("UPDATE messages SET processed=1 WHERE id IN (${part.joinToString(",")})")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Прибирає старі повідомлення: оброблені — через 3 дні, всі — через 10. */
    fun cleanup() {
        val now = System.currentTimeMillis()
        writableDatabase.delete("messages", "processed<>0 AND ts<?", arrayOf((now - 3 * 86_400_000L).toString()))
        writableDatabase.delete("messages", "ts<?", arrayOf((now - 10 * 86_400_000L).toString()))
    }

    // ---------- справи ----------

    private val itemSelect = """SELECT i.id, i.chat_key, COALESCE(c.title, i.chat_key), COALESCE(c.app, ''),
        i.category, i.title, i.details, i.deadline, i.created_at, i.done
        FROM items i LEFT JOIN chats c ON c.key=i.chat_key"""

    private fun readItems(sql: String, args: Array<String>?): List<Item> {
        val out = ArrayList<Item>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out += Item(
                c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4),
                c.getString(5), c.getString(6), c.getString(7), c.getLong(8), c.getInt(9) == 1,
            )
        }
        return out
    }

    fun items(): List<Item> = readItems("$itemSelect ORDER BY i.created_at DESC LIMIT 300", null)

    fun item(id: Long): Item? = readItems("$itemSelect WHERE i.id=?", arrayOf(id.toString())).firstOrNull()

    /** Відкриті справи за останні 30 днів — щоб AI не дублював і міг оновлювати. */
    fun openItems(): List<Item> = readItems(
        "$itemSelect WHERE i.done=0 AND i.created_at>? ORDER BY i.created_at DESC LIMIT 40",
        arrayOf((System.currentTimeMillis() - 30 * 86_400_000L).toString()),
    )

    fun addItem(chatKey: String, f: Found, createdAt: Long = System.currentTimeMillis(), done: Boolean = false): Long =
        writableDatabase.insert("items", null, ContentValues().apply {
            put("chat_key", chatKey); put("category", f.category); put("title", f.title)
            put("details", f.details); put("deadline", f.deadline); put("created_at", createdAt)
            put("done", if (done) 1 else 0)
        })

    fun updateItem(id: Long, f: Found) {
        writableDatabase.update("items", ContentValues().apply {
            put("category", f.category); put("title", f.title); put("details", f.details); put("deadline", f.deadline)
            put("reminded", null as String?)
        }, "id=?", arrayOf(id.toString()))
    }

    fun setDone(id: Long, done: Boolean) {
        writableDatabase.update("items", ContentValues().apply { put("done", if (done) 1 else 0) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteItem(id: Long) {
        writableDatabase.delete("items", "id=?", arrayOf(id.toString()))
    }

    /** Невиконані справи з дедлайном на дату, про які ще не нагадували сьогодні. */
    fun dueOn(date: String, today: String): List<Item> =
        readItems("$itemSelect WHERE i.done=0 AND i.deadline=? AND COALESCE(i.reminded,'')<>?", arrayOf(date, today))

    fun setReminded(id: Long, today: String) {
        writableDatabase.update("items", ContentValues().apply { put("reminded", today) }, "id=?", arrayOf(id.toString()))
    }
}
