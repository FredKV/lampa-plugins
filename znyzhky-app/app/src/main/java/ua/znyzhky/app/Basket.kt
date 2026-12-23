package ua.znyzhky.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/** Товар, знайдений для пункту кошика. Ціни в гривнях. */
data class Offer(
    val id: String,          // мережа:код товару
    val chain: String,
    val title: String,
    val price: Double,
    val oldPrice: Double,    // 0 — без знижки
    val size: String,        // «300 г», «1 л», «кг» — для показу
    val perUnit: Double,     // ціна за кг / л / шт, 0 — невідомо
    val per: String,         // «кг», «л», «шт» або ""
    val image: String,
    val url: String,
) {
    val percent: Int get() = if (oldPrice > price && price > 0) Math.round(100 * (1 - price / oldPrice)).toInt() else 0

    fun toJson() = JSONObject().put("id", id).put("chain", chain).put("title", title).put("price", price).put("old", oldPrice)
        .put("size", size).put("pu", perUnit).put("per", per).put("img", image).put("url", url)

    companion object {
        fun fromJson(o: JSONObject) = Offer(
            o.getString("id"), o.getString("chain"), o.getString("title"), o.getDouble("price"), o.optDouble("old", 0.0),
            o.optString("size"), o.optDouble("pu", 0.0), o.optString("per"), o.optString("img"), o.optString("url"),
        )
    }
}

/** Пункт кошика: що шукаємо, що знайшли і що обрав користувач. */
data class BasketItem(
    val id: String,
    val query: String,
    val done: Boolean = false,
    val note: String = "",            // кількість зі списку: «300 г», «1 шт»
    val pick: Offer? = null,          // вибір користувача; null — найдешевше автоматично
    val offers: List<Offer> = emptyList(),
    val checked: Long = 0,            // коли шукали; 0 — ще ні
) {
    /** Найкращі збіги (назва починається з запиту) і схожі товари, кожні від найдешевшого. */
    val ranked: Pair<List<Offer>, List<Offer>> get() = Basket.rank(query, offers)
    val cheapest: Offer? get() = ranked.first.firstOrNull() ?: ranked.second.firstOrNull()
    /** Вибраний товар з актуальною ціною; якщо його вже нема — null. */
    val chosen: Offer? get() = if (pick == null) cheapest else offers.firstOrNull { it.id == pick.id }
    val pickMissing: Boolean get() = pick != null && checked > 0 && offers.none { it.id == pick.id }

    fun toJson() = JSONObject().put("id", id).put("q", query).put("done", done).put("t", checked).put("note", note)
        .put("pick", pick?.toJson()).put("offers", JSONArray().apply { offers.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): BasketItem {
            val a = o.optJSONArray("offers") ?: JSONArray()
            return BasketItem(
                o.getString("id"), o.getString("q"), o.optBoolean("done"),
                o.optString("note"),
                o.optJSONObject("pick")?.let { Offer.fromJson(it) },
                (0 until a.length()).map { Offer.fromJson(a.getJSONObject(it)) }, o.optLong("t"),
            )
        }
    }
}

/** Пошук і порівняння цін для кошика. Чисті функції — легко тестувати. */
object Basket {
    private val reSize = Regex("""(\d+(?:[.,]\d+)?)\s*(кг|гр|г|мл|л|шт)(?![а-яіїєґa-z])""", RegexOption.IGNORE_CASE)

    /** Розмір із тексту: «Оливки 300г» → 300 г. Повертає (кількість у кг/л/шт, позначка, підпис). */
    fun size(text: String): Triple<Double, String, String>? {
        val m = reSize.findAll(text.lowercase()).lastOrNull() ?: return null
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (n <= 0) return null
        val u = m.groupValues[2]
        val label = "${Fmt.num(n)} ${if (u == "гр") "г" else u}"
        return when (u) {
            "кг" -> Triple(n, "кг", label)
            "г", "гр" -> Triple(n / 1000, "кг", label)
            "л" -> Triple(n, "л", label)
            "мл" -> Triple(n / 1000, "л", label)
            else -> Triple(n, "шт", label)
        }
    }

    fun offer(id: String, chain: String, title: String, price: Double, old: Double, sizeText: String, byKg: Boolean, image: String, url: String): Offer {
        val s = if (byKg) null else size(sizeText) ?: size(title)
        return Offer(
            id, chain, title, price, if (old > price) old else 0.0,
            size = if (byKg) "кг" else s?.third.orEmpty(),
            perUnit = if (byKg) price else s?.let { price / it.first } ?: 0.0,
            per = if (byKg) "кг" else s?.second.orEmpty(),
            image = image, url = url,
        )
    }

    // ---------- Збіг назви із запитом ----------

    private fun words(s: String) = Filter.norm(s).split(Regex("[^\\p{L}\\p{N}%']+")).filter { it.isNotBlank() }
    private val stop = setOf("для", "з", "із", "зі", "та", "і", "й", "в", "у", "на", "до", "від", "без", "по")
    private fun keyWords(s: String) = words(s).filter { it !in stop }.ifEmpty { words(s) }

    /** Основа слова без закінчення: «оливки» → «оливк», «яйця» → «яйц». */
    fun stem(w: String): String {
        var s = w
        var cut = 0
        while (s.length > 3 && cut < 2 && s.last() in "аеєиіїоуюяьй") { s = s.dropLast(1); cut++ }
        // «гречк» → «греч» (гречана), «оливк» → «олив» (оливкова): суфікс -к- після приголосної
        if (s.length >= 5 && s.last() == 'к' && s[s.length - 2] !in "аеєиіїоуюя") s = s.dropLast(1)
        // прикметник від іменника: «сміттєві» → «смітт» (сміття), «овочева» → «овоч»
        if (s.length >= 6 && (s.endsWith("єв") || s.endsWith("ев") || s.endsWith("ов"))) s = s.dropLast(2)
        return s
    }

    /** Закінчення для коротких слів: «сир» → сири, сиру, сирок, але не «сироп». */
    private val shortEnds = setOf("", "а", "и", "і", "у", "ю", "я", "е", "ом", "ок", "ки", "ку", "ах", "ів", "ці")

    /** Чергування в корені: «курки» — «куряче», «курятина». */
    private val alt = mapOf("курк" to listOf("куряч", "курят", "курин", "курч"), "кур" to listOf("куряч", "курят", "курин", "курч"))

    private val lat = mapOf('а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'є' to "e", 'ж' to "zh", 'з' to "z",
        'и' to "i", 'і' to "i", 'ї' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
        'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ю' to "u", 'я' to "a")

    /** Приголосні латиницею: «кітікет» і «kitekat» → «ktkt». */
    private fun skeleton(w: String) = w.map { lat[it] ?: it.toString() }.joinToString("")
        .replace("ch", "c").replace("sh", "s").replace("zh", "z").replace("x", "ks").filter { it in "bcdfgjklmnpqrstvwxz" }

    private fun hit(word: String, q: String): Boolean {
        val st = stem(q)
        if (alt[st]?.any { word.startsWith(it) } == true) return true
        // бренд латиницею на кирилицю: «кітікет» → Kitekat, «фелікс» → Felix
        if (word.first() in 'a'..'z' && q.first() !in 'a'..'z') {
            val a = skeleton(st); val b = skeleton(word)
            return a.length >= 3 && a == b
        }
        return if (st.length <= 3) word == q || (word.startsWith(st) && word.substring(st.length) in shortEnds) else word.startsWith(st)
    }

    private val leading = setOf("крупа", "крупи")

    /** 2 — назва починається із запиту, 1 — всі слова запиту є в назві, 0 — не те. */
    fun score(query: String, title: String): Int {
        val q = keyWords(query)
        if (q.isEmpty()) return 0
        val t = words(title)
        if (!q.all { w -> t.any { hit(it, w) } }) return 0
        // «Крупа гречана» — головне слово друге
        val head = t.dropWhile { it in leading }.firstOrNull() ?: return 1
        // «Паста томатна» на «томатна паста», «Пакети для сміття» на «сміттєві пакети»
        return if (q.any { hit(head, it) }) 2 else 1
    }

    /** М'якший збіг, коли точного нема: є головне слово і хоча б половина решти. */
    fun loose(query: String, title: String): Boolean {
        val q = keyWords(query)
        if (q.isEmpty()) return false
        val t = words(title)
        if (t.none { hit(it, q[0]) }) return false
        return q.count { w -> t.any { hit(it, w) } } * 3 >= q.size
    }

    /** Порядок «від найдешевшого»: за ціною за кг/л/шт, якщо відома в більшості, інакше за ціною. */
    fun cheapFirst(list: List<Offer>): List<Offer> {
        if (list.isEmpty()) return list
        val per = list.filter { it.perUnit > 0 }.groupingBy { it.per }.eachCount().maxByOrNull { it.value }
        if (per == null || per.value * 2 < list.size) return list.sortedBy { it.price }
        val (a, b) = list.partition { it.per == per.key && it.perUnit > 0 }
        // оптові упаковки (кетчуп 5 кг, 360 яєць) — у кінець, щоб не ставали «найдешевшими»
        val qty = a.map { it.price / it.perUnit }.sorted()
        val median = qty.getOrNull(qty.size / 2) ?: 0.0
        val (normal, bulk) = a.partition { qty.size < 4 || it.price / it.perUnit <= median * 3 + 0.001 }
        val byUnit = compareBy<Offer> { it.perUnit }.thenBy { it.price }
        return normal.sortedWith(byUnit) + b.sortedBy { it.price } + bulk.sortedWith(byUnit)
    }

    fun rank(query: String, offers: List<Offer>): Pair<List<Offer>, List<Offer>> {
        val scored = offers.map { it to score(query, it.title) }
        return cheapFirst(scored.filter { it.second == 2 }.map { it.first }) to cheapFirst(scored.filter { it.second < 2 }.map { it.first })
    }

    // ---------- Розбір відповідей магазинів ----------

    fun parseSilpoSearch(body: String): List<Offer> {
        val arr = JSONObject(body).optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.getJSONObject(i)
            val price = p.optDouble("price", 0.0)
            if (price <= 0 || p.optInt("stock", 1) <= 0) return@mapNotNull null
            val icon = p.optString("icon")
            offer(
                "silpo:${p.optString("externalProductId", p.optString("id"))}", Chains.SILPO, p.optString("title"),
                price, p.optDouble("oldPrice", 0.0).let { if (it.isNaN()) 0.0 else it },
                p.optString("displayRatio"), p.optString("ratio") == "кг",
                if (icon.isNotBlank()) "https://images.silpo.ua/products/300x300/webp/$icon" else "",
                "https://silpo.ua/product/${p.optString("slug")}",
            )
        }
    }

    fun parseZakazSearch(chain: String, body: String): List<Offer> {
        val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.getJSONObject(i)
            if (!p.optBoolean("in_stock", true) || p.optString("verbose_stock") == "not_in_stock") return@mapNotNull null
            val price = p.optDouble("price", 0.0) / 100
            if (price <= 0) return@mapNotNull null
            val d = p.optJSONObject("discount")
            val old = if (d != null && d.optBoolean("status")) d.optDouble("old_price", 0.0) / 100 else 0.0
            val byKg = p.optString("unit") == "kg"
            val vol = p.optDouble("volume", 0.0).let { if (it.isNaN()) 0.0 else it }
            val w = p.optDouble("weight", 0.0).let { if (it.isNaN()) 0.0 else it }
            val sizeText = when { vol > 0 -> "${Fmt.num(vol)} мл"; w > 0 -> "${Fmt.num(w)} г"; else -> "" }
            val title = p.optString("title")
            offer(
                "$chain:${p.optString("ean")}", chain, title, price, old,
                // у назві розмір точніший (zakaz інколи пише вагу банки разом із розсолом)
                if (size(title) != null) title else sizeText, byKg,
                p.optJSONObject("img")?.optString("s350x350").orEmpty(), p.optString("web_url"),
            )
        }
    }

    /** Акції мереж без пошуку по каталогу (АТБ, Епіцентр, Сімі). */
    fun fromDeal(d: Deal) = offer(d.id, d.chain, d.title, d.price, d.oldPrice, "${d.unit} ${d.title}", d.unit == "кг", d.image, d.url)

    /** Шукає товар у всіх увімкнених мережах. */
    fun search(query: String, prefs: Prefs, deals: List<Deal>, fetch: (String) -> String = Sources::get): List<Offer> =
        search(query, Chains.withData.map { it.key }.filter { prefs.enabled(it) && prefs.shown(it) }.toSet(), prefs.silpoBranch, deals, fetch)

    fun search(query: String, on: Set<String>, branch: String, deals: List<Deal>, fetch: (String) -> String = Sources::get): List<Offer> {
        var found = searchOnce(query, query, on, branch, deals, fetch)
        // довгий запит («Кріт для чищення стоків») магазини не розуміють — пробуємо коротше
        val kw = keyWords(query)
        val shorter = if (kw.size < 2) emptyList() else
            (listOfNotNull(if (kw.size > 2) kw.take(2).joinToString(" ") else null) + kw.drop(1).map { stem(it) } + kw[0]).take(4)
        for (sq in shorter) {
            if (found.count { score(query, it.title) > 0 } >= 3) break
            found = (found + try { searchOnce(sq, query, on, branch, emptyList(), fetch) } catch (e: Exception) { emptyList() }).distinctBy { it.id }
        }
        return found
    }

    private fun searchOnce(sent: String, query: String, on: Set<String>, branch: String, deals: List<Deal>, fetch: (String) -> String): List<Offer> {
        val q = URLEncoder.encode(sent.trim(), "UTF-8")
        val jobs = ArrayList<java.util.concurrent.Future<List<Offer>>>()
        if (Chains.SILPO in on) jobs += Sources.pool.submit<List<Offer>> {
            parseSilpoSearch(fetch("https://sf-ecom-api.silpo.ua/v1/uk/branches/$branch/products?limit=60&offset=0" +
                "&deliveryType=SelfPickup&includeChildCategories=true&inStock=true&search=$q"))
        }
        for ((chain, store) in Chains.zakazStores) if (chain in on) jobs += Sources.pool.submit<List<Offer>> {
            parseZakazSearch(chain, fetch("https://stores-api.zakaz.ua/stores/$store/products/search/?q=$q&per_page=60"))
        }
        val local = deals.filter { it.chain in on && it.chain !in Chains.stockChecked && loose(query, it.title) }.map { fromDeal(it) }
        var failed = 0
        val got = jobs.flatMap { f -> try { Sources.await(f) } catch (e: Exception) { failed++; emptyList() } }
        if (failed == jobs.size && jobs.isNotEmpty() && local.isEmpty()) throw RuntimeException("no network")
        val all = (got + local).distinctBy { it.id }
        val strict = all.filter { score(query, it.title) > 0 }
        // нічого точного («Корм кітікету», «Кріт для стоків») — беремо схоже, хай людина вибере сама
        return if (strict.size >= 3) strict else (strict + all.filter { it !in strict && loose(query, it.title) })
    }

    /** «оливки, сир\nмолоко» → три пункти (лише назви). */
    fun split(text: String): List<String> = parse(text).map { it.first }

    private val reBullet = Regex("""^[\s☐☑☒✅✔✓□■▢◻◽⬜○●•·\-–—*+>]+|^\[[ xXх]?]|^\d{1,3}[.)]\s+""")
    private val reQty = Regex("""\s+[—–-]\s+|\s*[(:]\s*|\s+(?=\d+(?:[.,]\d+)?\s*(?:шт|кг|г|гр|л|мл|уп|пач|ст\.?\s?л|ч\.?\s?л)(?!\p{L}))""")
    private val reJunk = Regex("""список\s+покупок|^надіслано\s|^sent\s+from|^відправлено\s|^shopping\s+list""")

    /**
     * Розбирає список із нотаток чи месенджера: «☐ Капуста квашена — 300 г» → («Капуста квашена», «300 г»).
     * Заголовки, «Надіслано з…» і порожні рядки пропускає; кома теж ділить (крім «2,5%»).
     */
    fun parse(text: String): List<Pair<String, String>> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val parts = lines.flatMap { it.split(Regex("[;]|(?<!\\d),|,(?!\\d)")) }
        val out = ArrayList<Pair<String, String>>()
        for (raw in parts) {
            var line = raw.trim()
            while (true) { val n = line.replace(reBullet, "").trim(); if (n == line) break; line = n }
            if (line.isEmpty() || reJunk.containsMatchIn(line.lowercase()) || line.endsWith(":")) continue
            if (line.none { it.isLetter() }) continue
            val m = reQty.find(line)
            var name = if (m != null && m.range.first > 1) line.substring(0, m.range.first) else line
            var note = if (m != null && m.range.first > 1) line.substring(m.range.last + 1) else ""
            name = name.trim().trimEnd('.', ',', '-', '—', '–').trim()
            note = note.replace(Regex("""\s*\(.*$"""), "").trim()
            if (name.length < 2 || name.none { it.isLetter() }) continue
            out += name to note
        }
        // «Мочалки» і «Мочалка» — один пункт
        return out.distinctBy { (n, _) -> keyWords(n).joinToString(" ") { stem(it) } }
    }
}

/** Збережений кошик. */
class BasketRepo(ctx: Context) {
    private val file = File(ctx.filesDir, "basket.json")

    @Synchronized fun all(): List<BasketItem> = try {
        val a = JSONArray(file.readText()); (0 until a.length()).map { BasketItem.fromJson(a.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    @Synchronized fun save(list: List<BasketItem>) = file.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())

    @Synchronized fun add(queries: List<String>): List<BasketItem> = addParsed(queries.map { it to "" })

    @Synchronized fun addParsed(items: List<Pair<String, String>>): List<BasketItem> {
        val cur = all()
        val fresh = items.filter { (q, _) -> cur.none { it.query.equals(q, true) } }
            .map { (q, n) -> BasketItem(java.util.UUID.randomUUID().toString(), q, note = n) }
        save(cur + fresh)
        return fresh
    }

    @Synchronized fun update(id: String, f: (BasketItem) -> BasketItem) = save(all().map { if (it.id == id) f(it) else it })
    @Synchronized fun remove(id: String) = save(all().filterNot { it.id == id })
    @Synchronized fun clearDone() = save(all().filterNot { it.done })
}
