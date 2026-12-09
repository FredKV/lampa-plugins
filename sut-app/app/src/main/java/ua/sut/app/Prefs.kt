package ua.sut.app

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

class Prefs(ctx: Context) {
    private val p: SharedPreferences = ctx.applicationContext.getSharedPreferences("sut", Context.MODE_PRIVATE)

    /** Сповіщати про нові події. */
    var notify: Boolean
        get() = p.getBoolean("notify", true)
        set(v) = p.edit().putBoolean("notify", v).apply()

    /** Тихі години: хвилини від півночі. */
    var quietOn: Boolean
        get() = p.getBoolean("quiet_on", false)
        set(v) = p.edit().putBoolean("quiet_on", v).apply()
    var quietFrom: Int
        get() = p.getInt("quiet_from", 22 * 60)
        set(v) = p.edit().putInt("quiet_from", v).apply()
    var quietTo: Int
        get() = p.getInt("quiet_to", 7 * 60)
        set(v) = p.edit().putInt("quiet_to", v).apply()

    fun quietNow(): Boolean {
        if (!quietOn) return false
        val c = Calendar.getInstance()
        return inRange(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), quietFrom, quietTo)
    }

    /** Період на старті: 0 сьогодні, 1 тиждень, 3 місяць, 4 рік, 5 усі. */
    var startMode: Int
        get() = p.getInt("start_mode2", 5)
        set(v) = p.edit().putInt("start_mode2", v).apply()

    /** Тема: 0 світла, 1 темна, 2 як у системі. */
    var theme: Int
        get() = p.getInt("theme", 0)
        set(v) = p.edit().putInt("theme", v).apply()

    /** Хто пише за кілька СЕЕМ: прізвища через кому. */
    var sharedSenders: String
        get() = p.getString("shared_senders", "") ?: ""
        set(v) = p.edit().putString("shared_senders", v.trim()).apply()
    fun sharedNames() = names(sharedSenders)

    /** Координатори: прізвища через кому. */
    var coordinators: String
        get() = p.getString("coordinators", "") ?: ""
        set(v) = p.edit().putString("coordinators", v.trim()).apply()
    fun coordinatorNames() = names(coordinators)

    private fun names(s: String) = s.split(',', ';', '\n').map { it.trim().lowercase() }.filter { it.length >= 3 }

    /** Фільтр за СЕЕМ (порожньо — усі). */
    var branches: Set<String>
        get() = p.getStringSet("branches", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("branches", v).apply()

    /** Які категорії показувати. */
    fun shown(cat: String) = p.getBoolean("show_$cat", true)
    fun setShown(cat: String, on: Boolean) = p.edit().putBoolean("show_$cat", on).apply()

    /** Ключі ШІ (зберігаються лише на телефоні). */
    var geminiKey: String
        get() = p.getString("gemini_key", "") ?: ""
        set(v) = p.edit().putString("gemini_key", v.trim()).apply()
    var claudeKey: String
        get() = p.getString("claude_key", "") ?: ""
        set(v) = p.edit().putString("claude_key", v.trim()).apply()

    /** Адреса, на яку пропонувати звіт кнопкою «На пошту». */
    var reportEmail: String
        get() = p.getString("report_email", "") ?: ""
        set(v) = p.edit().putString("report_email", v.trim()).apply()

    /** Звіти за розкладом (JSON). */
    var reportsJson: String
        get() = p.getString("reports", "[]") ?: "[]"
        set(v) = p.edit().putString("reports", v).apply()

    /** Текст останнього звіту — для «Поділитися» зі сповіщення. */
    fun reportText(id: Long) = p.getString("report_text_$id", "") ?: ""
    fun setReportText(id: Long, s: String) = p.edit().putString("report_text_$id", s).apply()

    companion object {
        fun hm(min: Int) = String.format("%02d:%02d", min / 60, min % 60)

        /** Чи потрапляє хвилина доби в проміжок (з переходом через північ). */
        fun inRange(now: Int, from: Int, to: Int): Boolean =
            if (from == to) false
            else if (from < to) now in from until to
            else now >= from || now < to
    }
}
