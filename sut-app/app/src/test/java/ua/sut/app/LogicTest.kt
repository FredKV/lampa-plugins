package ua.sut.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LogicTest {
    private val cats = Categories.all

    @Test fun parsesItems() {
        val json = """{"items":[
          {"chat":"5-Б Батьки","category":"money","title":"Здати 350 грн","details":"На картку Олені","deadline":"2026-12-11","update_of":null},
          {"chat":"5-Б Клас","category":"weird","title":"Канікули з 24.12","details":"","deadline":null,"update_of":7},
          {"chat":"x","category":"bring","title":"","details":"порожній заголовок — пропустити"}
        ]}"""
        val r = Prompt.parse(json, cats)
        assertEquals(2, r.size)
        assertEquals("money", r[0].category)
        assertEquals("2026-12-11", r[0].deadline)
        assertNull(r[0].updateOf)
        assertEquals("info", r[1].category)
        assertEquals(7L, r[1].updateOf)
        assertNull(r[1].deadline)
    }

    @Test fun parsesFencedAndBadJson() {
        assertEquals(1, Prompt.parse("```json\n[{\"title\":\"A\",\"category\":\"bring\"}]\n```", cats).size)
        assertTrue(Prompt.parse("not json", cats).isEmpty())
        assertTrue(Prompt.parse("{\"items\":[]}", cats).isEmpty())
        assertTrue(Prompt.parse("[{\"title\":\"A\",\"category\":\"money\"}]", listOf("bring")).isEmpty())
    }

    @Test fun badDeadlineBecomesNull() {
        val r = Prompt.parse("""[{"title":"A","category":"event","deadline":"пятниця"}]""", cats)
        assertNull(r[0].deadline)
    }

    @Test fun choosesNewestStableFlash() {
        val names = listOf(
            "gemini-2.5-flash", "gemini-3.0-flash-preview", "gemini-3.0-flash", "gemini-3.0-flash-lite",
            "gemini-3.0-flash-image", "gemini-3.0-pro", "gemini-3.0-flash-tts", "text-embedding-004",
        )
        assertEquals("gemini-3.0-flash", Gemini.chooseModel(names))
        assertEquals("gemini-flash-latest", Gemini.chooseModel(listOf("gemini-flash-latest", "gemini-pro-latest")))
        assertNull(Gemini.chooseModel(listOf("gemini-3.0-pro")))
    }

    @Test fun deadlineChips() {
        val t = LocalDate.of(2026, 12, 7) // понеділок
        assertEquals("сьогодні", Dates.chip(t, t))
        assertEquals("завтра", Dates.chip(t.plusDays(1), t))
        assertEquals("до пт, 11.12", Dates.chip(t.plusDays(4), t))
        assertTrue(Dates.urgent(t.plusDays(1), t))
        assertFalse(Dates.urgent(t.plusDays(2), t))
    }

    @Test fun quietHoursAcrossMidnight() {
        assertTrue(Prefs.inRange(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Prefs.inRange(3 * 60, 22 * 60, 7 * 60))
        assertFalse(Prefs.inRange(12 * 60, 22 * 60, 7 * 60))
        assertTrue(Prefs.inRange(13 * 60, 12 * 60, 14 * 60))
    }

    @Test fun titlesAndSenders() {
        assertEquals("5-Б Батьки", Extract.cleanTitle("5-Б Батьки (12 повідомлень)"))
        assertEquals("Батьки 5-Б", Extract.groupFromTitle("Олена @ Батьки 5-Б"))
        assertEquals("Олена" to "Здаємо по 350", Extract.splitSender("Олена: Здаємо по 350"))
        assertTrue(Extract.isService("5 нових повідомлень"))
        assertTrue(Extract.isService("12 messages from 3 chats"))
        assertFalse(Extract.isService("Завтра принести фарби"))
    }

    @Test fun workCategoriesAndResolved() {
        val r = Prompt.parse("""{"items":[
          {"chat":"Механізми","category":"breakdown","title":"Зламався КрАЗ","date":"2026-12-05"},
          {"chat":"Механізми","category":"resolved","title":"КрАЗ відремонтовано","update_of":4,"resolved":true}
        ]}""", listOf("bring"))
        assertEquals(2, r.size)
        assertEquals("breakdown", r[0].category)
        assertEquals("2026-12-05", r[0].date)
        assertTrue(r[1].resolved)
        assertEquals(4L, r[1].updateOf)
    }

    @Test fun importsWhatsAppAndroid() {
        val z = java.time.ZoneOffset.UTC
        val txt = "07.12.26, 09:15 - Повідомлення захищені наскрізним шифруванням.\n" +
            "07.12.26, 09:16 - Олена: Здаємо по 350 грн\nдо пʼятниці\n" +
            "07.12.26, 09:17 - Іван: <Медіафайл пропущено>\n" +
            "13.12.26, 18:02 - Іван: Добре"
        val p = Importer.parseText("WhatsApp Chat with 5-Б Батьки.txt", txt, z)
        assertEquals(Apps.WHATSAPP, p.app)
        assertEquals("5-Б Батьки", p.title)
        assertEquals(2, p.msgs.size)
        assertEquals("Здаємо по 350 грн\nдо пʼятниці", p.msgs[0].text)
        assertEquals(java.time.LocalDateTime.of(2026, 12, 7, 9, 16).toInstant(z).toEpochMilli(), p.msgs[0].ts)
    }

    @Test fun importsWhatsAppIosAndUs() {
        val z = java.time.ZoneOffset.UTC
        val ios = Importer.whatsApp("[07.12.26, 09:16:05] Олена: Привіт\n[08.12.26, 10:00:00] Іван: Ок", z)
        assertEquals(2, ios.size)
        val us = Importer.whatsApp("12/7/26, 9:16 PM - Ann: Hi\n12/13/26, 9:00 AM - Bob: Yo", z)
        assertEquals(java.time.LocalDateTime.of(2026, 12, 7, 21, 16).toInstant(z).toEpochMilli(), us[0].ts)
    }

    @Test fun importsTelegramJson() {
        val json = """{"name":"Головні інженери","type":"private_group","messages":[
          {"id":1,"type":"service","date":"2026-12-01T08:00:00","actor":"X"},
          {"id":2,"type":"message","date":"2026-12-01T08:05:00","date_unixtime":"1764576300","from":"Петро",
           "text":["Збито опору ",{"type":"bold","text":"№12"}," Л-5"]}
        ]}"""
        val p = Importer.parseText("result.json", json)
        assertEquals(Apps.TELEGRAM, p.app)
        assertEquals("Головні інженери", p.title)
        assertEquals(1, p.msgs.size)
        assertEquals("Збито опору №12 Л-5", p.msgs[0].text)
        assertEquals(1764576300000L, p.msgs[0].ts)
    }

    @Test fun importsPlainText() {
        val p = Importer.parseText("", "Олена: здаємо 300\nІван: ок\nМарія: я за")
        assertEquals(3, p.msgs.size)
        assertEquals("Олена", p.msgs[0].sender)
    }

    @Test fun exportFileTitles() {
        assertEquals("Механізми", Importer.titleFromFile("Бесіда WhatsApp із користувачем Механізми.txt"))
        assertEquals("5-Б Батьки", Importer.titleFromFile("WhatsApp Chat with 5-Б Батьки.zip"))
        assertEquals("Головні інженери", Importer.titleFromFile("Чат WhatsApp із групою «Головні інженери».txt"))
        assertEquals("Збори", Importer.titleFromFile("Чат WhatsApp Збори.txt"))
        assertEquals("", Importer.titleFromFile("_chat.txt"))
    }

    @Test fun thinkingConfigPerModel() {
        assertEquals("low", Gemini.thinking("gemini-3.6-flash")!!.getString("thinkingLevel"))
        assertEquals(0, Gemini.thinking("gemini-2.5-flash")!!.getInt("thinkingBudget"))
        assertNull(Gemini.thinking("gemini-2.5-flash-lite"))
        assertNull(Gemini.thinking("gemini-flash-latest"))
    }

    @Test fun retriesOnlyTemporaryErrors() {
        var n = 0
        val r = Gemini.retrying(3) { n++; if (n < 2) throw GeminiException(503, "busy") else "ok" }
        assertEquals("ok", r)
        n = 0
        try { Gemini.retrying(3) { n++; throw GeminiException(401, "bad key") } } catch (_: GeminiException) {}
        assertEquals(1, n)
    }

    @Test fun groupNamesMatchLoosely() {
        assertEquals(Db.norm("5-Б Батьки"), Db.norm("  5б БАТЬКИ 🏫"))
        assertFalse(Db.norm("5-Б Батьки") == Db.norm("5-А Батьки"))
    }

    @Test fun serverBodyIsStructured() {
        val msgs = listOf(Msg(1, "viber:A", "Олена", "Здаємо по 350", 1_765_000_000_000))
        val b = Server.body(LocalDate.of(2026, 12, 7), listOf(ChatIn("A", Profiles.TRANSPORT, "", msgs)), emptyList(), listOf("money"),
            zone = java.time.ZoneOffset.UTC)
        assertEquals("transport", b.getJSONArray("chats").getJSONObject(0).getString("profile"))
        assertEquals("2026-12-07", b.getString("today"))
        assertEquals("money", b.getJSONArray("categories").getString(0))
        val m = b.getJSONArray("chats").getJSONObject(0).getJSONArray("messages").getJSONObject(0)
        assertEquals("Олена", m.getString("sender"))
        assertEquals("06.12 05:46", m.getString("time"))
    }

    @Test fun promptContainsChatsAndKnownItems() {
        val msgs = listOf(Msg(1, "viber:A", "Олена", "Здаємо по 350 до пʼятниці", 1_765_000_000_000))
        val open = listOf(Item(5, "viber:A", "A", "viber", "money", "Здати 300 грн", "", "2026-12-11", 0, false))
        val p = Prompt.build(LocalDate.of(2026, 12, 7), listOf(ChatIn("A", Profiles.INCIDENT, "лише Л-5", msgs)), open, cats)
        assertTrue(p.contains("головних інженерів"))
        assertTrue(p.contains("лише Л-5"))
        assertTrue(p.contains("=== Чат: A ==="))
        assertTrue(p.contains("Олена: Здаємо по 350"))
        assertTrue(p.contains("id=5"))
    }
}
