package ua.svitlo.monitor

/** Pure rules for the carousel's queue list (kept separate so they can be unit-tested). */
object QueueList {
    /** Restore the saved list: only known queues, no duplicates, never the main queue. */
    fun parse(raw: String?, main: String): List<String> =
        raw.orEmpty().split(",").map { it.trim() }.filter { it in Api.QUEUES && it != main }.distinct()

    fun serialize(extras: List<String>): String = extras.distinct().joinToString(",")

    /** Add a queue at the end unless it is the main queue or already added. */
    fun add(main: String, extras: List<String>, q: String): List<String> =
        if (q == main || q in extras || q !in Api.QUEUES) extras else extras + q

    fun remove(extras: List<String>, q: String): List<String> = extras - q

    /** When the main queue changes, drop it from the extras so it is not shown twice. */
    fun onMainChanged(newMain: String, extras: List<String>): List<String> = extras - newMain

    /** Queues still offered in the "add" sheet. */
    fun free(main: String, extras: List<String>): List<String> = Api.QUEUES.filter { it != main && it !in extras }

    /** Page to show after removing the page at [removedIndex]: its left neighbour. */
    fun pageAfterRemoval(removedIndex: Int): Int = (removedIndex - 1).coerceAtLeast(0)

    /** Countdown text HH:MM:SS (never negative). */
    fun hms(totalSec: Long): String {
        val t = totalSec.coerceAtLeast(0)
        return "%02d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60)
    }
}
