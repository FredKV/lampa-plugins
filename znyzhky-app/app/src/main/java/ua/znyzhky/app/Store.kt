package ua.znyzhky.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Налаштування. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var auto: Boolean get() = p.getBoolean("auto", true); set(v) = p.edit().putBoolean("auto", v).apply()
    var hours: Int get() = p.getInt("hours", 6); set(v) = p.edit().putInt("hours", v).apply()
    var wifiOnly: Boolean get() = p.getBoolean("wifi", false); set(v) = p.edit().putBoolean("wifi", v).apply()
    var notifyWatch: Boolean get() = p.getBoolean("nwatch", true); set(v) = p.edit().putBoolean("nwatch", v).apply()
    var notifyBig: Boolean get() = p.getBoolean("nbig", true); set(v) = p.edit().putBoolean("nbig", v).apply()
    var bigPercent: Int get() = p.getInt("bigp", 50); set(v) = p.edit().putInt("bigp", v).apply()
    var silpoBranch: String get() = p.getString("silpo", Chains.silpoBranches[0].first)!!; set(v) = p.edit().putString("silpo", v).apply()
    /** Обсяг завантаження: 0 — швидко, 1 — звичайно, 2 — все. */
    /** Лише мережі з перевіреною наявністю у Франківську. */
    var onlyInStock: Boolean get() = p.getBoolean("only_stock2", false); set(v) = p.edit().putBoolean("only_stock2", v).apply()
    fun shown(key: String) = !onlyInStock || key in Chains.stockChecked
    var depth: Int get() = p.getInt("depth", 1); set(v) = p.edit().putInt("depth", v).apply()
    var readAllApps: Boolean get() = p.getBoolean("allapps", true); set(v) = p.edit().putBoolean("allapps", v).apply()
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()
    /** Колір акценту: завжди графіт. */
    val accent: String get() = "graphite"

    fun enabled(chain: String) = p.getBoolean("on_$chain", true)
    fun setEnabled(chain: String, on: Boolean) = p.edit().putBoolean("on_$chain", on).apply()

    var lastUpdate: Long get() = p.getLong("last", 0); set(v) = p.edit().putLong("last", v).apply()
    var lastError: String get() = p.getString("err", "")!!; set(v) = p.edit().putString("err", v).apply()
}

/** Збережені акції, список стеження та «вже бачені» товари. */
class Repo(private val ctx: Context) {
    private val dealsFile = File(ctx.filesDir, "deals.json")
    private val seenFile = File(ctx.filesDir, "seen.json")
    private val watchFile = File(ctx.filesDir, "watch.json")
    private val favFile = File(ctx.filesDir, "fav.json")

    fun deals(): List<Deal> = try {
        if (!dealsFile.exists()) emptyList() else {
            val keys = Chains.withData.map { it.key }.toSet()
            Deal.listFromJson(JSONArray(dealsFile.readText())).filter { it.chain in keys }
        }
    } catch (_: Exception) { emptyList() }

    private fun saveDeals(list: List<Deal>) {
        val tmp = File(ctx.filesDir, "deals.tmp")
        tmp.writeText(Deal.listToJson(list).toString()); tmp.renameTo(dealsFile)
    }

    fun watch(): List<String> = readList(watchFile)
    fun setWatch(list: List<String>) = writeList(watchFile, list)
    fun addWatch(word: String) { val w = word.trim(); if (w.length >= 2 && watch().none { it.equals(w, true) }) setWatch(watch() + w) }
    fun removeWatch(word: String) = setWatch(watch().filterNot { it == word })

    private val chanFile = File(ctx.filesDir, "channels.json")
    fun myChannels(): List<StoreChannel> = try {
        if (!chanFile.exists()) emptyList() else JSONArray(chanFile.readText()).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { StoreChannel(it.getString("s"), it.getString("k"), it.getString("u")) }
        }
    } catch (_: Exception) { emptyList() }
    private fun saveChannels(l: List<StoreChannel>) =
        chanFile.writeText(JSONArray().apply { l.forEach { put(JSONObject().put("s", it.store).put("k", it.kind).put("u", it.url)) } }.toString())
    fun addChannel(store: String, url: String) {
        val u = url.trim().let { if (it.startsWith("http")) it else "https://$it" }
        saveChannels(myChannels() + StoreChannel(store.trim(), Channels.kindOf(u), u))
    }
    fun removeChannel(c: StoreChannel) = saveChannels(myChannels().filterNot { it == c })

    fun favorites(): Map<String, Deal> = try {
        if (favFile.exists()) Deal.listFromJson(JSONArray(favFile.readText())).associateBy { it.id } else emptyMap()
    } catch (_: Exception) { emptyMap() }
    fun toggleFav(d: Deal) {
        val m = favorites().toMutableMap()
        if (m.remove(d.id) == null) m[d.id] = d
        favFile.writeText(Deal.listToJson(m.values.toList()).toString())
    }

    private val hiddenFile = File(ctx.filesDir, "hidden.json")
    /** Товари, які користувач змахнув уліво: більше не показуємо. */
    fun hidden(): Set<String> = readList(hiddenFile).toSet()
    fun hide(id: String) = writeList(hiddenFile, (readList(hiddenFile) + id).distinct())
    fun unhide(id: String) = writeList(hiddenFile, readList(hiddenFile) - id)
    fun clearHidden() = writeList(hiddenFile, emptyList())
    fun addFav(d: Deal) { if (!favorites().containsKey(d.id)) toggleFav(d) }

    private fun readList(f: File) = try {
        if (f.exists()) JSONArray(f.readText()).let { a -> (0 until a.length()).map { a.getString(it) } } else emptyList()
    } catch (_: Exception) { emptyList() }
    private fun writeList(f: File, l: List<String>) = f.writeText(JSONArray(l).toString())

    /** Результат оновлення: нові товари, яких не було в попередньому завантаженні. */
    data class Result(val total: Int, val fresh: List<Deal>, val errors: List<String>)

    /**
     * Завантажує всі ввімкнені мережі. Якщо мережа не відповіла — лишаємо її старі дані.
     */
    /** progress(готово, усього, мережі, що ще вантажаться). Мережі вантажаться одночасно. */
    fun refresh(prefs: Prefs, progress: (Int, Int, List<String>, Int) -> Unit = { _, _, _, _ -> }): Result {
        val old = deals()
        val pages = when (prefs.depth) { 0 -> 3; 2 -> 40; else -> 12 }
        val factor = when (prefs.depth) { 0 -> 0.3; 2 -> 3.0; else -> 1.0 }
        val chains = Chains.withData.filter { prefs.enabled(it.key) && prefs.shown(it.key) }
        val pending = java.util.Collections.synchronizedList(chains.map { it.name }.toMutableList())
        var done = 0
        var found = 0
        progress(0, chains.size, pending.toList(), 0)
        val tasks = chains.map { c ->
            c to Sources.pool.submit<List<Deal>> {
                try {
                    val got = when (c.key) {
                        Chains.SILPO -> Sources.silpo(prefs.silpoBranch, pages)
                        Chains.ATB -> Sources.atb(pageFactor = factor)
                        Chains.EPICENTR -> Sources.epicentr((pages / 2).coerceAtLeast(1))
                        Chains.SIMI -> Sources.simi()
                        else -> Sources.zakaz(c.key, pages)
                    }
                    if (got.isEmpty()) throw RuntimeException("порожня відповідь")
                    synchronized(pending) { found += got.size }
                    got
                } finally {
                    synchronized(pending) { pending.remove(c.name); done++; progress(done, chains.size, pending.toList(), found) }
                }
            }
        }
        val all = ArrayList<Deal>()
        val errors = ArrayList<String>()
        for ((c, f) in tasks) {
            try { all += Sources.await(f) } catch (e: Exception) {
                errors += c.name
                all += old.filter { it.chain == c.key }
            }
        }
        val unique = all.distinctBy { it.id }
        val prevSeen = readSeen()
        val fresh = if (prevSeen.isEmpty()) emptyList() else unique.filter { it.id !in prevSeen }
        saveDeals(unique)
        writeSeen(prevSeen + unique.map { it.id })
        prefs.lastUpdate = System.currentTimeMillis()
        prefs.lastError = errors.joinToString(", ")
        return Result(unique.size, fresh, errors)
    }

    /** «Бачені» id з датою, щоб старі записи очищались через 60 днів. */
    private fun readSeen(): Set<String> = try {
        if (!seenFile.exists()) emptySet() else {
            val o = JSONObject(seenFile.readText()); val limit = System.currentTimeMillis() - 60L * 86400000
            o.keys().asSequence().filter { o.getLong(it) > limit }.toSet()
        }
    } catch (_: Exception) { emptySet() }

    private fun writeSeen(ids: Set<String>) {
        val now = System.currentTimeMillis()
        val prev = try { if (seenFile.exists()) JSONObject(seenFile.readText()) else JSONObject() } catch (_: Exception) { JSONObject() }
        val o = JSONObject()
        for (id in ids) o.put(id, if (prev.has(id)) prev.getLong(id) else now)
        seenFile.writeText(o.toString())
    }
}

/** Пошук і фільтри — чисті функції, щоб легко тестувати. */
object Filter {
    fun norm(s: String) = s.lowercase().replace('’', '\'').replace('ʼ', '\'').replace('ё', 'е').replace('ґ', 'г')

    /** Усі слова запиту мають бути в назві. */
    fun matches(d: Deal, query: String): Boolean {
        val words = norm(query).split(' ', ',').filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val t = norm(d.title)
        return words.all { t.contains(it) }
    }

    const val SORT_PERCENT = 0; const val SORT_SAVING = 1; const val SORT_PRICE = 2

    fun apply(list: List<Deal>, query: String, chain: String?, cat: String?, minPercent: Int, sort: Int): List<Deal> {
        val f = list.filter {
            (chain == null || it.chain == chain) && (cat == null || it.category == cat) &&
                it.percent >= minPercent && matches(it, query)
        }
        return when (sort) {
            SORT_SAVING -> f.sortedByDescending { it.saving }
            SORT_PRICE -> f.sortedBy { it.price }
            else -> f.sortedWith(compareByDescending<Deal> { it.percent }.thenBy { it.price })
        }
    }

    fun watchMatches(list: List<Deal>, words: List<String>): Map<String, List<Deal>> =
        words.associateWith { w -> list.filter { matches(it, w) }.sortedByDescending { it.percent } }
}
