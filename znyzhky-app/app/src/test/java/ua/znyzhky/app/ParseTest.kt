package ua.znyzhky.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource(n).readText()

    @Test fun atb() {
        val d = Sources.parseAtb(res("atb.html"))
        assertEquals(3, d.size)
        val s = d[0]
        assertEquals(58.0, s.price, 0.001)
        assertEquals(89.9, s.oldPrice, 0.001)
        assertEquals("до 15.12", s.until)
        assertTrue(s.title.startsWith("Сид"))
        assertTrue(s.image.startsWith("https://"))
        assertTrue(s.url.startsWith("https://www.atbmarket.com/product/"))
        assertEquals(Cats.ALCO, s.category)
    }

    @Test fun zakaz() {
        val (d, total) = Sources.parseZakaz(Chains.TAVRIA, res("zakaz.json"))
        assertTrue(total > 100)
        assertEquals(3, d.size)
        d.forEach { assertTrue(it.oldPrice > it.price); assertTrue(it.until.startsWith("до ")); assertTrue(it.percent > 0) }
    }

    @Test fun silpo() {
        val (d, total) = Sources.parseSilpo(res("silpo.json"))
        assertTrue(total > 100)
        assertTrue(d.isNotEmpty())
        d.forEach { assertTrue(it.oldPrice > it.price); assertTrue(it.image.contains(".png")) }
    }

    @Test fun categories() {
        assertEquals(Cats.SWEETS, Cats.classify("Шоколад молочний Milka 90г"))
        assertEquals(Cats.VEG, Cats.classify("Виноград кишмиш"))
        assertEquals(Cats.ALCO, Cats.classify("Вино Shabo біле сухе 0,75л"))
        assertEquals(Cats.DAIRY, Cats.classify("Молоко Галичина 2,5% 870г"))
        assertEquals(Cats.MEAT, Cats.classify("Філе куряче охолоджене"))
        assertEquals(Cats.DRINKS, Cats.classify("Кава мелена Lavazza 250г"))
        assertEquals(Cats.HOUSE, Cats.classify("Засіб для миття посуду Fairy"))
        assertEquals(Cats.PETS, Cats.classify("Корм для котів Whiskas"))
    }

    @Test fun filter() {
        val a = Deal("1", "atb", "Кава мелена Lavazza", 100.0, 200.0, "шт", "", "", "", Cats.DRINKS)
        val b = Deal("2", "silpo", "Сир Комо", 90.0, 100.0, "шт", "", "", "", Cats.DAIRY)
        assertEquals(50, a.percent)
        assertEquals(listOf(a), Filter.apply(listOf(a, b), "кава", null, null, 0, Filter.SORT_PERCENT))
        assertEquals(listOf(a, b), Filter.apply(listOf(b, a), "", null, null, 0, Filter.SORT_PERCENT))
        assertEquals(listOf(a), Filter.apply(listOf(a, b), "", null, null, 30, Filter.SORT_PERCENT))
        assertEquals(listOf(b), Filter.apply(listOf(a, b), "", "silpo", null, 0, Filter.SORT_PERCENT))
        assertEquals(1, Filter.watchMatches(listOf(a, b), listOf("lavazza"))["lavazza"]!!.size)
    }
}

class MoreCats {
    @Test fun silpoTitles() {
        assertEquals(Cats.ALCO, Cats.classify("Напій на основі рому Captain Morgan Spiced Gold", "romovi-napoi-123"))
        assertEquals(Cats.SWEETS, Cats.classify("Чипси Pringles Secret Santa"))
        assertEquals(Cats.MEAT, Cats.classify("Форель райдужна патрана охолоджена"))
        assertEquals(Cats.KIDS, Cats.classify("Суміш NAN Optipro 3 суха молочна"))
        assertEquals(Cats.CARE, Cats.classify("Піна для гоління Figaro Classic"))
        assertEquals(Cats.DAIRY, Cats.classify("Масло солодковершкове Ситий двір екстра 82%"))
    }
}
