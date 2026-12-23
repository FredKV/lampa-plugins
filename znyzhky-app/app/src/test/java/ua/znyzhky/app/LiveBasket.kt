package ua.znyzhky.app
import org.junit.Test
import java.net.URLEncoder
class LiveBasket {
    @Test fun search() {
        if (System.getenv("LIVE") == null) return
        val dump = org.json.JSONArray()
        for (query in listOf("оливки", "молоко", "яйця", "сир", "банани", "хліб", "кава", "філе куряче", "гречка", "масло вершкове")) {
            val q = URLEncoder.encode(query, "UTF-8")
            val got = ArrayList<Offer>()
            got += Basket.parseSilpoSearch(Sources.get("https://sf-ecom-api.silpo.ua/v1/uk/branches/${Chains.silpoBranches[0].first}/products?limit=60&offset=0&deliveryType=SelfPickup&includeChildCategories=true&inStock=true&search=$q"))
            for ((c, st) in Chains.zakazStores) got += Basket.parseZakazSearch(c, Sources.get("https://stores-api.zakaz.ua/stores/$st/products/search/?q=$q&per_page=60"))
            val (a, b) = Basket.rank(query, got.filter { Basket.score(query, it.title) > 0 })
            println("== $query: ${got.size} raw, ${a.size} best, ${b.size} similar")
            a.take(5).forEach { println("   ${it.chain} | ${it.title} | ${it.price} | ${it.size} | ${"%.0f".format(it.perUnit)}/${it.per}") }
            val all = (a + b)
            var item = BasketItem(query, query, offers = all.take(40), checked = System.currentTimeMillis())
            if (query == "оливки") item = item.copy(pick = a.getOrNull(6))
            if (query == "кава") item = item.copy(done = true)
            if (query in setOf("оливки", "молоко", "хліб", "банани", "гречка", "масло вершкове", "кава", "філе куряче")) dump.put(item.toJson())
            b.take(3).forEach { println("   ~ ${it.chain} | ${it.title} | ${it.price} | ${it.size}") }
        }
            System.getenv("BASKET_OUT")?.let { java.io.File(it).writeText(dump.toString()) }
    }
}
