package ua.sut.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object Sched {
    fun ensure(ctx: Context, replace: Boolean = false) {
        val p = Prefs(ctx)
        val req = PeriodicWorkRequestBuilder<DigestWorker>(maxOf(15, p.intervalMin).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "digest",
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<DigestWorker>()
            .setInputData(Data.Builder().putBoolean("force", true).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("digest_now", ExistingWorkPolicy.REPLACE, req)
    }

    /** Повторне сповіщення про справу завтра зранку. */
    fun snooze(ctx: Context, itemId: Long) {
        val p = Prefs(ctx)
        val morning = if (p.quietOn) p.quietTo else 8 * 60
        val at = LocalDateTime.now().toLocalDate().plusDays(1).atTime(LocalTime.of(morning / 60, morning % 60))
        val delay = Duration.between(LocalDateTime.now(), at).toMillis().coerceAtLeast(60_000)
        val req = OneTimeWorkRequestBuilder<SnoozeWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putLong("item", itemId).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("snooze_$itemId", ExistingWorkPolicy.REPLACE, req)
    }
}

class DigestWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Digest.run(applicationContext, inputData.getBoolean("force", false))
        return Result.success()
    }
}

class SnoozeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val item = Db.get(applicationContext).item(inputData.getLong("item", -1)) ?: return Result.success()
        if (!item.done) Notifier.item(applicationContext, item, "Нагадування")
        return Result.success()
    }
}

object Digest {
    private val lock = Mutex()

    /** Скільки чекати тиші в чаті перед аналізом, і максимальна затримка. */
    private const val QUIET_MS = 10 * 60_000L
    private const val MAX_WAIT_MS = 2 * 60 * 60_000L
    private const val MAX_MSGS = 600
    private const val MAX_CHARS = 60_000

    suspend fun run(ctx: Context, force: Boolean): String = lock.withLock {
        withContext(Dispatchers.IO) { runLocked(ctx, force) }
    }

    private fun nowMin(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

    private fun runLocked(ctx: Context, force: Boolean): String {
        val p = Prefs(ctx)
        val db = Db.get(ctx)
        db.cleanup()

        val quiet = p.quietOn && Prefs.inRange(nowMin(), p.quietFrom, p.quietTo)
        if (!quiet) reminders(ctx, p, db)
        if (quiet && !force) return "Тихі години"

        if (!p.cloudConsent) {
            p.lastError = "Хмарний аналіз не дозволено — увімкніть його в налаштуваннях"
            return p.lastError
        }
        if (p.apiKey.isBlank() && !Server.configured) {
            p.lastError = "Додайте ключ Gemini у налаштуваннях"
            return p.lastError
        }

        val now = System.currentTimeMillis()
        val pending = db.pending()
        val ready = pending.filter { (_, msgs) ->
            force || now - msgs.last().ts >= QUIET_MS || now - msgs.first().ts >= MAX_WAIT_MS
        }
        if (ready.isEmpty()) {
            p.lastRunAt = now
            p.lastError = ""
            return if (pending.isEmpty()) "Нових повідомлень немає" else "Чекаю, поки в чатах затихне"
        }

        // Обмежуємо розмір одного запиту: беремо найстаріші
        var budget = MAX_MSGS
        var chars = MAX_CHARS
        val batch = ArrayList<Pair<Chat, List<Msg>>>()
        for ((chat, msgs) in ready.entries.take(30)) {
            if (budget <= 0 || chars <= 0) break
            val part = ArrayList<Msg>()
            for (m in msgs) {
                val len = minOf(m.text.length, 1500) + m.sender.length + 20
                if (budget <= 0 || chars - len < 0) break
                part += m; budget--; chars -= len
            }
            if (part.isNotEmpty()) batch += chat to part
        }
        if (batch.isEmpty()) return "Нічого надсилати"

        val cats = Categories.all.filter { p.category(it) }
        if (cats.isEmpty()) {
            db.markProcessed(batch.flatMap { it.second.map(Msg::id) })
            return "Усі категорії вимкнено"
        }
        val chatsIn = batch.map { it.first.title to it.second }
        val open = db.openItems()

        val answer = try {
            if (p.apiKey.isNotBlank()) ask(p, Prompt.build(Dates.today(), chatsIn, open, cats))
            else Server.ask(p.deviceId, Server.body(Dates.today(), chatsIn, open, cats))
        } catch (e: GeminiException) {
            p.lastError = e.message ?: "Помилка Gemini"
            p.lastRunAt = now
            return p.lastError
        } catch (e: Exception) {
            p.lastError = "Немає інтернету або сервер аналізу недоступний"
            return p.lastError
        }

        val found = Prompt.parse(answer, cats)
        val byTitle = batch.associate { it.first.title to it.first }
        var newCount = 0
        val toNotify = ArrayList<Pair<Item, String?>>()
        for (f in found) {
            val chat = byTitle[f.chat]
                ?: batch.firstOrNull { f.chat.isNotBlank() && (it.first.title.contains(f.chat) || f.chat.contains(it.first.title)) }?.first
                ?: batch.first().first
            val old = f.updateOf?.let { db.item(it) }
            if (old != null) {
                db.updateItem(old.id, f)
                db.item(old.id)?.let { toNotify += it to "Оновлено" }
            } else {
                val id = db.addItem(chat.key, f)
                db.item(id)?.let { toNotify += it to null }
                newCount++
            }
        }
        val sent = batch.flatMap { it.second.map(Msg::id) }
        db.markProcessed(sent)
        p.addStats(sent.size, newCount)
        p.lastRunAt = now
        p.lastError = ""

        if (toNotify.size > 3) Notifier.summary(ctx, toNotify.map { it.first })
        else toNotify.forEach { (item, prefix) -> Notifier.item(ctx, item, prefix) }

        return if (toNotify.isEmpty()) "Нічого важливого" else "Знайдено: ${toNotify.size}"
    }

    private fun ask(p: Prefs, prompt: String): String {
        var model = p.model.ifBlank { Gemini.pickModel(p.apiKey).also { p.model = it } }
        return try {
            Gemini.generate(p.apiKey, model, prompt)
        } catch (e: GeminiException) {
            if (e.code == 404 || (e.code == 400 && e.message?.contains("model", true) == true)) {
                model = Gemini.pickModel(p.apiKey)
                p.model = model
                Gemini.generate(p.apiKey, model, prompt)
            } else throw e
        }
    }

    /** Нагадування ввечері про справи з дедлайном на завтра. */
    private fun reminders(ctx: Context, p: Prefs, db: Db) {
        if (!p.remindOn) return
        val today = Dates.today().toString()
        if (p.lastRemindDay == today || nowMin() < p.remindAt) return
        p.lastRemindDay = today
        val due = db.dueOn(Dates.today().plusDays(1).toString(), today)
        for (it in due) {
            db.setReminded(it.id, today)
            Notifier.item(ctx, it, "Завтра")
        }
    }
}
