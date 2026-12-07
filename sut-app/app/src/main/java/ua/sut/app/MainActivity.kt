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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class MainActivity : AppCompatActivity() {

    private lateinit var ui: Ui
    private lateinit var db: Db
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var nav: LinearLayout
    private var tab = 0
    private var groupFilter: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ui = Ui(this)
        db = Db.get(this)
        prefs = Prefs(this)
        Notifier.channels(this)
        Sched.ensure(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg) }
        content = ui.vbox()
        scroll = ScrollView(this).apply { addView(content); isFillViewport = true }
        refresh = SwipeRefreshLayout(this).apply {
            addView(scroll)
            setColorSchemeColors(ui.ink)
            setOnRefreshListener { checkNow() }
        }
        nav = ui.hbox().apply {
            setBackgroundColor(ui.card)
            elevation = ui.dp(6).toFloat()
        }
        root.addView(refresh, ui.lp(h = 0, weight = 1f))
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
        if (intent?.getIntExtra("tab", -1)?.let { it >= 0 } == true) tab = intent.getIntExtra("tab", 0)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        render()
        if (listenerOn() && !prefs.consentAsked) askConsent()
    }

    private fun listenerOn() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun checkNow() {
        refresh.isRefreshing = true
        lifecycleScope.launch {
            val msg = Digest.run(applicationContext, true)
            refresh.isRefreshing = false
            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            render()
        }
    }

    // ------------------------------------------------------------------ спільне

    private fun render() {
        content.removeAllViews()
        when (tab) {
            0 -> renderItems()
            1 -> renderGroups()
            else -> renderSettings()
        }
        renderNav()
    }

    private fun header(title: String, sub: String, extra: View? = null) {
        val top = (content.tag as? Int) ?: ui.dp(24)
        val h = ui.vbox().apply {
            setBackgroundColor(ui.card)
            setPadding(ui.dp(18), top + ui.dp(12), ui.dp(18), ui.dp(14))
            addView(ui.text(title, 26, ui.ink, ui.head))
            addView(ui.text(sub, 12.5, ui.ink3).apply { setPadding(0, ui.dp(4), 0, 0) })
            if (extra != null) addView(extra, ui.lp(ui.WRAP, ui.WRAP, t = 9))
        }
        content.addView(h)
        content.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = ui.dp(1)))
    }

    private fun renderNav() {
        nav.removeAllViews()
        val tabs = listOf("✦" to "Важливе", "☰" to "Групи", "⚙" to "Налаштування")
        tabs.forEachIndexed { i, (ic, label) ->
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
        refresh.isEnabled = tab == 0
    }

    private fun banner(title: String, body: String, button: String?, onClick: (() -> Unit)?) {
        val b = ui.vbox().apply {
            background = ui.round(ui.card, 16, ui.ink, 1.5)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            addView(ui.text(title, 14, ui.ink, ui.bold))
            addView(ui.text(body, 12.5, ui.ink2).apply { setPadding(0, ui.dp(4), 0, 0) })
            if (button != null && onClick != null) {
                addView(ui.text(button, 13, ui.c(R.color.on_ink), ui.bold).apply {
                    background = ui.round(ui.ink, 10)
                    setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
                    setOnClickListener { onClick() }
                }, ui.lp(ui.WRAP, ui.WRAP, t = 10))
            }
        }
        content.addView(b, ui.lp(l = 12, t = 10, r = 12))
    }

    private fun note(s: String) {
        content.addView(ui.text(s, 12, ui.ink2, lineMult = 1.35f).apply {
            background = ui.round(ui.c(R.color.note), 12)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }, ui.lp(l = 12, t = 10, r = 12))
    }

    private fun plural(n: Int, one: String, few: String, many: String): String {
        val m10 = n % 10; val m100 = n % 100
        return "$n " + when {
            m10 == 1 && m100 != 11 -> one
            m10 in 2..4 && m100 !in 12..14 -> few
            else -> many
        }
    }

    // ------------------------------------------------------------------ Важливе

    private fun renderItems() {
        val items = db.items()
        val today = Dates.today()
        val open = items.filter { !it.done }
        val soon = open.count { i -> Dates.parse(i.deadline)?.let { Dates.urgent(it, today) } == true }
        val pillText = if (open.isEmpty()) "Усе зроблено"
        else plural(open.size, "справа", "справи", "справ") + (if (soon > 0) " · $soon до завтра" else "")
        header("Суть", Dates.long(today), ui.pill(pillText, ui.c(R.color.on_ink), ui.ink, size = 11).apply {
            background = ui.round(ui.ink, 20); setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
        })

        // Підказки, якщо щось не налаштовано
        if (!listenerOn()) {
            banner("Дайте доступ до сповіщень",
                "Так програма бачитиме повідомлення з Viber, Telegram і WhatsApp. Якщо перемикач сірий і не вмикається — " +
                    "відкрийте «Про застосунок» → ⋮ (угорі праворуч) → «Дозволити обмежені налаштування», і спробуйте ще раз.",
                "Відкрити налаштування") { openListenerSettings() }
        } else if (!prefs.cloudConsent) {
            banner("Дозвольте аналіз", "Щоб знаходити важливе, тексти з вибраних груп надсилаються на аналіз у Google Gemini. " +
                "Без вашого дозволу нічого не надсилається.", "Докладніше") { askConsent() }
        } else if (prefs.apiKey.isBlank() && !Server.configured) {
            banner("Додайте ключ Gemini", "Безкоштовний ключ: aistudio.google.com → Get API key. Він зберігається тільки на телефоні.",
                "Вписати ключ") { askKey() }
        } else if (db.chats().none { it.enabled }) {
            banner("Оберіть групи", "Групи зʼявляться у вкладці «Групи», щойно з них прийде сповіщення. Увімкніть потрібні.",
                "До груп") { tab = 1; render() }
        }
        if (prefs.lastError.isNotBlank() && prefs.cloudConsent && (prefs.apiKey.isNotBlank() || Server.configured)) {
            note("⚠️ " + prefs.lastError)
        }

        if (items.isEmpty()) {
            content.addView(ui.text("Поки нічого важливого.\nЯк тільки в чатах вирішать щось про гроші, речі чи збори — воно зʼявиться тут.",
                14, ui.ink3, lineMult = 1.4f).apply {
                gravity = Gravity.CENTER; setPadding(ui.dp(30), ui.dp(50), ui.dp(30), ui.dp(30))
            })
        }

        var lastDay: java.time.LocalDate? = null
        for (it in items) {
            val day = Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
            if (day != lastDay) {
                lastDay = day
                content.addView(ui.section(when (day) {
                    today -> "Сьогодні"
                    today.minusDays(1) -> "Вчора"
                    else -> Dates.dayMonth(day)
                }))
            }
            content.addView(itemCard(it, today), ui.lp(l = 12, r = 12, b = 8))
        }

        if (prefs.statDay == today.toString() && prefs.statMsgs > 0) {
            note("🤫 За сьогодні оброблено " + plural(prefs.statMsgs, "повідомлення", "повідомлення", "повідомлень") +
                " — важливого: ${prefs.statItems}.")
        }
        val pend = db.pendingCount()
        if (pend > 0 && listenerOn() && prefs.cloudConsent) {
            content.addView(ui.text("Чекають аналізу: $pend · потягніть вниз, щоб перевірити зараз", 11.5, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(ui.dp(12), ui.dp(12), ui.dp(12), 0)
            })
        }
    }

    private fun itemCard(it: Item, today: java.time.LocalDate): View {
        val card = ui.hbox().apply {
            gravity = Gravity.TOP
            background = ui.round(ui.card, 16)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        val box = ui.checkbox(it.done).apply {
            setOnClickListener { _ -> db.setDone(it.id, !it.done); Notifier.cancel(this@MainActivity, it.id); render() }
        }
        card.addView(box, LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)).apply { marginEnd = ui.dp(11); topMargin = ui.dp(1) })

        val col = ui.vbox()
        val t = ui.text(Categories.emoji(it.category) + " " + it.title, 14.5, if (it.done) ui.ink3 else ui.ink, ui.bold)
        col.addView(t)
        if (it.details.isNotBlank()) {
            val d = ui.text(it.details, 12.5, if (it.done) ui.ink3 else ui.ink2, lineMult = 1.35f).apply { setPadding(0, ui.dp(3), 0, 0) }
            if (it.done) ui.strike(d)
            col.addView(d)
        }
        if (it.done) ui.strike(t)

        val meta = ui.hbox().apply { setPadding(0, ui.dp(8), 0, 0) }
        val dl = Dates.parse(it.deadline)
        if (dl != null && !it.done) {
            val urgent = Dates.urgent(dl, today)
            meta.addView(ui.pill(Dates.chip(dl, today), if (urgent) ui.red else ui.ink2, if (urgent) ui.redBg else ui.chip),
                ui.lp(ui.WRAP, ui.WRAP, r = 8))
        }
        meta.addView(ui.dot(Apps.color(it.app)))
        meta.addView(ui.text(it.chatTitle, 11, ui.ink3).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        col.addView(meta)
        card.addView(col, ui.lp(0, ui.WRAP, weight = 1f))

        card.setOnLongClickListener { _ ->
            MaterialAlertDialogBuilder(this)
                .setTitle(it.title)
                .setItems(arrayOf("Копіювати текст", "Видалити")) { _, w ->
                    if (w == 0) {
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Суть", it.title + "\n" + it.details))
                        Toast.makeText(this, "Скопійовано", Toast.LENGTH_SHORT).show()
                    } else {
                        db.deleteItem(it.id); Notifier.cancel(this, it.id); render()
                    }
                }.show()
            true
        }
        return card
    }

    // ------------------------------------------------------------------ Групи

    private fun renderGroups() {
        header("Групи", "Увімкніть ті, з яких брати важливе")
        val chips = ui.hbox().apply { setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(2)) }
        listOf(null to "Усі", Apps.VIBER to "Viber", Apps.TELEGRAM to "Telegram", Apps.WHATSAPP to "WhatsApp").forEach { (app, label) ->
            val on = groupFilter == app
            chips.addView(ui.text(label, 12, if (on) ui.c(R.color.on_ink) else ui.ink2, ui.medium).apply {
                background = ui.round(if (on) ui.ink else ui.card, 16)
                setPadding(ui.dp(12), ui.dp(7), ui.dp(12), ui.dp(7))
                setOnClickListener { groupFilter = app; render() }
            }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
        }
        content.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(chips)
        })

        val all = db.chats().filter { groupFilter == null || it.app == groupFilter }
        val on = all.filter { it.enabled }
        val off = all.filter { !it.enabled }

        if (!listenerOn()) {
            banner("Немає доступу до сповіщень", "Без нього програма не бачить груп.", "Дати доступ") { openListenerSettings() }
        }
        if (ImportJob.running) {
            banner("Аналізую історію «${ImportJob.title}»",
                "Частина ${minOf(ImportJob.part + 1, maxOf(ImportJob.total, 1))} з ${maxOf(ImportJob.total, 1)}", "Показати") { importProgress() }
        }
        if (on.isNotEmpty()) {
            content.addView(ui.section("Відстежуються · ${on.size}"))
            on.forEach { content.addView(chatRow(it)) }
        }
        if (off.isNotEmpty()) {
            content.addView(ui.section(if (on.isEmpty()) "Знайдені чати" else "Інші знайдені чати"))
            off.forEach { content.addView(chatRow(it)) }
        }
        if (all.isEmpty()) {
            content.addView(ui.text("Тут ще порожньо", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(24), 0, ui.dp(2))
            })
        }
        content.addView(ui.text("+  Додати групу за назвою", 14, ui.c(R.color.on_ink), ui.bold).apply {
            gravity = Gravity.CENTER
            background = ui.round(ui.ink, 14)
            setPadding(ui.dp(14), ui.dp(13), ui.dp(14), ui.dp(13))
            setOnClickListener { addGroupDialog() }
        }, ui.lp(l = 12, t = 14, r = 12))
        content.addView(ui.text("📥  Завантажити історію чату", 14, ui.ink, ui.bold).apply {
            gravity = Gravity.CENTER
            background = ui.round(ui.card, 14, ui.ink, 1.5)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            setOnClickListener { importIntro() }
        }, ui.lp(l = 12, t = 8, r = 12))
        note("Натисніть на групу, щоб вибрати, що в ній шукати: школа, техніка й транспорт, аварії та ДТП або свої правила.\n\n" +
            "Месенджери не дають іншим програмам список своїх груп, тому «Суть» бачить групу, " +
            "щойно з неї прийде сповіщення. Щоб не чекати — додайте групу за назвою.\n\n" +
            "Звук у месенджері можна вимкнути, але самі сповіщення з потрібних груп мають лишатися увімкненими — " +
            "і з показом тексту повідомлення. Утримуйте рядок, щоб прибрати чат зі списку.")
    }

    private fun addGroupDialog() {
        val apps = listOf(Apps.VIBER, Apps.TELEGRAM, Apps.WHATSAPP)
        var chosen = groupFilter ?: Apps.VIBER
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(6), ui.dp(22), 0) }
        val input = EditText(this).apply {
            hint = "Назва групи, напр. 5-Б Батьки"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            typeface = ui.regular
        }
        box.addView(input)
        val chips = ui.hbox().apply { setPadding(0, ui.dp(12), 0, 0) }
        fun drawChips() {
            chips.removeAllViews()
            apps.forEach { a ->
                val on = a == chosen
                chips.addView(ui.text(Apps.label(a), 13, if (on) 0xFFFFFFFF.toInt() else ui.ink2, ui.medium).apply {
                    background = ui.round(if (on) Apps.color(a) else ui.chip, 14)
                    setPadding(ui.dp(12), ui.dp(7), ui.dp(12), ui.dp(7))
                    setOnClickListener { chosen = a; drawChips() }
                }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
            }
        }
        drawChips()
        box.addView(chips)
        box.addView(ui.text("Назву пишіть так, як вона видна в месенджері. Великі літери, пробіли й емодзі не важливі.",
            11.5, ui.ink3, lineMult = 1.35f).apply { setPadding(0, ui.dp(10), 0, 0) })
        MaterialAlertDialogBuilder(this)
            .setTitle("Додати групу")
            .setView(box)
            .setPositiveButton("Додати") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) {
                    val key = db.addManual(chosen, t)
                    render()
                    key?.let { k -> db.chat(k)?.let { profileDialog(it) } }
                }
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    // ------------------------------------------------------------------ Тип групи

    /** Список типів груп з вибором; повертає view і функцію, що віддає вибраний тип. */
    private fun profilePicker(initial: String): Pair<View, () -> String> {
        var chosen = initial
        val box = ui.vbox()
        fun draw() {
            box.removeAllViews()
            for (pf in Profiles.all) {
                val on = pf == chosen
                val r = ui.vbox().apply {
                    background = if (on) ui.round(ui.chip, 12, ui.ink, 1.5) else ui.round(ui.chip, 12)
                    setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
                    addView(ui.text(Profiles.label(pf), 14, ui.ink, if (on) ui.bold else ui.medium))
                    addView(ui.text(Profiles.hint(pf), 11.5, ui.ink3, lineMult = 1.3f).apply { setPadding(0, ui.dp(3), 0, 0) })
                    setOnClickListener { chosen = pf; draw() }
                }
                box.addView(r, ui.lp(b = 6))
            }
        }
        draw()
        return box to { chosen }
    }

    private fun profileDialog(ch: Chat) {
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(6), ui.dp(22), 0) }
        val (picker, get) = profilePicker(ch.profile)
        box.addView(picker)
        val note = EditText(this).apply {
            setText(ch.note)
            hint = "Додатково (необовʼязково): напр. «тільки про бригаду Петренка», «ігноруй графіки чергувань»"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            typeface = ui.regular
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        box.addView(note, ui.lp(t = 6))
        MaterialAlertDialogBuilder(this)
            .setTitle(ch.title)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Зберегти") { _, _ ->
                val pf = get()
                if (pf == Profiles.CUSTOM && note.text.isBlank()) {
                    Toast.makeText(this, "Для «Свої правила» опишіть, що шукати", Toast.LENGTH_LONG).show()
                }
                db.setProfile(ch.key, pf, note.text.toString())
                render()
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    // ------------------------------------------------------------------ Імпорт історії

    private val pickFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri(uri)
    }

    private fun importIntro() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Завантажити історію чату")
            .setMessage(
                "• WhatsApp: відкрийте групу → ⋮ → Ще → Експортувати чат → «Без медіафайлів» → виберіть «Суть».\n\n" +
                "• Telegram: на компʼютері в Telegram Desktop → ⋮ у групі → Експорт історії чату → формат «JSON», " +
                "без фото. Файл result.json перекиньте на телефон і виберіть тут.\n\n" +
                "• Viber не дає експортувати текст групи. Можна виділити й скопіювати повідомлення та вставити їх сюди.\n\n" +
                "Історія надсилається на аналіз так само, як нові повідомлення, і не зберігається — зберігаються лише знайдені події."
            )
            .setPositiveButton("Вибрати файл") { _, _ -> pickFile.launch(arrayOf("*/*")) }
            .setNeutralButton("Вставити текст") { _, _ -> pasteDialog() }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun pasteDialog() {
        val input = EditText(this).apply {
            hint = "Вставте сюди скопійовані повідомлення"
            minLines = 6
            maxLines = 12
            gravity = Gravity.TOP
            typeface = ui.regular
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)
                ?.toString()?.takeIf { it.length > 20 }?.let { setText(it) }
        }
        val box = FrameLayout(this).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0); addView(input) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Вставити текст")
            .setView(box)
            .setPositiveButton("Далі") { _, _ ->
                val t = input.text.toString()
                if (t.isNotBlank()) importParsed(Importer.parseText("", t))
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun importUri(uri: Uri) {
        lifecycleScope.launch {
            val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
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
        tab = 1
        @Suppress("DEPRECATION")
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
        }
        // WhatsApp ділиться .txt або .zip; беремо перший текстовий / архів
        val uri = uris.firstOrNull { u ->
            val t = contentResolver.getType(u) ?: ""
            t.startsWith("text") || t.contains("zip") || t.contains("json") || u.toString().endsWith(".txt")
        } ?: uris.firstOrNull()
        if (uri != null) importUri(uri)
        else i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { text ->
            val subj = i.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
            importParsed(Importer.parseText(subj, text))
        }
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun importParsed(parsed: Importer.Parsed) {
        if (parsed.msgs.isEmpty()) {
            Toast.makeText(this, "Не знайшов повідомлень у цьому файлі", Toast.LENGTH_LONG).show()
            return
        }
        val first = parsed.msgs.minOf { it.ts }
        val last = parsed.msgs.maxOf { it.ts }
        val fmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val z = ZoneId.systemDefault()
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(4), ui.dp(22), 0) }
        box.addView(ui.text(plural(parsed.msgs.size, "повідомлення", "повідомлення", "повідомлень") + " · " +
            Instant.ofEpochMilli(first).atZone(z).format(fmt) + " – " + Instant.ofEpochMilli(last).atZone(z).format(fmt),
            12.5, ui.ink2))
        // Якщо така група вже є в списку — підставляємо її назву, щоб історія лягла в неї
        val pn = Db.norm(parsed.title)
        val match = db.chats().filter { (parsed.app == null || it.app == parsed.app) && Db.norm(it.title).length >= 3 }
            .filter { pn == Db.norm(it.title) || pn.contains(Db.norm(it.title)) }
            .maxByOrNull { it.title.length }
        val title = EditText(this).apply {
            setText(match?.title ?: parsed.title)
            hint = "Назва групи (як у месенджері)"
            typeface = ui.regular
        }
        box.addView(title, ui.lp(t = 6))

        // Месенджер
        val apps = listOf(Apps.VIBER, Apps.TELEGRAM, Apps.WHATSAPP)
        var app = match?.app ?: parsed.app ?: Apps.VIBER
        val chips = ui.hbox().apply { setPadding(0, ui.dp(8), 0, ui.dp(4)) }
        fun drawApps() {
            chips.removeAllViews()
            apps.forEach { a ->
                val on = a == app
                chips.addView(ui.text(Apps.label(a), 12.5, if (on) 0xFFFFFFFF.toInt() else ui.ink2, ui.medium).apply {
                    background = ui.round(if (on) Apps.color(a) else ui.chip, 14)
                    setPadding(ui.dp(11), ui.dp(6), ui.dp(11), ui.dp(6))
                    setOnClickListener { app = a; drawApps() }
                }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
            }
        }
        drawApps()
        box.addView(chips)

        // Період
        val periods = listOf(7, 14, 30, 90, 0)
        val pLabel = { d: Int -> if (d == 0) "усе" else "$d дн." }
        var days = 30
        box.addView(ui.text("За який період шукати:", 12.5, ui.ink2).apply { setPadding(0, ui.dp(8), 0, ui.dp(4)) })
        val pc = ui.hbox()
        fun drawP() {
            pc.removeAllViews()
            periods.forEach { d ->
                val on = d == days
                pc.addView(ui.text(pLabel(d), 12.5, if (on) ui.c(R.color.on_ink) else ui.ink2, ui.medium).apply {
                    background = ui.round(if (on) ui.ink else ui.chip, 14)
                    setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
                    setOnClickListener { days = d; drawP() }
                }, ui.lp(ui.WRAP, ui.WRAP, r = 5))
            }
        }
        drawP()
        box.addView(pc)

        box.addView(ui.text("Що шукати:", 12.5, ui.ink2).apply { setPadding(0, ui.dp(12), 0, ui.dp(4)) })
        val existing = match
        val (picker, getProfile) = profilePicker(existing?.profile ?: Profiles.SCHOOL)
        box.addView(picker)
        val follow = android.widget.CheckBox(this).apply {
            text = "Відстежувати цю групу й надалі"
            isChecked = true
            typeface = ui.regular
        }
        box.addView(follow)

        MaterialAlertDialogBuilder(this)
            .setTitle("Історія чату")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Аналізувати") { _, _ ->
                val t = title.text.toString().trim().ifBlank { "Імпортований чат" }
                val cutoff = if (days == 0) 0L else System.currentTimeMillis() - days * 86_400_000L
                val msgs = parsed.msgs.filter { it.ts >= cutoff }.sortedBy { it.ts }
                if (msgs.isEmpty()) {
                    Toast.makeText(this, "За цей період повідомлень немає", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                runImport(app, t, getProfile(), follow.isChecked, msgs)
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun runImport(app: String, title: String, profile: String, follow: Boolean, msgs: List<Msg>) {
        if (!prefs.cloudConsent) { askConsent(); return }
        val key = Db.chatKey(app, title)
        val existed = db.chat(key) != null
        if (!existed) db.addManual(app, title, profile)
        val old = db.chat(key) ?: return
        db.setProfile(key, profile, old.note)
        if (!follow && !existed) db.setEnabled(key, false)
        if (follow) db.setEnabled(key, true)
        val chat = db.chat(key) ?: return
        if (!ImportJob.start(applicationContext, chat, msgs)) {
            Toast.makeText(this, "Вже аналізую іншу історію — дочекайтесь завершення", Toast.LENGTH_LONG).show()
        }
        importProgress()
    }

    /** Вікно прогресу: оновлюється щосекунди; аналіз іде у фоні, вікно можна сховати. */
    private fun importProgress() {
        val status = ui.text("Готую…", 14, ui.ink2, lineMult = 1.4f).apply { setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(4)) }
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle("Аналізую історію")
            .setView(status)
            .setCancelable(false)
            .setPositiveButton("Сховати", null)
            .setNegativeButton("Зупинити") { _, _ ->
                ImportJob.cancel = true
                Toast.makeText(this, "Зупиню після поточної частини", Toast.LENGTH_SHORT).show()
            }
            .show()
        val h = android.os.Handler(mainLooper)
        val tick = object : Runnable {
            override fun run() {
                if (!dlg.isShowing) return
                val res = ImportJob.result
                if (!ImportJob.running && res != null) {
                    dlg.dismiss()
                    MaterialAlertDialogBuilder(this@MainActivity).setTitle(if (res.first) "Готово" else "Не вдалося")
                        .setMessage(res.second)
                        .setPositiveButton("До списку") { _, _ -> tab = 0; render() }.show()
                    render()
                    return
                }
                val now = System.currentTimeMillis()
                val sec = ((now - ImportJob.partStartedAt) / 1000).toInt()
                val all = ((now - ImportJob.startedAt) / 1000).toInt()
                val t = ImportJob.total
                status.text = buildString {
                    append(if (t <= 1) "Аналізую…" else "Частина ${minOf(ImportJob.part + 1, t)} з $t")
                    append("\nЧекаю відповідь Gemini: ${sec} с (усього ${all / 60}:${"%02d".format(all % 60)})")
                    if (Gemini.retryNote.isNotBlank()) append("\n" + Gemini.retryNote)
                    if (sec > 60) append("\nДовга відповідь — це нормально для великої історії.")
                    append("\n\nМожна сховати це вікно — аналіз продовжиться, а результат прийде сповіщенням.")
                }
                h.postDelayed(this, 1000)
            }
        }
        h.post(tick)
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
        val sub = Apps.label(ch.app) + " · " + Profiles.label(ch.profile) + "\n" +
            if (ch.manual) "додано вручну, чекаю перше повідомлення"
            else plural(ch.today, "повідомлення", "повідомлення", "повідомлень") + " сьогодні"
        col.addView(ui.text(sub, 11.5, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
        row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        row.addView(ui.switch(ch.enabled) { b -> db.setEnabled(ch.key, b); render() })
        row.setOnClickListener { profileDialog(ch) }
        row.setOnLongClickListener {
            MaterialAlertDialogBuilder(this).setTitle(ch.title)
                .setMessage("Прибрати чат зі списку? Він зʼявиться знову з наступним сповіщенням.")
                .setPositiveButton("Прибрати") { _, _ -> db.deleteChat(ch.key); render() }
                .setNegativeButton("Скасувати", null).show()
            true
        }
        val wrap = ui.vbox()
        wrap.addView(row)
        wrap.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
        return wrap
    }

    // ------------------------------------------------------------------ Налаштування

    private fun setRow(title: String, sub: String?, right: View?, onClick: (() -> Unit)?) {
        val row = ui.hbox().apply {
            setBackgroundColor(ui.card)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(14), ui.dp(12))
            minimumHeight = ui.dp(52)
        }
        val col = ui.vbox()
        col.addView(ui.text(title, 14.5, ui.ink))
        if (sub != null) col.addView(ui.text(sub, 11.5, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
        row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        if (right != null) row.addView(right, ui.lp(ui.WRAP, ui.WRAP, l = 10))
        if (onClick != null) row.setOnClickListener { onClick() }
        content.addView(row)
        content.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
    }

    private fun value(s: String) = ui.text(s, 13.5, ui.ink2)

    private fun renderSettings() {
        header("Налаштування", "Що, звідки і коли")

        content.addView(ui.section("Доступ"))
        setRow("Читання сповіщень", if (listenerOn()) "Увімкнено ✓" else "Вимкнено — натисніть, щоб дозволити", null) { openListenerSettings() }
        setRow("Хмарний аналіз", if (prefs.cloudConsent) "Дозволено · тексти вибраних груп аналізує Google Gemini"
            else "Вимкнено — нічого не надсилається",
            ui.switch(prefs.cloudConsent) { on -> if (on) askConsent() else { prefs.cloudConsent = false; render() } }, null)
        val k = prefs.apiKey
        val keySub = when {
            k.isNotBlank() -> k.take(4) + "•••••••••" + k.takeLast(2) + " · запити йдуть напряму з вашим ключем"
            Server.configured -> "Необовʼязково — зараз аналіз іде через сервер Суті"
            else -> "Не вказано"
        }
        setRow(if (Server.configured) "Власний ключ Gemini" else "Ключ Gemini", keySub,
            value(if (k.isBlank()) "Додати" else "Змінити")) { askKey() }
        if (prefs.model.isNotBlank()) setRow("Модель", prefs.model + " (обрано автоматично)", null) {
            prefs.model = ""; Toast.makeText(this, "Модель буде обрано заново", Toast.LENGTH_SHORT).show(); render()
        }

        content.addView(ui.section("Аналіз"))
        val intervals = listOf(30, 60, 120, 180)
        val iLabel = { m: Int -> if (m < 60) "$m хв" else if (m == 60) "щогодини" else "кожні ${m / 60} год" }
        setRow("Як часто перевіряти", "Після затишшя в чаті", value(iLabel(prefs.intervalMin))) {
            MaterialAlertDialogBuilder(this).setTitle("Як часто перевіряти")
                .setSingleChoiceItems(intervals.map(iLabel).toTypedArray(), intervals.indexOf(prefs.intervalMin)) { d, w ->
                    prefs.intervalMin = intervals[w]; Sched.ensure(this, replace = true); d.dismiss(); render()
                }.show()
        }
        setRow("Перевірити зараз", "Проаналізувати нові повідомлення негайно", null) { tab = 0; render(); checkNow() }
        setRow("Не турбувати вночі", "Зібране прийде зранку · " + Prefs.hm(prefs.quietFrom) + "–" + Prefs.hm(prefs.quietTo),
            ui.switch(prefs.quietOn) { prefs.quietOn = it }) {
            pickTime(prefs.quietFrom) { from ->
                pickTime(prefs.quietTo) { to -> prefs.quietFrom = from; prefs.quietTo = to; render() }
            }
        }
        setRow("Нагадування про дедлайн", "Напередодні ввечері · " + Prefs.hm(prefs.remindAt),
            ui.switch(prefs.remindOn) { prefs.remindOn = it }) {
            pickTime(prefs.remindAt) { prefs.remindAt = it; prefs.lastRemindDay = ""; render() }
        }

        content.addView(ui.section("Шкільні групи: що вважати важливим"))
        for (c in Categories.all) {
            setRow(Categories.emoji(c) + "  " + Categories.label(c), null, ui.switch(prefs.category(c)) { prefs.setCategory(c, it) }, null)
        }

        content.addView(ui.section("Приватність"))
        note(PRIVACY)

        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        content.addView(ui.text("Суть $ver\nАвтор: Федір Кавінський · створено з ✳ Claude\nШрифт e-Ukraine (CC BY 4.0)",
            11, ui.ink3, lineMult = 1.5f).apply {
            gravity = Gravity.CENTER; setPadding(ui.dp(16), ui.dp(22), ui.dp(16), ui.dp(10))
        })
    }

    private val PRIVACY = "Тексти тільки з увімкнених вами груп надсилаються на аналіз у Google Gemini " +
        "(через сервер Суті або напряму з вашим ключем) і ніде не зберігаються на сервері. На безкоштовному тарифі Google " +
        "може використовувати їх для покращення своїх моделей. Повідомлення з вимкнених груп нікуди не надсилаються і не зберігаються."

    private fun askConsent() {
        prefs.consentAsked = true
        MaterialAlertDialogBuilder(this)
            .setTitle("Дозволити хмарний аналіз?")
            .setMessage(PRIVACY + "\n\nДозвіл можна будь-коли вимкнути в налаштуваннях.")
            .setPositiveButton("Дозволяю") { _, _ -> prefs.cloudConsent = true; prefs.lastError = ""; render() }
            .setNegativeButton("Не зараз") { _, _ -> prefs.cloudConsent = false; render() }
            .setOnCancelListener { render() }
            .show()
    }

    private fun pickTime(min: Int, done: (Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> done(h * 60 + m) }, min / 60, min % 60, true).show()
    }

    private fun askKey() {
        val input = EditText(this).apply {
            setText(prefs.apiKey)
            hint = "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            typeface = ui.regular
        }
        val box = FrameLayout(this).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0); addView(input) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Ключ Gemini")
            .setMessage("Отримати безкоштовно: aistudio.google.com → Get API key")
            .setView(box)
            .setPositiveButton("Зберегти") { _, _ ->
                prefs.apiKey = input.text.toString(); prefs.model = ""; prefs.lastError = ""; render()
            }
            .setNeutralButton("Відкрити сайт") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun openListenerSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }
}
