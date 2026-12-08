package ua.sut.app

import android.Manifest
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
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
    private var topInset = 0

    // Фільтр подій
    private var mode = 1 // 0 сьогодні, 1 тиждень, 2 свої дати
    private var from: LocalDate = Dates.today()
    private var to: LocalDate = Dates.today()
    private var profile: String? = null
    private var othersOpen = false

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
        Reports.schedule(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ui.background() }
        content = ui.vbox()
        scroll = ScrollView(this).apply { addView(content); isFillViewport = true; isVerticalScrollBarEnabled = false }
        nav = ui.hbox().apply { setBackgroundColor(ui.c(R.color.nav)) }
        root.addView(scroll, ui.lp(h = 0, weight = 1f))
        root.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
        root.addView(nav, ui.lp())
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val bars = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            topInset = bars.top
            content.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24))
            nav.setPadding(0, ui.dp(8), 0, bars.bottom + ui.dp(8))
            render()
            ins
        }
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars =
            resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK !=
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setPeriod(prefs.startMode)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (mode != 2) setPeriod(mode)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val rep = i.getLongExtra("share_report", -1)
        if (rep >= 0) {
            prefs.reportText(rep).takeIf { it.isNotBlank() }?.let { shareText(it) }
            setIntent(Intent(this, MainActivity::class.java))
            return
        }
        handleShare(i)
    }

    private fun listenerOn() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    // ------------------------------------------------------------------ спільне

    private fun render() {
        content.removeAllViews()
        when (tab) {
            0 -> renderEvents()
            1 -> renderGroups()
            else -> renderSettings()
        }
        renderNav()
    }

    private fun header(small: String, title: String, vararg right: View) {
        val h = ui.hbox().apply {
            gravity = Gravity.TOP
            setPadding(ui.dp(4), topInset + ui.dp(18), 0, ui.dp(18))
        }
        val col = ui.vbox()
        col.addView(ui.text(small, 15, ui.ink2, ui.medium))
        col.addView(ui.text(title, 32, ui.ink, ui.head).apply { setPadding(0, ui.dp(6), 0, 0) })
        h.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        right.forEach { h.addView(it, (it.layoutParams as LinearLayout.LayoutParams).apply { marginStart = ui.dp(10) }) }
        content.addView(h)
    }

    private fun renderNav() {
        nav.removeAllViews()
        listOf(R.drawable.ic_list to "Події", R.drawable.ic_users to "Групи", R.drawable.ic_sliders to "Налаштування")
            .forEachIndexed { i, (ic, label) ->
                val on = i == tab
                val b = ui.vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    val pill = FrameLayout(this@MainActivity).apply {
                        if (on) background = ui.round(ui.c(R.color.accent_soft), 16)
                        addView(ui.icon(ic, if (on) ui.c(R.color.accent_ink) else ui.ink3, 22),
                            FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
                    }
                    addView(pill, LinearLayout.LayoutParams(ui.dp(56), ui.dp(32)))
                    addView(ui.text(label, 12, if (on) ui.ink else ui.ink3, if (on) ui.bold else ui.medium).apply {
                        gravity = Gravity.CENTER; setPadding(0, ui.dp(5), 0, 0)
                    })
                    setOnClickListener { tab = i; scroll.scrollTo(0, 0); render() }
                }
                nav.addView(b, ui.lp(0, ui.WRAP, weight = 1f))
            }
    }

    private fun banner(title: String, action: String, onClick: () -> Unit) {
        val b = ui.card(18, 14)
        val r = ui.hbox()
        r.addView(ui.tile(R.drawable.ic_bell, ui.c(R.color.red), ui.c(R.color.red_bg), 36, 18))
        r.addView(ui.text(title, 14, ui.ink, ui.medium), ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        r.addView(ui.text(action, 13.5, ui.onAccent, ui.bold).apply {
            background = ui.round(ui.accent, 12)
            setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
            setOnClickListener { onClick() }
        }, ui.lp(ui.WRAP, ui.WRAP, l = 8))
        b.addView(r)
        content.addView(b, ui.lp(b = 14))
    }

    private fun plural(n: Int, one: String, few: String, many: String) = "$n " + Share.plural(n, one, few, many)

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** Нижня шторка з закругленими краями. */
    private fun sheet(build: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog {
        val d = BottomSheetDialog(this)
        val box = ui.vbox().apply {
            background = ui.round(ui.card, 28).apply {
                cornerRadii = floatArrayOf(ui.dp(28).toFloat(), ui.dp(28).toFloat(), ui.dp(28).toFloat(), ui.dp(28).toFloat(), 0f, 0f, 0f, 0f)
            }
            setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(28))
        }
        val inner = ui.vbox()
        box.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 3) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(16) })
        box.addView(inner)
        build(inner, d)
        d.setContentView(ScrollView(this).apply { addView(box) })
        d.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        d.behavior.skipCollapsed = true
        d.show()
        return d
    }

    private fun sheetSection(s: String) = ui.text(s.uppercase(), 12, ui.ink3, ui.medium).apply {
        letterSpacing = 0.06f; setPadding(0, ui.dp(20), 0, ui.dp(10))
    }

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
            .filter { prefs.shown(it.category) }
            .sortedWith(compareByDescending<Event> { minOf(it.lastTs, end) }.thenByDescending { it.ts })
    }

    /** День, під яким показувати подію у вибраному періоді. */
    private fun shownDay(e: Event) = Dates.day(minOf(e.lastTs, Dates.end(to)))

    private fun renderEvents() {
        val evs = periodEvents()
        header(Dates.long(Dates.today()), "Події",
            ui.roundButton(R.drawable.ic_calendar) { pickRange() },
            ui.roundButton(R.drawable.ic_share) {
                if (evs.isEmpty()) toast("Немає подій за період")
                else shareText(Share.all(evs, from, to, ::shownDay))
            })

        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }
        if (db.chats().none { it.enabled }) banner("Додайте групу або історію", "Додати") { importIntro() }

        // Лічильники
        val counts = ui.card(20, 18)
        val row = ui.hbox().apply { gravity = Gravity.TOP }
        listOf(Categories.BREAKDOWN, Categories.CANCEL, Categories.INCIDENT).forEach { cat ->
            val n = evs.count { it.category == cat }
            val col = ui.vbox()
            col.addView(ui.text(Categories.plural(cat), 12.5, ui.ink3).apply { with(ui) { lines(1) } })
            col.addView(ui.text(n.toString(), 30, if (cat == Categories.CANCEL && n > 0) ui.red else ui.ink, ui.head)
                .apply { setPadding(0, ui.dp(6), 0, 0) })
            row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        }
        counts.addView(row)
        content.addView(counts, ui.lp(b = 14))

        val sel = when (profile) { Profiles.MECH -> 1; Profiles.ENG -> 2; else -> 0 }
        content.addView(ui.seg(listOf("Усі", "Механізми", "Інженери"), sel) { i ->
            profile = when (i) { 1 -> Profiles.MECH; 2 -> Profiles.ENG; else -> null }; render()
        }, ui.lp(b = 14))

        // Список
        val list = ui.card(18, 16)
        val top = ui.hbox()
        top.addView(ui.text(when (mode) { 0 -> "Сьогодні"; 1 -> "Тиждень"; else -> "Період" }, 22, ui.ink, ui.head),
            ui.lp(0, ui.WRAP, weight = 1f))
        val drop = ui.hbox().apply {
            addView(ui.text(Dates.range(from, to).replace("–", " – "), 14, ui.ink2, ui.medium))
            addView(ui.icon(R.drawable.ic_down, ui.ink2, 16), ui.lp(ui.dp(16), ui.dp(16), l = 4))
            setPadding(ui.dp(8), ui.dp(6), 0, ui.dp(6))
        }
        drop.setOnClickListener {
            PopupMenu(this, drop).apply {
                menu.add(0, 0, 0, "Сьогодні"); menu.add(0, 1, 1, "Тиждень"); menu.add(0, 2, 2, "Обрати дати…")
                setOnMenuItemClickListener { m ->
                    if (m.itemId == 2) pickRange() else { setPeriod(m.itemId); render() }
                    true
                }
            }.show()
        }
        top.addView(drop)
        list.addView(top)

        if (evs.isEmpty()) {
            list.addView(ui.text("Подій немає", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(28), 0, ui.dp(20))
            })
        } else {
            var day: LocalDate? = null
            var first = true
            for (e in evs) {
                val d = shownDay(e)
                if (d != day) {
                    day = d
                    list.addView(ui.text(Dates.dayName(d).uppercase(), 12, ui.ink3, ui.medium).apply {
                        letterSpacing = 0.06f; setPadding(0, ui.dp(if (first) 14 else 18), 0, ui.dp(2))
                    })
                    first = true
                }
                if (!first) list.addView(ui.divider())
                list.addView(eventRow(e, d))
                first = false
            }
        }
        content.addView(list)
    }

    private fun eventRow(e: Event, shown: LocalDate): View {
        val r = ui.hbox().apply { gravity = Gravity.TOP; setPadding(0, ui.dp(12), 0, ui.dp(12)) }
        r.addView(ui.tile(Look.icon(e.category), ui.c(Look.fg(e.category)), ui.c(Look.bg(e.category))))
        val col = ui.vbox()
        val t = ui.hbox()
        t.addView(with(ui) { text(e.branch.ifEmpty { e.chatTitle }, 15, ink, bold).lines(1) }, ui.lp(0, ui.WRAP, weight = 1f))
        val firstDay = Dates.day(e.ts)
        t.addView(ui.text(if (firstDay != shown) "з " + Dates.dm(firstDay) else Dates.hm(e.ts), 12, ui.ink3), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        col.addView(t)
        col.addView(with(ui) { text(e.text, 13.5, if (e.done) ink3 else ink2, lineMult = 1.35f).lines(2) }, ui.lp(t = 4))
        if (e.done) col.addView(ui.label("Вирішено", ui.c(R.color.green), ui.c(R.color.green_bg)), ui.lp(ui.WRAP, ui.WRAP, t = 7))
        r.addView(col, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        r.setOnClickListener { eventSheet(e) }
        return r
    }

    private fun eventSheet(e: Event) = sheet { box, d ->
        val top = ui.hbox()
        top.addView(ui.tile(Look.icon(e.category), ui.c(Look.fg(e.category)), ui.c(Look.bg(e.category)), 46, 22))
        val col = ui.vbox()
        col.addView(ui.label(Categories.label(e.category), ui.c(Look.fg(e.category)), ui.c(Look.bg(e.category))), ui.lp(ui.WRAP, ui.WRAP))
        col.addView(ui.text(e.branch.ifEmpty { e.chatTitle }, 19, ui.ink, ui.bold), ui.lp(t = 6))
        top.addView(col, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        box.addView(top)
        val day = Dates.day(e.ts)
        var meta = Dates.dayMonth(day) + " " + day.year + ", " + Dates.hm(e.ts)
        val lastDay = Dates.day(e.lastTs)
        if (lastDay != day) meta += " · повторювалось до " + Dates.dm(lastDay)
        box.addView(ui.text(meta, 13, ui.ink3), ui.lp(t = 14))
        box.addView(ui.text(listOf(e.sender, e.chatTitle).filter { it.isNotBlank() }.joinToString(" · "), 13, ui.ink3), ui.lp(t = 4))
        box.addView(ui.text(e.text, 15.5, ui.ink, lineMult = 1.45f).apply { setTextIsSelectable(true) }, ui.lp(t = 14))
        if (e.done) {
            box.addView(ui.text("Вирішено" + if (e.note.isNotBlank()) "\n" + e.note else "", 13.5, ui.c(R.color.green), lineMult = 1.4f).apply {
                background = ui.round(ui.c(R.color.green_bg), 14)
                setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11))
            }, ui.lp(t = 14))
        }
        val btns = ui.hbox()
        btns.addView(ui.button("Поділитися") { d.dismiss(); shareText(Share.one(e)) }, ui.lp(0, ui.WRAP, weight = 1f))
        btns.addView(ui.button("Копіювати", false) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Суть", Share.one(e)))
            Toast.makeText(this, "Скопійовано", Toast.LENGTH_SHORT).show()
        }, ui.lp(0, ui.WRAP, l = 10, weight = 1f))
        box.addView(btns, ui.lp(t = 20))
        box.addView(ui.row(if (e.done) "Позначити невирішеним" else "Позначити вирішеним",
            left = ui.icon(R.drawable.ic_check, ui.ink2, 22)) { db.setDone(e.id, !e.done); d.dismiss(); render() }, ui.lp(t = 8))
        box.addView(ui.divider())
        box.addView(ui.row("Видалити подію", left = ui.icon(R.drawable.ic_trash, ui.red, 22), titleColor = ui.red) {
            db.deleteEvent(e.id); d.dismiss(); render()
        })
    }

    private fun shareText(s: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), null))
    }

    // ------------------------------------------------------------------ Групи

    private fun renderGroups() {
        val chats = db.chats()
        val on = chats.filter { it.enabled }
        val off = chats.filter { !it.enabled }
        header(if (on.isEmpty()) "Нічого не відстежую" else plural(on.size, "група відстежується", "групи відстежуються", "груп відстежується"),
            "Групи", ui.roundButton(R.drawable.ic_download) { importIntro() })
        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }

        if (on.isNotEmpty()) {
            content.addView(ui.section("Відстежую"))
            content.addView(ui.group(on.map { chatRow(it) }))
        }
        if (off.isNotEmpty()) {
            val h = ui.hbox().apply {
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setOnClickListener { othersOpen = !othersOpen; render() }
            }
            h.addView(ui.section("Інші чати · ${off.size}").apply { setPadding(ui.dp(22), ui.dp(18), ui.dp(6), ui.dp(8)) })
            h.addView(ui.icon(if (othersOpen) R.drawable.ic_down else R.drawable.ic_right, ui.ink3, 16).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(10) })
            content.addView(h)
            if (othersOpen) content.addView(ui.group(off.map { chatRow(it) }))
        }
        if (chats.isEmpty()) {
            content.addView(ui.text("Групи зʼявляться з першим сповіщенням\nабо після завантаження історії", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(10))
            })
        }
        content.addView(ui.group(listOf(ui.row("Завантажити історію", "Експорт чату з WhatsApp",
            left = ui.tile(R.drawable.ic_download, ui.c(R.color.green), ui.c(R.color.green_bg)),
            right = ui.icon(R.drawable.ic_right, ui.ink3, 18)) { importIntro() })), ui.lp(t = 14))
    }

    private fun chatRow(ch: Chat): View {
        val left = if (ch.enabled) ui.tile(Look.group(ch.profile), ui.c(Look.groupFg(ch.profile)), ui.c(Look.groupBg(ch.profile)))
        else ui.tile(R.drawable.ic_chat, ui.c(R.color.gray), ui.c(R.color.gray_bg))
        val sub = if (ch.enabled) plural(db.eventCount(ch.key), "подія", "події", "подій") + " · " + Apps.label(ch.app)
        else Apps.label(ch.app)
        return ui.row(ch.title, sub, left, ui.switch(ch.enabled) { b -> db.setEnabled(ch.key, b); render() }) { groupSheet(ch) }
    }

    private fun groupSheet(ch: Chat) {
        sheet { box, d ->
            fun draw() {
                box.removeAllViews()
                val c = db.chat(ch.key) ?: return
                val top = ui.hbox()
                top.addView(ui.tile(Look.group(c.profile), ui.c(Look.groupFg(c.profile)), ui.c(Look.groupBg(c.profile)), 46, 22))
                val col = ui.vbox()
                col.addView(ui.text(c.title, 19, ui.ink, ui.bold))
                col.addView(ui.text(Apps.label(c.app) + " · " + plural(db.eventCount(c.key), "подія", "події", "подій"), 13, ui.ink3), ui.lp(t = 4))
                top.addView(col, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
                box.addView(top)
                box.addView(sheetSection("Тип групи"))
                box.addView(ui.seg(listOf("Механізми", "Головні інженери"), if (c.profile == Profiles.ENG) 1 else 0) { i ->
                    db.setProfile(c.key, Profiles.all[i]); draw(); render()
                })
                box.addView(ui.text(if (c.profile == Profiles.ENG) "ДТП та пошкодження мереж сторонніми, відновлення"
                    else "Поломки транспорту, відміна робіт, відновлення", 13, ui.ink3), ui.lp(t = 10, b = 6))
                box.addView(ui.row("Відстежувати", right = ui.switch(c.enabled) { b -> db.setEnabled(c.key, b); render() }))
                box.addView(ui.divider())
                box.addView(ui.row("Сповіщення", right = ui.switch(c.notify) { b -> db.setNotify(c.key, b) }))
                box.addView(ui.divider())
                box.addView(ui.row("Прибрати групу і події", titleColor = ui.red) {
                    MaterialAlertDialogBuilder(this).setMessage("Прибрати «${c.title}» разом з подіями?")
                        .setPositiveButton("Прибрати") { _, _ -> db.deleteChat(c.key, true); d.dismiss(); render() }
                        .setNegativeButton("Скасувати", null).show()
                })
            }
            draw()
        }
    }

    // ------------------------------------------------------------------ Налаштування

    private fun renderSettings() {
        header("Суть " + packageManager.getPackageInfo(packageName, 0).versionName, "Налаштування")

        content.addView(ui.section("Сповіщення"))
        content.addView(ui.group(listOf(
            ui.row("Нові події", right = ui.switch(prefs.notify) { prefs.notify = it }),
            ui.row("Тихі години", right = ui.value(if (prefs.quietOn) Prefs.hm(prefs.quietFrom) + " – " + Prefs.hm(prefs.quietTo) else "Вимкнено")) { quietDialog() },
            ui.row("Доступ до сповіщень", right = ui.value(if (listenerOn()) "Увімкнено" else "Вимкнено")) { openListenerSettings() },
        )))

        content.addView(ui.section("Звіти"))
        val reps = Reports.all(this)
        val rows = reps.map { r ->
            ui.row(r.title(), r.schedule(), ui.tile(R.drawable.ic_report, ui.c(R.color.accent_ink), ui.c(R.color.accent_soft)),
                ui.switch(r.enabled) { b -> Reports.save(this, r.copy(enabled = b)) }) { reportSheet(r) }
        } + ui.row("Додати звіт", left = ui.tile(R.drawable.ic_plus, ui.ink2, ui.chip), titleColor = ui.ink2) { reportSheet(null) }
        content.addView(ui.group(rows))

        content.addView(ui.section("Що показувати"))
        content.addView(ui.group(Categories.all.map { cat ->
            val sub = when (cat) {
                Categories.BREAKDOWN, Categories.CANCEL -> "Механізми"
                Categories.INCIDENT -> "Інженери"
                else -> "Обидві групи"
            }
            ui.row(Categories.plural(cat), sub, right = ui.switch(prefs.shown(cat)) { prefs.setShown(cat, it) })
        }))

        content.addView(ui.section("Штучний інтелект"))
        content.addView(ui.group(listOf(
            ui.row("Gemini", "Безкоштовний ключ", ui.tile(R.drawable.ic_spark, ui.c(R.color.blue), ui.c(R.color.blue_bg)),
                ui.value(if (prefs.geminiKey.isBlank()) "Немає" else "Додано")) { keyDialog("gemini") },
            ui.row("Claude", "Запасний, якщо Gemini не відповів", ui.tile(R.drawable.ic_key, ui.c(R.color.amber), ui.c(R.color.amber_bg)),
                ui.value(if (prefs.claudeKey.isBlank()) "Немає" else "Додано")) { keyDialog("claude") },
        )))
        content.addView(ui.text("Пише короткий підсумок у звітах", 12.5, ui.ink3).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0) })

        content.addView(ui.section("Дані"))
        content.addView(ui.group(listOf(
            ui.row("Період на старті", right = ui.value(if (prefs.startMode == 0) "Сьогодні" else "Тиждень")) {
                prefs.startMode = 1 - prefs.startMode; render()
            },
            ui.row("Видалити всі події", titleColor = ui.red) {
                MaterialAlertDialogBuilder(this).setMessage("Видалити всі події? Групи залишаться.")
                    .setPositiveButton("Видалити") { _, _ -> db.deleteAllEvents(); render() }
                    .setNegativeButton("Скасувати", null).show()
            },
        )))
        content.addView(ui.text("Федір Кавінський · створено з Claude", 12, ui.ink3).apply {
            gravity = Gravity.CENTER; setPadding(0, ui.dp(22), 0, 0)
        })
    }

    private fun pickTime(min: Int, done: (Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> done(h * 60 + m) }, min / 60, min % 60, true).show()
    }

    private fun quietDialog() {
        val items = if (prefs.quietOn) arrayOf("Змінити час", "Вимкнути") else arrayOf("Увімкнути", "Обрати час")
        MaterialAlertDialogBuilder(this).setTitle("Тихі години").setItems(items) { _, i ->
            val change = (prefs.quietOn && i == 0) || (!prefs.quietOn && i == 1)
            when {
                change -> pickTime(prefs.quietFrom) { a ->
                    pickTime(prefs.quietTo) { b -> prefs.quietFrom = a; prefs.quietTo = b; prefs.quietOn = true; render() }
                }
                prefs.quietOn -> { prefs.quietOn = false; render() }
                else -> { prefs.quietOn = true; render() }
            }
        }.show()
    }

    private fun keyDialog(kind: String) {
        val gemini = kind == "gemini"
        val input = EditText(this).apply {
            setText(if (gemini) prefs.geminiKey else prefs.claudeKey)
            hint = if (gemini) "AIza…" else "sk-ant-…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            typeface = ui.regular
        }
        val box = FrameLayout(this).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0); addView(input) }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (gemini) "Ключ Gemini" else "Ключ Claude")
            .setView(box)
            .setPositiveButton("Зберегти") { _, _ ->
                val k = input.text.toString().trim()
                if (gemini) prefs.geminiKey = k else prefs.claudeKey = k
                render()
                if (k.isNotEmpty()) lifecycleScope.launch {
                    val err = withContext(Dispatchers.IO) { Ai.check(kind, k) }
                    toast(if (err == null) "Ключ працює" else "Ключ не спрацював: $err")
                }
            }
            .setNeutralButton("Де взяти") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                    if (gemini) "https://aistudio.google.com/apikey" else "https://platform.claude.com/settings/keys")))
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun reportSheet(existing: Report?) {
        var r = existing ?: Report(System.currentTimeMillis(), Profiles.MECH, setOf(1), 15 * 60, "since", true, true, 0)
        sheet { box, d ->
            fun draw() {
                box.removeAllViews()
                box.addView(ui.text(if (existing == null) "Новий звіт" else "Звіт", 22, ui.ink, ui.head))
                box.addView(sheetSection("Група"))
                box.addView(ui.seg(listOf("Механізми", "Інженери", "Усі"),
                    when (r.profile) { Profiles.MECH -> 0; Profiles.ENG -> 1; else -> 2 }) { i ->
                    r = r.copy(profile = listOf(Profiles.MECH, Profiles.ENG, "all")[i]); draw()
                })
                box.addView(sheetSection("Дні"))
                val days = ui.hbox()
                Reports.dayShort.forEachIndexed { i, s ->
                    val on = (i + 1) in r.days
                    days.addView(ui.text(s, 13.5, if (on) ui.onAccent else ui.ink, if (on) ui.bold else ui.medium).apply {
                        gravity = Gravity.CENTER
                        background = ui.round(if (on) ui.accent else ui.chip, 14)
                        setOnClickListener {
                            r = r.copy(days = if (on) r.days - (i + 1) else r.days + (i + 1)); draw()
                        }
                    }, ui.lp(0, ui.dp(44), r = if (i < 6) 5 else 0, weight = 1f))
                }
                box.addView(days)
                box.addView(ui.row("Час", left = ui.icon(R.drawable.ic_clock, ui.ink2, 22), right = ui.value(Prefs.hm(r.minute))) {
                    pickTime(r.minute) { m -> r = r.copy(minute = m); draw() }
                }, ui.lp(t = 8))
                box.addView(ui.divider())
                box.addView(sheetSection("Період"))
                box.addView(ui.seg(listOf("З минулого", "Доба", "Тиждень"), Reports.ranges.indexOf(r.range).coerceAtLeast(0)) { i ->
                    r = r.copy(range = Reports.ranges[i]); draw()
                })
                box.addView(ui.row("Підсумок від ШІ", if (prefs.geminiKey.isBlank() && prefs.claudeKey.isBlank()) "Потрібен ключ у налаштуваннях" else null,
                    right = ui.switch(r.ai) { b -> r = r.copy(ai = b) }), ui.lp(t = 8))
                box.addView(ui.button("Зберегти") {
                    if (r.days.isEmpty()) { toast("Оберіть хоча б один день"); return@button }
                    Reports.save(this, r); d.dismiss(); render()
                }, ui.lp(t = 14))
                val more = ui.hbox()
                more.addView(ui.button("Надіслати зараз", false) {
                    val rr = r
                    Reports.save(this, rr)
                    toast("Готую звіт…")
                    lifecycleScope.launch { Reports.send(applicationContext, rr); d.dismiss(); render() }
                }, ui.lp(0, ui.WRAP, weight = 1f))
                if (existing != null) {
                    more.addView(ui.button("Видалити", false) {
                        Reports.delete(this, r.id); d.dismiss(); render()
                    }.apply { setTextColor(ui.red) }, ui.lp(0, ui.WRAP, l = 10, weight = 1f))
                }
                box.addView(more, ui.lp(t = 10))
            }
            draw()
        }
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
            if (parsed == null) toast("Не вдалося прочитати файл") else importParsed(parsed)
        }
    }

    private fun handleShare(i: Intent) {
        if (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE) return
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

    private fun importParsed(parsed: Importer.Parsed) {
        if (parsed.msgs.isEmpty()) { toast("Не знайшов повідомлень"); return }
        val pn = Db.norm(parsed.title)
        val match = db.chats().filter { (parsed.app == null || it.app == parsed.app) && Db.norm(it.title).length >= 3 }
            .firstOrNull { pn == Db.norm(it.title) || pn.contains(Db.norm(it.title)) }
        var app = match?.app ?: parsed.app ?: Apps.WHATSAPP
        var prof = match?.profile ?: Profiles.guess(parsed.title) ?: Profiles.MECH
        val first = Dates.day(parsed.msgs.minOf { it.ts })
        val last = Dates.day(parsed.msgs.maxOf { it.ts })
        sheet { box, d ->
            box.addView(ui.text("Завантажити історію", 22, ui.ink, ui.head))
            box.addView(ui.text(plural(parsed.msgs.size, "повідомлення", "повідомлення", "повідомлень") + " · " +
                Dates.dm(first) + "." + first.year + " – " + Dates.dm(last) + "." + last.year, 13, ui.ink3), ui.lp(t = 6))
            box.addView(sheetSection("Назва групи"))
            val title = EditText(this).apply { setText(match?.title ?: parsed.title); typeface = ui.regular }
            box.addView(title)
            if (parsed.app == null && match == null) {
                box.addView(sheetSection("Месенджер"))
                val apps = listOf(Apps.WHATSAPP, Apps.VIBER, Apps.TELEGRAM)
                val holder = FrameLayout(this)
                fun drawApps() {
                    holder.removeAllViews()
                    holder.addView(ui.seg(apps.map { Apps.label(it) }, apps.indexOf(app)) { i -> app = apps[i]; drawApps() })
                }
                drawApps()
                box.addView(holder)
            }
            box.addView(sheetSection("Тип групи"))
            val holder = FrameLayout(this)
            fun drawP() {
                holder.removeAllViews()
                holder.addView(ui.seg(listOf("Механізми", "Головні інженери"), Profiles.all.indexOf(prof)) { i -> prof = Profiles.all[i]; drawP() })
            }
            drawP()
            box.addView(holder)
            box.addView(ui.button("Завантажити") {
                d.dismiss()
                val t = title.text.toString().trim().ifEmpty { parsed.title.ifEmpty { "Група" } }
                runImport(app, t, prof, parsed.msgs)
            }, ui.lp(t = 22))
        }
    }

    private fun runImport(app: String, title: String, prof: String, msgs: List<Msg>) {
        val wait = MaterialAlertDialogBuilder(this).setMessage("Обробляю…").setCancelable(false).show()
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) {
                val chat = db.upsertChat(app, title, prof, true)
                Engine.process(applicationContext, chat, msgs.map { Engine.In(it.sender, it.text, it.ts) }, false)
            }
            wait.dismiss()
            toast("$title: " + plural(n, "подія", "події", "подій"))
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
