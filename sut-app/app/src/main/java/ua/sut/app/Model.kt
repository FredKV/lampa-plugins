package ua.sut.app

import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class Chat(
    val key: String,
    val app: String,
    val title: String,
    val enabled: Boolean,
    val lastSeen: Long,
    val today: Int,
    val manual: Boolean = false,
    val profile: String = Profiles.SCHOOL,
    val note: String = "",
)

data class Msg(val id: Long, val chatKey: String, val sender: String, val text: String, val ts: Long)

data class Item(
    val id: Long,
    val chatKey: String,
    val chatTitle: String,
    val app: String,
    val category: String,
    val title: String,
    val details: String,
    val deadline: String?,
    val createdAt: Long,
    val done: Boolean,
)

/** Одна знахідка від AI, ще не збережена. */
data class Found(
    val chat: String,
    val category: String,
    val title: String,
    val details: String,
    val deadline: String?,
    val updateOf: Long?,
    /** Коли це сталося / вирішили (YYYY-MM-DD), якщо відомо. */
    val date: String? = null,
    /** Справа update_of вирішена (техніку відремонтовали, світло відновили…). */
    val resolved: Boolean = false,
)

/** Тип групи: що в ній шукати. */
object Profiles {
    const val SCHOOL = "school"
    const val TRANSPORT = "transport"
    const val INCIDENT = "incident"
    const val CUSTOM = "custom"

    val all = listOf(SCHOOL, TRANSPORT, INCIDENT, CUSTOM)

    fun label(p: String) = when (p) {
        TRANSPORT -> "🚚 Техніка й транспорт"
        INCIDENT -> "⚡ Аварії та ДТП"
        CUSTOM -> "✏️ Свої правила"
        else -> "🏫 Школа"
    }

    fun hint(p: String) = when (p) {
        TRANSPORT -> "Що зламалось, на які роботи вплинуло, що скасували чи перенесли, коли техніка повернулась у роботу"
        INCIDENT -> "ДТП, пошкоджені опори й лінії: що, де, номер опори / лінії / ТП, наслідки, хто виїхав, коли відновили"
        CUSTOM -> "Опишіть своїми словами, що вам важливо в цій групі"
        else -> "Гроші, що принести, збори й події, зміни розкладу"
    }

    /** Робочі групи аналізуються швидше (менше чекаємо тиші). */
    fun fast(p: String) = p == TRANSPORT || p == INCIDENT

    /** Інструкція для AI щодо групи цього типу. */
    fun prompt(p: String) = when (p) {
        TRANSPORT -> "робоча група «техніка й транспорт». Шукай: поломки техніки й транспорту (що саме, держномер / назва, де, причина, " +
            "на які роботи / бригади / обʼєкти це впливає) — category breakdown; скасовані або перенесені роботи, виїзди, рейси — category cancel; " +
            "техніку відремонтовано / повернули в роботу — category resolved. Ігноруй жарти, флуд, особисті розмови."
        INCIDENT -> "робоча група головних інженерів. Шукай: ДТП, пошкодження опор, ліній, ТП, обриви, пожежі, аварійні відключення — category incident " +
            "(що сталося, точне місце / адреса / населений пункт, номер опори, лінії (ПЛ), ТП / підстанції, наслідки: кого / скільки знеструмлено, " +
            "хто винуватець або чий транспорт, яка бригада виїхала, орієнтовний час відновлення); відновлення живлення, заміна опори, ліквідація аварії — " +
            "category resolved. Кожен окремий випадок — окремий запис. Ігноруй обговорення без нових фактів."
        CUSTOM -> "група з особливими правилами — див. вказівки до неї."
        else -> "шкільна / батьківська група. Шукай: здати гроші (сума, на що, кому / картка, до якого числа) — money; щось принести, віднести, " +
            "купити, підписати — bring; збори, екскурсії, свята — event; зміни розкладу, скасовані уроки, карантин, канікули — info."
    }
}

object Apps {
    const val VIBER = "viber"
    const val TELEGRAM = "telegram"
    const val WHATSAPP = "whatsapp"

    private val packages = mapOf(
        "com.viber.voip" to VIBER,
        "org.telegram.messenger" to TELEGRAM,
        "org.telegram.messenger.web" to TELEGRAM,
        "org.telegram.messenger.beta" to TELEGRAM,
        "org.telegram.plus" to TELEGRAM,
        "org.thunderdog.challegram" to TELEGRAM,
        "com.whatsapp" to WHATSAPP,
        "com.whatsapp.w4b" to WHATSAPP,
    )

    fun of(pkg: String): String? = packages[pkg]

    fun label(app: String) = when (app) {
        VIBER -> "Viber"
        TELEGRAM -> "Telegram"
        WHATSAPP -> "WhatsApp"
        else -> app
    }

    fun color(app: String): Int = when (app) {
        VIBER -> 0xFF7360F2.toInt()
        TELEGRAM -> 0xFF29A9EB.toInt()
        WHATSAPP -> 0xFF25D366.toInt()
        else -> 0xFF888888.toInt()
    }
}

object Categories {
    /** Шкільні категорії (їх можна вимикати в налаштуваннях). */
    val all = listOf("money", "bring", "event", "info")
    /** Робочі категорії. */
    val work = listOf("breakdown", "cancel", "incident", "resolved")
    val every = all + work

    fun emoji(c: String) = when (c) {
        "money" -> "💰"
        "bring" -> "🎒"
        "event" -> "📅"
        "breakdown" -> "🔧"
        "cancel" -> "⛔"
        "incident" -> "🚨"
        "resolved" -> "✅"
        else -> "📢"
    }

    fun label(c: String) = when (c) {
        "money" -> "Гроші"
        "bring" -> "Принести / віднести"
        "event" -> "Події та збори"
        "breakdown" -> "Поломки"
        "cancel" -> "Скасовано / перенесено"
        "incident" -> "Аварії, ДТП"
        "resolved" -> "Відновлено / відремонтовано"
        else -> "Зміни розкладу, оголошення"
    }
}

object Dates {
    val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val months = arrayOf(
        "січня", "лютого", "березня", "квітня", "травня", "червня",
        "липня", "серпня", "вересня", "жовтня", "листопада", "грудня",
    )
    private val days = arrayOf("понеділок", "вівторок", "середа", "четвер", "пʼятниця", "субота", "неділя")
    private val daysShort = arrayOf("пн", "вт", "ср", "чт", "пт", "сб", "нд")

    fun today(): LocalDate = LocalDate.now()

    fun long(d: LocalDate) =
        days[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() } + ", " + d.dayOfMonth + " " + months[d.monthValue - 1]

    fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${months[d.monthValue - 1]}"

    fun parse(s: String?): LocalDate? = try {
        if (s.isNullOrBlank()) null else LocalDate.parse(s.trim(), ISO)
    } catch (_: Exception) {
        null
    }

    /** Текст плашки дедлайну: «сьогодні», «завтра», «до пт, 11.12». */
    fun chip(deadline: LocalDate, today: LocalDate = today()): String {
        val diff = java.time.temporal.ChronoUnit.DAYS.between(today, deadline)
        return when {
            diff < 0 -> "минуло " + String.format("%02d.%02d", deadline.dayOfMonth, deadline.monthValue)
            diff == 0L -> "сьогодні"
            diff == 1L -> "завтра"
            else -> "до " + daysShort[deadline.dayOfWeek.value - 1] + ", " +
                String.format("%02d.%02d", deadline.dayOfMonth, deadline.monthValue)
        }
    }

    /** Червона плашка, якщо дедлайн завтра або раніше. */
    fun urgent(deadline: LocalDate, today: LocalDate = today()) =
        !deadline.isAfter(today.plusDays(1))
}
