package ua.svitlo.monitor

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * One saved version of a day's schedule.
 * [at] — when the app first saw it (epoch ms); [approved] — "scheduleApprovedSince" from the API;
 * [outages] — minutes from the day's midnight (end may go past 24:00).
 */
data class Version(val at: Long, val approved: String?, val outages: List<Pair<Int, Int>>)

/**
 * Pure rules of the schedule history: a new version is appended only when the outages differ
 * from the last saved one. Kept apart from storage so it can be unit-tested.
 */
object HistoryLog {
    const val KEEP_DAYS = 62L
    const val MAX_VERSIONS = 40

    /** [log]: date → versions (oldest first). Returns true when something was added. */
    fun record(log: MutableMap<LocalDate, MutableList<Version>>, days: List<Day>, at: Long, today: LocalDate): Boolean {
        var changed = false
        for (d in days) {
            val out = d.outages ?: continue              // not published yet: nothing to remember
            val mins = toMinutes(d.date, out)
            val list = log.getOrPut(d.date) { mutableListOf() }
            if (list.lastOrNull()?.outages == mins) continue
            list += Version(at, d.approvedSince, mins)
            while (list.size > MAX_VERSIONS) list.removeAt(0)
            changed = true
        }
        val old = log.keys.filter { it.isBefore(today.minusDays(KEEP_DAYS)) }
        if (old.isNotEmpty()) { old.forEach { log.remove(it) }; changed = true }
        return changed
    }

    fun toMinutes(date: LocalDate, out: List<Outage>): List<Pair<Int, Int>> {
        val start = date.atStartOfDay(KYIV)
        return out.map {
            Duration.between(start, it.start).toMinutes().toInt() to Duration.between(start, it.end).toMinutes().toInt()
        }
    }

    fun toOutages(date: LocalDate, mins: List<Pair<Int, Int>>): List<Outage> {
        val start = date.atStartOfDay(KYIV)
        return mins.map { (s, e) -> Outage(start.plusMinutes(s.toLong()), start.plusMinutes(e.toLong())) }
    }

    /** Intervals added in [new] and removed from [old]. */
    fun diff(old: List<Pair<Int, Int>>, new: List<Pair<Int, Int>>): Pair<List<Pair<Int, Int>>, List<Pair<Int, Int>>> =
        new.filter { it !in old } to old.filter { it !in new }

    fun label(m: Int): String = "%02d:%02d".format(m / 60, m % 60)

    fun toJson(log: Map<LocalDate, List<Version>>): JSONObject = JSONObject().apply {
        for ((date, list) in log) put(date.toString(), JSONArray().apply {
            list.forEach { v ->
                put(JSONObject().apply {
                    put("t", v.at)
                    v.approved?.let { put("a", it) }
                    put("o", JSONArray().apply { v.outages.forEach { (s, e) -> put(JSONArray().put(s).put(e)) } })
                })
            }
        })
    }

    fun fromJson(o: JSONObject?): MutableMap<LocalDate, MutableList<Version>> {
        val map = sortedMapOf<LocalDate, MutableList<Version>>()
        if (o == null) return map
        for (k in o.keys()) {
            val date = runCatching { LocalDate.parse(k) }.getOrNull() ?: continue
            val arr = o.optJSONArray(k) ?: continue
            map[date] = (0 until arr.length()).mapNotNull { i ->
                val v = arr.optJSONObject(i) ?: return@mapNotNull null
                val oa = v.optJSONArray("o") ?: JSONArray()
                Version(v.optLong("t"), v.optString("a").ifBlank { null },
                    (0 until oa.length()).mapNotNull { j -> oa.optJSONArray(j)?.let { it.optInt(0) to it.optInt(1) } })
            }.toMutableList()
        }
        return map
    }
}

/** Saved schedule history for every queue, kept in a small JSON file. */
object History {
    private val DM_HM = DateTimeFormatter.ofPattern("dd.MM HH:mm")
    private val API = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
    private var cache: JSONObject? = null

    /** Bumped on every change, so pages know when to redraw. */
    @Volatile var revision = 0
        private set

    private fun file(ctx: Context) = AtomicFile(File(ctx.filesDir, "history.json"))

    @Synchronized
    private fun all(ctx: Context): JSONObject = cache ?: runCatching {
        JSONObject(String(file(ctx).readFully(), Charsets.UTF_8))
    }.getOrElse { JSONObject() }.also { cache = it }

    @Synchronized
    fun record(ctx: Context, queue: String, days: List<Day>, at: Long = System.currentTimeMillis()) {
        if (days.isEmpty()) return
        val root = all(ctx)
        val log = HistoryLog.fromJson(root.optJSONObject(queue))
        if (!HistoryLog.record(log, days, at, ZonedDateTime.now(KYIV).toLocalDate())) return
        root.put(queue, HistoryLog.toJson(log))
        val f = file(ctx)
        runCatching {
            val out = f.startWrite()
            try {
                out.write(root.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(out)
            } catch (e: Exception) { f.failWrite(out); throw e }
        }
        revision++
    }

    @Synchronized
    fun log(ctx: Context, queue: String): Map<LocalDate, List<Version>> = HistoryLog.fromJson(all(ctx).optJSONObject(queue))

    /** When the version became known: the approval time from the API if it is new, else the time the app saw it. */
    fun whenLabel(v: Version, prev: Version?): String {
        val approved = v.approved?.takeIf { it != prev?.approved }?.let {
            runCatching { java.time.LocalDateTime.parse(it, API).format(DM_HM) }.getOrNull()
        }
        return approved ?: Instant.ofEpochMilli(v.at).atZone(KYIV).format(DM_HM)
    }
}
