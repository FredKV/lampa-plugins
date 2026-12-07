package ua.sut.app

import android.content.Context
import android.content.SharedPreferences

class Prefs(ctx: Context) {
    private val p: SharedPreferences = ctx.applicationContext.getSharedPreferences("sut", Context.MODE_PRIVATE)

    var apiKey: String
        get() = p.getString("api_key", "") ?: ""
        set(v) = p.edit().putString("api_key", v.trim()).apply()

    /** Модель, яку знайшли автоматично (кеш). */
    var model: String
        get() = p.getString("model", "") ?: ""
        set(v) = p.edit().putString("model", v).apply()

    /** Інтервал перевірки, хвилини. */
    var intervalMin: Int
        get() = p.getInt("interval", 60)
        set(v) = p.edit().putInt("interval", v).apply()

    /** Тихі години: хвилини від півночі. */
    var quietFrom: Int
        get() = p.getInt("quiet_from", 22 * 60)
        set(v) = p.edit().putInt("quiet_from", v).apply()
    var quietTo: Int
        get() = p.getInt("quiet_to", 7 * 60)
        set(v) = p.edit().putInt("quiet_to", v).apply()
    var quietOn: Boolean
        get() = p.getBoolean("quiet_on", true)
        set(v) = p.edit().putBoolean("quiet_on", v).apply()

    /** Нагадування про дедлайн напередодні. */
    var remindAt: Int
        get() = p.getInt("remind_at", 19 * 60)
        set(v) = p.edit().putInt("remind_at", v).apply()
    var remindOn: Boolean
        get() = p.getBoolean("remind_on", true)
        set(v) = p.edit().putBoolean("remind_on", v).apply()
    var lastRemindDay: String
        get() = p.getString("last_remind", "") ?: ""
        set(v) = p.edit().putString("last_remind", v).apply()

    /** Згода на хмарний аналіз (вимкнено, доки користувач явно не дозволить). */
    var cloudConsent: Boolean
        get() = p.getBoolean("cloud_consent", false)
        set(v) = p.edit().putBoolean("cloud_consent", v).apply()
    var consentAsked: Boolean
        get() = p.getBoolean("consent_asked", false)
        set(v) = p.edit().putBoolean("consent_asked", v).apply()

    /** Випадковий ідентифікатор встановлення — тільки для денного ліміту на сервері. */
    val deviceId: String
        get() = p.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also {
            p.edit().putString("device_id", it).apply()
        }

    fun category(c: String) = p.getBoolean("cat_$c", true)
    fun setCategory(c: String, on: Boolean) = p.edit().putBoolean("cat_$c", on).apply()

    // Статистика для підказки на головному
    var lastRunAt: Long
        get() = p.getLong("last_run", 0)
        set(v) = p.edit().putLong("last_run", v).apply()
    var lastError: String
        get() = p.getString("last_error", "") ?: ""
        set(v) = p.edit().putString("last_error", v).apply()
    var statDay: String
        get() = p.getString("stat_day", "") ?: ""
        set(v) = p.edit().putString("stat_day", v).apply()
    var statMsgs: Int
        get() = p.getInt("stat_msgs", 0)
        set(v) = p.edit().putInt("stat_msgs", v).apply()
    var statItems: Int
        get() = p.getInt("stat_items", 0)
        set(v) = p.edit().putInt("stat_items", v).apply()

    fun addStats(msgs: Int, items: Int) {
        val today = Dates.today().toString()
        if (statDay != today) {
            statDay = today; statMsgs = 0; statItems = 0
        }
        statMsgs += msgs
        statItems += items
    }

    companion object {
        fun hm(min: Int) = String.format("%02d:%02d", min / 60, min % 60)

        /** Чи потрапляє хвилина доби в тихі години (з переходом через північ). */
        fun inRange(now: Int, from: Int, to: Int): Boolean =
            if (from == to) false
            else if (from < to) now in from until to
            else now >= from || now < to
    }
}
