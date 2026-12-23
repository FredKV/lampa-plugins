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

    fun toJson() = JSONObject().put("id", id).put("q", query).put("done", done).put("t", checked)
        .put("pick", pick?.toJson()).put("offers", JSONArray().apply { offers.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): BasketItem {
            val a = o.optJSONArray("offers") ?: JSONArray()
            return BasketItem(
                o.getString("id"), o.getString("q"), o.optBoolean("done"),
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

    /** Основа слова без закінчення: «оливки» → «оливк», «яйця» → «яйц». */
    fun stem(w: String): String {
        var s = w
        var cut = 0
        while (s.length > 3 && cut < 2 && s.last() in "аеєиіїоуюяьй") { s = s.dropLast(1); cut++ }
        // «гречк» → «греч» (гречана), «оливк» → «олив» (оливкова): суфікс -к- після приголосної
        if (s.length >= 5 && s.last() == 'к' && s[s.length - 2] !in "аеєиіїоуюя") s = s.dropLast(1)
        return s
    }

    /** Закінчення для коротких слів: «сир» → сири, сиру, сирок, але не «сироп». */
    private val shortEnds = setOf("", "а", "и", "і", "у", "ю", "я", "е", "ом", "ок", "ки", "ку", "ах", "ів", "ці")

    private fun hit(word: String, q: String): Boolean {
        val st = stem(q)
        return if (st.length <= 3) word == q || (word.startsWith(st) && word.substring(st.length) in shortEnds) else word.startsWith(st)
    }

    private val leading = setOf("крупа", "крупи")

    /** 2 — назва починається із запиту, 1 — всі слова запиту є в назві, 0 — не те. */
    fun score(query: String, title: String): Int {
        val q = words(query)
        if (q.isEmpty()) return 0
        val t = words(title)
        if (!q.all { w -> t.any { hit(it, w) } }) return 0
        // «Крупа гречана» — головне слово друге
        val head = t.dropWhile { it in leading }.firstOrNull() ?: return 1
        return if (hit(head, q[0])) 2 else 1
    }

    /** Порядок «від найдешевшого»: за ціною за кг/л/шт, якщо відома в більшості, інакше за ціною. */
    fun cheapFirst(list: List<Offer>): List<Offer> {
        if (list.isEmpty()) return list
        val per = list.filter { it.perUnit > 0 }.groupingBy { it.per }.eachCount().maxByOrNull { it.value }
        if (per == null || per.value * 2 < list.size) return list.sortedBy { it.price }
        val (a, b) = list.partition { it.per == per.key && it.perUnit > 0 }
        return a.sortedWith(compareBy<Offer> { it.perUnit }.thenBy { it.price }) + b.sortedBy { it.price }
    }

    fun rank(query: String, offers: List<Offer>): Pair<List<Offer>, List<Offer>> {
        val scored = offers.map { it to score(query, it.title) }
        return cheapFirst(scored.filter { it.second == 2 }.map { it.first }) to cheapFirst(scored.filter { it.second == 1 }.map { it.first })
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
    fun search(query: String, prefs: Prefs, deals: List<Deal>, fetch: (String) -> String = Sources::get): List<Offer> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val on = Chains.withData.map { it.key }.filter { prefs.enabled(it) && prefs.shown(it) }
        val jobs = ArrayList<java.util.concurrent.Future<List<Offer>>>()
        if (Chains.SILPO in on) jobs += Sources.pool.submit<List<Offer>> {
            parseSilpoSearch(fetch("https://sf-ecom-api.silpo.ua/v1/uk/branches/${prefs.silpoBranch}/products?limit=60&offset=0" +
                "&deliveryType=SelfPickup&includeChildCategories=true&inStock=true&search=$q"))
        }
        for ((chain, store) in Chains.zakazStores) if (chain in on) jobs += Sources.pool.submit<List<Offer>> {
            parseZakazSearch(chain, fetch("https://stores-api.zakaz.ua/stores/$store/products/search/?q=$q&per_page=60"))
        }
        val local = deals.filter { it.chain in on && it.chain !in Chains.stockChecked && score(query, it.title) > 0 }.map { fromDeal(it) }
        var failed = 0
        val got = jobs.flatMap { f -> try { Sources.await(f) } catch (e: Exception) { failed++; emptyList() } }
        if (failed == jobs.size && jobs.isNotEmpty() && local.isEmpty()) throw RuntimeException("no network")
        return (got + local).filter { score(query, it.title) > 0 }.distinctBy { it.id }
    }

    /** «оливки, сир\nмолоко» → три пункти. */
    fun split(text: String): List<String> =
        text.split(Regex("[\\n;]|(?<!\\d),|,(?!\\d)")).map { it.trim().trimStart('-', '•', '*', '–', '—', ' ').trim() }
            .filter { it.length >= 2 }.distinctBy { it.lowercase() }
}

/** Збережений кошик. */
class BasketRepo(ctx: Context) {
    private val file = File(ctx.filesDir, "basket.json")

    @Synchronized fun all(): List<BasketItem> = try {
        val a = JSONArray(file.readText()); (0 until a.length()).map { BasketItem.fromJson(a.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    @Synchronized fun save(list: List<BasketItem>) = file.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())

    @Synchronized fun add(queries: List<String>): List<BasketItem> {
        val cur = all()
        val fresh = queries.filter { q -> cur.none { it.query.equals(q, true) } }
            .map { BasketItem(java.util.UUID.randomUUID().toString(), it) }
        save(cur + fresh)
        return fresh
    }

    @Synchronized fun update(id: String, f: (BasketItem) -> BasketItem) = save(all().map { if (it.id == id) f(it) else it })
    @Synchronized fun remove(id: String) = save(all().filterNot { it.id == id })
    @Synchronized fun clearDone() = save(all().filterNot { it.done })
}
