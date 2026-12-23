package ua.znyzhky.app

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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Фонова перевірка акцій. */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = Prefs(applicationContext)
        val repo = Repo(applicationContext)
        val r = try { repo.refresh(prefs) } catch (_: Exception) { return@withContext Result.retry() }
        val hid = repo.hidden()
        Notify.fresh(applicationContext, prefs, repo, r.fresh.filter { it.id !in hid && prefs.shown(it.chain) })
        PromoRepo(applicationContext).importSms()
        Result.success()
    }

    companion object {
        private const val NAME = "check"

        fun schedule(ctx: Context) {
            val prefs = Prefs(ctx)
            val wm = WorkManager.getInstance(ctx)
            if (!prefs.auto) { wm.cancelUniqueWork(NAME); return }
            val req = PeriodicWorkRequestBuilder<CheckWorker>(prefs.hours.toLong(), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true).build())
                .setInitialDelay(prefs.hours.toLong(), TimeUnit.HOURS)
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

object Notify {
    private const val CH_WATCH = "watch"
    private const val CH_BIG = "big"

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WATCH, "Мій список", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BIG, "Великі знижки", NotificationManager.IMPORTANCE_LOW))
    }

    private fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(ctx: Context, tab: Int, query: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("tab", tab).putExtra("q", query)
        return PendingIntent.getActivity(ctx, tab * 100 + (query?.hashCode() ?: 0) % 100, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Повідомлення зі знижкою, що збігається з «Моїм списком». */
    fun promos(ctx: Context, fresh: List<Promo>) {
        if (fresh.isEmpty() || !allowed(ctx) || !Prefs(ctx).notifyWatch) return
        val words = Repo(ctx).watch()
        channels(ctx)
        for (p in fresh) {
            val w = words.firstOrNull { Filter.norm(p.text).contains(Filter.norm(it)) } ?: continue
            try {
                NotificationManagerCompat.from(ctx).notify(3000 + (p.id.hashCode() and 0xfff), NotificationCompat.Builder(ctx, CH_WATCH)
                    .setSmallIcon(R.drawable.ic_notif)
                    .setContentTitle("«$w» у розсилці: ${p.sender}")
                    .setContentText(p.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(p.text))
                    .setContentIntent(open(ctx, 1))
                    .setAutoCancel(true).build())
            } catch (_: SecurityException) { }
        }
    }

    fun line(d: Deal) = "${d.title} — ${Fmt.money(d.price)} (−${d.percent}%) · ${Chains.name(d.chain)}"

    fun fresh(ctx: Context, prefs: Prefs, repo: Repo, fresh: List<Deal>) {
        if (fresh.isEmpty() || !allowed(ctx)) return
        channels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        try {
            if (prefs.notifyWatch) {
                Filter.watchMatches(fresh, repo.watch()).filterValues { it.isNotEmpty() }.entries.forEachIndexed { i, (word, list) ->
                    val style = NotificationCompat.InboxStyle()
                    list.take(6).forEach { style.addLine(line(it)) }
                    if (list.size > 6) style.setSummaryText("ще ${list.size - 6}")
                    nm.notify(1000 + (word.hashCode() and 0xffff), NotificationCompat.Builder(ctx, CH_WATCH)
                        .setSmallIcon(R.drawable.ic_notif)
                        .setContentTitle("«$word»: нова знижка" + if (list.size > 1) " (${list.size})" else "")
                        .setContentText(line(list[0]))
                        .setStyle(style)
                        .setContentIntent(open(ctx, 0, word))
                        .setAutoCancel(true).build())
                    if (i > 8) return@forEachIndexed
                }
            }
            if (prefs.notifyBig) {
                val big = fresh.filter { it.percent >= prefs.bigPercent }.sortedByDescending { it.percent }
                if (big.isNotEmpty()) {
                    val style = NotificationCompat.InboxStyle()
                    big.take(6).forEach { style.addLine(line(it)) }
                    nm.notify(2, NotificationCompat.Builder(ctx, CH_BIG)
                        .setSmallIcon(R.drawable.ic_notif)
                        .setContentTitle("Нові знижки від ${prefs.bigPercent}%: ${big.size}")
                        .setContentText(line(big[0]))
                        .setStyle(style)
                        .setContentIntent(open(ctx, 0))
                        .setAutoCancel(true).build())
                }
            }
        } catch (_: SecurityException) { }
    }
}

object Fmt {
    /** 1 075 — з пробілом між тисячами. */
    fun int(n: Int): String = String.format(java.util.Locale.US, "%,d", n).replace(',', '\u00a0')
    fun money(v: Double): String {
        val s = if (v >= 1000) String.format(java.util.Locale.US, "%,.0f", v).replace(',', ' ') else String.format(java.util.Locale.US, "%.2f", v).replace('.', ',')
        return "${s.removeSuffix(",00")} ₴"
    }
    /** 1 знижка, 2 знижки, 5 знижок. */
    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = n % 100; val b = n % 10
        return if (a in 11..14) many else when (b) { 1 -> one; in 2..4 -> few; else -> many }
    }
    /** 300 → «300», 0.5 → «0,5». */
    fun num(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',')
    fun moneyShort(v: Double) = if (v % 1.0 == 0.0) "${v.toInt()} ₴" else money(v)
}
