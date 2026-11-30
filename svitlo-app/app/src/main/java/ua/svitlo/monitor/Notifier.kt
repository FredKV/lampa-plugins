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
    const val CH_MONITOR = "monitor"
    private const val CH_OFF = "power_off_v2"
    private const val CH_ON = "power_on_v2"
    private const val CH_CHANGES = "changes"
    private const val ID_CHANGES = 1
    private const val ID_ALERT = 2

    private fun sound(ctx: Context, res: Int): Uri =
        Uri.parse("android.resource://${ctx.packageName}/$res")

    private val audio = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("alerts") // pre-1.2 channel without custom sound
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

    private var player: android.media.MediaPlayer? = null

    /** Preview a notification sound in settings. */
    fun playSound(ctx: Context, powerOn: Boolean) {
        player?.release()
        player = android.media.MediaPlayer.create(ctx, if (powerOn) R.raw.power_on else R.raw.power_off)?.apply {
            setOnCompletionListener { it.release(); if (player === it) player = null }
            start()
        }
    }

    fun scheduleChanged(ctx: Context, queue: String, days: List<Day>) =
        post(ctx, CH_CHANGES, ID_CHANGES, "Графік для черги $queue оновлено", Schedule.summary(days))

    fun warn(ctx: Context, queue: String, o: Outage, minutes: Int) =
        post(ctx, CH_OFF, ID_ALERT, "Через ${Schedule.duration(Duration.ofMinutes(minutes.toLong()))} вимкнення світла",
            "Черга $queue: ${Schedule.range(o)} (${Schedule.duration(Duration.between(o.start, o.end))})")

    fun off(ctx: Context, queue: String, o: Outage) =
        post(ctx, CH_OFF, ID_ALERT, "Світло вимкнули за графіком",
            "Черга $queue: до ${Schedule.hm(o.end)} (${Schedule.duration(Duration.between(o.start, o.end))})")

    fun restore(ctx: Context, queue: String, o: Outage) =
        post(ctx, CH_ON, ID_ALERT, "Світло має з'явитися",
            "Черга $queue: вимкнення ${Schedule.range(o)} за графіком завершилося")
}
