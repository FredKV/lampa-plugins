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
import kotlinx.coroutines.launch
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

    /** Робочі групи: аналіз через кілька хвилин після нового повідомлення, не чекаючи планового запуску. */
    fun soon(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<DigestWorker>()
            .setInitialDelay(3, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("digest_soon", ExistingWorkPolicy.KEEP, req)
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
    private const val HISTORY_CHARS = 40_000
    private const val FAST_QUIET_MS = 2 * 60_000L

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
        val ready = pending.filter { (chat, msgs) ->
            val wait = if (Profiles.fast(chat.profile)) FAST_QUIET_MS else QUIET_MS
            force || now - msgs.last().ts >= wait || now - msgs.first().ts >= MAX_WAIT_MS
        }
        if (ready.isEmpty()) {
            p.lastRunAt = now
            p.lastError = ""
            return if (pending.isEmpty()) "Нових повідомлень немає" else "Чекаю, поки в чатах затихне"
        }

        val batch = takeBudget(ready.entries.take(30).map { it.key to it.value }, MAX_CHARS)
        if (batch.isEmpty()) return "Нічого надсилати"

        val result = try {
            analyze(ctx, p, db, batch, history = false)
        } catch (e: GeminiException) {
            p.lastError = e.message ?: "Помилка Gemini"
            p.lastRunAt = now
            return p.lastError
        } catch (e: Exception) {
            p.lastError = "Немає інтернету або сервер аналізу недоступний"
            return p.lastError
        }
        val sent = batch.flatMap { it.second.map(Msg::id) }
        db.markProcessed(sent)
        p.addStats(sent.size, result.newCount)
        p.lastRunAt = now
        p.lastError = ""

        val toNotify = result.changed
        if (toNotify.size > 3) Notifier.summary(ctx, toNotify.map { it.first })
        else toNotify.forEach { (item, prefix) -> Notifier.item(ctx, item, prefix) }
        return if (toNotify.isEmpty()) "Нічого важливого" else "Знайдено: ${toNotify.size}"
    }

    /** Бере повідомлення по чатах, поки вміщаються в ліміт символів одного запиту. */
    fun takeBudget(chats: List<Pair<Chat, List<Msg>>>, maxChars: Int): List<Pair<Chat, List<Msg>>> {
        var budget = MAX_MSGS
        var chars = maxChars
        val batch = ArrayList<Pair<Chat, List<Msg>>>()
        for ((chat, msgs) in chats) {
            if (budget <= 0 || chars <= 0) break
            val part = ArrayList<Msg>()
            for (m in msgs) {
                val len = minOf(m.text.length, 1500) + m.sender.length + 20
                if (budget <= 0 || chars - len < 0) break
                part += m; budget--; chars -= len
            }
            if (part.isNotEmpty()) batch += chat to part
        }
        return batch
    }

    class Result(val changed: List<Pair<Item, String?>>, val newCount: Int)

    /** Один запит до AI + збереження знайденого. Кидає GeminiException / IOException. */
    private fun analyze(ctx: Context, p: Prefs, db: Db, batch: List<Pair<Chat, List<Msg>>>, history: Boolean): Result {
        val cats = Categories.all.filter { p.category(it) }
        val chatsIn = batch.map { (c, m) -> ChatIn(c.title, c.profile, c.note, m) }
        val open = db.openItems()
        val answer = if (p.apiKey.isNotBlank()) ask(p, Prompt.build(Dates.today(), chatsIn, open, cats, history))
        else Gemini.retrying(2) { Server.ask(p.deviceId, Server.body(Dates.today(), chatsIn, open, cats, history)) }

        val found = Prompt.parse(answer, cats)
        val byTitle = batch.associate { it.first.title to it.first }
        var newCount = 0
        val changed = ArrayList<Pair<Item, String?>>()
        val zone = java.time.ZoneId.systemDefault()
        for (f in found) {
            val chat = byTitle[f.chat]
                ?: batch.firstOrNull { f.chat.isNotBlank() && (it.first.title.contains(f.chat) || f.chat.contains(it.first.title)) }?.first
                ?: batch.first().first
            val old = f.updateOf?.let { db.item(it) }
            if (old != null) {
                if (f.resolved) {
                    db.setDone(old.id, true)
                    db.item(old.id)?.let { changed += it to "Вирішено" }
                } else {
                    db.updateItem(old.id, f)
                    db.item(old.id)?.let { changed += it to "Оновлено" }
                }
                continue
            }
            // Час запису: для історії — дата події, щоб у списку лягло на свій день
            val created = if (history) Dates.parse(f.date)?.atTime(12, 0)?.atZone(zone)?.toInstant()?.toEpochMilli()
                ?: System.currentTimeMillis() else System.currentTimeMillis()
            val doneNow = f.resolved || f.category == "resolved" && history ||
                (history && Dates.parse(f.deadline)?.isBefore(Dates.today()) == true)
            val id = db.addItem(chat.key, f, created, doneNow)
            db.item(id)?.let { changed += it to null }
            newCount++
        }
        return Result(changed, newCount)
    }

    /**
     * Аналіз завантаженої історії чату: ділить на частини й надсилає по черзі.
     * [progress] отримує (зроблено частин, усього частин).
     */
    suspend fun importHistory(
        ctx: Context, chat: Chat, msgs: List<Msg>, progress: (Int, Int) -> Unit,
    ): Pair<Boolean, String> = lock.withLock {
        withContext(Dispatchers.IO) {
            val p = Prefs(ctx)
            val db = Db.get(ctx)
            if (!p.cloudConsent) return@withContext false to "Спершу дозвольте хмарний аналіз у налаштуваннях"
            if (p.apiKey.isBlank() && !Server.configured) return@withContext false to "Додайте ключ Gemini у налаштуваннях"
            val parts = ArrayList<List<Msg>>()
            var rest = msgs
            while (rest.isNotEmpty()) {
                val b = takeBudget(listOf(chat to rest), HISTORY_CHARS)
                val taken = b.firstOrNull()?.second ?: listOf(rest.first())
                parts += taken
                rest = rest.drop(taken.size)
            }
            var found = 0
            parts.forEachIndexed { i, part ->
                if (ImportJob.cancel) {
                    return@withContext false to "Зупинено. Оброблено $i з ${parts.size} частин, знайдено: $found."
                }
                progress(i, parts.size)
                try {
                    found += analyze(ctx, p, db, listOf(chat to part), history = true).newCount
                } catch (e: GeminiException) {
                    return@withContext false to (e.message ?: "Помилка Gemini") +
                        (if (i > 0) "\n\nОброблено $i з ${parts.size} частин, знайдено: $found." else "") +
                        "\n\nСпробуйте завантажити історію ще раз трохи згодом."
                } catch (e: Exception) {
                    return@withContext false to "Немає інтернету або сервер аналізу недоступний"
                }
            }
            progress(parts.size, parts.size)
            true to (if (found == 0) "Важливого в історії не знайдено" else "З історії знайдено: $found")
        }
    }

    private fun ask(p: Prefs, prompt: String): String {
        val primary = p.model.ifBlank { Gemini.pickModel(p.apiKey).also { p.model = it } }
        try {
            return Gemini.retrying { Gemini.generate(p.apiKey, primary, prompt) }
        } catch (e: GeminiException) {
            val modelGone = e.code == 404 || (e.code == 400 && e.message?.contains("model", true) == true)
            if (!modelGone && e.code !in Gemini.TEMPORARY) throw e
            // Перевантажена або зникла модель — пробуємо запасні
            val others = Gemini.pickModels(p.apiKey).filter { it != primary }.take(2)
            if (modelGone) others.firstOrNull()?.let { p.model = it }
            var last: GeminiException = e
            for (m in others) {
                try {
                    return Gemini.retrying(2) { Gemini.generate(p.apiKey, m, prompt) }
                } catch (x: GeminiException) {
                    last = x
                    if (x.code !in Gemini.TEMPORARY && x.code != 404) throw x
                }
            }
            throw last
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

/** Фоновий аналіз історії: працює, навіть якщо закрити екран; стан читає діалог прогресу. */
object ImportJob {
    @Volatile var running = false
    @Volatile var part = 0
    @Volatile var total = 0
    @Volatile var startedAt = 0L
    @Volatile var partStartedAt = 0L
    @Volatile var cancel = false
    @Volatile var result: Pair<Boolean, String>? = null
    @Volatile var title = ""
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    fun start(ctx: Context, chat: Chat, msgs: List<Msg>): Boolean {
        if (running) return false
        running = true; cancel = false; result = null; part = 0; total = 0
        title = chat.title
        startedAt = System.currentTimeMillis(); partStartedAt = startedAt
        val app = ctx.applicationContext
        scope.launch {
            val r = try {
                Digest.importHistory(app, chat, msgs) { d, t -> part = d; total = t; partStartedAt = System.currentTimeMillis() }
            } catch (e: Exception) {
                false to "Помилка: ${e.message ?: e.javaClass.simpleName}"
            }
            result = r
            running = false
            Gemini.retryNote = ""
            Notifier.simple(app, "Історія «$title»: " + if (r.first) "готово" else "не вдалося", r.second)
        }
        return true
    }
}
