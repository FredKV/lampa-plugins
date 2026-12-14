package ua.znyzhky.app

import android.Manifest
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Рекламне повідомлення зі знижкою: SMS, Viber, Telegram, застосунок магазину… */
data class Promo(
    val id: String,
    val source: String,   // "sms" або назва пакета застосунку
    val sender: String,   // номер/ім'я відправника або назва чату
    val text: String,
    val time: Long,
    val percent: Int,
    val code: String,
    val until: String,
) {
    fun toJson() = JSONObject().put("id", id).put("src", source).put("from", sender).put("text", text).put("t", time)
        .put("p", percent).put("code", code).put("until", until)

    companion object {
        fun fromJson(o: JSONObject) = Promo(o.getString("id"), o.getString("src"), o.getString("from"), o.getString("text"),
            o.getLong("t"), o.optInt("p"), o.optString("code"), o.optString("until"))
    }
}

/** Розпізнавання рекламних повідомлень — чисті функції для тестів. */
object PromoText {
    private val promoWords = listOf("знижк", "знижен", "акці", "розпродаж", "sale", "промокод", "промо-код", "кешбек", "кешбэк",
        "cashback", "вигід", "вигода", "спецпропозиц", "спеціальна пропозиц", "black friday", "чорна п'ятниця", "1+1", "2+1",
        "дешевше", "уцінк", "купон", "подарунок за", "безкоштовна доставка", "ціна тижня", "суперціна",
        "скидк", "акция", "распродаж")

    /** Сервісні повідомлення, які не є рекламою. */
    private val serviceWords = listOf("код підтвердження", "код для входу", "ваш код", "одноразовий пароль", "otp", "пароль:",
        "verification code", "списання", "зарахування", "баланс:", "залишок", "переказ", "оплата карткою", "ттн", "посилка",
        "відправлення №", "доставлено", "борг", "заборгован", "код подтверждения", "не повідомляйте",
        "посилк", "посилок", "прогноз", "опади", "температур", "заряд", "батаре", "акумулятор", "футляр", "навушник")

    private val rePercent = Regex("""(?<![\d.,])(\d{1,2})\s?%""")
    /** Відсоток саме як знижка: «-30%», «−30 %», «мінус 30%». Голе «40%» (опади, заряд) — не знижка. */
    private val reMinus = Regex("""(?:[-−–]\s?|мінус\s)(\d{1,2})\s?%""")
    private val reCode = Regex("""(?i)(?:промо-?код|promo ?code|код)\s*[:«"“]?\s*([A-ZА-ЯІЇЄҐ0-9][A-ZА-ЯІЇЄҐ0-9_-]{2,20})""")
    private val reUntil = Regex("""(?i)(?<!\p{L})до\s+(\d{1,2}[./]\d{1,2}(?:[./]\d{2,4})?|\d{1,2}\s+(?:січня|лютого|березня|квітня|травня|червня|липня|серпня|вересня|жовтня|листопада|грудня))""")

    fun isPromo(text: String): Boolean {
        val t = text.lowercase().replace('’', '\'')
        if (t.length < 12) return false
        if (serviceWords.any { t.contains(it) }) return false
        return promoWords.any { t.contains(it) } || reMinus.containsMatchIn(t)
    }

    fun percent(text: String) = rePercent.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 3..95 }.maxOrNull() ?: 0

    fun code(text: String): String {
        val c = reCode.find(text)?.groupValues?.get(1) ?: return ""
        // Код має містити цифри або бути написаний великими літерами.
        return if (c.any(Char::isDigit) || c == c.uppercase()) c else ""
    }

    fun until(text: String) = reUntil.find(text)?.groupValues?.get(1)?.let { "до $it" }.orEmpty()

    /** Відправники, яких не враховуємо (не магазини). */
    private val ignoredSenders = listOf("vodafone", "kyivstar", "lifecell", "novaposhta", "nova poshta", "нова пошта", "ukrposhta", "укрпошта",
        "meest", "googlequicksearchbox", "gms", "weather", "погода", "systemui", "clock", "calendar")
    fun ignored(sender: String) = sender.lowercase().let { s -> ignoredSenders.any { s.contains(it) } }

    fun make(source: String, sender: String, text: String, time: Long): Promo? {
        if (ignored(sender)) return null
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (!isPromo(clean)) return null
        val id = (source + "|" + sender + "|" + clean.take(200)).hashCode().toString(16)
        return Promo(id, source, sender.trim(), clean, time, percent(clean), code(clean), until(clean))
    }
}

/** Сховище повідомлень. */
class PromoRepo(private val ctx: Context) {
    private val file = File(ctx.filesDir, "promos.json")
    private val hidden = File(ctx.filesDir, "promos_hidden.json")

    @Synchronized fun all(): List<Promo> = try {
        if (!file.exists()) emptyList() else JSONArray(file.readText()).let { a -> (0 until a.length()).map { Promo.fromJson(a.getJSONObject(it)) }.filterNot { PromoText.ignored(it.sender) || !PromoText.isPromo(it.text) } }
    } catch (_: Exception) { emptyList() }

    private fun hiddenIds(): Set<String> = try {
        if (!hidden.exists()) emptySet() else JSONArray(hidden.readText()).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
    } catch (_: Exception) { emptySet() }

    /** Додає нові; повертає ті, яких ще не було. Зберігаємо 90 днів і не більше 1500 штук. */
    @Synchronized fun add(items: List<Promo>): List<Promo> {
        val cur = all(); val known = cur.map { it.id }.toSet() + hiddenIds()
        val fresh = items.filter { it.id !in known }.distinctBy { it.id }
        if (fresh.isEmpty()) return emptyList()
        val limit = System.currentTimeMillis() - 90L * 86400000
        val merged = (cur + fresh).filter { it.time > limit }.sortedByDescending { it.time }.take(1500)
        file.writeText(JSONArray().apply { merged.forEach { put(it.toJson()) } }.toString())
        return fresh
    }

    @Synchronized fun remove(id: String) {
        val list = all().filterNot { it.id == id }
        file.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
        hidden.writeText(JSONArray(hiddenIds() + id).toString())
    }

    /** Читає вхідні SMS за останні 60 днів. */
    fun importSms(): Int {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return 0
        val since = System.currentTimeMillis() - 60L * 86400000
        val found = ArrayList<Promo>()
        try {
            ctx.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} > ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} DESC")?.use { c ->
                while (c.moveToNext()) {
                    PromoText.make("sms", c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2))?.let { found += it }
                }
            }
        } catch (_: Exception) { }
        return add(found).size
    }

    companion object {
        fun smsAllowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

        fun listenerAllowed(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(ctx, PromoListener::class.java).flattenToString()
            return flat.split(':').any { it == me }
        }

        /** Людська назва джерела. */
        fun sourceName(src: String) = when (src) {
            "sms" -> "SMS"
            "com.viber.voip" -> "Viber"
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram" -> "Telegram"
            "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
            "org.thoughtcrime.securesms" -> "Signal"
            "com.facebook.orca" -> "Messenger"
            "com.instagram.android" -> "Instagram"
            "com.google.android.gm" -> "Gmail"
            else -> src.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}

/** Нові SMS одразу. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = msgs.firstOrNull()?.displayOriginatingAddress ?: ""
        val text = msgs.joinToString("") { it.displayMessageBody ?: "" }
        val p = PromoText.make("sms", sender, text, System.currentTimeMillis()) ?: return
        val fresh = PromoRepo(ctx).add(listOf(p))
        Notify.promos(ctx, fresh)
    }
}

/** Сповіщення месенджерів і застосунків магазинів. */
class PromoListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val prefs = Prefs(this)
        if (!prefs.readAllApps && sbn.packageName !in messengers) return
        // SMS читаємо напряму, щоб не дублювати сповіщення застосунку повідомлень.
        if (sbn.packageName in smsApps && PromoRepo.smsAllowed(this)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        val p = PromoText.make(sbn.packageName, title, text, sbn.postTime) ?: return
        val fresh = PromoRepo(this).add(listOf(p))
        Notify.promos(this, fresh)
    }

    companion object {
        val messengers = setOf("com.viber.voip", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
            "com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms", "com.facebook.orca", "com.instagram.android",
            "com.google.android.gm", "com.google.android.apps.messaging", "com.samsung.android.messaging")
        val smsApps = setOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms",
            "com.android.messaging", "com.miui.mms", "com.oneplus.mms")
    }
}
