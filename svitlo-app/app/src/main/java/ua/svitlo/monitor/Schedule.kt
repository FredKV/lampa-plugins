package ua.svitlo.monitor

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

val KYIV: ZoneId = runCatching { ZoneId.of("Europe/Kyiv") }.getOrElse { ZoneId.of("Europe/Kiev") }

data class Outage(val start: ZonedDateTime, val end: ZonedDateTime)

/** outages == null: no data for the queue; empty: no outages planned. */
data class Day(
    val date: LocalDate,
    val outages: List<Outage>?,
    val createdAt: String?,
    val approvedSince: String?,
)

/** A stretch of one day with power on (off=false) or off. */
data class Segment(val start: ZonedDateTime, val end: ZonedDateTime, val off: Boolean)

data class Status(val current: Outage?, val next: Outage?, val hasData: Boolean)

object Schedule {
    private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DM = DateTimeFormatter.ofPattern("dd.MM")
    private val WEEKDAYS = listOf("пн", "вт", "ср", "чт", "пт", "сб", "нд")

    fun parse(json: String, queue: String): List<Day> {
        val arr = JSONArray(json)
        val days = ArrayList<Day>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val date = runCatching { LocalDate.parse(o.getString("eventDate"), DATE) }.getOrNull() ?: continue
            val list = o.optJSONObject("queues")?.optJSONArray(queue)
            val outages = list?.let { a ->
                (0 until a.length()).mapNotNull { j -> a.optJSONObject(j)?.let { toOutage(date, it) } }
                    .sortedBy { it.start }
            }
            days += Day(date, outages, o.optString("createdAt").ifBlank { null },
                o.optString("scheduleApprovedSince").ifBlank { null })
        }
        return days.sortedBy { it.date }
    }

    private fun toOutage(date: LocalDate, o: JSONObject): Outage? {
        var from = o.optString("from")
        var to = o.optString("to")
        if (from.isBlank() || to.isBlank()) {
            val parts = o.optString("shutdownHours").split("-")
            if (parts.size != 2) return null
            from = parts[0]; to = parts[1]
        }
        val start = at(date, from) ?: return null
        var end = at(date, to) ?: return null
        if (!end.isAfter(start)) end = end.plusDays(1)
        return Outage(start, end)
    }

    private fun at(date: LocalDate, hm: String): ZonedDateTime? {
        val p = hm.trim().split(":")
        if (p.size < 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return if (h >= 24) ZonedDateTime.of(date.plusDays(1), LocalTime.of(h - 24, m), KYIV)
        else ZonedDateTime.of(date, LocalTime.of(h, m), KYIV)
    }

    /** All outages across days, sorted, with touching/overlapping intervals merged. */
    fun merged(days: List<Day>): List<Outage> {
        val all = days.flatMap { it.outages.orEmpty() }.sortedBy { it.start }
        val out = ArrayList<Outage>()
        for (o in all) {
            val last = out.lastOrNull()
            if (last != null && !o.start.isAfter(last.end)) {
                if (o.end.isAfter(last.end)) out[out.size - 1] = Outage(last.start, o.end)
            } else out += o
        }
        return out
    }

    fun status(days: List<Day>, now: ZonedDateTime = ZonedDateTime.now(KYIV)): Status {
        val list = merged(days)
        val current = list.firstOrNull { !now.isBefore(it.start) && now.isBefore(it.end) }
        val next = list.firstOrNull { it.start.isAfter(now) }
        val today = now.toLocalDate()
        val hasData = days.any { it.outages != null && !it.date.isBefore(today) }
        return Status(current, next, hasData)
    }

    /** Stable fingerprint used to detect schedule changes. */
    fun signature(days: List<Day>): String = days.joinToString("|") { d ->
        d.date.toString() + "=" + (d.outages?.joinToString(",") { hm(it.start) + "-" + hm(it.end) } ?: "none")
    }

    private val MONTHS = listOf("січня", "лютого", "березня", "квітня", "травня", "червня",
        "липня", "серпня", "вересня", "жовтня", "листопада", "грудня")
    private val WEEKDAYS_CAP = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд")

    /** "Пн, 30 листопада" */
    fun longDate(d: LocalDate): String =
        "${WEEKDAYS_CAP[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"

    /** Outages of [all] clipped to [date], as alternating on/off segments covering the whole day. */
    fun segments(date: LocalDate, all: List<Outage>): List<Segment> {
        val ds = date.atStartOfDay(KYIV)
        val de = date.plusDays(1).atStartOfDay(KYIV)
        val out = ArrayList<Segment>()
        var cur = ds
        for (o in all) {
            if (!o.end.isAfter(ds) || !o.start.isBefore(de)) continue
            val s = if (o.start.isBefore(ds)) ds else o.start
            val e = if (o.end.isAfter(de)) de else o.end
            if (s.isAfter(cur)) out += Segment(cur, s, false)
            out += Segment(s, e, true)
            cur = e
        }
        if (cur.isBefore(de)) out += Segment(cur, de, false)
        return out
    }

    /** End label: "24:00" for midnight that closes the day. */
    fun endLabel(t: ZonedDateTime, date: LocalDate): String =
        if (t.toLocalDate() == date.plusDays(1) && t.toLocalTime() == java.time.LocalTime.MIDNIGHT) "24:00" else hm(t)

    fun hm(t: ZonedDateTime): String = t.withZoneSameInstant(KYIV).format(HM)

    fun range(o: Outage): String = hm(o.start) + "–" + hm(o.end)

    fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now(KYIV)): String {
        val wd = WEEKDAYS[date.dayOfWeek.value - 1]
        return when (date) {
            today -> "Сьогодні, $wd ${date.format(DM)}"
            today.plusDays(1) -> "Завтра, $wd ${date.format(DM)}"
            today.minusDays(1) -> "Вчора, $wd ${date.format(DM)}"
            else -> "$wd ${date.format(DM)}"
        }
    }

    /** "сьогодні о 09:30" / "завтра о 09:30" / "05.12 о 09:30". */
    /** "сьогодні до 13:00" / "завтра до 02:30" / "05.12 до 09:00". */
    fun untilLabel(t: ZonedDateTime, today: LocalDate = LocalDate.now(KYIV)): String {
        val d = t.withZoneSameInstant(KYIV).toLocalDate()
        val day = when (d) {
            today -> "сьогодні"
            today.plusDays(1) -> "завтра"
            else -> d.format(DM)
        }
        return "$day до ${hm(t)}"
    }

    /** Compact "вт, 08:00" for a moment on another day; just "08:00" for today. */
    fun weekday(d: LocalDate): String = WEEKDAYS[d.dayOfWeek.value - 1]

    fun shortWhen(t: ZonedDateTime, today: LocalDate = LocalDate.now(KYIV)): String {
        val z = t.withZoneSameInstant(KYIV)
        val d = z.toLocalDate()
        return if (d == today) hm(z) else "${WEEKDAYS[d.dayOfWeek.value - 1]}, ${hm(z)}"
    }

    fun whenLabel(t: ZonedDateTime, today: LocalDate = LocalDate.now(KYIV)): String {
        val d = t.withZoneSameInstant(KYIV).toLocalDate()
        val day = when (d) {
            today -> "сьогодні"
            today.plusDays(1) -> "завтра"
            else -> d.format(DM)
        }
        return "$day о ${hm(t)}"
    }

    fun duration(d: Duration): String {
        val total = d.toMinutes().coerceAtLeast(0)
        val h = total / 60
        val m = total % 60
        return when {
            h == 0L -> "$m хв"
            m == 0L -> "$h год"
            else -> "$h год $m хв"
        }
    }

    fun summary(days: List<Day>, today: LocalDate = LocalDate.now(KYIV)): String =
        days.filter { !it.date.isBefore(today) }.joinToString("\n") { d ->
            val body = when {
                d.outages == null -> "немає даних"
                d.outages.isEmpty() -> "без вимкнень"
                else -> d.outages.joinToString(", ") { range(it) }
            }
            dayLabel(d.date, today) + ": " + body
        }.ifBlank { "Немає даних на сьогодні" }
}
