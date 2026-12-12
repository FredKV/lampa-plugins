package ua.znyzhky.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Завантаження акцій із сайтів мереж. Парсери відокремлені від мережі, щоб їх можна було тестувати. */
object Sources {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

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
        for (page in 1..maxPages) {
            val body = fetch("https://stores-api.zakaz.ua/stores/$store/products/filter_by_category/promotions/?per_page=100&page=$page")
            val (deals, total) = parseZakaz(chain, body)
            out += deals
            if (deals.isEmpty() || page * 100 >= total) break
        }
        return out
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
        for (page in 0 until maxPages) {
            val url = "https://sf-ecom-api.silpo.ua/v1/uk/branches/$branch/products?limit=100&offset=${page * 100}" +
                "&deliveryType=SelfPickup&includeChildCategories=true&sortBy=popularity&sortDirection=desc&inStock=true&mustHavePromotion=true"
            val (deals, total) = parseSilpo(fetch(url))
            out += deals
            if ((page + 1) * 100 >= total) break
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
        val out = LinkedHashMap<String, Deal>()
        for ((section, pages) in atbSections) {
            val n = (pages * pageFactor).toInt().coerceAtLeast(1)
            for (page in 1..n) {
                val html = fetch("https://www.atbmarket.com/promo/$section" + if (page > 1) "?page=$page" else "")
                val deals = parseAtb(html)
                if (deals.isEmpty()) break
                deals.forEach { out.putIfAbsent(it.id, it) }
                if (!html.contains("page=${page + 1}")) break
            }
        }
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

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
