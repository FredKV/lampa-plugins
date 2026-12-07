package ua.sut.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    private const val CH_ITEMS = "items"
    private const val GROUP = "sut_items"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_ITEMS, "Важливе з чатів", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Гроші, що принести, збори, зміни розкладу"
            }
        )
    }

    private fun can(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(ctx: Context, act: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, (id * 4 + act.hashCode() % 4).toInt(),
        Intent(ctx, ActionReceiver::class.java).setAction(act).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun title(it: Item, prefix: String? = null): String {
        val dl = Dates.parse(it.deadline)?.let { d -> " · " + Dates.chip(d) } ?: ""
        return (prefix?.let { p -> "$p: " } ?: "") + Categories.emoji(it.category) + " " + it.title + dl
    }

    fun item(ctx: Context, it: Item, prefix: String? = null) {
        if (!can(ctx)) return
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ITEMS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title(it, prefix))
            .setContentText(it.details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(it.details))
            .setSubText(it.chatTitle)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "Готово", action(ctx, ActionReceiver.DONE, it.id))
            .addAction(0, "Нагадати завтра", action(ctx, ActionReceiver.SNOOZE, it.id))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(it.id.toInt(), n)
        } catch (_: SecurityException) {}
    }

    fun summary(ctx: Context, items: List<Item>) {
        if (!can(ctx)) return
        channels(ctx)
        val style = NotificationCompat.InboxStyle()
        items.take(7).forEach { style.addLine(title(it)) }
        if (items.size > 7) style.setSummaryText("і ще ${items.size - 7}")
        val n = NotificationCompat.Builder(ctx, CH_ITEMS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Важливе з чатів: ${items.size}")
            .setContentText(items.joinToString(" · ") { it.title })
            .setStyle(style)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(1_000_000, n)
        } catch (_: SecurityException) {}
    }

    fun simple(ctx: Context, title: String, text: String) {
        if (!can(ctx)) return
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ITEMS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(1_000_001, n)
        } catch (_: SecurityException) {}
    }

    fun cancel(ctx: Context, id: Long) = NotificationManagerCompat.from(ctx).cancel(id.toInt())
}

class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DONE = "ua.sut.app.DONE"
        const val SNOOZE = "ua.sut.app.SNOOZE"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra("id", -1)
        if (id < 0) return
        when (intent.action) {
            DONE -> Db.get(ctx).setDone(id, true)
            SNOOZE -> Sched.snooze(ctx, id)
        }
        Notifier.cancel(ctx, id)
    }
}
