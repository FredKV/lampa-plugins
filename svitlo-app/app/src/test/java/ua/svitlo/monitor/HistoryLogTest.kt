package ua.svitlo.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HistoryLogTest {
    private val d = LocalDate.of(2026, 12, 6)
    private fun day(vararg m: Pair<Int, Int>?) =
        Day(d, if (m.isEmpty()) emptyList() else m.filterNotNull().let { HistoryLog.toOutages(d, it) }, null, "05.12.2026 21:35")

    @Test fun appendsOnlyWhenOutagesChange() {
        val log = mutableMapOf<LocalDate, MutableList<Version>>()
        assertTrue(HistoryLog.record(log, listOf(day(1170 to 1260)), 1L, d))
        assertFalse(HistoryLog.record(log, listOf(day(1170 to 1260)), 2L, d))
        assertTrue(HistoryLog.record(log, listOf(day(1080 to 1200)), 3L, d))
        assertEquals(listOf(1L, 3L), log[d]!!.map { it.at })
    }

    @Test fun unpublishedDayIsSkipped() {
        val log = mutableMapOf<LocalDate, MutableList<Version>>()
        assertFalse(HistoryLog.record(log, listOf(Day(d, null, null, null)), 1L, d))
        assertTrue(log.isEmpty())
    }

    @Test fun diffAndJsonRoundTrip() {
        val (added, removed) = HistoryLog.diff(listOf(1080 to 1200), listOf(1170 to 1260))
        assertEquals(listOf(1170 to 1260), added)
        assertEquals(listOf(1080 to 1200), removed)
        val log = mutableMapOf<LocalDate, MutableList<Version>>()
        HistoryLog.record(log, listOf(day(570 to 780, 990 to 1110)), 5L, d)
        val back = HistoryLog.fromJson(HistoryLog.toJson(log))
        assertEquals(log[d], back[d])
        assertEquals("19:30", HistoryLog.label(1170))
    }

    @Test fun oldDaysArePruned() {
        val log = mutableMapOf<LocalDate, MutableList<Version>>(d.minusDays(100) to mutableListOf(Version(1L, null, emptyList())))
        HistoryLog.record(log, emptyList(), 2L, d)
        assertTrue(log.isEmpty())
    }
}
