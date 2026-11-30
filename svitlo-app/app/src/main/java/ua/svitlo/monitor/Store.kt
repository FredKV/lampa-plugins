package ua.svitlo.monitor

import android.content.Context
import android.content.SharedPreferences

class Store(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("svitlo", Context.MODE_PRIVATE)

    var queue: String
        get() = p.getString("queue", "4.2") ?: "4.2"
        set(v) = p.edit().putString("queue", v).apply()

    /** Minutes before an outage to warn; 0 disables. */
    var leadMinutes: Int
        get() = p.getInt("lead", 30)
        set(v) = p.edit().putInt("lead", v).apply()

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
