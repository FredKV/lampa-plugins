package ua.sut.app

import java.time.LocalDate

/** Текст для «Поділитися». */
object Share {
    fun plural(n: Int, one: String, few: String, many: String): String {
        val m10 = n % 10; val m100 = n % 100
        return when {
            m10 == 1 && m100 != 11 -> one
            m10 in 2..4 && m100 !in 12..14 -> few
            else -> many
        }
    }

    private fun head(e: Event) = Categories.emoji(e.category) + " " + Categories.label(e.category) +
        (if (e.branch.isNotEmpty()) " · " + e.branch else "")

    private fun body(e: Event, withDate: Boolean): String {
        val d = Dates.day(e.ts)
        val time = (if (withDate) Dates.dm(d) + "." + d.year + " " else "") + Dates.hm(e.ts)
        val sb = StringBuilder()
        sb.append(head(e)).append('\n')
        sb.append(time).append(if (e.sender.isNotEmpty()) " · " + e.sender else "").append('\n')
        sb.append(e.text)
        if (e.done) sb.append("\n✅ ").append(e.note.ifEmpty { "Вирішено" })
        return sb.toString()
    }

    fun one(e: Event) = body(e, true) + "\n(" + e.chatTitle + ")"

    fun all(evs: List<Event>, from: LocalDate, to: LocalDate, dayOf: (Event) -> LocalDate): String {
        val sb = StringBuilder()
        val groups = evs.groupBy { it.profile }
        for ((p, list) in groups.entries.sortedBy { Profiles.all.indexOf(it.key) }) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(Profiles.label(p)).append(" · ").append(Dates.range(from, to))
                .append(" · ").append(list.size).append(' ').append(plural(list.size, "подія", "події", "подій"))
            var day: LocalDate? = null
            for (e in list) {
                val d = dayOf(e)
                if (d != day) {
                    day = d
                    sb.append("\n\n— ").append(Dates.long(d)).append(" —")
                }
                sb.append("\n\n").append(body(e, Dates.day(e.ts) != d))
            }
        }
        return sb.toString()
    }
}
