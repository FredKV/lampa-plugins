package ua.sut.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    private const val CH = "events"
    private const val GROUP = "sut_events"
    private const val CH_REP = "reports"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("items")
        nm.createNotificationChannel(NotificationChannel(CH, "Події з груп", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_REP, "Звіти", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun can(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun title(e: Event) = Categories.label(e.category) +
        (if (e.branch.isNotEmpty()) " · " + e.branch else "")

    private fun post(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        if (!can(ctx)) return
        channels(ctx)
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {}
    }

    private fun base(ctx: Context) = NotificationCompat.Builder(ctx, CH)
        .setSmallIcon(R.drawable.ic_notif)
        .setContentIntent(openApp(ctx))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)

    fun event(ctx: Context, e: Event) = post(ctx, e.id.toInt(), base(ctx)
        .setContentTitle(title(e))
        .setContentText(e.text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(e.text))
        .setSubText(Profiles.short(e.profile))
        .setGroup(GROUP))

    fun summary(ctx: Context, evs: List<Event>) {
        val style = NotificationCompat.InboxStyle()
        evs.take(7).forEach { style.addLine(title(it)) }
        if (evs.size > 7) style.setSummaryText("і ще ${evs.size - 7}")
        post(ctx, 1_000_000, base(ctx).setContentTitle("Нові події: ${evs.size}")
            .setContentText(evs.joinToString(" · ") { it.branch.ifEmpty { Categories.label(it.category) } })
            .setStyle(style))
    }

    fun report(ctx: Context, r: Report, title: String, text: String, subject: String, body: String) {
        val share = PendingIntent.getActivity(
            ctx, (r.id % 100000).toInt() + 10,
            Intent(ctx, MainActivity::class.java).putExtra("share_report", r.id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(ctx, 2_000_000 + (r.id % 100000).toInt(), NotificationCompat.Builder(ctx, CH_REP)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0, "На пошту", mail(ctx, r, subject, body))
            .addAction(0, "Поділитися", share))
    }

    /** Відкриває поштовий застосунок із готовим листом: адреса, тема і текст звіту. */
    private fun mail(ctx: Context, r: Report, subject: String, body: String): PendingIntent {
        val to = Prefs(ctx).reportEmail
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            if (to.isNotEmpty()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            // лише поштові застосунки, без месенджерів
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(ctx, (r.id % 100000).toInt() + 50_000, send,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
