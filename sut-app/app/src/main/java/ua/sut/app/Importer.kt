package ua.sut.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/**
 * Розбір завантаженої історії чату:
 *  - WhatsApp: «Експортувати чат» (.txt або .zip);
 *  - Telegram Desktop: експорт у форматі JSON (result.json);
 *  - будь-який скопійований текст.
 */
object Importer {

    data class Parsed(val app: String?, val title: String, val msgs: List<Msg>)

    /** Читає файл (txt / zip / json) і повертає розібрану історію. */
    fun read(name: String, input: InputStream, zone: ZoneId = ZoneId.systemDefault()): Parsed {
        val bytes = input.readBytes()
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (isZip) {
            var best: Pair<String, String>? = null
            ZipInputStream(bytes.inputStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name.substringAfterLast('/')
                    if (!e.isDirectory && (n.endsWith(".txt", true) || n.endsWith(".json", true))) {
                        val t = z.readBytes().toString(Charsets.UTF_8)
                        if (best == null || t.length > best!!.second.length) best = n to t
                    }
                }
            }
            val (n, t) = best ?: return Parsed(null, titleFromFile(name), emptyList())
            val inner = parseText(n, t, zone)
            return if (inner.title.isBlank() || inner.title == "_chat") inner.copy(title = titleFromFile(name)) else inner
        }
        return parseText(name, bytes.toString(Charsets.UTF_8), zone).let {
            if (it.title.isBlank()) it.copy(title = titleFromFile(name)) else it
        }
    }

    fun parseText(name: String, text: String, zone: ZoneId = ZoneId.systemDefault()): Parsed {
        val t = text.trimStart('﻿').trim()
        if (t.startsWith("{")) {
            telegramJson(t, zone)?.let { return it }
        }
        val wa = whatsApp(t, zone)
        if (wa.isNotEmpty()) return Parsed(Apps.WHATSAPP, titleFromFile(name), wa)
        return Parsed(null, titleFromFile(name), plain(t))
    }

    // ---------------- WhatsApp ----------------

    private val waLine = Regex(
        """^‎?\[?(\d{1,2})[./-](\d{1,2})[./-](\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?[\s\u202F\u00A0]?([AaPp]\.?\s?[Mm]\.?)?]?\s*(?:[-–—]\s*)?(.*)$"""
    )

    private class Raw(val a: Int, val b: Int, val y: Int, val h: Int, val m: Int, val s: Int, val ampm: String?, var rest: String)

    fun whatsApp(text: String, zone: ZoneId = ZoneId.systemDefault()): List<Msg> {
        val raws = ArrayList<Raw>()
        for (line in text.lines()) {
            val mm = waLine.matchEntire(line.trimEnd())
            if (mm != null) {
                val g = mm.groupValues
                raws += Raw(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(),
                    g[6].toIntOrNull() ?: 0, g[7].ifBlank { null }, g[8])
            } else if (raws.isNotEmpty() && line.isNotBlank()) {
                raws.last().rest += "\n" + line
            }
        }
        if (raws.isEmpty()) return emptyList()
        // Порядок дня й місяця: якщо десь перше число > 12 — це день
        val dayFirst = when {
            raws.any { it.a > 12 } -> true
            raws.any { it.b > 12 } -> false
            else -> true
        }
        val out = ArrayList<Msg>()
        for ((i, r) in raws.withIndex()) {
            val colon = r.rest.indexOf(": ")
            if (colon <= 0 || colon > 60) continue // системне повідомлення
            val sender = r.rest.substring(0, colon).trim().trim('‎', '~', ' ')
            val body = r.rest.substring(colon + 2).trim()
            if (body.isEmpty() || isMediaStub(body)) continue
            val day = if (dayFirst) r.a else r.b
            val month = if (dayFirst) r.b else r.a
            val year = if (r.y < 100) 2000 + r.y else r.y
            var hour = r.h
            r.ampm?.lowercase()?.let { ap ->
                if (ap.startsWith("p") && hour < 12) hour += 12
                if (ap.startsWith("a") && hour == 12) hour = 0
            }
            val ts = try {
                LocalDateTime.of(year, month, day, hour, r.m, r.s).atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) { continue }
            out += Msg(-(i + 1L), "", sender, body, ts)
        }
        return out
    }

    private val stubs = Regex(
        """^(<.*(omitted|пропущено|вилучено|опущено|медіа|media|attached|додано).*>|.*\(file attached\)|.*\(файл додано\)|null)$""",
        RegexOption.IGNORE_CASE,
    )

    private fun isMediaStub(s: String) = stubs.matches(s.trim()) ||
        s.trim() in setOf("Це повідомлення видалено", "This message was deleted", "Вы удалили это сообщение", "Ви видалили це повідомлення")

    // ---------------- Telegram Desktop JSON ----------------

    fun telegramJson(text: String, zone: ZoneId = ZoneId.systemDefault()): Parsed? {
        val root = try { JSONObject(text) } catch (_: Exception) { return null }
        val chatObj: JSONObject = when {
            root.has("messages") -> root
            root.optJSONObject("chats")?.optJSONArray("list") != null -> {
                // Повний експорт: беремо чат з найбільшою кількістю повідомлень
                val list = root.getJSONObject("chats").getJSONArray("list")
                (0 until list.length()).map { list.getJSONObject(it) }
                    .maxByOrNull { it.optJSONArray("messages")?.length() ?: 0 } ?: return null
            }
            else -> return null
        }
        val arr = chatObj.optJSONArray("messages") ?: return null
        val iso = DateTimeFormatter.ISO_LOCAL_DATE_TIME
        val out = ArrayList<Msg>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (m.optString("type", "message") != "message") continue
            val body = tgText(m.opt("text")).trim()
            if (body.isEmpty()) continue
            val ts = m.optString("date_unixtime").toLongOrNull()?.times(1000) ?: try {
                LocalDateTime.parse(m.optString("date"), iso).atZone(zone).toInstant().toEpochMilli()
            } catch (_: Exception) { continue }
            out += Msg(-(i + 1L), "", m.optString("from").takeIf { it != "null" } ?: "", body, ts)
        }
        return Parsed(Apps.TELEGRAM, chatObj.optString("name").takeIf { it != "null" } ?: "", out)
    }

    private fun tgText(v: Any?): String = when (v) {
        is String -> v
        is JSONArray -> (0 until v.length()).joinToString("") { i ->
            when (val p = v.get(i)) {
                is String -> p
                is JSONObject -> p.optString("text")
                else -> ""
            }
        }
        else -> ""
    }

    // ---------------- Простий текст ----------------

    /** Текст без дат: кожен абзац — окреме повідомлення; «Імʼя: текст» розпізнається. */
    fun plain(text: String): List<Msg> {
        val now = System.currentTimeMillis()
        val blocks = text.split(Regex("""\n\s*\n""")).flatMap { b ->
            val lines = b.lines().filter { it.isNotBlank() }
            if (lines.size > 1 && lines.count { Extract.splitSender(it).first.isNotEmpty() } >= lines.size / 2) lines else listOf(b)
        }.map { it.trim() }.filter { it.isNotEmpty() }
        return blocks.mapIndexed { i, b ->
            val (sender, body) = Extract.splitSender(b)
            Msg(-(i + 1L), "", sender, body, now - (blocks.size - i) * 1000L)
        }
    }

    // ---------------- Назва з імені файлу ----------------

    /** «WhatsApp Chat with X», «Чат WhatsApp з X», «Бесіда WhatsApp із користувачем X», «Чат WhatsApp із групою «X»»… */
    private val waPrefix = Regex(
        """^(?:бесіда|чат|розмова|переписка|листування|chat)?\s*whatsapp\s*(?:chat|чат)?\s*[-–—]?\s*""" +
            """(?:(?:із|зі|з|со|с|with)\s+)?(?:(?:користувачем|користувачкою|групою|контактом|пользователем|группой|group)\s+)?""",
        RegexOption.IGNORE_CASE,
    )

    fun titleFromFile(name: String): String {
        var n = name.substringAfterLast('/').substringBeforeLast('.')
        if (n.contains("whatsapp", true)) n = n.replaceFirst(waPrefix, "")
        n = n.trim().trim('«', '»', '"', '\'', ' ')
        return if (n.equals("_chat", true) || n.equals("result", true) || n.equals("messages", true)) "" else n
    }
}
