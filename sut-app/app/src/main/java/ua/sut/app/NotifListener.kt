package ua.sut.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** Читає сповіщення Viber / Telegram / WhatsApp і складає повідомлення в базу. */
class NotifListener : NotificationListenerService() {

    /** Щойно доступ увімкнено — забираємо все, що вже висить у шторці. */
    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach { onNotificationPosted(it) }
        } catch (_: Throwable) {}
    }

    /** Система відʼєднала слухача (оновлення, економія заряду) — просимо підʼєднати знову. */
    override fun onListenerDisconnected() {
        try { requestRebind(android.content.ComponentName(this, NotifListener::class.java)) } catch (_: Throwable) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = Apps.of(sbn.packageName) ?: return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        try {
            val db = Db.get(this)
            val p = Extract.from(n)
            if (p == null || p.msgs.isEmpty()) {
                val ex = n.extras
                db.log(ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(), "",
                    ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(), "не розібрано")
                return
            }
            val last = p.msgs.last()
            // Загальні сповіщення самого месенджера («WhatsApp: 3 повідомлення з 2 чатів»)
            if (p.chat.isBlank() || p.chat.equals(Apps.label(app), true)) { db.log(p.chat, last.first, last.second, "службове"); return }
            val chat = db.upsertChat(app, p.chat, null)
            if (!chat.enabled) { db.log(p.chat, last.first, last.second, "група не відстежується"); return }
            Prefs(this).setLive(chat.key, System.currentTimeMillis())
            val added = Engine.process(this, chat, p.msgs.map { Engine.In(it.first, it.second, it.third) }, Prefs(this).notify)
            db.log(chat.title, last.first, last.second, if (added > 0) "нових подій: $added" else "не подія")
            if (System.currentTimeMillis() % 50 == 0L) db.cleanupSeen()
        } catch (_: Throwable) {
            // Ніколи не падаємо через чуже сповіщення
        }
    }
}

object Extract {
    data class Parsed(val chat: String, val msgs: List<Triple<String, String, Long>>)

    private val countSuffix = Regex("""\s*[(（]\s*\d+[^)）]*[)）]\s*$""")
    private val serviceText = Regex(
        """^(\d+\s+(new\s+|нов\S*\s+)?(messages?|повідомлен\S*|сообщени\S*)( from \d+ chats?| з \d+ чат\S*)?|Checking for new messages|Перевірка нових повідомлень.*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun cleanTitle(t: String): String = t.replace(countSuffix, "").trim()

    fun isService(text: String) = serviceText.matches(text.trim())

    /** Розбирає «Ім'я: текст» у підсумкових сповіщеннях без MessagingStyle. */
    fun splitSender(text: String): Pair<String, String> {
        val i = text.indexOf(": ")
        return if (i in 1..40 && !text.substring(0, i).contains('\n')) text.substring(0, i) to text.substring(i + 2)
        else "" to text
    }

    fun from(n: Notification): Parsed? {
        val ex = n.extras ?: return null
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val rawTitle = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()

        if (style != null && style.messages.isNotEmpty()) {
            val conv = style.conversationTitle?.toString()?.takeIf { it.isNotBlank() }
            var title = conv ?: rawTitle ?: return null
            // WhatsApp іноді: "Група: Ім'я" або "Ім'я @ Група"
            if (conv == null) title = groupFromTitle(title)
            val msgs = style.messages.mapNotNull { m ->
                val t = m.text?.toString()?.trim().orEmpty()
                if (t.isEmpty() || isService(t)) null
                else Triple(m.person?.name?.toString() ?: "я", t, m.timestamp)
            }
            return Parsed(cleanTitle(title), msgs)
        }

        val title = rawTitle ?: return null
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()
        if (text.isEmpty() || isService(text)) return null
        val (sender, body) = splitSender(text)
        val ts = if (n.`when` > 0) n.`when` else System.currentTimeMillis()
        return Parsed(cleanTitle(groupFromTitle(title)), listOf(Triple(sender, body, ts)))
    }

    /** "Ім'я @ Група" → "Група"; "Група: Ім'я" → "Група". */
    fun groupFromTitle(t: String): String {
        val at = t.indexOf(" @ ")
        if (at > 0) return t.substring(at + 3)
        val colon = t.indexOf(": ")
        if (colon > 0) return t.substring(0, colon)
        return t
    }
}
