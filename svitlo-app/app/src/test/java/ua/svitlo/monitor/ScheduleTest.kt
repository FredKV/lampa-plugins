package ua.svitlo.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class ScheduleTest {
    // Real response of /schedule-by-queue?queue=4.2 on 30.11.2026
    private val real = """[{"eventDate":"30.11.2026","queues":{"4.2":[{"shutdownHours":"09:30-13:00","from":"09:30","to":"13:00","status":1}]},"createdAt":"29.11.2026 20:23","scheduleApprovedSince":"29.11.2026 22:20"}]"""

    private fun t(d: Int, h: Int, m: Int) = ZonedDateTime.of(LocalDate.of(2026, 11, d), LocalTime.of(h, m), KYIV)

    @Test fun parsesRealResponse() {
        val days = Schedule.parse(real, "4.2")
        assertEquals(1, days.size)
        assertEquals(LocalDate.of(2026, 11, 30), days[0].date)
        assertEquals(listOf(Outage(t(30, 9, 30), t(30, 13, 0))), days[0].outages)
        assertEquals("29.11.2026 22:20", days[0].approvedSince)
    }

    @Test fun statusBeforeDuringAfter() {
        val days = Schedule.parse(real, "4.2")
        Schedule.status(days, t(30, 8, 0)).let { assertNull(it.current); assertEquals(t(30, 9, 30), it.next!!.start) }
        Schedule.status(days, t(30, 10, 0)).let { assertNotNull(it.current); assertNull(it.next) }
        Schedule.status(days, t(30, 13, 0)).let { assertNull(it.current); assertNull(it.next); assertTrue(it.hasData) }
    }

    @Test fun emptyArrayMeansNoOutagesMissingMeansNoData() {
        val json = """[{"eventDate":"01.12.2026","queues":{"4.2":[]}}]"""
        assertEquals(emptyList<Outage>(), Schedule.parse(json, "4.2")[0].outages)
        assertNull(Schedule.parse(json, "1.1")[0].outages)
    }

    @Test fun midnightAndMerge() {
        val json = """[
          {"eventDate":"30.11.2026","queues":{"4.2":[{"from":"20:00","to":"24:00"}]}},
          {"eventDate":"01.12.2026","queues":{"4.2":[{"from":"00:00","to":"02:30"},{"shutdownHours":"10:00-12:00"}]}}
        ]"""
        val merged = Schedule.merged(Schedule.parse(json, "4.2"))
        assertEquals(2, merged.size)
        assertEquals(t(30, 20, 0), merged[0].start)
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 12, 1), LocalTime.of(2, 30), KYIV), merged[0].end)
        assertEquals("10:00–12:00", Schedule.range(merged[1]))
    }

    @Test fun untilLabelWording() {
        val today = LocalDate.of(2026, 11, 30)
        assertEquals("сьогодні до 13:00", Schedule.untilLabel(t(30, 13, 0), today))
        assertEquals("завтра до 02:30",
            Schedule.untilLabel(ZonedDateTime.of(LocalDate.of(2026, 12, 1), LocalTime.of(2, 30), KYIV), today))
    }
}
