package ua.svitlo.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QueueListTest {
    @Test fun addSecondAndSeveralQueues() {
        var extras = QueueList.add("4.2", emptyList(), "5.1")
        extras = QueueList.add("4.2", extras, "1.1")
        assertEquals(listOf("5.1", "1.1"), extras)              // order of pages is kept
    }

    @Test fun noDuplicatesAndNoMainQueue() {
        val extras = listOf("5.1")
        assertEquals(extras, QueueList.add("4.2", extras, "5.1"))
        assertEquals(extras, QueueList.add("4.2", extras, "4.2"))
        assertEquals(extras, QueueList.add("4.2", extras, "9.9"))
        assertFalse("5.1" in QueueList.free("4.2", extras))
        assertFalse("4.2" in QueueList.free("4.2", extras))
        assertEquals(10, QueueList.free("4.2", extras).size)
    }

    @Test fun removeKeepsMainAndPicksNeighbour() {
        assertEquals(listOf("1.1"), QueueList.remove(listOf("5.1", "1.1"), "5.1"))
        assertEquals(1, QueueList.pageAfterRemoval(2))
        assertEquals(0, QueueList.pageAfterRemoval(0))
    }

    @Test fun restoreAfterRestart() {
        val saved = QueueList.serialize(listOf("5.1", "1.1", "5.1"))
        assertEquals(listOf("5.1", "1.1"), QueueList.parse(saved, "4.2"))
        assertEquals(listOf("1.1", "4.2"), QueueList.parse("5.1,bad,1.1,4.2", "5.1"))
        assertEquals(emptyList<String>(), QueueList.parse(null, "4.2"))
    }

    @Test fun mainQueueChangeRemovesItFromExtras() {
        assertEquals(listOf("1.1"), QueueList.onMainChanged("5.1", listOf("5.1", "1.1")))
    }

    @Test fun countdownFormat() {
        assertEquals("00:38:43", QueueList.hms(38 * 60 + 43))
        assertEquals("03:30:00", QueueList.hms(3 * 3600 + 30 * 60))
        assertEquals("00:00:00", QueueList.hms(-5))
    }
}
