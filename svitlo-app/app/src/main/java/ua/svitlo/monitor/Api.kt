package ua.svitlo.monitor

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Backend used by https://svitlo.oe.if.ua (Графіки аварійних відключень по РЕМ-ах). */
object Api {
    private const val BASE = "https://be-svitlo.oe.if.ua/"

    val QUEUES = listOf(
        "1.1", "1.2", "2.1", "2.2", "3.1", "3.2",
        "4.1", "4.2", "5.1", "5.2", "6.1", "6.2",
    )

    fun fetchScheduleJson(queue: String): String =
        get(BASE + "schedule-by-queue?queue=" + URLEncoder.encode(queue, "UTF-8"))

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "SvitloIF-Android/1.0")
            val code = c.responseCode
            if (code == 204) return "[]"
            if (code !in 200..299) throw IOException("Сервер відповів HTTP $code")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
