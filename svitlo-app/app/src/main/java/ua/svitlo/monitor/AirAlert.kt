package ua.svitlo.monitor

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Air-raid alert notifications for Ivano-Frankivsk oblast (alerts.in.ua, region uid 13).
 * Checked together with the schedule (every 15 min, or every few minutes with frequent monitoring).
 * The API token is entered by the user and stays on the phone.
 */
object AirAlert {
    private const val URL_IF = "https://api.alerts.in.ua/v1/iot/active_air_raid_alerts/13.json"

    /** "A" — whole oblast, "P" — some raions, "N" — no alert. */
    private fun fetch(token: String): String {
        val c = URL(URL_IF).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("User-Agent", "SvitloIF-Android/1.0")
            val code = c.responseCode
            if (code !in 200..299) throw IOException("alerts.in.ua HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }.trim().trim('"')
        } finally {
            c.disconnect()
        }
    }

    fun check(ctx: Context) {
        val store = Store(ctx)
        if (!store.alertNotify || store.alertsToken.isBlank()) return
        val s = runCatching { fetch(store.alertsToken) }.getOrNull() ?: return
        if (s !in setOf("A", "P", "N")) return
        val now = s != "N"
        val prev = store.alertState
        store.alertState = s
        if (prev.isEmpty()) return                       // first check after turning on: just remember
        val was = prev != "N"
        if (now && !was) Notifier.raidStart(ctx, partial = s == "P")
        else if (!now && was) Notifier.raidEnd(ctx)
    }
}
