package ua.svitlo.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class AlertsTest {
    private fun a(id: Int, oblast: String, level: String, start: String, end: String?, type: String = "air_raid",
                  threat: String? = null) = """{"id":$id,"location_title":"$oblast","location_type":"$level",
        "started_at":"$start","finished_at":${end?.let { "\"$it\"" } ?: "null"},"alert_type":"$type",
        "location_oblast":"$oblast","threats":${threat?.let { """[{"threat_type":"$it","level":"red"}]""" } ?: "null"}}"""

    private val json = """{"alerts":[
        ${a(1, Alerts.IF_OBLAST, "raion", "2026-12-07T06:00:00.000Z", "2026-12-07T06:30:00.000Z")},
        ${a(2, Alerts.IF_OBLAST, "raion", "2026-12-07T06:20:00.000Z", "2026-12-07T07:00:00.000Z")},
        ${a(3, Alerts.IF_OBLAST, "oblast", "2026-12-07T10:00:00.000Z", null)},
        ${a(4, "Харківська область", "oblast", "2026-12-07T09:00:00.000Z", null, threat = "unspecified_missiles")},
        ${a(5, "Донецька область", "hromada", "2026-12-07T09:00:00.000Z", null, type = "artillery_shelling")},
        ${a(6, Alerts.IF_OBLAST, "raion", "2026-12-06T21:30:00.000Z", "2026-12-06T22:30:00.000Z")}
    ]}"""

    @Test fun parsesAndPaintsRegions() {
        val items = Alerts.parse(json)
        assertEquals(6, items.size)
        val r = Alerts.regions(items)
        assertTrue(r.getValue("Харківська область").airRaid)
        assertEquals(setOf(Threat.MISSILE), r.getValue("Харківська область").threats)
        assertTrue(r.getValue("Донецька область").shelling)
        assertTrue(r.getValue(Alerts.IF_OBLAST).airRaid)
    }

    @Test fun mergesTodayPeriodsInKyivTime() {
        val items = Alerts.ifAlerts(Alerts.parse(json), emptyList())
        val now = ZonedDateTime.parse("2026-12-07T10:30:00Z").withZoneSameInstant(KYIV)
        val p = Alerts.periods(items, LocalDate.of(2026, 12, 7), now)
        // 23:30 (prev. day, Kyiv) – 00:30 clipped; 08:00–09:00 merged; 12:00 – now
        assertEquals(3, p.size)
        assertEquals("00:00", Schedule.hm(p[0].start)); assertEquals("00:30", Schedule.hm(p[0].end))
        assertEquals("08:00", Schedule.hm(p[1].start)); assertEquals("09:00", Schedule.hm(p[1].end))
        assertEquals("12:00", Schedule.hm(p[2].start)); assertEquals(now, p[2].end)
    }

    @Test fun staleHistoryAlertIsDropped() {
        val hist = Alerts.parse(json)
        val items = Alerts.ifAlerts(emptyList(), hist)
        assertTrue(items.none { it.end == null })
        assertEquals("тривоги", AlertsPage.plural(3, "тривога", "тривоги", "тривог"))
        assertEquals("тривог", AlertsPage.plural(11, "тривога", "тривоги", "тривог"))
    }
}
