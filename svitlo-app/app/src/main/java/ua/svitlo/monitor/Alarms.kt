package ua.svitlo.monitor

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.ZonedDateTime

object Alarms {
    const val ACTION = "ua.svitlo.monitor.ALARM"
    const val T_WARN = "warn"
    const val T_START = "start"
    const val T_END = "end"

    private fun baseIntent(ctx: Context) = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION)

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    fun reschedule(ctx: Context, days: List<Day>) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val store = Store(ctx)
        for (code in store.alarmCodes) {
            val c = code.toIntOrNull() ?: continue
            PendingIntent.getBroadcast(
                ctx, c, baseIntent(ctx), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )?.let { am.cancel(it); it.cancel() }
        }
        val now = ZonedDateTime.now(KYIV)
        val codes = HashSet<String>()
        val lead = store.effectiveLead
        for (o in Schedule.merged(days)) {
            if (!o.end.isAfter(now)) continue
            if (lead > 0) {
                val t = o.start.minusMinutes(lead.toLong())
                if (t.isAfter(now)) codes += set(ctx, am, T_WARN, t, o, lead)
            }
            if (o.start.isAfter(now)) codes += set(ctx, am, T_START, o.start, o, lead)
            codes += set(ctx, am, T_END, o.end, o, lead)
        }
        store.alarmCodes = codes
    }

    private fun set(ctx: Context, am: AlarmManager, type: String, at: ZonedDateTime, o: Outage, lead: Int): String {
        val code = (type + o.start.toEpochSecond() + o.end.toEpochSecond()).hashCode()
        val intent = baseIntent(ctx)
            .putExtra("type", type)
            .putExtra("start", o.start.toEpochSecond())
            .putExtra("end", o.end.toEpochSecond())
            .putExtra("lead", lead)
        val pi = PendingIntent.getBroadcast(
            ctx, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ms = at.toInstant().toEpochMilli()
        try {
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
        }
        return code.toString()
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Alarms.ACTION) return
        val store = Store(ctx)
        val o = Outage(
            Instant.ofEpochSecond(intent.getLongExtra("start", 0)).atZone(KYIV),
            Instant.ofEpochSecond(intent.getLongExtra("end", 0)).atZone(KYIV),
        )
        // Only alert if the outage is still in the current cached schedule.
        val stillPlanned = store.cachedDays()?.let { Schedule.merged(it).contains(o) } ?: false
        when (intent.getStringExtra("type")) {
            Alarms.T_WARN -> if (stillPlanned && store.effectiveLead > 0)
                Notifier.warn(ctx, store.queue, o, intent.getIntExtra("lead", store.effectiveLead))
            Alarms.T_START -> if (stillPlanned && store.notifyOff)
                Notifier.off(ctx, store.queue, o)
            Alarms.T_END -> if (stillPlanned && store.notifyRestore)
                Notifier.restore(ctx, store.queue, o)
        }
        Surfaces.refresh(ctx)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            )) return
        Sync.fromCache(ctx)
        CheckWorker.schedule(ctx)
        if (Store(ctx).monitorEnabled) MonitorService.start(ctx)
    }
}
