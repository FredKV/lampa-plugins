package ua.sut.app

import android.content.Context

/** Перетворює повідомлення групи на події. */
object Engine {
    private const val WINDOW = 14 * 86_400_000L
    private const val FOLLOW = 30 * 60_000L
    private val open = setOf(Categories.BREAKDOWN, Categories.CANCEL, Categories.SHORTAGE, Categories.INCIDENT)

    data class In(val sender: String, val text: String, val ts: Long)

    /** Повертає кількість нових подій. */
    @Synchronized
    fun process(ctx: Context, chat: Chat, msgs: List<In>, notify: Boolean): Int {
        val db = Db.get(ctx)
        val w = db.writableDatabase
        val added = ArrayList<Long>()
        w.beginTransaction()
        try {
            // Спершу вчимося, хто як пише (лише нові повідомлення): з якого СЕЕМ і чи це координатор
            for (m in msgs) {
                val text = Rules.clean(m.text)
                if (db.wasSeen(w, Db.hash("${chat.key}|${m.sender}|$text|${m.ts / 60_000}"))) continue
                db.learnSender(w, chat.key, m.sender, Rules.branchHead(text), Rules.branchesIn(text))
            }
            for (m in msgs.sortedBy { it.ts }) {
                val text = Rules.clean(m.text)
                if (!db.firstSeen(w, Db.hash("${chat.key}|${m.sender}|$text|${m.ts / 60_000}"), m.ts)) continue
                // Продовження: автор щойно писав про конкретний СЕЕМ, а тут СЕЕМ на початку не названо
                val head = Rules.branchHead(text)
                val cont = if (head != null) null else db.said(w, chat.key, m.sender)?.takeIf { m.ts - it.second in 0..FOLLOW }?.first
                (head ?: cont)?.let { db.setSaid(w, chat.key, m.sender, it, m.ts) }
                val cat = Rules.classify(chat.profile, text) ?: continue
                val who = db.who(w, chat.key, m.sender)
                // «Механізми»: координатор відповідає про вже відому проблему, СЕЕМ не названо — не подія
                if (chat.profile == Profiles.MECH && who.coordinator && Rules.branch(text, "").isEmpty() && !Rules.restricts(text)) continue
                val branch = Rules.branch(text, m.sender, cont) { who.usual }
                val recent = db.recent(w, chat.key, m.ts - WINDOW)
                fun same(e: Event) = e.sender == m.sender || (branch.isNotEmpty() && e.branch == branch)
                if (cont != null && cat != Categories.RESOLVED) {
                    val prev = recent.firstOrNull { !it.done && it.sender == m.sender && it.branch == cont && m.ts - it.lastTs in 0..FOLLOW }
                    if (prev != null) { db.append(w, prev.id, text, m.ts); continue }
                }

                if (cat == Categories.RESOLVED) {
                    val target = recent.filter { !it.done && it.category in open && same(it) && it.ts <= m.ts }
                        .maxByOrNull { Rules.similar(it.text, text) }
                    if (target != null) {
                        db.resolve(w, target.id, Dates.dm(Dates.day(m.ts)) + " " + Dates.hm(m.ts) + " · " + text)
                        continue
                    }
                    continue // без відкритої події «відновлено» окремо не показуємо
                }
                val dup = recent.firstOrNull { !it.done && it.category == cat && same(it) && Rules.similar(it.text, text) >= 0.5 }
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
