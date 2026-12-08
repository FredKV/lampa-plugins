package ua.sut.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Звіт за розкладом: яка група, в які дні, о котрій і за який період. */
data class Report(
    val id: Long,
    val profile: String, // mech, eng або all
    val days: Set<Int>, // 1 = понеділок … 7 = неділя
    val minute: Int, // хвилина доби
    val fromDay: Int, // з якого дня тижня брати події (1 = понеділок)
    val fromMinute: Int, // і з котрої хвилини доби
    val ai: Boolean,
    val enabled: Boolean,
    val lastSent: Long,
) {
    fun title() = when (profile) {
        Profiles.MECH -> "Механізми"
        Profiles.ENG -> "Пошкодження"
        else -> "Усі групи"
    }

    fun schedule(): String {
        val d = if (days.size == 7) "Щодня" else if (days == setOf(1, 2, 3, 4, 5)) "Пн–Пт"
        else days.sorted().joinToString(", ") { Reports.dayShort[it - 1] }
        return "$d · ${Prefs.hm(minute)} · " + fromLabel()
    }

    fun fromLabel() = "з " + Reports.dayShort[fromDay - 1] + " " + Prefs.hm(fromMinute)

    fun json(): JSONObject = JSONObject().put("id", id).put("profile", profile).put("days", JSONArray(days.sorted()))
        .put("minute", minute).put("from_day", fromDay).put("from_min", fromMinute).put("ai", ai).put("enabled", enabled).put("last", lastSent)

    companion object {
        fun from(o: JSONObject): Report {
            val d = o.optJSONArray("days") ?: JSONArray()
            val days = (0 until d.length()).map { d.getInt(it) }.toSet()
            val minute = o.optInt("minute", 15 * 60)
            return Report(o.getLong("id"), o.optString("profile", Profiles.MECH), days, minute,
                o.optInt("from_day", days.minOrNull() ?: 1), o.optInt("from_min", minute), o.optBoolean("ai", true),
                o.optBoolean("enabled", true), o.optLong("last", 0))
        }
    }
}

object Reports {
    val dayShort = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд")
    val dayFull = listOf("Понеділок", "Вівторок", "Середа", "Четвер", "Пʼятниця", "Субота", "Неділя")

    fun all(ctx: Context): List<Report> = try {
        val a = JSONArray(Prefs(ctx).reportsJson)
        (0 until a.length()).map { Report.from(a.getJSONObject(it)) }
    } catch (_: Exception) { emptyList() }

    private fun saveAll(ctx: Context, list: List<Report>) {
        Prefs(ctx).reportsJson = JSONArray().apply { list.forEach { put(it.json()) } }.toString()
    }

    fun save(ctx: Context, r: Report) {
        val list = all(ctx).filter { it.id != r.id } + r
        saveAll(ctx, list.sortedBy { it.id })
        schedule(ctx)
    }

    fun delete(ctx: Context, id: Long) {
        saveAll(ctx, all(ctx).filter { it.id != id })
        schedule(ctx)
    }

    /** Останній запланований момент звіту, що вже настав (або null за останній тиждень). */
    fun lastDue(r: Report, now: LocalDateTime): LocalDateTime? {
        for (back in 0..7) {
            val d = now.toLocalDate().minusDays(back.toLong())
            if (d.dayOfWeek.value !in r.days) continue
            val t = d.atStartOfDay().plusMinutes(r.minute.toLong())
            if (!t.isAfter(now)) return t
        }
        return null
    }

    /** Наступний запланований момент після now. */
    fun nextDue(r: Report, now: LocalDateTime): LocalDateTime? {
        for (fwd in 0..7) {
            val d = now.toLocalDate().plusDays(fwd.toLong())
            if (d.dayOfWeek.value !in r.days) continue
            val t = d.atStartOfDay().plusMinutes(r.minute.toLong())
            if (t.isAfter(now)) return t
        }
        return null
    }

    /** Чи треба надіслати звіт зараз (запізнення до 12 год ще надсилаємо). */
    fun isDue(r: Report, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!r.enabled) return false
        val t = lastDue(r, now) ?: return false
        val ms = t.atZone(zone).toInstant().toEpochMilli()
        return ms > r.lastSent && now.minusHours(12).isBefore(t)
    }

    /** Ставить одну задачу на найближчий звіт. */
    fun schedule(ctx: Context) {
        val now = LocalDateTime.now()
        val next = all(ctx).filter { it.enabled }.mapNotNull { nextDue(it, now) }.minOrNull()
        val wm = WorkManager.getInstance(ctx)
        if (next == null) { wm.cancelUniqueWork("report"); return }
        val delay = java.time.Duration.between(now, next).toMillis().coerceAtLeast(0) + 2_000
        wm.enqueueUniqueWork("report", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReportWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
    }

    /** Межі періоду звіту. */
    fun period(r: Report, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
        val now = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDateTime()
        val limit = now.minusMinutes(1)
        var from = now.minusDays(7)
        for (back in 0..7) {
            val d = now.toLocalDate().minusDays(back.toLong())
            if (d.dayOfWeek.value != r.fromDay) continue
            val t = d.atStartOfDay().plusMinutes(r.fromMinute.toLong())
            if (!t.isAfter(limit)) { from = t; break }
        }
        return from.atZone(zone).toInstant().toEpochMilli() to nowMs
    }

    /** Складає і надсилає звіт. Повертає текст. */
    suspend fun send(ctx: Context, r: Report): String = withContext(Dispatchers.IO) {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        val (from, to) = period(r, now)
        val evs = Db.get(ctx).events(from, to, if (r.profile == "all") null else r.profile)
            .filter { prefs.shown(it.category) }
            .sortedWith(compareByDescending<Event> { minOf(it.lastTs, to) }.thenByDescending { it.ts })
        val dFrom = Dates.day(from)
        val dTo = Dates.day(to)
        val list = if (evs.isEmpty()) "" else Share.all(evs, dFrom, dTo) { Dates.day(minOf(it.lastTs, to)) }
        var summary: Ai.Result? = null
        if (r.ai && evs.isNotEmpty() && (prefs.geminiKey.isNotBlank() || prefs.claudeKey.isNotBlank())) {
            summary = Ai.summarize(prefs.geminiKey, prefs.claudeKey, list)
        }
        val head = r.title() + " · " + Dates.range(dFrom, dTo)
        val text = when {
            evs.isEmpty() -> "$head\nПодій немає"
            summary != null -> "$head\n\nКоротко:\n${summary.text}\n\n$list"
            else -> list
        }
        prefs.setReportText(r.id, text)
        val short = when {
            evs.isEmpty() -> "Подій немає"
            summary != null -> summary.text
            else -> evs.take(6).joinToString("\n") { Categories.label(it.category) + " · " + it.branch.ifEmpty { it.chatTitle } }
        }
        Notifier.report(ctx, r, "$head · ${evs.size}", short, head, text)
        save(ctx, r.copy(lastSent = now))
        text
    }
}

class ReportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val now = LocalDateTime.now()
        for (r in Reports.all(applicationContext)) {
            if (Reports.isDue(r, now)) {
                try { Reports.send(applicationContext, r) } catch (_: Exception) {}
            }
        }
        Reports.schedule(applicationContext)
        return Result.success()
    }
}
