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

    @Test fun zakazSkipsOutOfStock() {
        val o = org.json.JSONObject(res("zakaz.json"))
        val arr = o.getJSONArray("results")
        for (i in 0 until arr.length()) arr.getJSONObject(i).put("in_stock", false).put("verbose_stock", "not_in_stock")
        assertEquals(0, Sources.parseZakaz(Chains.TAVRIA, o.toString()).first.size)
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

class MoreStores {
    private fun res(n: String) = javaClass.classLoader!!.getResource(n).readText()


    @Test fun epicentr() {
        val d = Sources.parseEpicentr(res("epicentr.html"))
        assertTrue(d.size >= 2)
        d.forEach { assertTrue(it.oldPrice > it.price); assertTrue(it.url.startsWith("https://epicentrk.ua/ua/shop/")); assertTrue(it.until.startsWith("до ")) }
    }

    @Test fun nonFoodCats() {
        assertEquals(Cats.HOUSE, Cats.classify("Кондиціонер для білизни Lenor 1л"))
        assertEquals(Cats.CLOTHES, Cats.classify("Куртка жіноча зимова"))
        assertEquals(Cats.TOYS, Cats.classify("Конструктор LEGO Star Wars"))
        assertEquals(Cats.REPAIR, Cats.classify("Ґрунтовка глибокопроникна Ceresit CT 17"))
    }
}

class PromoTextTest {
    @Test fun detects() {
        val p = PromoText.make("sms", "EVA", "Тільки до 15.12 знижки до -40% на догляд! Промокод WINTER25 на додаткові 10%", 0L)!!
        assertEquals(40, p.percent)
        assertEquals("WINTER25", p.code)
        assertEquals("до 15.12", p.until)
        val s = PromoText.make("org.telegram.messenger", "Sinsay", "Розпродаж! Все зі знижкою 50% до 20 грудня", 0L)!!
        assertEquals("до 20 грудня", s.until)
    }

    @Test fun skipsService() {
        assertEquals(null, PromoText.make("sms", "Bank", "Ваш код підтвердження 123456. Не повідомляйте його нікому", 0L))
        assertEquals(null, PromoText.make("sms", "Bank", "Списання 250.00 UAH, баланс: 1200 UAH", 0L))
        assertEquals(null, PromoText.make("sms", "NovaPoshta", "Посилка ТТН 2045 прибула у відділення", 0L))
        assertEquals(null, PromoText.make("com.viber.voip", "Мама", "Привіт, коли будеш вдома?", 0L))
        // з телефону користувача: погода, заряд навушників, завдання Нової пошти
        assertEquals(null, PromoText.make("com.google.android.googlequicksearchbox", "Googlequicksearchbox", "Уранці сніг, потім хмарно. 40% · Переглянути повний прогноз (Загвіздя)", 0L))
        assertEquals(null, PromoText.make("com.google.android.gms", "Gms", "Федя: Pixel Buds A-Series. Лівий: 100% Футляр: 36% Правий: 100%", 0L))
        assertEquals(null, PromoText.make("com.novaposhta.app", "Novaposhtaa", "Вам залишилось 2 з 4 посилок до завдання «Отримайте 4 посилки», щоб отримати промокод -10% на доставку посилки до 30 кг. Діє до 2026-12-31.", 0L))
        assertEquals(null, PromoText.make("org.telegram.messenger", "Друг", "Телефон сів, лишилось 15% заряду", 0L))
        // а справжня знижка з голим мінусом проходить
        assertEquals(30, PromoText.make("sms", "HalfPrice", "-30% на 1 товар у HalfPrice з кодом 3902894192834. Діє 10-13.12.2026", 0L)!!.percent)
    }

    @Test fun basketMatch() {
        assertEquals(2, Basket.score("оливки", "Оливки Heraclio без кісточки 300г"))
        assertEquals(1, Basket.score("оливки", "Кетчуп Pripravka Original з оливками"))
        assertEquals(0, Basket.score("оливки", "Сир Metro Chef Parmigiano"))
        assertEquals(2, Basket.score("гречка", "Крупа гречана Хуторок 800г"))
        assertEquals(2, Basket.score("яйця", "Яйце куряче 1шт"))
        assertEquals(0, Basket.score("сир", "Сироп Monin ваніль 1л"))
        assertEquals(2, Basket.score("масло вершкове", "Масло Virgilio вершкове 82% 250г"))
        assertEquals(1, Basket.score("молоко", "Печиво Yarych «Марія» з молоком"))
        assertEquals(2, Basket.score("томатна паста", "Паста томатна Українська Зірка 25% 70г"))
        assertEquals(2, Basket.score("сміттєві пакети", "Пакети для сміття Фрекен Бок 35л 30шт"))
        assertEquals(2, Basket.score("грунт для рослин", "Ґрунт для кімнатних рослин 10л"))
        assertEquals(2, Basket.score("філе курки", "Філе куряче охолоджене"))
        assertTrue(Basket.score("корм кітікету", "Корм вологий Kitekat з куркою для котів 85г") > 0)
        assertEquals(0, Basket.score("грунт", "Напій Green Smile 1л"))
        assertEquals(0, Basket.score("грунт", "Віскі Grant's Triple Wood"))
        assertEquals(2, Basket.score("фелікс", "Felix корм для котів"))
        assertEquals(0, Basket.score("кріт", "Шоколад Kit Kat молочний"))
        assertTrue(Basket.loose("кріт для чищення стоків", "Засіб Bodra Кріт гранули 300г"))
    }

    @Test fun basketPrices() {
        val a = Basket.offer("a", Chains.TAVRIA, "Оливки 300г", 60.0, 0.0, "Оливки 300г", false, "", "")
        assertEquals(200.0, a.perUnit, 0.01); assertEquals("кг", a.per); assertEquals("300 г", a.size)
        val b = Basket.offer("b", Chains.SILPO, "Оливки великі", 100.0, 120.0, "1 кг", false, "", "")
        assertEquals(100.0, b.perUnit, 0.01)
        val c = Basket.offer("c", Chains.METRO, "Банан", 80.0, 0.0, "", true, "", "")
        assertEquals("кг", c.size); assertEquals(80.0, c.perUnit, 0.01)
        assertEquals(1.5, Basket.size("Олія 1,5 л")!!.first, 0.001)
        // дешевше за кілограм — вище, навіть якщо банка дорожча
        assertEquals(listOf("b", "a"), Basket.cheapFirst(listOf(a, b)).map { it.id })
        val item = BasketItem("1", "оливки", offers = listOf(a, b), checked = 1)
        assertEquals("b", item.chosen!!.id)
        assertEquals("a", item.copy(pick = a).chosen!!.id)
        assertTrue(item.copy(pick = a.copy(id = "gone")).pickMissing)
        assertEquals(listOf("оливки", "сир", "Молоко 2,5%"), Basket.split("оливки, сир\n- Молоко 2,5%\nсир"))
    }

    @Test fun basketImport() {
        val text = """🛒 Список покупок
☐ Чай чорний
☐ Корм кітікету
☐ Яйце куряче — 1 шт (≈60 г)
☐ Капуста квашена — 300 г
☐ Томатна паста — 1 ст. л. (≈25 г)
☐ Мочалки
☐ Сміттєві пакети
☐ Мочалка

Надіслано з ЛАД"""
        val p = Basket.parse(text)
        assertEquals(listOf("Чай чорний", "Корм кітікету", "Яйце куряче", "Капуста квашена", "Томатна паста", "Мочалки", "Сміттєві пакети"), p.map { it.first })
        assertEquals("1 шт", p[2].second); assertEquals("1 ст. л.", p[4].second)
        assertEquals("300 г", p[3].second)
        assertEquals(listOf("Хліб", "Молоко 2,5%"), Basket.split("1. Хліб\n2) Молоко 2,5%"))
        assertEquals(listOf("Сир", "Масло"), Basket.split("Сир, Масло"))
        assertEquals(listOf("Сир", "Молоко"), Basket.split("- [ ] Сир\n✅ Молоко 1 л").let { it })
    }
}
