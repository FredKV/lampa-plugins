package ua.sut.app

/**
 * Відбір повідомлень без AI: правила підібрані на реальних повідомленнях груп
 * «Механізми» та «Головні інженери».
 */
object Rules {
    private fun rx(s: String) = Regex(s)

    private val mechCancel = rx(
        """відмін|скасов|зірвал|зрива|не виїха|не виїжджа|не вийшл|перенес|переносимо|не викон|не змож|немає чим|нема чим|під загрозою"""
    )
    private val mechBreak = rx(
        """з ладу|злам|полом|несправ|ремонт|потекл|не заводит|не запуска|не вмика|зупинив|відсутн\S* (бкм|техн|тз|транспорт|авто|машин|вишк|екскав|трактор)""" +
            """|немає (бкм|техн|транспорт|авто|машин|вільних|вишк|екскав|трактор)|без (бкм|техн|транспорт|вишк|екскав)|підмін|розбит|пробит|зношен|колес"""
    )
    private val mechFixed = rx("""відремонтов|вийш\S* з ремонту|з ремонту вийш|повернул\S* в роботу|став у стрій|в строю""")

    private val engThird = rx(
        """дтп|збит[оаиу]|збил[иа]?(\s|$|[.,])|збив|наїха|наїзд|транспортн\S* засоб|вантажн\S* автомоб|крад|вкрал|викрал|розкрад|хищен|вандал""" +
            """|сторонн|с/г|сільськогосп|польов\S* робіт|земляних робіт|протиправн|роботу підрядник|трактор|комбайн|порвали|зачепил""" +
            """|невідом\S* (особ|транспорт|авто)|винуват|поліці|міліці"""
    )
    private val engFixed = rx("""замінено опор|опор\S* замінено|увімкнено під напругу|живлення відновлено|відновлено живлення|заживлено|опору замінили|замінили опору""")

    // Довідка, оголошення, наради — не події
    private val noise = rx("""^(інформація для|до уваги|шановні|нагадую|доброго (дня|ранку)\s*$)""")

    /** Категорія події або null, якщо повідомлення нецікаве. */
    fun classify(profile: String, text: String): String? {
        val t = text.lowercase().replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (t.length < 8 || noise.containsMatchIn(t)) return null
        return if (profile == Profiles.ENG) {
            when {
                engThird.containsMatchIn(t) -> Categories.INCIDENT
                engFixed.containsMatchIn(t) -> Categories.RESOLVED
                else -> null
            }
        } else {
            when {
                mechCancel.containsMatchIn(t) -> Categories.CANCEL
                mechFixed.containsMatchIn(t) -> Categories.RESOLVED
                mechBreak.containsMatchIn(t) -> Categories.BREAKDOWN
                else -> null
            }
        }
    }

    private val branches = listOf(
        "івано-франків" to "Івано-Франківськ", "іф сеем" to "Івано-Франківськ", "франківськ" to "Івано-Франківськ",
        "долин" to "Долина", "болехів" to "Долина", "рожнят" to "Рожнятів", "снятин" to "Снятин", "яремч" to "Яремче",
        "ворохт" to "Яремче", "рогатин" to "Рогатин", "надвірн" to "Надвірна", "галич" to "Галич", "галиц" to "Галич",
        "коломи" to "Коломия", "городенк" to "Городенка", "верхови" to "Верховина", "косів" to "Косів", "косов" to "Косів",
        "калуш" to "Калуш", "тлумач" to "Тлумач", "лисец" to "Лисець", "богородчан" to "Богородчани",
        "тисмени" to "Тисмениця", "бурштин" to "Бурштин",
    )

    /** Підрозділ (СЕЕМ) з тексту або з імені автора. */
    fun branch(text: String, sender: String): String {
        val t = text.lowercase()
        return first(t.take(60)) ?: first(sender.lowercase()) ?: first(t) ?: ""
    }

    /** Назва підрозділу, що трапляється в тексті найраніше. */
    private fun first(t: String): String? = branches
        .map { it to t.indexOf(it.first) }.filter { it.second >= 0 }
        .minByOrNull { it.second }?.first?.second

    private val word = Regex("[\\p{L}\\p{N}]{3,}")

    /** Схожість двох повідомлень (частка спільних слів). */
    fun similar(a: String, b: String): Double {
        val x = word.findAll(a.lowercase()).map { it.value }.toSet()
        val y = word.findAll(b.lowercase()).map { it.value }.toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return (x intersect y).size.toDouble() / (x union y).size
    }

    /** Прибирає службові позначки WhatsApp. */
    fun clean(text: String) = text.replace("<Це повідомлення було відредаговано>", "")
        .replace("<This message was edited>", "").trim()
}
