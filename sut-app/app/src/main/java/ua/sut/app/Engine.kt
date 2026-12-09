package ua.sut.app

import android.content.Context

/** Перетворює повідомлення групи на події. */
object Engine {
    private const val WINDOW = 14 * 86_400_000L
    private val open = setOf(Categories.BREAKDOWN, Categories.CANCEL, Categories.SHORTAGE, Categories.INCIDENT)

    data class In(val sender: String, val text: String, val ts: Long)

    /** Повертає кількість нових подій. */
    @Synchronized
    fun process(ctx: Context, chat: Chat, msgs: List<In>, notify: Boolean): Int {
        val db = Db.get(ctx)
        Rules.sharedNames = Prefs(ctx).sharedNames()
        Rules.coordinatorNames = Prefs(ctx).coordinatorNames()
        val w = db.writableDatabase
        val added = ArrayList<Long>()
        w.beginTransaction()
        try {
            // Спершу вчимося, з якого СЕЕМ пише кожен автор (лише нові повідомлення)
            for (m in msgs) {
                if (Rules.sharedSender(m.sender)) continue
                val text = Rules.clean(m.text)
                val b = Rules.branchHead(text) ?: continue
                if (!db.wasSeen(w, Db.hash("${chat.key}|${m.sender}|$text|${m.ts / 60_000}"))) db.learnSender(w, m.sender, b)
            }
            for (m in msgs.sortedBy { it.ts }) {
                val text = Rules.clean(m.text)
                if (!db.firstSeen(w, Db.hash("${chat.key}|${m.sender}|$text|${m.ts / 60_000}"), m.ts)) continue
                val cat = Rules.classify(chat.profile, text) ?: continue
                // Координатор відповідає про вже відому проблему, СЕЕМ не названо — не подія
                if (Rules.coordinator(m.sender) && Rules.branch(text, "").isEmpty()) continue
                val branch = Rules.branch(text, m.sender) { db.usualBranch(w, m.sender) }
                val recent = db.recent(w, chat.key, m.ts - WINDOW)
                fun same(e: Event) = e.sender == m.sender || (branch.isNotEmpty() && e.branch == branch)

                if (cat == Categories.RESOLVED) {
                    val target = recent.filter { !it.done && it.category in open && same(it) && it.ts <= m.ts }
                        .maxByOrNull { Rules.similar(it.text, text) }
                    if (target != null) {
                        db.resolve(w, target.id, Dates.dm(Dates.day(m.ts)) + " " + Dates.hm(m.ts) + " · " + text)
                        continue
                    }
                    continue // без відкритої події «відновлено» окремо не показуємо
                }
                val dup = recent.firstOrNull { it.category == cat && same(it) && Rules.similar(it.text, text) >= 0.5 }
                if (dup != null) { db.touch(w, dup.id, m.ts); continue }
                added += db.addEvent(w, chat.key, cat, branch, m.sender, text, m.ts)
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        val prefs = Prefs(ctx)
        if (notify && chat.notify && added.isNotEmpty() && !prefs.quietNow()) {
            val evs = added.mapNotNull { db.event(it) }.filter { prefs.shown(it.category) }
            if (evs.isEmpty()) return added.size
            if (evs.size <= 4) evs.forEach { Notifier.event(ctx, it) } else Notifier.summary(ctx, evs)
        }
        return added.size
    }
}
