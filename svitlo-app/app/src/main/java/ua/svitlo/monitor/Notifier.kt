package ua.svitlo.monitor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    const val CH_MONITOR = "monitor"
    private const val CH_ALERTS = "alerts"
    private const val CH_CHANGES = "changes"
    private const val ID_CHANGES = 1
    private const val ID_ALERT = 2

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Нагадування про вимкнення", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Перед вимкненням і коли світло має з'явитися" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CHANGES, "Зміни графіка", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Коли обленерго оновило графік для вашої черги" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Постійний стан (частий моніторинг)", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Тихе сповіщення зі станом світла"; setShowBadge(false) }
        )
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun post(ctx: Context, channel: String, id: Int, title: String, text: String) {
        createChannels(ctx)
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setPriority(
                if (channel == CH_ALERTS) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun scheduleChanged(ctx: Context, queue: String, days: List<Day>) =
        post(ctx, CH_CHANGES, ID_CHANGES, "Графік для черги $queue оновлено", Schedule.summary(days))

    fun warn(ctx: Context, queue: String, o: Outage, minutes: Int) =
        post(ctx, CH_ALERTS, ID_ALERT, "Через ${Schedule.duration(java.time.Duration.ofMinutes(minutes.toLong()))} вимкнення світла",
            "Черга $queue: ${Schedule.range(o)} (${Schedule.duration(java.time.Duration.between(o.start, o.end))})")

    fun restore(ctx: Context, queue: String, o: Outage) =
        post(ctx, CH_ALERTS, ID_ALERT, "Світло має з'явитися",
            "Черга $queue: вимкнення ${Schedule.range(o)} за графіком завершилося")
}
