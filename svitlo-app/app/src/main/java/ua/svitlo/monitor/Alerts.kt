package ua.svitlo.monitor

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZonedDateTime

/** One alert from alerts.in.ua (oblast, raion, hromada or city level). */
data class AlertItem(
    val id: Long,
    val oblast: String,
    val title: String,
    val level: String,           // oblast / raion / hromada / city
    val type: String,            // air_raid, artillery_shelling, urban_fights, ...
    val start: ZonedDateTime,
    val end: ZonedDateTime?,     // null while the alert is active
    val threats: Set<Threat>,
)

enum class Threat { MISSILE, DRONE }

/** What the map paints for one oblast. */
data class RegionState(
    val airRaid: Boolean = false,       // the whole oblast
    val partial: Boolean = false,       // only some raions / hromadas
    val shelling: Boolean = false,      // artillery or urban fights
    val threats: Set<Threat> = emptySet(),
)

/**
 * Air-raid alerts from api.alerts.in.ua. The user enters their own API token in the app,
 * so no key is built into the APK. Only region-level data is available: there are no
 * coordinates of drones or missiles in any official source.
 */
object Alerts {
    const val IF_OBLAST = "Івано-Франківська область"
    const val IF_UID = 13
    const val KYIV_CITY = "м. Київ"
    private const val BASE = "https://api.alerts.in.ua/v1/"

    fun fetchActive(token: String): String = get(BASE + "alerts/active.json", token)
    fun fetchHistory(token: String): String = get(BASE + "regions/$IF_UID/alerts/month_ago.json", token)

    private fun get(url: String, token: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("User-Agent", "SvitloIF-Android/1.0")
            when (val code = c.responseCode) {
                in 200..299 -> return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                401, 403 -> throw IOException("Ключ не підходить (HTTP $code)")
                429 -> throw IOException("Забагато запитів, спробуйте за хвилину")
                else -> throw IOException("Сервер тривог відповів HTTP $code")
            }
        } finally {
            c.disconnect()
        }
    }

    private fun time(s: String?): ZonedDateTime? =
        if (s.isNullOrBlank() || s == "null") null
        else runCatching { ZonedDateTime.parse(s).withZoneSameInstant(KYIV) }.getOrNull()

    private fun threat(t: String): Threat? = when {
        "missile" in t || "ballistic" in t || "rocket" in t -> Threat.MISSILE
        "drone" in t || "uav" in t || "shahed" in t -> Threat.DRONE
        else -> null
    }

    fun parse(json: String): List<AlertItem> {
        val arr: JSONArray = JSONObject(json).optJSONArray("alerts") ?: return emptyList()
        val out = ArrayList<AlertItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = time(o.optString("started_at")) ?: continue
            val th = HashSet<Threat>()
            o.optJSONArray("threats")?.let { t ->
                for (j in 0 until t.length()) {
                    val x = t.optJSONObject(j) ?: continue
                    if (time(x.optString("finished_at")) != null) continue    // that threat is over
                    threat(x.optString("threat_type"))?.let(th::add)
                }
            }
            out += AlertItem(
                id = o.optLong("id"),
                oblast = o.optString("location_oblast"),
                title = o.optString("location_title"),
                level = o.optString("location_type"),
                type = o.optString("alert_type"),
                start = start,
                end = time(o.optString("finished_at")),
                threats = th,
            )
        }
        return out
    }

    /** Map state per oblast name from the active alerts. Kyiv city is kept under [KYIV_CITY]. */
    fun regions(active: List<AlertItem>): Map<String, RegionState> {
        val m = HashMap<String, RegionState>()
        for (a in active) {
            if (a.end != null) continue
            val key = if (a.level == "city" && a.title == KYIV_CITY) KYIV_CITY else a.oblast
            val s = m[key] ?: RegionState()
            m[key] = when (a.type) {
                "air_raid" -> s.copy(
                    airRaid = s.airRaid || a.level == "oblast" || key == KYIV_CITY,
                    partial = s.partial || (a.level != "oblast" && key != KYIV_CITY),
                    threats = s.threats + a.threats,
                )
                "artillery_shelling", "urban_fights" -> s.copy(shelling = true, threats = s.threats + a.threats)
                else -> s.copy(threats = s.threats + a.threats)
            }
        }
        return m
    }

    /** Air-raid alerts anywhere in Ivano-Frankivsk oblast, active and past, without duplicates. */
    fun ifAlerts(active: List<AlertItem>, history: List<AlertItem>): List<AlertItem> {
        val live = active.map { it.id }.toSet()
        // an alert the (older) history still shows as running is over once it left the active list
        return (history.filter { it.end != null || it.id in live } + active)
            .filter { it.oblast == IF_OBLAST && it.type == "air_raid" }
            .associateBy { it.id }.values.toList()
    }

    /** Alert periods of [date] (Kyiv time), overlapping alerts merged; an active one runs until [now]. */
    fun periods(items: List<AlertItem>, date: LocalDate, now: ZonedDateTime): List<Outage> {
        val dayStart = date.atStartOfDay(KYIV)
        val dayEnd = date.plusDays(1).atStartOfDay(KYIV)
        val raw = items.mapNotNull { a ->
            val end = a.end ?: now
            if (!end.isAfter(dayStart) || !a.start.isBefore(dayEnd) || !end.isAfter(a.start)) null
            else Outage(maxOf(a.start, dayStart), minOf(end, dayEnd))
        }.sortedBy { it.start }
        val merged = ArrayList<Outage>()
        for (o in raw) {
            val last = merged.lastOrNull()
            if (last != null && !o.start.isAfter(last.end)) {
                if (o.end.isAfter(last.end)) merged[merged.lastIndex] = last.copy(end = o.end)
            } else merged += o
        }
        return merged
    }
}
