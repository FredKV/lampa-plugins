package ua.sut.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Аналіз через сервер «Суті» (Cloudflare Worker) — без ключа в програмі. */
object Server {
    val url: String get() = BuildConfig.SERVER_URL.trimEnd('/')
    val configured: Boolean get() = url.isNotBlank()

    fun body(
        today: LocalDate,
        chats: List<ChatIn>,
        open: List<Item>,
        categories: List<String>,
        history: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
    ): JSONObject {
        val fmt = DateTimeFormatter.ofPattern(if (history) "dd.MM.yy HH:mm" else "dd.MM HH:mm")
        val jChats = JSONArray()
        for (c in chats) {
            val jm = JSONArray()
            for (m in c.msgs) jm.put(JSONObject()
                .put("sender", m.sender)
                .put("text", m.text.take(1500))
                .put("time", Instant.ofEpochMilli(m.ts).atZone(zone).format(fmt)))
            jChats.put(JSONObject().put("title", c.title).put("profile", c.profile).put("note", c.note.take(600))
                .put("messages", jm))
        }
        val jOpen = JSONArray()
        for (it in open) jOpen.put(JSONObject()
            .put("id", it.id).put("chat", it.chatTitle).put("category", it.category)
            .put("title", it.title).put("details", it.details).put("deadline", it.deadline ?: JSONObject.NULL))
        return JSONObject()
            .put("today", today.toString())
            .put("weekday", today.dayOfWeek.toString())
            .put("categories", JSONArray(categories))
            .put("history", history)
            .put("open", jOpen)
            .put("chats", jChats)
    }

    fun ask(device: String, body: JSONObject): String {
        val c = URL("$url/digest").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 20_000
        c.readTimeout = 120_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.setRequestProperty("x-sut-device", device)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        val j = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
        if (code !in 200..299) {
            throw GeminiException(code, j.optString("message").ifBlank { "Сервер Суті: помилка $code" })
        }
        return j.optString("text")
    }
}
