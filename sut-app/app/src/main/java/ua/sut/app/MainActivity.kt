package ua.sut.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class MainActivity : AppCompatActivity() {

    private lateinit var ui: Ui
    private lateinit var db: Db
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var nav: LinearLayout
    private var tab = 0

    // Фільтр подій
    private var mode = 0 // 0 сьогодні, 1 тиждень, 2 свої дати
    private var from: LocalDate = Dates.today()
    private var to: LocalDate = Dates.today()
    private var profile: String? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ui = Ui(this)
        db = Db.get(this)
        prefs = Prefs(this)
        Notifier.channels(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg) }
        content = ui.vbox()
        scroll = ScrollView(this).apply { addView(content); isFillViewport = true }
        nav = ui.hbox().apply { setBackgroundColor(ui.card); elevation = ui.dp(6).toFloat() }
        root.addView(scroll, ui.lp(h = 0, weight = 1f))
        root.addView(nav, ui.lp())
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val bars = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(0, 0, 0, ui.dp(16))
            content.tag = bars.top
            nav.setPadding(0, ui.dp(6), 0, bars.bottom + ui.dp(6))
            render()
            ins
        }
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars =
            resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK !=
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setPeriod(0)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        if (mode != 2) setPeriod(mode)
        render()
    }

    private fun listenerOn() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    // ------------------------------------------------------------------ спільне

    private fun render() {
        content.removeAllViews()
        if (tab == 0) renderEvents() else renderGroups()
        renderNav()
    }

    private fun header(title: String, sub: String?, right: View? = null) {
        val top = (content.tag as? Int) ?: ui.dp(24)
        val h = ui.hbox().apply {
            setBackgroundColor(ui.card)
            setPadding(ui.dp(18), top + ui.dp(12), ui.dp(14), ui.dp(12))
        }
        val col = ui.vbox()
        col.addView(ui.text(title, 26, ui.ink, ui.head))
        if (sub != null) col.addView(ui.text(sub, 12.5, ui.ink3).apply { setPadding(0, ui.dp(4), 0, 0) })
        h.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        if (right != null) h.addView(right)
        content.addView(h)
    }

    private fun renderNav() {
        nav.removeAllViews()
        listOf("✦" to "Події", "☰" to "Групи").forEachIndexed { i, (ic, label) ->
            val on = i == tab
            val b = ui.vbox().apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(4), 0, ui.dp(4))
                addView(ui.text(ic, 19, if (on) ui.ink else ui.ink3).apply { gravity = Gravity.CENTER })
                addView(ui.text(label, 11, if (on) ui.ink else ui.ink3, if (on) ui.bold else ui.regular).apply {
                    gravity = Gravity.CENTER; setPadding(0, ui.dp(3), 0, 0)
                })
                setOnClickListener { tab = i; scroll.scrollTo(0, 0); render() }
            }
            nav.addView(b, ui.lp(0, ui.WRAP, weight = 1f))
        }
    }

    private fun button(s: String, primary: Boolean = true, onClick: () -> Unit) =
        ui.text(s, 13, if (primary) ui.c(R.color.on_ink) else ui.ink, ui.bold).apply {
            background = if (primary) ui.round(ui.ink, 10) else ui.round(ui.chip, 10)
            setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }

    private fun banner(title: String, action: String, onClick: () -> Unit) {
        val b = ui.hbox().apply {
            background = ui.round(ui.card, 14, ui.ink, 1.5)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(10))
        }
        b.addView(ui.text(title, 13.5, ui.ink, ui.medium), ui.lp(0, ui.WRAP, weight = 1f))
        b.addView(button(action, onClick = onClick), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        content.addView(b, ui.lp(l = 12, t = 10, r = 12))
    }

    private fun chip(s: String, on: Boolean, onClick: () -> Unit) =
        ui.text(s, 13, if (on) ui.c(R.color.on_ink) else ui.ink, if (on) ui.bold else ui.medium).apply {
            background = ui.round(if (on) ui.ink else ui.chip, 18)
            setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
            setOnClickListener { onClick() }
        }

    private fun chipRow(vararg chips: View): View {
        val row = ui.hbox().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), 0) }
        chips.forEach { row.addView(it, ui.lp(ui.WRAP, ui.WRAP, r = 7)) }
        return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun plural(n: Int, one: String, few: String, many: String) = "$n " + Share.plural(n, one, few, many)

    // ------------------------------------------------------------------ Події

    private fun setPeriod(m: Int) {
        mode = m
        val t = Dates.today()
        when (m) {
            0 -> { from = t; to = t }
            1 -> { from = t.minusDays(6); to = t }
        }
    }

    private fun pickRange() {
        val p = MaterialDatePicker.Builder.dateRangePicker()
            .setTitleText("Період")
            .setSelection(androidx.core.util.Pair(
                from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                to.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            ))
            .build()
        p.addOnPositiveButtonClickListener { sel ->
            val a = sel.first ?: return@addOnPositiveButtonClickListener
            val b = sel.second ?: a
            from = Instant.ofEpochMilli(a).atZone(ZoneOffset.UTC).toLocalDate()
            to = Instant.ofEpochMilli(b).atZone(ZoneOffset.UTC).toLocalDate()
            mode = 2
            render()
        }
        p.show(supportFragmentManager, "range")
    }

    private fun periodEvents(): List<Event> {
        val end = Dates.end(to)
        return db.events(Dates.start(from), end, profile)
            .sortedWith(compareByDescending<Event> { minOf(it.lastTs, end) }.thenByDescending { it.ts })
    }

    /** День, під яким показувати подію у вибраному періоді. */
    private fun shownDay(e: Event) = Dates.day(minOf(e.lastTs, Dates.end(to)))

    private fun renderEvents() {
        val evs = periodEvents()
        val share = ui.text("⤴", 20, ui.ink, ui.bold).apply {
            gravity = Gravity.CENTER
            background = ui.round(ui.chip, 22)
            layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
            setOnClickListener {
                if (evs.isEmpty()) Toast.makeText(this@MainActivity, "Немає подій за період", Toast.LENGTH_SHORT).show()
                else shareText(Share.all(evs, from, to, ::shownDay))
            }
        }
        header("Суть", Dates.range(from, to) + " · " + plural(evs.size, "подія", "події", "подій"), share)

        content.addView(chipRow(
            chip("Сьогодні", mode == 0) { setPeriod(0); render() },
            chip("Тиждень", mode == 1) { setPeriod(1); render() },
            chip(if (mode == 2) "📅 " + Dates.range(from, to) else "📅 Дата", mode == 2) { pickRange() },
        ))
        content.addView(chipRow(
            chip("Усі", profile == null) { profile = null; render() },
            chip("Механізми", profile == Profiles.MECH) { profile = Profiles.MECH; render() },
            chip("Інженери", profile == Profiles.ENG) { profile = Profiles.ENG; render() },
        ))

        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }
        if (db.chats().none { it.enabled }) banner("Додайте групу", "Історія") { importIntro() }

        if (evs.isEmpty()) {
            content.addView(ui.text("Подій немає", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(48), 0, 0)
            })
            return
        }
        var day: LocalDate? = null
        for (e in evs) {
            val d = shownDay(e)
            if (d != day) {
                day = d
                content.addView(ui.section(Dates.long(d)))
            }
            content.addView(card(e, d), ui.lp(l = 12, r = 12, b = 8))
        }
    }

    private fun card(e: Event, shown: LocalDate): View {
        val c = ui.vbox().apply {
            background = ui.round(ui.card, 14)
            setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(10))
        }
        val top = ui.hbox()
        val warn = e.category == Categories.CANCEL || e.category == Categories.INCIDENT
        top.addView(ui.pill(Categories.emoji(e.category) + " " + Categories.label(e.category),
            if (warn) ui.red else ui.ink, if (warn) ui.redBg else ui.chip))
        top.addView(ui.text(e.branch.ifEmpty { e.chatTitle }, 14, ui.ink, ui.bold).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, ui.lp(0, ui.WRAP, l = 8, weight = 1f))
        val first = Dates.day(e.ts)
        top.addView(ui.text(if (first != shown) "з " + Dates.dm(first) else Dates.hm(e.ts), 12, ui.ink3), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        c.addView(top)
        val body = ui.text(e.text, 14, if (e.done) ui.ink3 else ui.ink2, lineMult = 1.3f).apply { maxLines = 6 }
        c.addView(body, ui.lp(t = 8))
        if (e.done) c.addView(ui.text("✅ " + e.note.ifEmpty { "Вирішено" }, 12.5, ui.ink2).apply { maxLines = 3 }, ui.lp(t = 6))
        val bottom = ui.hbox()
        bottom.addView(ui.text(e.sender + " · " + Profiles.short(e.profile), 11.5, ui.ink3).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, ui.lp(0, ui.WRAP, weight = 1f))
        bottom.addView(ui.text("Поділитися", 12.5, ui.ink, ui.bold).apply {
            setPadding(ui.dp(10), ui.dp(6), ui.dp(4), ui.dp(2))
            setOnClickListener { shareText(Share.one(e)) }
        })
        bottom.addView(ui.text("⋯", 18, ui.ink3, ui.bold).apply {
            setPadding(ui.dp(12), 0, ui.dp(2), 0)
            setOnClickListener { eventMenu(e) }
        })
        c.addView(bottom, ui.lp(t = 6))
        c.setOnClickListener { body.maxLines = if (body.maxLines == 6) 100 else 6 }
        c.setOnLongClickListener { eventMenu(e); true }
        return c
    }

    private fun eventMenu(e: Event) {
        val items = arrayOf("Поділитися", "Копіювати", if (e.done) "Позначити невирішеним" else "Позначити вирішеним", "Видалити")
        MaterialAlertDialogBuilder(this).setItems(items) { _, i ->
            when (i) {
                0 -> shareText(Share.one(e))
                1 -> {
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Суть", Share.one(e)))
                    Toast.makeText(this, "Скопійовано", Toast.LENGTH_SHORT).show()
                }
                2 -> { db.setDone(e.id, !e.done); render() }
                3 -> { db.deleteEvent(e.id); render() }
            }
        }.show()
    }

    private fun shareText(s: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), null))
    }

    // ------------------------------------------------------------------ Групи

    private fun renderGroups() {
        header("Групи", null, button("📥 Історія") { importIntro() })
        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }

        val chats = db.chats()
        val on = chats.filter { it.enabled }
        val off = chats.filter { !it.enabled }
        if (on.isNotEmpty()) {
            content.addView(ui.section("Відстежую"))
            on.forEach { content.addView(chatRow(it)) }
        }
        if (off.isNotEmpty()) {
            content.addView(ui.section("Інші чати"))
            off.forEach { content.addView(chatRow(it)) }
        }
        if (chats.isEmpty()) {
            content.addView(ui.text("Групи зʼявляться з першим сповіщенням\nабо після завантаження історії", 13.5, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(ui.dp(20), ui.dp(40), ui.dp(20), 0)
            })
        }

        content.addView(ui.section("Налаштування"))
        setRow("Сповіщення про нові події", ui.switch(prefs.notify) { prefs.notify = it }, null)
        setRow("Доступ до сповіщень", ui.text(if (listenerOn()) "увімкнено" else "вимкнено", 13.5, ui.ink2)) { openListenerSettings() }
        content.addView(ui.text("Працює без інтернету · Автор: Федір Кавінський · створено з ✳ Claude", 11, ui.ink3).apply {
            gravity = Gravity.CENTER; setPadding(ui.dp(18), ui.dp(18), ui.dp(18), 0)
        })
    }

    private fun setRow(title: String, right: View?, onClick: (() -> Unit)?) {
        val row = ui.hbox().apply {
            setBackgroundColor(ui.card)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(14), ui.dp(12))
            minimumHeight = ui.dp(52)
        }
        row.addView(ui.text(title, 14.5, ui.ink), ui.lp(0, ui.WRAP, weight = 1f))
        if (right != null) row.addView(right, ui.lp(ui.WRAP, ui.WRAP, l = 10))
        if (onClick != null) row.setOnClickListener { onClick() }
        content.addView(row)
        content.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
    }

    private fun chatRow(ch: Chat): View {
        val row = ui.hbox().apply {
            setBackgroundColor(ui.card)
            setPadding(ui.dp(16), ui.dp(11), ui.dp(14), ui.dp(11))
        }
        val initials = ch.title.split(' ', '-', '_')
            .mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() } }.take(2)
            .joinToString("").uppercase().ifBlank { "?" }
        row.addView(ui.text(initials, 14, 0xFFFFFFFF.toInt(), ui.bold).apply {
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Apps.color(ch.app))
            }
        }, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)).apply { marginEnd = ui.dp(12) })
        val col = ui.vbox()
        col.addView(ui.text(ch.title, 14.5, ui.ink, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        col.addView(ui.text(Profiles.label(ch.profile) + " · " + Apps.label(ch.app) + " · " +
            plural(db.eventCount(ch.key), "подія", "події", "подій"), 11.5, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
        row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        row.addView(ui.switch(ch.enabled) { b -> db.setEnabled(ch.key, b); render() })
        row.setOnClickListener {
            val i = Profiles.all.indexOf(ch.profile).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this).setTitle(ch.title)
                .setSingleChoiceItems(Profiles.all.map { Profiles.label(it) }.toTypedArray(), i) { d, w ->
                    db.setProfile(ch.key, Profiles.all[w]); d.dismiss(); render()
                }
                .setNeutralButton("Прибрати") { _, _ ->
                    MaterialAlertDialogBuilder(this).setMessage("Прибрати «${ch.title}» разом з подіями?")
                        .setPositiveButton("Прибрати") { _, _ -> db.deleteChat(ch.key, true); render() }
                        .setNegativeButton("Скасувати", null).show()
                }
                .show()
        }
        val wrap = ui.vbox()
        wrap.addView(row)
        wrap.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
        return wrap
    }

    // ------------------------------------------------------------------ Імпорт історії

    private fun importIntro() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Історія чату")
            .setMessage("WhatsApp: група → ⋮ → Ще → Експорт чату → Без медіа → Суть")
            .setPositiveButton("Вибрати файл") { _, _ -> pickFile.launch(arrayOf("*/*")) }
            .setNeutralButton("Вставити текст") { _, _ -> pasteDialog() }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun pasteDialog() {
        val input = EditText(this).apply {
            minLines = 6; maxLines = 12; gravity = Gravity.TOP; typeface = ui.regular
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)
                ?.toString()?.takeIf { it.length > 20 }?.let { setText(it) }
        }
        val box = FrameLayout(this).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0); addView(input) }
        MaterialAlertDialogBuilder(this).setTitle("Вставити текст").setView(box)
            .setPositiveButton("Далі") { _, _ ->
                val t = input.text.toString()
                if (t.isNotBlank()) importParsed(Importer.parseText("", t))
            }
            .setNegativeButton("Скасувати", null).show()
    }

    private fun importUri(uri: Uri) {
        lifecycleScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                try {
                    var name = ""
                    contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: ""
                    }
                    contentResolver.openInputStream(uri)?.use { Importer.read(name, it) }
                } catch (_: Exception) { null }
            }
            if (parsed == null) Toast.makeText(this@MainActivity, "Не вдалося прочитати файл", Toast.LENGTH_LONG).show()
            else importParsed(parsed)
        }
    }

    private fun handleShare(i: Intent?) {
        if (i == null || (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE)) return
        @Suppress("DEPRECATION")
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
        }
        val uri = uris.firstOrNull { u ->
            val t = contentResolver.getType(u) ?: ""
            t.startsWith("text") || t.contains("zip") || t.contains("json") || u.toString().endsWith(".txt")
        } ?: uris.firstOrNull()
        if (uri != null) importUri(uri)
        else i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { text ->
            importParsed(Importer.parseText(i.getStringExtra(Intent.EXTRA_SUBJECT) ?: "", text))
        }
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun importParsed(parsed: Importer.Parsed) {
        if (parsed.msgs.isEmpty()) {
            Toast.makeText(this, "Не знайшов повідомлень", Toast.LENGTH_LONG).show()
            return
        }
        val pn = Db.norm(parsed.title)
        val match = db.chats().filter { (parsed.app == null || it.app == parsed.app) && Db.norm(it.title).length >= 3 }
            .firstOrNull { pn == Db.norm(it.title) || pn.contains(Db.norm(it.title)) }
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(4), ui.dp(22), 0) }
        val first = Dates.day(parsed.msgs.minOf { it.ts })
        val last = Dates.day(parsed.msgs.maxOf { it.ts })
        box.addView(ui.text(plural(parsed.msgs.size, "повідомлення", "повідомлення", "повідомлень") + " · " +
            Dates.dm(first) + "." + first.year + " – " + Dates.dm(last) + "." + last.year, 12.5, ui.ink2))
        val title = EditText(this).apply { setText(match?.title ?: parsed.title); hint = "Назва групи"; typeface = ui.regular }
        box.addView(title, ui.lp(t = 6))

        var app = match?.app ?: parsed.app ?: Apps.WHATSAPP
        if (parsed.app == null && match == null) {
            val apps = ui.hbox()
            fun drawApps() {
                apps.removeAllViews()
                listOf(Apps.WHATSAPP, Apps.VIBER, Apps.TELEGRAM).forEach { a ->
                    apps.addView(chip(Apps.label(a), a == app) { app = a; drawApps() }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
                }
            }
            drawApps()
            box.addView(apps, ui.lp(t = 10))
        }
        var prof = match?.profile ?: Profiles.guess(title.text.toString()) ?: Profiles.MECH
        val profs = ui.hbox()
        fun drawP() {
            profs.removeAllViews()
            Profiles.all.forEach { p ->
                profs.addView(chip(Profiles.label(p), p == prof) { prof = p; drawP() }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
            }
        }
        drawP()
        box.addView(profs, ui.lp(t = 10))

        MaterialAlertDialogBuilder(this).setTitle("Завантажити історію").setView(box)
            .setPositiveButton("Завантажити") { _, _ ->
                val t = title.text.toString().trim().ifEmpty { parsed.title.ifEmpty { "Група" } }
                runImport(app, t, prof, parsed.msgs)
            }
            .setNegativeButton("Скасувати", null).show()
    }

    private fun runImport(app: String, title: String, prof: String, msgs: List<Msg>) {
        val wait = MaterialAlertDialogBuilder(this).setMessage("Обробляю…").setCancelable(false).show()
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) {
                val chat = db.upsertChat(app, title, prof, true)
                Engine.process(applicationContext, chat, msgs.map { Engine.In(it.sender, it.text, it.ts) }, false)
            }
            wait.dismiss()
            Toast.makeText(this@MainActivity, "$title: " + plural(n, "подія", "події", "подій"), Toast.LENGTH_LONG).show()
            tab = 0
            profile = null
            setPeriod(1)
            render()
        }
    }

    private fun openListenerSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }
}
