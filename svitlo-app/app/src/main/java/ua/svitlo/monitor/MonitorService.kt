package ua.svitlo.monitor

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Foreground service for frequent monitoring: keeps an ongoing status notification
 * and re-checks the schedule every [Store.monitorInterval] minutes via exact alarms.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = Store(this)
        if (!store.monitorEnabled) {
            shutdown()
            return START_NOT_STICKY
        }
        Notifier.createChannels(this)
        val n = build(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, n)
        }
        running = true
        val manual = intent?.action == ACTION_REFRESH
        if (manual) {
            refreshing = true
            updateNotification(this)
        }
        if (job?.isActive != true) job = scope.launch { check(manual) }
        return START_STICKY
    }

    private suspend fun check(manual: Boolean) {
        val started = System.currentTimeMillis()
        val wl = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "svitlo:check")
        wl.acquire(60_000)
        runCatching { AirAlert.check(applicationContext) }
        try {
            Sync.run(applicationContext)
            lastError = null
        } catch (e: Exception) {
            lastError = "не вдалося оновити о ${Schedule.hm(ZonedDateTime.now(KYIV))}"
        } finally {
            // keep "Оновлюю…" visible long enough to be noticed after a tap
            if (manual) kotlinx.coroutines.delay((900 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            refreshing = false
            scheduleTick(this)
            updateNotification(this)
            if (wl.isHeld) wl.release()
        }
    }

    private fun shutdown() {
        cancelTick(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ID = 10
        private const val ACTION_CHECK = "ua.svitlo.monitor.CHECK"
        private const val ACTION_REFRESH = "ua.svitlo.monitor.REFRESH"

        @Volatile private var running = false
        @Volatile private var lastError: String? = null
        @Volatile private var refreshing = false

        private fun checkIntent(ctx: Context) =
            Intent(ctx, MonitorService::class.java).setAction(ACTION_CHECK)

        private fun tickPi(ctx: Context): PendingIntent = PendingIntent.getForegroundService(
            ctx, 100, checkIntent(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, checkIntent(ctx))
            } catch (_: Exception) {
                // Background start not allowed right now; WorkManager keeps checking every 15 min.
            }
        }

        fun stop(ctx: Context) {
            cancelTick(ctx)
            ctx.stopService(Intent(ctx, MonitorService::class.java))
            NotificationManagerCompat.from(ctx).cancel(ID)
        }

        private fun scheduleTick(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val at = System.currentTimeMillis() + Store(ctx).monitorInterval * 60_000L
            try {
                if (Alarms.canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickPi(ctx))
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickPi(ctx))
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickPi(ctx))
            }
        }

        private fun cancelTick(ctx: Context) {
            ctx.getSystemService(AlarmManager::class.java).cancel(tickPi(ctx))
        }

        fun updateNotification(ctx: Context) {
            if (!running || !Store(ctx).monitorEnabled || !Notifier.canPost(ctx)) return
            try {
                NotificationManagerCompat.from(ctx).notify(ID, build(ctx))
            } catch (_: SecurityException) {
            }
        }

        private fun build(ctx: Context): Notification {
            val st = StatusText.of(ctx)
            val icon = when (st.powerOn) {
                true -> "💡 "
                false -> ""
                null -> ""
            }
            val checked = Store(ctx).lastFetch.takeIf { it > 0 }
                ?.let { " · перевірено о " + Schedule.hm(java.time.Instant.ofEpochMilli(it).atZone(KYIV)) } ?: ""
            val text = when {
                refreshing -> st.text + " · оновлюю…"
                lastError != null -> st.text + " · " + lastError
                else -> st.text + checked
            }
            // expanded view shows the check time next to the refresh link instead of in the text
            val bigText = if (lastError != null) st.text + " · " + lastError else st.text
            val checkedLabel = when {
                refreshing -> ""
                checked.isNotEmpty() -> checked
                else -> ""
            }
            val channel = if (Store(ctx).statusIcon) Notifier.CH_MONITOR else Notifier.CH_MONITOR_QUIET
            val refreshPi = PendingIntent.getForegroundService(
                ctx, 101, Intent(ctx, MonitorService::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val title = icon + st.title
            // custom body so the "Оновити" button is a visible rounded pill (system action buttons can't be styled)
            val big = android.widget.RemoteViews(ctx.packageName, R.layout.notif_monitor).apply {
                setTextViewText(R.id.n_title, title)
                setTextViewText(R.id.n_text, bigText)
                setTextViewText(R.id.n_refresh, if (refreshing) "Оновлюю…" else "Оновити")
                setTextViewText(R.id.n_checked, checkedLabel)
                setOnClickPendingIntent(R.id.n_refresh, refreshPi)
            }
            val small = android.widget.RemoteViews(ctx.packageName, R.layout.notif_monitor_small).apply {
                setTextViewText(R.id.n_title, title)
                setTextViewText(R.id.n_text, text)
            }
            return NotificationCompat.Builder(ctx, channel)
                // status bar: filled bulb = power on, empty bulb = power off
                .setSmallIcon(if (st.powerOn == false) R.drawable.ic_notify_empty else R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(Notifier.openApp(ctx))
                .build()
        }
    }
}

/** Short status shared by the widget and the ongoing notification. powerOn: null = unknown. */
data class StatusText(val powerOn: Boolean?, val title: String, val text: String) {
    companion object {
        fun of(ctx: Context): StatusText {
            val store = Store(ctx)
            val q = "Черга ${store.queue}"
            val days = store.cachedDays() ?: return StatusText(null, "Немає даних", "$q · відкрийте застосунок")
            val s = Schedule.status(days)
            return when {
                s.current != null ->
                    StatusText(false, "Світла немає", "$q · ${Schedule.untilLabel(s.current.end)}")
                !s.hasData -> StatusText(null, "Немає даних", "$q · графік ще не опубліковано")
                else -> StatusText(true, "Світло є", "$q · " + (s.next?.let {
                    "вимкнення ${Schedule.whenLabel(it.start)}–${Schedule.hm(it.end)}"
                } ?: "вимкнень не заплановано"))
            }
        }
    }
}

object Surfaces {
    /** Refresh everything that shows the status outside the app. */
    fun refresh(ctx: Context) {
        SvitloWidget.updateAll(ctx)
        MonitorService.updateNotification(ctx)
    }
}
