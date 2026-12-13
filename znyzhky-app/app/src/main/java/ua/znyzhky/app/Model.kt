package ua.znyzhky.app

import org.json.JSONArray
import org.json.JSONObject

/** Одна акційна пропозиція. Ціни в гривнях. */
data class Deal(
    val id: String,          // мережа:код товару
    val chain: String,       // ключ мережі, див. Chains
    val title: String,
    val price: Double,
    val oldPrice: Double,
    val unit: String,        // «шт», «кг», «400г»…
    val until: String,       // «до 15.12» або ""
    val image: String,
    val url: String,
    val category: String,    // ключ, див. Cats
) {
    val percent: Int get() = if (oldPrice > price && oldPrice > 0) Math.round(100 * (1 - price / oldPrice)).toInt() else 0
    val saving: Double get() = (oldPrice - price).coerceAtLeast(0.0)

    fun toJson() = JSONObject().put("id", id).put("chain", chain).put("title", title).put("price", price)
        .put("old", oldPrice).put("unit", unit).put("until", until).put("img", image).put("url", url).put("cat", category)

    companion object {
        fun fromJson(o: JSONObject) = Deal(
            o.getString("id"), o.getString("chain"), o.getString("title"), o.getDouble("price"), o.getDouble("old"),
            o.optString("unit"), o.optString("until"), o.optString("img"), o.optString("url"), o.optString("cat", Cats.OTHER)
        )

        fun listToJson(list: List<Deal>) = JSONArray().apply { list.forEach { put(it.toJson()) } }
        fun listFromJson(a: JSONArray) = (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
    }
}

/** Магазин з адресами в Івано-Франківську. */
data class Chain(val key: String, val name: String, val kind: String, val addresses: List<String>, val site: String)

object Chains {
    const val SILPO = "silpo"
    const val ATB = "atb"
    const val METRO = "metro"
    const val TAVRIA = "tavriav"
    const val WINETIME = "winetime"
    const val AVRORA = "avrora"
    const val EPICENTR = "epicentr"
    const val SIMI = "simi"
    const val CITRUS = "citrus"

    /** Мережі, з яких програма сама завантажує акції. */
    val withData = listOf(
        Chain(SILPO, "Сільпо", "Продукти", listOf("вул. Мазепи, 168А", "вул. Дністровська, 3", "бульв. Північний, 2А"), "https://silpo.ua/offers"),
        Chain(ATB, "АТБ", "Продукти", listOf("Акції однакові для всіх магазинів мережі"), "https://www.atbmarket.com/promo/economy"),
        Chain(METRO, "Metro", "Гіпермаркет", listOf("вул. Вовчинецька, 225-М"), "https://metro.zakaz.ua/uk/promotions/"),
        Chain(TAVRIA, "Таврія В", "Супермаркет", listOf("вул. Княгинин, 44"), "https://tavriav.zakaz.ua/uk/promotions/"),
        Chain(WINETIME, "WineTime", "Напої та делікатеси", listOf("вул. Бельведерська, 27Б"), "https://winetime.zakaz.ua/uk/promotions/"),
        Chain(AVRORA, "Аврора", "Все для дому, дрібниці", listOf("Акції однакові для всіх магазинів мережі"), "https://avrora.ua/vsi-tovary/?features_hash=92-Y"),
        Chain(EPICENTR, "Епіцентр", "Дім, ремонт, техніка, одяг", listOf("Чесна вигода та уцінка"), "https://epicentrk.ua/ua/actions/"),
        Chain(SIMI, "Сімі", "Маркет біля дому (Сім23)", listOf("Акції однакові для всіх маркетів мережі"), "https://simi.ua/promo"),
        Chain(CITRUS, "Цитрус", "Гаджети, техніка", listOf("Уцінені товари"), "https://citrus.ua/actions/z-ucinkoyu/"),
    )

    /** Інші магазини, що є в місті: відкриваємо їхні сторінки розпродажів. */
    val links = listOf(
        Chain("eva", "EVA", "Косметика, побут", emptyList(), "https://eva.ua/ua/promotion/"),
        Chain("watsons", "Watsons", "Косметика, аптека", emptyList(), "https://www.watsons.ua/uk/promotions"),
        Chain("jysk", "JYSK", "Меблі, текстиль", emptyList(), "https://jysk.ua/aktsiya"),
        Chain("comfy", "Comfy", "Техніка", emptyList(), "https://comfy.ua/ua/promo/"),
        Chain("foxtrot", "Фокстрот", "Техніка", emptyList(), "https://www.foxtrot.com.ua/uk/actions"),
        Chain("rozetka", "Rozetka", "Все", emptyList(), "https://rozetka.com.ua/ua/promo/"),
        Chain("sinsay", "Sinsay", "Одяг", emptyList(), "https://www.sinsay.com/ua/uk/sale"),
        Chain("lcw", "LC Waikiki", "Одяг", emptyList(), "https://www.lcwaikiki.ua/"),
        Chain("intertop", "Intertop", "Взуття, одяг", emptyList(), "https://intertop.ua/uk-ua/sale/"),
        Chain("answear", "Answear", "Одяг онлайн", emptyList(), "https://answear.ua/k/vona/rozprodazh"),
        Chain("rukavychka", "Рукавичка", "Продукти, листівки акцій", emptyList(), "https://rukavychka.ua/"),
        Chain("anc", "АНЦ", "Аптека", emptyList(), "https://anc.net.ua/discounts"),
        Chain("moyo", "Moyo", "Техніка", emptyList(), "https://www.moyo.ua/actions.html"),
    )

    fun name(key: String) = withData.firstOrNull { it.key == key }?.name ?: key

    /** Відділення Сільпо в Івано-Франківську (branchId з API сайту). */
    val silpoBranches = listOf(
        "1edb6b5a-b1b0-611e-a929-d11f2666a570" to "вул. Дністровська, 3",
        "1edb6b5a-55fb-6864-9a0f-d54e0a9fe643" to "вул. Мазепи, 168А",
        "1edb6b5b-1b9a-6ce6-bb85-639d81d4aac4" to "бульв. Північний, 2А",
    )

    /** id магазинів zakaz.ua в Івано-Франківську. */
    val zakazStores = mapOf(METRO to "48215627", TAVRIA to "482211004", WINETIME to "482550003")
}

/** Офіційні канали магазинів (посилання взяті з їхніх сайтів). */
data class StoreChannel(val store: String, val kind: String, val url: String)

object Channels {
    val official = listOf(
        StoreChannel("Аврора", "Telegram", "https://t.me/Avroraua"),
        StoreChannel("Аврора", "Viber", "https://invite.viber.com/?g2=AQANNWf1szIUrU7N0%2B3q7jrf1CbtWxJEn%2FyE8kQukVNn9mzVglYNZs%2BctMuOws8p&lang=uk"),
        StoreChannel("Епіцентр", "Telegram", "https://telegram.me/epicentrk_sale"),
        StoreChannel("Епіцентр", "Viber", "https://invite.viber.com/?g2=AQBQ%2FgIlaFQqO0lgRS8NfMK%2BvhbcikFfRDVIix6ws0TPNyLwFG39ZGe5odZWx8%2Ft&lang=uk"),
        StoreChannel("JYSK", "Telegram", "https://t.me/JYSK_ua"),
        StoreChannel("АТБ", "Telegram-бот", "https://t.me/atb_market_bot"),
    )

    /** Тип каналу за посиланням. */
    fun kindOf(url: String): String {
        val u = url.lowercase()
        return when {
            "viber" in u || "vb.me" in u -> "Viber"
            "t.me" in u || "telegram" in u -> "Telegram"
            "instagram" in u -> "Instagram"
            "facebook" in u || "fb.com" in u -> "Facebook"
            else -> "Посилання"
        }
    }
}

/** Категорії товарів. */
object Cats {
    const val MEAT = "meat"; const val DAIRY = "dairy"; const val VEG = "veg"; const val BAKERY = "bakery"
    const val GROCERY = "grocery"; const val SWEETS = "sweets"; const val DRINKS = "drinks"; const val ALCO = "alco"
    const val FROZEN = "frozen"; const val HOUSE = "house"; const val CARE = "care"; const val KIDS = "kids"
    const val PETS = "pets"; const val HOME = "home"; const val OTHER = "other"
    const val CLOTHES = "clothes"; const val TECH = "tech"; const val TOYS = "toys"; const val REPAIR = "repair"

    val all = listOf(
        MEAT to "М'ясо й риба", DAIRY to "Молочне", VEG to "Овочі й фрукти", BAKERY to "Хліб",
        GROCERY to "Бакалія", SWEETS to "Солодке й снеки", DRINKS to "Напої", ALCO to "Алкоголь",
        FROZEN to "Заморожене", HOUSE to "Побутова хімія", CARE to "Гігієна й краса", KIDS to "Дитяче",
        PETS to "Тваринам", HOME to "Дім і кухня", CLOTHES to "Одяг і взуття", TECH to "Техніка",
        TOYS to "Іграшки", REPAIR to "Ремонт і сад", OTHER to "Інше",
    )

    fun name(key: String) = all.firstOrNull { it.first == key }?.second ?: "Інше"

    // Порядок важливий: перше збіг — перемагає.
    private val rules: List<Pair<String, List<String>>> = listOf(
        PETS to listOf("тварин", "for-animals", "pet", "котів", "кішок", "собак", "кошен", "цуцен", "корм для", "наповнювач"),
        KIDS to listOf("дитяч", "babies", "baby", "підгуз", "дитин", "пюре дит", "суміш", " nan ", "nutrilon"),
        ALCO to listOf("alcohol", "алкогол", "вино ", "вина ", "wine", "пиво", "beer", "віскі", "whisk", "горілк", "vodka", "коньяк", "бренді",
            "лікер", "ром ", "джин", "сидр", "шампан", "ігрист", "слабоалког", "мартіні", "текіла", "вермут", "спиртн", " ром", "рому", "настоянк", "бурбон", "граппа", "jagermeister"),
        HOUSE to listOf("chemicals", "побутова хімія", "прання", "пральн", "миюч", "засіб для", "відбілюв", "кондиціонер для білизни",
            "освіжувач", "household", "капсули для", "губк", "серветки вологі", "пакети для сміття"),
        CARE to listOf("hygiene", "гігієн", "шампун", "зубна паста", "зубн", "дезодорант", "антиперспір", "гель для душу", " мило",
            "крем для", "бритв", "прокладк", "тампон", "туалетний папір", "косметик", "personal", "лосьйон", "маска для", "піна для гоління", "гель для гоління", "зубна щітк", "крем ", "парфум", "туалетна вода"),
        CLOTHES to listOf("футболк", "сорочк", "светр", "куртк", "пальт", "джинс", "штани", "брюки", "сукн", "спідниц", "худі",
            "кофт", "шкарпет", "колготи", "білизн", "піжам", "халат", "шапк", "рукавич", "шарф", "кросівк", "черевик", "чобот",
            "взутт", "капці", "тапоч", "туфл", "кеди", "сандал", "одяг", "легінс", "жилет", "пуховик", "odyah", "vzuttya"),
        TOYS to listOf("іграшк", "конструктор", "lego", "лялька", "пазл", "настільна гра", "машинка", "м'яка іграш"),
        TECH to listOf("смартфон", "телевізор", "ноутбук", "навушник", "пилосос", "праск", "чайник електр", "мультиварк",
            "блендер", "міксер", "холодильник", "пральна машин", "мікрохвильов", "фен ", "кавоварк", "зарядн", "павербанк",
            "павер банк", "power bank", "кабель", "колонка", "роутер", "монітор", "клавіатур", "мишка", "обігрівач", "електро"),
        REPAIR to listOf("фарба", "ґрунтовк", "грунтовк", "шпакл", "клей", "плитк", "ламінат", "шуруп", "дриль", "шуруповерт",
            "інструмент", "лопат", "насінн", "добрив", "змішувач", "унітаз", "раковин", "шпалер", "цемент", "герметик", "розетк", "вимикач"),
        FROZEN to listOf("frozen", "заморож", "морозиво", "пельмен", "вареник"),
        MEAT to listOf("meat", "м'яс", "м’яс", "chicken", " кур", "курк", "курч", "курин", "куряч", "свин", "ялович", "індич", "фарш", "ковбас", "сосис", "сардель",
            "шинк", "бекон", "fish", "риба", "лосос", "оселед", "скумбр", "тунець", "креветк", "форел", "кальмар", "мідії", "ікра", "хек", "мінтай", "дорадо", "сибас", "краб", "seafood", "філе", "стегн", "крила"),
        DAIRY to listOf("dairy", "молок", "кефір", "йогурт", "сметан", "сир ", "сир,", "сирок", "сирн", "cheese", "масло вершк", "масло солодковершк", "маргарин", "моцарел", "пармезан", "бринз", "фета",
            "ряжанк", "вершки", "творог", "яйц", "eggs", "egg"),
        VEG to listOf("fruits", "vegetables", "овоч", "фрукт", "яблук", "банан", "апельсин", "мандарин", "лимон", "грейпфрут",
            "томат", "помідор", "огір", "картоп", "цибул", "морква", "капуст", "перець солодк", "авокадо", "ківі", "груш",
            "виноград", "гриби", "печериц", "зелень", "салат", "гранат", "хурма", "ягод", "сушен", "фінік", "чорнослив", "курага", "родзин", "apples", "citrus"),
        BAKERY to listOf("bakery", "хліб", "батон", "багет", "булк", "лаваш", "випічк", "круасан", "кекс", "панеттоне", "пиріг", "штолен"),
        DRINKS to listOf("drinks", "напої", "вода ", "вода,", "мінеральн", " сік", "нектар", "кава", "coffee", " чай", "tea",
            "енергет", "лимонад", " кола", "кока-кола", "cola", "hot-drinks", "какао", "напій", "pepsi", "sprite", "fanta", "schweppes"),
        SWEETS to listOf("sweets", "snacks", "цукерк", "шоколад", "печиво", "вафл", "торт", "тістеч", "чіпс", "чипс", "крекер", "пряник", "драже", "жуйк", "ірис", "льодяник", "снек", "горіх",
            "арахіс", "фісташ", "сухар", "попкорн", "мармелад", "зефір", "халва", "батончик", "nuts"),
        HOME to listOf("kitchen", "посуд", "interior", "текстил", "рушник", "свічк", "сковор", "каструл", "контейнер", "ковдр",
            "подушк", "hobby", "stationery", "канцел", "лампа", "батарейк", "пергамент", "фольга", "гірлянд", "ялинков", "іграшк"),
        GROCERY to listOf("grocery", "бакалі", "крупа", " рис ", "гречк", "макарон", "борошн", "цукор", "олія", "соус", "кетчуп",
            "майонез", "спеці", "консерв", "canned", "sauces", "пластівц", "мюслі", " сіль", "оцет", "гірчиц", " мед ", "паштет", "оливк", "маслин", "квасол", "горошок", "кукурудз"),
    )

    /** Визначає категорію за назвою та категорією магазину. */
    fun classify(title: String, shopCategory: String = ""): String {
        val t = " " + title.lowercase().replace('’', '\'') + " "
        val c = shopCategory.lowercase()
        // Спершу за категорією магазину (вона точніша), потім за назвою.
        for ((k, words) in rules) if (c.isNotEmpty() && words.any { c.contains(it) }) return k
        for ((k, words) in rules) if (words.any { t.contains(it) }) return k
        return OTHER
    }
}
