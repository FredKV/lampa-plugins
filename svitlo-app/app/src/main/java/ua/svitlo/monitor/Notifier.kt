package ua.svitlo.monitor

import android.Manifest
import android.app.NotificationChannel
import android.media.AudioAttributes
import android.net.Uri
import java.time.Duration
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
    const val CH_MONITOR = "monitor_v2"
    /** Same notification without a status-bar icon (minimum importance). */
    const val CH_MONITOR_QUIET = "monitor_quiet"
    private const val CH_OFF = "power_off_v2"
    private const val CH_ON = "power_on_v2"
    private const val CH_CHANGES = "changes"
    private const val ID_CHANGES = 1
    private const val ID_ALERT = 2
    private const val CH_RAID = "air_raid"
    private const val ID_RAID = 3

    private fun sound(ctx: Context, res: Int): Uri =
        Uri.parse("android.resource://${ctx.packageName}/$res")

    private val audio = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        runCatching { nm.deleteNotificationChannel("alerts") } // pre-1.2 channel without custom sound
        nm.createNotificationChannel(
            NotificationChannel(CH_OFF, "Вимкнення світла", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Нагадування перед вимкненням і в момент вимкнення"
                setSound(sound(ctx, R.raw.power_off), audio)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ON, "Світло з'явилося", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Коли за графіком світло має повернутися"
                setSound(sound(ctx, R.raw.power_on), audio)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CHANGES, "Зміни графіка", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Коли обленерго оновило графік для вашої черги" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RAID, "Повітряна тривога", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Початок і відбій тривоги в Івано-Франківській області" }
        )
        // v2: default importance so the status-bar icon is shown; still silent (no sound, no vibration)
        runCatching { nm.deleteNotificationChannel("monitor") }
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR_QUIET, "Постійний стан без значка", NotificationManager.IMPORTANCE_MIN)
                .apply {
                    description = "Стан світла в шторці, без значка в рядку стану"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Постійний стан (частий моніторинг)", NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    description = "Стан світла в шторці й значок у рядку стану"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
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

    private fun post(ctx: Context, channel: String, id: Int, title: String, text: String,
                     icon: Int = R.drawable.ic_notify) {
        createChannels(ctx)
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setSilent(Store(ctx).isQuietNow())
            .setPriority(
                if (channel == CH_CHANGES) NotificationCompat.PRIORITY_DEFAULT
                else NotificationCompat.PRIORITY_HIGH
            )
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun scheduleChanged(ctx: Context, queue: String, days: List<Day>) =
        post(ctx, CH_CHANGES, ID_CHANGES, "Графік для черги $queue оновлено", Schedule.summary(days))

    fun raidStart(ctx: Context, partial: Boolean) =
        post(ctx, CH_RAID, ID_RAID, "Повітряна тривога",
            if (partial) "Тривога в частині Івано-Франківської області" else "Івано-Франківська область: прямуйте в укриття")

    fun raidEnd(ctx: Context) =
        post(ctx, CH_RAID, ID_RAID, "Відбій тривоги", "Івано-Франківська область: тривогу скасовано")

    fun warn(ctx: Context, queue: String, o: Outage, minutes: Int) =
        post(ctx, CH_OFF, ID_ALERT, "Через ${Schedule.duration(Duration.ofMinutes(minutes.toLong()))} вимкнення світла",
            "Черга $queue: ${Schedule.range(o)} (${Schedule.duration(Duration.between(o.start, o.end))})")

    fun off(ctx: Context, queue: String, o: Outage) =
        post(ctx, CH_OFF, ID_ALERT, "Світло вимкнули за графіком",
            "Черга $queue: до ${Schedule.hm(o.end)} (${Schedule.duration(Duration.between(o.start, o.end))})",
            icon = R.drawable.ic_notify_off)

    fun restore(ctx: Context, queue: String, o: Outage) =
        post(ctx, CH_ON, ID_ALERT, "Світло увімкнено",
            "Черга $queue: вимкнення ${Schedule.range(o)} за графіком завершилося")
}
