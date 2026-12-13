package ua.znyzhky.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Завантаження акцій із сайтів мереж. Парсери відокремлені від мережі, щоб їх можна було тестувати. */
object Sources {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    /** Потоки для паралельних запитів (мережі й сторінки одночасно). */
    val pool: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newCachedThreadPool()
    private const val BATCH = 3

    fun <T> await(f: java.util.concurrent.Future<T>): T =
        try { f.get() } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause ?: e) }

    /**
     * Сторінки first..last пачками по [BATCH] одночасно. handle(сторінка, текст) повертає false, щоб зупинитись;
     * текст null — сторінка не завантажилась (крім першої: тоді помилка йде далі).
     */
    fun pages(first: Int, last: Int, url: (Int) -> String, fetch: (String) -> String, handle: (Int, String?) -> Boolean) {
        var p = first
        while (p <= last) {
            val batch = (p..minOf(last, p + BATCH - 1)).toList()
            val futures = batch.map { i -> pool.submit<String> { fetch(url(i)) } }
            val bodies = futures.mapIndexed { k, f ->
                try { await(f) } catch (e: Exception) { if (batch[k] == first) throw e else null }
            }
            for ((k, i) in batch.withIndex()) if (!handle(i, bodies[k])) { futures.forEach { it.cancel(true) }; return }
            p += BATCH
        }
    }

    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "uk")
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    // ---------- zakaz.ua: Metro, Таврія В, WineTime ----------

    fun zakaz(chain: String, maxPages: Int, fetch: (String) -> String = ::get): List<Deal> {
        val store = Chains.zakazStores[chain] ?: return emptyList()
        val out = ArrayList<Deal>()
        pages(1, maxPages, { "https://stores-api.zakaz.ua/stores/$store/products/filter_by_category/promotions/?per_page=100&page=$it" }, fetch) { page, body ->
            if (body == null) return@pages false
            val (deals, total) = parseZakaz(chain, body)
            out += deals
            deals.isNotEmpty() && page * 100 < total
        }
        return out.distinctBy { it.id }
    }

    fun parseZakaz(chain: String, body: String): Pair<List<Deal>, Int> {
        val o = JSONObject(body)
        val arr = o.optJSONArray("results") ?: return emptyList<Deal>() to 0
        val list = ArrayList<Deal>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val d = p.optJSONObject("discount") ?: continue
            if (!d.optBoolean("status")) continue
            val price = p.optDouble("price", 0.0) / 100
            val old = d.optDouble("old_price", 0.0) / 100
            if (old <= price || price <= 0) continue
            val due = d.optString("due_date", "")  // 2026-12-14
            val until = if (due.length >= 10) "до ${due.substring(8, 10)}.${due.substring(5, 7)}" else ""
            val unit = when (p.optString("unit")) { "kg" -> "кг"; else -> "шт" }
            val title = p.optString("title")
            list += Deal(
                id = "$chain:${p.optString("ean")}",
                chain = chain, title = title, price = price, oldPrice = old, unit = unit, until = until,
                image = p.optJSONObject("img")?.optString("s350x350").orEmpty(),
                url = p.optString("web_url"),
                category = Cats.classify(title, p.optString("category_id")),
            )
        }
        return list to o.optInt("count", list.size)
    }

    // ---------- Сільпо ----------

    fun silpo(branch: String, maxPages: Int, fetch: (String) -> String = ::get): List<Deal> {
        val out = ArrayList<Deal>()
        val url = { page: Int -> "https://sf-ecom-api.silpo.ua/v1/uk/branches/$branch/products?limit=100&offset=${page * 100}" +
            "&deliveryType=SelfPickup&includeChildCategories=true&sortBy=popularity&sortDirection=desc&inStock=true&mustHavePromotion=true" }
        pages(0, maxPages - 1, url, fetch) { page, body ->
            if (body == null) return@pages false
            val (deals, total) = parseSilpo(body)
            out += deals
            (page + 1) * 100 < total
        }
        return out.distinctBy { it.id }
    }

    fun parseSilpo(body: String): Pair<List<Deal>, Int> {
        val o = JSONObject(body)
        val arr = o.optJSONArray("items") ?: return emptyList<Deal>() to 0
        val list = ArrayList<Deal>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val price = p.optDouble("price", 0.0)
            val old = p.optDouble("oldPrice", 0.0)
            if (old <= price || price <= 0) continue
            val ratio = p.optString("ratio")
            val shown = p.optString("displayRatio")
            val unit = if (ratio == "шт" && shown.isNotBlank()) shown else ratio.ifBlank { "шт" }
            val title = p.optString("title")
            val icon = p.optString("icon")
            list += Deal(
                id = "silpo:${p.optString("externalProductId", p.optString("id"))}",
                chain = Chains.SILPO, title = title, price = price, oldPrice = old, unit = unit, until = "",
                image = if (icon.isNotBlank()) "https://images.silpo.ua/products/300x300/webp/$icon" else "",
                url = "https://silpo.ua/product/${p.optString("slug")}",
                category = Cats.classify(title, p.optString("sectionSlug")),
            )
        }
        return list to o.optInt("total", list.size)
    }

    // ---------- АТБ (HTML сторінки акцій) ----------

    val atbSections = listOf("economy" to 10, "znyzhky" to 10, "sale_tovari" to 8)

    fun atb(fetch: (String) -> String = ::get, pageFactor: Double = 1.0): List<Deal> {
        val sections = atbSections.map { (section, n) ->
            pool.submit<List<Deal>> {
                val got = ArrayList<Deal>()
                pages(1, (n * pageFactor).toInt().coerceAtLeast(1), { page -> "https://www.atbmarket.com/promo/$section" + if (page > 1) "?page=$page" else "" }, fetch) { page, html ->
                    val deals = if (html == null) emptyList() else parseAtb(html)
                    got += deals
                    deals.isNotEmpty() && html!!.contains("page=${page + 1}")
                }
                got
            }
        }
        val out = LinkedHashMap<String, Deal>()
        sections.forEach { f -> await(f).forEach { out.putIfAbsent(it.id, it) } }
        return out.values.toList()
    }

    private val reHref = Regex("""catalog-item__title[^>]*>\s*<a href="([^"]+)">([^<]+)</a>""")
    private val reImg = Regex("""<img src="([^"]+)" class="catalog-item__img"""")
    private val reTop = Regex("""<data value="([\d.]+)" class="product-price__top"""")
    private val reBottom = Regex("""<data value="([\d.]+)" class="product-price__bottom"""")
    private val reDate = Regex("""custom-product-label__date">\s*([^<]+?)\s*<""")
    private val reCat = Regex("""data-category="([^"]*)"""")
    private val reUnit = Regex("""product-price__unit">/([^<]+)<""")

    fun parseAtb(html: String): List<Deal> {
        val parts = html.split("<article class=\"")
        val list = ArrayList<Deal>()
        for (raw in parts.drop(1)) {
            val a = raw.substringBefore("</article>")
            val href = reHref.find(a) ?: continue
            val price = reTop.find(a)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val old = reBottom.find(a)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (old <= price) continue
            val path = href.groupValues[1]
            val title = unescape(href.groupValues[2]).trim()
            list += Deal(
                id = "atb:" + path.substringAfterLast('/'),
                chain = Chains.ATB, title = title, price = price, oldPrice = old,
                unit = reUnit.find(a)?.groupValues?.get(1)?.trim() ?: "шт",
                until = reDate.find(a)?.groupValues?.get(1)?.trim().orEmpty(),
                image = reImg.find(a)?.groupValues?.get(1).orEmpty(),
                url = "https://www.atbmarket.com$path",
                category = Cats.classify(title, reCat.find(a)?.groupValues?.get(1).orEmpty()),
            )
        }
        return list
    }

    // ---------- Аврора (avrora.ua, «Товари зі знижками») ----------

    fun avrora(maxPages: Int, fetch: (String) -> String = ::get): List<Deal> {
        val out = LinkedHashMap<String, Deal>()
        // 128 товарів на сторінку замість 48: утричі менше запитів.
        val url = { page: Int -> if (page == 1) "https://avrora.ua/vsi-tovary/?features_hash=92-Y&items_per_page=128"
            else "https://avrora.ua/vsi-tovary/page-$page/?features_hash=92-Y&items_per_page=128" }
        pages(1, maxPages, url, fetch) { page, html ->
            val deals = if (html == null) emptyList() else parseAvrora(html)
            val before = out.size
            deals.forEach { out.putIfAbsent(it.id, it) }
            deals.isNotEmpty() && out.size > before && html!!.contains("page-${page + 1}/")
        }
        return out.values.toList()
    }

    private fun num(s: String?) = s?.replace(Regex("[\\s\u00a0]"), "")?.replace(',', '.')?.toDoubleOrNull()

    fun parseAvrora(html: String): List<Deal> {
        val list = ArrayList<Deal>()
        for (m in Regex("""name="product_form_(\d+)"""").findAll(html)) {
            val id = m.groupValues[1]
            val a = html.substring(m.range.first, (m.range.first + 12000).coerceAtMost(html.length))
            val link = Regex("""<a href="([^"]+)" class="product-title" title="([^"]+)"""").find(a) ?: continue
            val old = num(Regex("""sec_list_price_$id" class="[^"]*">([\d\s.,\u00a0]+)<""").find(a)?.groupValues?.get(1)) ?: continue
            val price = num(Regex("""sec_discounted_price_$id" class="[^"]*">([\d\s.,\u00a0]+)<""").find(a)?.groupValues?.get(1)) ?: continue
            if (old <= price || price <= 0) continue
            val title = unescape(link.groupValues[2]).trim()
            val tag = Regex("""id="det_img_$id"[^>]*>""").find(html)?.value.orEmpty()
            val img = (Regex("""data-src="([^"]+)"""").find(tag) ?: Regex("""\ssrc="(https[^"]+)"""").find(tag))?.groupValues?.get(1).orEmpty()
            list += Deal("avrora:$id", Chains.AVRORA, title, price, old, "шт", "", img, link.groupValues[1], Cats.classify(title))
        }
        return list
    }

    // ---------- Сімі (Сім23): сторінка «Акції» ----------

    fun simi(fetch: (String) -> String = ::get): List<Deal> = parseSimi(fetch("https://simi.ua/promo"))

    fun parseSimi(html: String): List<Deal> {
        val list = ArrayList<Deal>()
        for (m in Regex("""<li class="promo-item[^"]*" data-id="([^"]+)"(.*?)</li>""", RegexOption.DOT_MATCHES_ALL).findAll(html)) {
            val id = m.groupValues[1]; val b = m.groupValues[2]
            val prices = Regex("""<p>\s*(\d+)\s*<span>(\d+)</span>""").findAll(b).map { "${it.groupValues[1]}.${it.groupValues[2]}".toDouble() }.toList()
            if (prices.size < 2) continue
            val (price, old) = prices[0] to prices[1]
            if (old <= price || price <= 0) continue
            val title = unescape(Regex("""<h4>(.*?)</h4>""", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.trim() ?: continue)
            val img = Regex("""data-src="([^"]+)"""").find(b)?.groupValues?.get(1).orEmpty()
            val until = Regex("""діє до <span>([^<]+)</span>""").find(b)?.groupValues?.get(1)?.let { "до $it" }.orEmpty()
            list += Deal("simi:$id", Chains.SIMI, title, price, old, "шт", until, img, "https://simi.ua/promo", Cats.classify(title))
        }
        return list.distinctBy { it.id }
    }

    // ---------- Цитрус (уцінка) ----------

    fun citrus(maxPages: Int, fetch: (String) -> String = ::get): List<Deal> {
        val out = java.util.Collections.synchronizedList(ArrayList<Deal>())
        val url = { page: Int -> if (page == 1) "https://citrus.ua/actions/z-ucinkoyu/" else "https://citrus.ua/actions/z-ucinkoyu/page_$page/" }
        pages(1, maxPages, url, fetch) { _, body ->
            if (body == null) return@pages false
            val deals = parseCitrus(body)
            out += deals
            deals.isNotEmpty()
        }
        return out.distinctBy { it.id }
    }

    fun parseCitrus(html: String): List<Deal> {
        val list = ArrayList<Deal>()
        val starts = Regex("""<a class="[^"]*MainProductCard-module__link[^"]*" href="([^"]+)" title="([^"]+)"""").findAll(html).toList()
        for ((k, m) in starts.withIndex()) {
            val end = if (k + 1 < starts.size) starts[k + 1].range.first else minOf(html.length, m.range.first + 20000)
            val b = html.substring(m.range.first, end)
            val old = Regex("""data-old-price="(\d+(?:\.\d+)?)"""").find(b)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val price = Regex("""data-price="(\d+(?:\.\d+)?)"""").find(b)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (old <= price || price <= 0) continue
            val href = m.groupValues[1]
            val title = unescape(m.groupValues[2]).trim()
            val img = Regex("""<img[^>]*src="(https://[^"]+)"""").find(b)?.groupValues?.get(1).orEmpty()
            list += Deal("citrus:$href", Chains.CITRUS, title, price, old, "шт", "", img, "https://citrus.ua$href", Cats.classify(title))
        }
        return list
    }

    // ---------- Епіцентр (сторінки «Чесна вигода» та «Уцінка») ----------

    val epicentrPages = listOf("chesna-vygoda", "utsenka")

    fun epicentr(maxPages: Int, fetch: (String) -> String = ::get): List<Deal> {
        val sections = epicentrPages.map { section ->
            pool.submit<List<Deal>> {
                val got = ArrayList<Deal>()
                pages(1, maxPages, { page -> "https://epicentrk.ua/ua/actions/$section.html" + if (page > 1) "?PAGEN_1=$page" else "" }, fetch) { _, html ->
                    val deals = if (html == null) emptyList() else parseEpicentr(html)
                    got += deals
                    deals.isNotEmpty()
                }
                got
            }
        }
        val out = LinkedHashMap<String, Deal>()
        sections.forEach { f -> await(f).forEach { out.putIfAbsent(it.id, it) } }
        return out.values.toList()
    }

    fun parseEpicentr(html: String): List<Deal> {
        val marks = Regex("data-product-picture").findAll(html).map { it.range.first }.toList()
        val list = ArrayList<Deal>()
        marks.forEachIndexed { i, start ->
            val tagStart = html.lastIndexOf("<a ", start)
            val href = Regex("""href="([^"]+)"""").find(html.substring(tagStart.coerceAtLeast(0), start))?.groupValues?.get(1) ?: return@forEachIndexed
            val seg = html.substring(start, if (i + 1 < marks.size) marks[i + 1] else (start + 15000).coerceAtMost(html.length))
            val title = Regex("""title="([^"]+)"""").find(html.substring(tagStart.coerceAtLeast(0), start))?.groupValues?.get(1)
                ?: Regex("""alt="([^"]+)"""").find(seg)?.groupValues?.get(1) ?: return@forEachIndexed
            val old = num(Regex("""data-product-price-old[^>]*>\s*<data content="([\d.]+)"""").find(seg)?.groupValues?.get(1)) ?: return@forEachIndexed
            val price = num(Regex("""title="ціна: ([\d.]+)""").find(seg)?.groupValues?.get(1)) ?: return@forEachIndexed
            if (old <= price || price <= 0) return@forEachIndexed
            val due = Regex("""priceValidUntil" content="(\d{4})-(\d{2})-(\d{2})""").find(seg)
            val t = unescape(title).trim()
            list += Deal("epicentr:" + href.substringAfterLast('/').removeSuffix(".html"), Chains.EPICENTR, t, price, old, "шт",
                if (due != null) "до ${due.groupValues[3]}.${due.groupValues[2]}" else "",
                Regex("""<img src="([^"]+)"""").find(seg)?.groupValues?.get(1).orEmpty(),
                if (href.startsWith("http")) href else "https://epicentrk.ua$href", Cats.classify(t))
        }
        return list
    }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
