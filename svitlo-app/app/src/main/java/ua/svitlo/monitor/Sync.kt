package ua.svitlo.monitor

import android.content.Context

object Sync {
    /**
     * Downloads the schedule for the selected queue, stores it, notifies on change,
     * re-arms reminders and refreshes widgets. Blocking: call off the main thread.
     */
    fun run(ctx: Context): List<Day> {
        val store = Store(ctx)
        val queue = store.queue
        val json = Api.fetchScheduleJson(queue)
        val days = Schedule.parse(json, queue)
        val sig = Schedule.signature(days)
        val previous = if (store.cachedQueue == queue) store.signature else null
        store.saveFetch(queue, json, sig)
        History.record(ctx, queue, days)
        if (previous != null && previous != sig && store.notifyChanges) {
            Notifier.scheduleChanged(ctx, queue, days)
        }
        Alarms.reschedule(ctx, days)
        Surfaces.refresh(ctx)
        return days
    }

    /** Re-arm alarms and refresh widgets from cache only (no network). */
    fun fromCache(ctx: Context) {
        val days = Store(ctx).cachedDays() ?: return
        Alarms.reschedule(ctx, days)
        Surfaces.refresh(ctx)
    }
}
