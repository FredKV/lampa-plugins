package ua.znyzhky.app
import org.junit.Test
import java.net.URLEncoder
class LiveBasket {
    @Test fun search() {
        if (System.getenv("LIVE") == null) return
        val dump = org.json.JSONArray()
        for (query in (System.getenv("QF")?.let { java.io.File(it).readText(Charsets.UTF_8).split("|") } ?: listOf("оливки", "молоко", "яйця", "сир", "банани", "хліб", "кава", "філе куряче", "гречка", "масло вершкове"))) {
            val got = Basket.search(query, Chains.withData.map { it.key }.toSet() - Chains.ATB - Chains.EPICENTR - Chains.SIMI, Chains.silpoBranches[0].first, emptyList())
            val (a, b) = Basket.rank(query, got)
            println("== $query: ${got.size} raw, ${a.size} best, ${b.size} similar")
            a.take(5).forEach { println("   ${it.chain} | ${it.title} | ${it.price} | ${it.size} | ${"%.0f".format(it.perUnit)}/${it.per}") }
            val all = (a + b)
            var item = BasketItem(query, query, offers = all.take(40), checked = System.currentTimeMillis())
            if (query == "оливки") item = item.copy(pick = a.getOrNull(6))
            if (query == "кава") item = item.copy(done = true)
            if (System.getenv("QF") != null) dump.put(BasketItem(query, query, note = mapOf("Яйце куряче" to "1 шт", "Капуста квашена" to "300 г", "Томатна паста" to "1 ст. л.")[query] ?: "", offers = all.take(40), checked = System.currentTimeMillis()).toJson())
            else if (query in setOf("оливки", "молоко", "хліб", "банани", "гречка", "масло вершкове", "кава", "філе куряче")) dump.put(item.toJson())
            b.take(3).forEach { println("   ~ ${it.chain} | ${it.title} | ${it.price} | ${it.size}") }
        }
            System.getenv("BASKET_OUT")?.let { java.io.File(it).writeText(dump.toString()) }
    }
}
