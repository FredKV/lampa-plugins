package ua.svitlo.monitor

import android.content.Context
import android.content.SharedPreferences

class Store(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("svitlo", Context.MODE_PRIVATE)

    /** The user has picked a queue on the welcome screen. Older installs that already have data count as done. */
    var onboarded: Boolean
        get() = p.getBoolean("onboarded", p.contains("queue") || p.contains("json"))
        set(v) = p.edit().putBoolean("onboarded", v).apply()

    var queue: String
        get() = p.getString("queue", "4.2") ?: "4.2"
        set(v) = p.edit().putString("queue", v).apply()

    /** Minutes before an outage to warn; 0 disables. */
    var leadMinutes: Int
        get() = p.getInt("lead", 30).takeIf { it > 0 } ?: 30
        set(v) = p.edit().putInt("lead", v).apply()

    var remindEnabled: Boolean
        get() = p.getBoolean("remind", p.getInt("lead", 30) > 0)
        set(v) = p.edit().putBoolean("remind", v).apply()

    /** Minutes before an outage to warn, 0 = off. */
    val effectiveLead: Int get() = if (remindEnabled) leadMinutes else 0

    var quietEnabled: Boolean
        get() = p.getBoolean("quiet", false)
        set(v) = p.edit().putBoolean("quiet", v).apply()

    /** Minutes from midnight. */
    var quietStart: Int
        get() = p.getInt("quiet_start", 23 * 60)
        set(v) = p.edit().putInt("quiet_start", v).apply()

    var quietEnd: Int
        get() = p.getInt("quiet_end", 7 * 60)
        set(v) = p.edit().putInt("quiet_end", v).apply()

    fun isQuietNow(): Boolean {
        if (!quietEnabled) return false
        val t = java.time.LocalTime.now(KYIV)
        val m = t.hour * 60 + t.minute
        val s = quietStart
        val e = quietEnd
        return if (s == e) false else if (s < e) m in s until e else (m >= s || m < e)
    }

    /** Extra queues shown as additional carousel pages, in page order (main queue excluded). */
    var extraQueues: List<String>
        get() = QueueList.parse(p.getString("extra_queues", ""), queue)
        set(v) = p.edit().putString("extra_queues", QueueList.serialize(v)).apply()

    /** Last carousel page the user had open. */
    var lastPage: Int
        get() = p.getInt("last_page", 0)
        set(v) = p.edit().putInt("last_page", v).apply()

    /** Per-queue cache for extra queues (kept apart from the main queue's cache). */
    fun extraJson(q: String): String? = p.getString("x_json_$q", null)
    fun extraFetch(q: String): Long = p.getLong("x_fetch_$q", 0L)
    fun saveExtra(q: String, json: String) {
        p.edit().putString("x_json_$q", json).putLong("x_fetch_$q", System.currentTimeMillis()).apply()
    }
    fun extraDays(q: String): List<Day>? =
        extraJson(q)?.let { runCatching { Schedule.parse(it, q) }.getOrNull() }
    fun dropExtra(q: String) { p.edit().remove("x_json_$q").remove("x_fetch_$q").apply() }

    /** Launcher icon background (index into AppIcons.BGS) and bulb colour. */
    var iconBg: Int
        get() = p.getInt("icon_bg", AppIcons.DEFAULT_BG).coerceIn(0, AppIcons.BGS.lastIndex)
        set(v) = p.edit().putInt("icon_bg", v).apply()

    var iconBulb: Int
        get() = p.getInt("icon_bulb", AppIcons.DEFAULT_BULB)
        set(v) = p.edit().putInt("icon_bulb", v).apply()

    /** ThemeMode.SYSTEM / LIGHT / DARK */
    var theme: Int
        get() = p.getInt("theme", 0)
        set(v) = p.edit().putInt("theme", v).apply()

    var notifyOff: Boolean
        get() = p.getBoolean("notify_off", true)
        set(v) = p.edit().putBoolean("notify_off", v).apply()

    var notifyRestore: Boolean
        get() = p.getBoolean("notify_restore", true)
        set(v) = p.edit().putBoolean("notify_restore", v).apply()

    var notifyChanges: Boolean
        get() = p.getBoolean("notify_changes", true)
        set(v) = p.edit().putBoolean("notify_changes", v).apply()

    /** Frequent monitoring via foreground service. */
    var monitorEnabled: Boolean
        get() = p.getBoolean("monitor", false)
        set(v) = p.edit().putBoolean("monitor", v).apply()

    /** Show the bulb icon in the status bar while frequent monitoring runs. */
    /** Show the "Світло є" periods in the day list (off → only outages are listed). */
    var showLightHours: Boolean
        get() = p.getBoolean("show_light_hours", true)
        set(v) = p.edit().putBoolean("show_light_hours", v).apply()

    var statusIcon: Boolean
        get() = p.getBoolean("status_icon", true)
        set(v) = p.edit().putBoolean("status_icon", v).apply()

    var monitorInterval: Int
        get() = p.getInt("monitor_interval", 5)
        set(v) = p.edit().putInt("monitor_interval", v).apply()

    /** Cached raw JSON for [cachedQueue]. */
    val cachedJson: String? get() = p.getString("json", null)
    val cachedQueue: String? get() = p.getString("json_queue", null)
    val lastFetch: Long get() = p.getLong("last_fetch", 0L)
    val signature: String? get() = p.getString("sig", null)

    fun saveFetch(queue: String, json: String, sig: String) {
        p.edit().putString("json", json).putString("json_queue", queue).putString("sig", sig)
            .putLong("last_fetch", System.currentTimeMillis()).apply()
    }

    /** alerts.in.ua API token entered by the user (never built into the app). */
    var alertsToken: String
        get() = p.getString("alerts_token", "") ?: ""
        set(v) = p.edit().putString("alerts_token", v.trim()).apply()

    /** Bottom switch: 0 = Світло, 1 = Тривоги. */
    var tab: Int
        get() = p.getInt("tab", 0)
        set(v) = p.edit().putInt("tab", v).apply()

    /** Last alerts responses, so the page opens with data. */
    var alertsActive: String?
        get() = p.getString("alerts_active", null)
        set(v) = p.edit().putString("alerts_active", v).putLong("alerts_active_at", System.currentTimeMillis()).apply()
    val alertsActiveAt: Long get() = p.getLong("alerts_active_at", 0L)
    var alertsHistory: String?
        get() = p.getString("alerts_history", null)
        set(v) = p.edit().putString("alerts_history", v).putLong("alerts_history_at", System.currentTimeMillis()).apply()
    val alertsHistoryAt: Long get() = p.getLong("alerts_history_at", 0L)

    var alarmCodes: Set<String>
        get() = p.getStringSet("alarm_codes", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("alarm_codes", v).apply()

    /** Parsed cache for the currently selected queue, or null. */
    fun cachedDays(): List<Day>? {
        val json = cachedJson ?: return null
        if (cachedQueue != queue) return null
        return runCatching { Schedule.parse(json, queue) }.getOrNull()
    }
}
