package ua.sut.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Chat(
    val key: String,
    val app: String,
    val title: String,
    val enabled: Boolean,
    val lastSeen: Long,
    val profile: String,
    val notify: Boolean = true,
)

data class Msg(val id: Long, val chatKey: String, val sender: String, val text: String, val ts: Long)

/** Одна подія з чату. ts — перше повідомлення, lastTs — останнє повторення (стан «досі на ремонті»). */
data class Event(
    val id: Long,
    val chatKey: String,
    val chatTitle: String,
    val profile: String,
    val category: String,
    val branch: String,
    val sender: String,
    val text: String,
    val ts: Long,
    val lastTs: Long,
    val done: Boolean,
    val note: String,
)

/** Тип групи. */
object Profiles {
    const val MECH = "mech"
    const val ENG = "eng"
    val all = listOf(MECH, ENG)

    fun label(p: String) = if (p == ENG) "Головні інженери" else "Механізми"
    fun short(p: String) = if (p == ENG) "Пошкодження" else "Механізми"

    /** Тип за назвою групи; null — не схоже на жодну. */
    fun guess(title: String): String? {
        val t = title.lowercase()
        return when {
            "механ" in t || "транспорт" in t || "техн" in t -> MECH
            "інженер" in t || "инженер" in t -> ENG
            else -> null
        }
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
    const val BREAKDOWN = "breakdown"
    const val CANCEL = "cancel"
    const val INCIDENT = "incident"
    const val RESOLVED = "resolved"
    const val SHORTAGE = "shortage" // немає водія, техніку не виділили, погода

    val all = listOf(BREAKDOWN, CANCEL, SHORTAGE, INCIDENT)

    /** Множина для лічильників і налаштувань. */
    fun plural(c: String) = when (c) {
        BREAKDOWN -> "Поломки"
        CANCEL -> "Відміни робіт"
        INCIDENT -> "Пошкодження мереж"
        SHORTAGE -> "Немає техніки"
        else -> "Відновлено"
    }

    fun label(c: String) = when (c) {
        BREAKDOWN -> "Поломка"
        CANCEL -> "Відміна робіт"
        INCIDENT -> "Пошкодження"
        RESOLVED -> "Відновлено"
        SHORTAGE -> "Немає техніки"
        else -> c
    }
}

object Dates {
    private val months = arrayOf(
        "січня", "лютого", "березня", "квітня", "травня", "червня",
        "липня", "серпня", "вересня", "жовтня", "листопада", "грудня",
    )
    private val days = arrayOf("понеділок", "вівторок", "середа", "четвер", "пʼятниця", "субота", "неділя")

    fun today(): LocalDate = LocalDate.now()

    fun day(ts: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()

    fun long(d: LocalDate) =
        days[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() } + ", " + d.dayOfMonth + " " + months[d.monthValue - 1]

    fun dayName(d: LocalDate, today: LocalDate = today()) = when (d) {
        today -> "Сьогодні"
        today.minusDays(1) -> "Вчора"
        else -> dayMonth(d)
    }

    fun dayMonth(d: LocalDate) = "${d.dayOfMonth} ${months[d.monthValue - 1]}"

    fun dm(d: LocalDate) = String.format("%02d.%02d", d.dayOfMonth, d.monthValue)

    fun hm(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ts).atZone(zone)
        return String.format("%02d:%02d", t.hour, t.minute)
    }

    fun start(d: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun end(d: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = start(d.plusDays(1), zone) - 1

    /** «08.12» або «01.12–08.12». */
    fun range(from: LocalDate, to: LocalDate) = if (from == to) dm(from) else dm(from) + "–" + dm(to)
}
