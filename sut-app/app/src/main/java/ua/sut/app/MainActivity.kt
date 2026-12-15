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
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var ui: Ui
    private lateinit var db: Db
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var nav: LinearLayout
    private lateinit var events: LinearLayout
    private var tab = 0
    private var topInset = 0

    // Фільтр подій
    private var mode = 5 // 0 сьогодні, 1 тиждень, 2 свої дати, 3 місяць, 4 рік, 5 усі
    private var from: LocalDate = Dates.today()
    private var to: LocalDate = Dates.today()
    private var profile: String = Profiles.MECH
    private var othersOpen = false
    private var searching = false
    private var query = ""

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri(uri)
    }

    private fun applyTheme(t: Int) = AppCompatDelegate.setDefaultNightMode(when (t) {
        1 -> AppCompatDelegate.MODE_NIGHT_YES
        2 -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        else -> AppCompatDelegate.MODE_NIGHT_NO
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme(Prefs(this).theme)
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
        events = ui.vbox()
        root.addView(scroll, ui.lp(h = 0, weight = 1f))
        root.addView(events, ui.lp(h = 0, weight = 1f))
        root.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
        root.addView(nav, ui.lp())
        setContentView(root)

        var firstInsets = true
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val bars = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            // Клавіатура піднімає екран разом з нижньою панеллю — панель не ховається
            val lift = (ins.getInsets(WindowInsetsCompat.Type.ime()).bottom - bars.bottom).coerceAtLeast(0)
            root.setPadding(0, 0, 0, lift)
            content.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24))
            nav.setPadding(0, ui.dp(8), 0, (if (lift > 0) 0 else bars.bottom) + ui.dp(8))
            if (firstInsets || bars.top != topInset) {
                firstInsets = false
                topInset = bars.top
                render()
            }
            ins
        }
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars =
            resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK !=
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setPeriod(prefs.startMode)
        handleIntent(intent)
        // «Назад» у пошуку закриває пошук
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (searching) closeSearch()
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
            }
        })
    }

    private var pendingEvent = -1L

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2 && pendingEvent >= 0) {
            val e = db.event(pendingEvent)
            pendingEvent = -1
            if (e != null) {
                if (Phones.forEvent(this, e).isEmpty() && Phones.canReadContacts(this)) toast("У контактах немає «${e.sender}»")
                eventSheet(e)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Після оновлення програми Android інколи не підʼєднує слухача сповіщень — нагадуємо
        if (listenerOn()) try {
            android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, NotifListener::class.java))
        } catch (_: Throwable) {}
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
        events.removeAllViews()
        scroll.visibility = if (tab == 0) View.GONE else View.VISIBLE
        events.visibility = if (tab == 0) View.VISIBLE else View.GONE
        when (tab) {
            0 -> if (searching) renderSearch() else renderEvents()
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
                    setOnClickListener { tab = i; searching = false; scroll.scrollTo(0, 0); render() }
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

    /** Підтвердження небезпечної дії: шторка з іконкою, поясненням і двома кнопками. */
    private fun confirm(title: String, sub: String, action: String, onYes: () -> Unit) {
        sheet { box, d ->
            val top = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(ui.tile(R.drawable.ic_trash, ui.red, ui.c(R.color.red_bg), 46, 22))
            top.addView(ui.text(title, 19, ui.ink, ui.bold), ui.lp(0, l = 14, weight = 1f))
            box.addView(top)
            box.addView(ui.text(sub, 14, ui.ink3), ui.lp(t = 14))
            box.addView(ui.button(action) { d.dismiss(); onYes() }.apply {
                background = ui.round(ui.red, 16); setTextColor(ui.c(R.color.on_accent))
            }, ui.lp(t = 22))
            box.addView(ui.button("Скасувати", primary = false) { d.dismiss() }, ui.lp(t = 10))
        }
    }

    /** Коротке повідомлення над нижньою панеллю, зникає саме. */
    private fun notice(s: String) {
        val host = findViewById<FrameLayout>(android.R.id.content)
        val pill = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.round(ui.ink, 22)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(20), ui.dp(12))
            elevation = ui.dp(6).toFloat()
            addView(ui.icon(R.drawable.ic_check, ui.c(R.color.on_ink), 18))
            addView(ui.text(s, 14.5, ui.c(R.color.on_ink), ui.medium), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, l = 10))
            alpha = 0f; translationY = ui.dp(12).toFloat()
        }
        host.addView(pill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = nav.height + ui.dp(16) })
        pill.animate().alpha(1f).translationY(0f).setDuration(180).withEndAction {
            pill.animate().alpha(0f).setStartDelay(1600).setDuration(250).withEndAction { host.removeView(pill) }
        }
    }

    private fun sheetSection(s: String) = ui.text(s.uppercase(), 12, ui.ink3, ui.medium).apply {
        letterSpacing = 0.06f; setPadding(0, ui.dp(20), 0, ui.dp(10))
    }

    // ------------------------------------------------------------------ Події

    private fun setPeriod(m: Int) {
        mode = m
        val t = Dates.today()
        to = t
        from = when (m) {
            0 -> t
            1 -> t.minusDays(6)
            3 -> t.minusMonths(1).plusDays(1)
            4 -> t.minusYears(1).plusDays(1)
            5 -> LocalDate.of(2000, 1, 1)
            else -> from
        }
    }

    private fun periodLabel(): String {
        val r = Dates.range(from, to).replace("–", " – ")
        return when (mode) {
            0 -> "Сьогодні"
            1 -> "Тиждень · $r"
            3 -> "Місяць · $r"
            4 -> "Рік · $r"
            5 -> "Усі події"
            else -> r
        }
    }

    private fun daysWord(n: Long): String {
        val m10 = n % 10; val m100 = n % 100
        return when {
            m10 == 1L && m100 != 11L -> "день"
            m10 in 2..4 && m100 !in 12..14 -> "дні"
            else -> "днів"
        }
    }

    private fun longDate(d: LocalDate) = String.format("%02d.%02d.%d", d.dayOfMonth, d.monthValue, d.year)

    /** Вибір періоду барабаном: поле «Від» або «До», під ним день, місяць і рік. */
    private fun pickRange() {
        val today = Dates.today()
        var a = if (mode == 5) today.minusDays(6) else from
        var b = to
        var active = 0
        sheet { box, d ->
            box.addView(ui.text("Період", 22, ui.ink, ui.head))
            val labels = arrayOfNulls<TextView>(2)
            val boxes = arrayOfNulls<LinearLayout>(2)
            val dayP = NumberPicker(this)
            val monP = NumberPicker(this)
            val yearP = NumberPicker(this)
            val daysText = ui.text("", 13, ui.ink2).apply { gravity = Gravity.CENTER }
            fun cur() = if (active == 0) a else b
            fun paint() {
                for (i in 0..1) {
                    val on = i == active
                    boxes[i]!!.background = if (on) ui.round(ui.c(R.color.accent_soft), 16, ui.accent, 1.5)
                        else ui.round(ui.chip, 16)
                    labels[i]!!.text = longDate(if (i == 0) a else b)
                }
                val n = Math.abs(ChronoUnit.DAYS.between(a, b)) + 1
                daysText.text = "$n " + daysWord(n)
            }
            fun load() {
                val c = cur()
                yearP.value = c.year.coerceIn(yearP.minValue, yearP.maxValue)
                monP.value = c.monthValue
                dayP.maxValue = c.lengthOfMonth()
                dayP.value = c.dayOfMonth
            }
            fun store() {
                val len = LocalDate.of(yearP.value, monP.value, 1).lengthOfMonth()
                dayP.maxValue = len
                val nd = LocalDate.of(yearP.value, monP.value, dayP.value.coerceAtMost(len))
                if (active == 0) a = nd else b = nd
                paint()
            }
            // Підписи «Від» і «До» — над картками, поза ними
            val heads = ui.hbox()
            val cards = ui.hbox()
            val dashW = ui.dp(28)
            for (i in 0..1) {
                if (i == 1) {
                    heads.addView(View(this), ui.lp(dashW, 1))
                    cards.addView(ui.text("—", 18, ui.ink3).apply { gravity = Gravity.CENTER }, ui.lp(dashW, ui.WRAP))
                }
                heads.addView(ui.text(if (i == 0) "Від" else "До", 13, ui.ink3, ui.medium).apply {
                    gravity = Gravity.CENTER; setPadding(0, 0, 0, ui.dp(6))
                }, ui.lp(0, ui.WRAP, weight = 1f))
                val f = ui.vbox().apply { gravity = Gravity.CENTER; setPadding(ui.dp(10), ui.dp(15), ui.dp(10), ui.dp(15)) }
                val v = ui.text("", 17, ui.ink, ui.bold).apply { gravity = Gravity.CENTER; with(ui) { lines(1) } }
                f.addView(v)
                f.setOnClickListener { active = i; paint(); load() }
                labels[i] = v; boxes[i] = f
                cards.addView(f, ui.lp(0, ui.WRAP, weight = 1f))
            }
            box.addView(heads, ui.lp(t = 16))
            box.addView(cards)

            dayP.minValue = 1; dayP.maxValue = 31
            monP.minValue = 1; monP.maxValue = 12; monP.displayedValues = Array(12) { String.format("%02d", it + 1) }
            yearP.minValue = 2020; yearP.maxValue = today.year + 1
            yearP.wrapSelectorWheel = false
            // Барабан: замість ліній — світла смуга під вибраним рядком
            val wheelBox = FrameLayout(this)
            wheelBox.addView(View(this).apply { background = ui.round(ui.chip, 14) },
                FrameLayout.LayoutParams(ui.MATCH, ui.dp(50), Gravity.CENTER_VERTICAL))
            val wheels = ui.hbox().apply { gravity = Gravity.CENTER }
            listOf(dayP, monP, yearP).forEach { p ->
                p.descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                if (Build.VERSION.SDK_INT >= 29) {
                    p.textColor = ui.ink
                    p.textSize = ui.dp(21).toFloat()
                    p.selectionDividerHeight = 0
                }
                p.setOnValueChangedListener { _, _, _ -> store() }
                wheels.addView(p, ui.lp(0, ui.WRAP, weight = 1f))
            }
            wheelBox.addView(wheels, FrameLayout.LayoutParams(ui.MATCH, ui.WRAP))
            box.addView(wheelBox, ui.lp(t = 12))
            box.addView(daysText, ui.lp(t = 6))
            paint(); load()

            val btns = ui.hbox()
            btns.addView(ui.button("Усі події", false) { setPeriod(5); d.dismiss(); render() }, ui.lp(0, ui.WRAP, weight = 1f))
            btns.addView(ui.button("Готово") {
                if (a.isAfter(b)) { val t = a; a = b; b = t }
                from = a; to = b
                mode = if (a == today && b == today) 0 else 2
                d.dismiss(); render()
            }, ui.lp(0, ui.WRAP, l = 10, weight = 1f))
            box.addView(btns, ui.lp(t = 16))
        }
    }

    private fun periodEvents(p: String): List<Event> {
        val end = Dates.end(to)
        val br = prefs.branches
        return db.events(Dates.start(from), end, p)
            .filter { prefs.shown(it.category) && (br.isEmpty() || branchKey(it) in br) }
            .sortedWith(compareByDescending<Event> { minOf(it.lastTs, end) }.thenByDescending { it.ts })
    }

    /** День, під яким показувати подію у вибраному періоді. */
    private fun shownDay(e: Event) = Dates.day(minOf(e.lastTs, Dates.end(to)))

    /**
     * Події: заголовок і перемикач стоять на місці, а сторінки «Механізми» і «Пошкодження»
     * гортаються вбік за пальцем; повзунок перемикача їде разом з ними.
     */
    private fun renderEvents() {
        val top = ui.vbox().apply { setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        events.addView(top)
        val saved = content
        content = top
        val br = prefs.branches.sorted()
        val sub = if (br.isEmpty()) periodLabel()
            else periodLabel() + " · " + br.take(2).joinToString(", ") + if (br.size > 2) " +${br.size - 2}" else ""
        header(sub, "Суть",
            ui.roundButton(R.drawable.ic_search) { searching = true; query = ""; render() },
            ui.roundButton(R.drawable.ic_calendar) { pickRange() },
            ui.roundButton(R.drawable.ic_share) {
                val evs = periodEvents(profile)
                if (evs.isEmpty()) toast("Немає подій за період")
                else {
                    val f = if (mode == 5) evs.minOf { Dates.day(it.ts) } else from
                    shareText(Share.all(evs, f, to, ::shownDay))
                }
            })
        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }
        else if (!getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            banner("Економія заряду може зупиняти Суть", "Вимкнути") {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Throwable) {
                    startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        if (db.chats().none { it.enabled }) banner("Додайте групу або історію", "Додати") { importIntro() }
        content = saved

        // Перемикач з повзунком
        val pad = ui.dp(4)
        val seg = FrameLayout(this).apply { background = ui.round(ui.chip, 20); setPadding(pad, pad, pad, pad) }
        val names = listOf("Механізми", "Пошкодження")
        fun label(n: String) = ui.text(n, 14, ui.ink2, ui.bold).apply {
            gravity = Gravity.CENTER; setPadding(ui.dp(6), ui.dp(11), ui.dp(6), ui.dp(11)); with(ui) { lines(1) }
        }
        // Повзунок: невидимий напис того ж розміру з білим тлом — так висота точно як у напису
        val track = ui.hbox()
        val knob = label(names[0]).apply {
            setTextColor(android.graphics.Color.TRANSPARENT)
            background = ui.round(ui.card, 16); elevation = ui.dp(1).toFloat()
        }
        track.addView(knob, ui.lp(0, ui.WRAP, weight = 1f))
        track.addView(label(names[1]).apply { visibility = View.INVISIBLE }, ui.lp(0, ui.WRAP, weight = 1f))
        seg.addView(track, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val labels = ui.hbox()
        val tvs = names.map { label(it) }
        tvs.forEach { labels.addView(it, ui.lp(0, ui.WRAP, weight = 1f)) }
        seg.addView(labels, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        top.addView(seg, ui.lp(b = 14))
        fun mark(sel: Int) = tvs.forEachIndexed { i, t ->
            t.setTextColor(if (i == sel) ui.ink else ui.ink2); t.typeface = if (i == sel) ui.bold else ui.medium
        }

        val pager = ViewPager2(this)
        pager.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 2
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                object : RecyclerView.ViewHolder(FrameLayout(parent.context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val f = holder.itemView as FrameLayout
                f.removeAllViews()
                f.addView(page(Profiles.all[position]), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        pager.offscreenPageLimit = 1
        val start = Profiles.all.indexOf(profile).coerceAtLeast(0)
        pager.setCurrentItem(start, false)
        mark(start)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(position: Int, offset: Float, px: Int) {
                knob.translationX = (position + offset) * knob.width
                mark((position + offset).roundToInt())
            }
            override fun onPageSelected(position: Int) { profile = Profiles.all[position] }
        })
        knob.post { knob.translationX = start * knob.width.toFloat() }
        tvs.forEachIndexed { i, t -> t.setOnClickListener { pager.currentItem = i } }
        // Кнопка фільтра СЕЕМ у правому нижньому куті; з фільтром — хрестик, що скидає його
        val frame = FrameLayout(this)
        frame.addView(pager, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))
        val on = prefs.branches.isNotEmpty()
        val fab = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(ui.accent)
            }
            elevation = ui.dp(4).toFloat()
            addView(ui.icon(if (on) R.drawable.ic_close else R.drawable.ic_filter, ui.onAccent, 24),
                FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER))
            contentDescription = if (on) "Скинути фільтр СЕЕМ" else "Фільтр СЕЕМ"
            setOnClickListener { if (on) { prefs.branches = emptySet(); render() } else pickBranches() }
        }
        frame.addView(fab, FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, ui.dp(20), ui.dp(20))
        })
        events.addView(frame, ui.lp(h = 0, weight = 1f))
    }

    /** СЕЕМ події; без назви — «Без СЕЕМ». */
    private fun branchKey(e: Event) = e.branch.ifEmpty { "Без СЕЕМ" }

    private fun pickBranches() {
        val saved = prefs.branches
        prefs.branches = emptySet()
        val evs = periodEvents(profile)
        prefs.branches = saved
        val counts = evs.groupingBy { branchKey(it) }.eachCount()
        val names = counts.keys.sortedWith(compareBy<String> { it == "Без СЕЕМ" }.thenBy { it })
        if (names.isEmpty()) { toast("Немає подій за період"); return }
        val sel = saved.toMutableSet()
        sheet { box, d ->
            box.addView(ui.text("СЕЕМ", 22, ui.ink, ui.head))
            val show = ui.button("Показати") {
                prefs.branches = sel.toSet(); d.dismiss(); render()
            }
            fun upd() {
                val n = if (sel.isEmpty()) evs.size else names.filter { it in sel }.sumOf { counts[it] ?: 0 }
                show.text = "Показати $n"
            }
            val list = ui.vbox()
            names.forEachIndexed { i, name ->
                if (i > 0) list.addView(ui.divider())
                val r = ui.hbox().apply { setPadding(ui.dp(2), ui.dp(13), ui.dp(2), ui.dp(13)) }
                r.addView(ui.text(name, 16, ui.ink), ui.lp(0, ui.WRAP, weight = 1f))
                r.addView(ui.text((counts[name] ?: 0).toString(), 13, ui.ink3), ui.lp(ui.WRAP, ui.WRAP, r = 12))
                val ck = FrameLayout(this)
                fun paint() {
                    val on = name in sel
                    ck.background = if (on) ui.round(ui.accent, 7) else ui.round(android.graphics.Color.TRANSPARENT, 7, ui.c(R.color.box), 2)
                    ck.removeAllViews()
                    if (on) ck.addView(ui.icon(R.drawable.ic_check, ui.onAccent, 16), FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
                }
                paint()
                r.addView(ck, ui.lp(ui.dp(24), ui.dp(24)))
                r.setOnClickListener { if (!sel.remove(name)) sel.add(name); paint(); upd() }
                list.addView(r)
            }
            box.addView(list, ui.lp(t = 8))
            upd()
            box.addView(show, ui.lp(t = 16))
        }
    }

    /** Пошук по подіях за період в обох групах (з урахуванням фільтра СЕЕМ). */
    private fun renderSearch() {
        val top = ui.vbox().apply { setPadding(ui.dp(16), topInset + ui.dp(16), ui.dp(16), 0) }
        val row = ui.hbox()
        val field = ui.hbox().apply {
            background = ui.round(ui.card, 18); elevation = ui.dp(1).toFloat()
            setPadding(ui.dp(14), 0, ui.dp(8), 0)
        }
        field.addView(ui.icon(R.drawable.ic_search, ui.ink3, 20), ui.lp(ui.dp(20), ui.dp(20)))
        val input = EditText(this).apply {
            setText(query); setSelection(query.length)
            hint = "Техніка, СЕЕМ, ТП…"
            background = null; typeface = ui.regular; textSize = 16f
            setTextColor(ui.ink); setHintTextColor(ui.ink3)
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        field.addView(input, ui.lp(0, ui.dp(50), l = 8, weight = 1f))
        val clear = FrameLayout(this).apply {
            addView(ui.icon(R.drawable.ic_close, ui.ink3, 18), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            setOnClickListener { input.setText("") }
        }
        field.addView(clear, ui.lp(ui.dp(36), ui.dp(36)))
        row.addView(field, ui.lp(0, ui.WRAP, weight = 1f))
        row.addView(ui.text("Скасувати", 14, ui.c(R.color.accent_ink), ui.bold).apply {
            setPadding(ui.dp(14), ui.dp(12), ui.dp(4), ui.dp(12))
            setOnClickListener { closeSearch() }
        })
        top.addView(row)
        top.addView(ui.text("Шукає в подіях за вибраний період в обох групах", 12.5, ui.ink3).apply {
            setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(12))
        })
        events.addView(top)

        val results = ui.vbox().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24)) }
        events.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(results) }, ui.lp(h = 0, weight = 1f))
        val all = Profiles.all.associateWith { periodEvents(it) }
        fun show() {
            results.removeAllViews()
            val q = query.trim().lowercase()
            clear.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
            if (q.length < 2) return
            var total = 0
            for (p in Profiles.all) {
                val hits = all[p]!!.filter { (it.text + " " + it.branch).lowercase().contains(q) }
                if (hits.isEmpty()) continue
                total += hits.size
                val card = ui.card(18, 14)
                card.addView(ui.text(((if (total == hits.size) "Знайдено ${hits.size} · " else "${hits.size} · ") + Profiles.short(p)).uppercase(),
                    12, ui.ink3, ui.medium).apply { letterSpacing = 0.06f })
                hits.take(150).forEachIndexed { i, e ->
                    if (i > 0) card.addView(ui.divider())
                    card.addView(eventRow(e, shownDay(e), q))
                }
                results.addView(card, ui.lp(b = 12))
            }
            if (total == 0) results.addView(ui.text("Нічого не знайдено", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(30), 0, 0)
            })
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { query = s?.toString() ?: ""; show() }
        })
        show()
        input.requestFocus()
        input.post {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeSearch() {
        currentFocus?.let {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0)
        }
        searching = false; query = ""; render()
    }

    /** Сторінка групи: лічильники і список подій. */
    private fun page(p: String): View {
        val evs = periodEvents(p)
        // знизу місце під кнопку фільтра
        val box = ui.vbox().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(96)) }

        val counts = ui.card(20, 18)
        val row = ui.hbox().apply { gravity = Gravity.TOP }
        val cats = if (p == Profiles.ENG) listOf(Categories.INCIDENT) else listOf(Categories.BREAKDOWN, Categories.CANCEL, Categories.SHORTAGE)
        cats.forEach { cat ->
            val n = evs.count { it.category == cat }
            val col = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(ui.text(Categories.plural(cat), 12.5, ui.ink3).apply { gravity = Gravity.CENTER; with(ui) { lines(1) } })
            col.addView(ui.text(n.toString(), 30, if (cat == Categories.CANCEL && n > 0) ui.red else ui.ink, ui.head)
                .apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(6), 0, 0) })
            row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        }
        counts.addView(row)
        box.addView(counts, ui.lp(b = 14))

        val list = ui.card(18, 16)
        if (evs.isEmpty()) {
            list.addView(ui.text("Подій немає", 14, ui.ink3).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.dp(20), 0, ui.dp(20))
            })
        } else {
            var day: LocalDate? = null
            var first = true
            for (e in evs) {
                val d = shownDay(e)
                if (d != day) {
                    list.addView(ui.text(Dates.dayName(d).uppercase(), 12, ui.ink3, ui.medium).apply {
                        letterSpacing = 0.06f; setPadding(0, ui.dp(if (day == null) 2 else 18), 0, ui.dp(2))
                    })
                    day = d
                    first = true
                }
                if (!first) list.addView(ui.divider())
                list.addView(eventRow(e, d))
                first = false
            }
        }
        box.addView(list)
        return ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(box) }
    }

    private fun eventRow(e: Event, shown: LocalDate, q: String = ""): View {
        val r = ui.hbox().apply { gravity = Gravity.TOP; setPadding(0, ui.dp(12), 0, ui.dp(12)) }
        r.addView(ui.tile(Look.icon(e.category), ui.c(Look.fg(e.category)), ui.c(Look.bg(e.category))))
        val col = ui.vbox()
        val t = ui.hbox()
        t.addView(with(ui) { text(mark(e.branch.ifEmpty { e.chatTitle }, q), 15, ink, bold).lines(1) }, ui.lp(0, ui.WRAP, weight = 1f))
        val firstDay = Dates.day(e.ts)
        t.addView(ui.text(if (firstDay != shown) "з " + Dates.dm(firstDay) else Dates.hm(e.ts), 12, ui.ink3), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        col.addView(t)
        col.addView(with(ui) { text(mark(snippet(e.text, q), q), 13.5, if (e.done) ink3 else ink2, lineMult = 1.35f).lines(2) }, ui.lp(t = 4))
        if (e.done) col.addView(ui.label("Вирішено", ui.c(R.color.green), ui.c(R.color.green_bg)), ui.lp(ui.WRAP, ui.WRAP, t = 7))
        r.addView(col, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        r.setOnClickListener { eventSheet(e) }
        return r
    }

    /** Уривок тексту так, щоб знайдене слово потрапило у два рядки. */
    private fun snippet(s: String, q: String): String {
        if (q.isEmpty()) return s
        val i = s.lowercase().indexOf(q)
        return if (i > 50) "…" + s.substring(i - 25).trimStart() else s
    }

    /** Підсвічує всі входження q. */
    private fun mark(s: String, q: String): CharSequence {
        if (q.isEmpty()) return s
        val sp = android.text.SpannableString(s)
        val low = s.lowercase()
        var i = low.indexOf(q)
        while (i >= 0) {
            sp.setSpan(android.text.style.BackgroundColorSpan(ui.c(R.color.mark)), i, i + q.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = low.indexOf(q, i + q.length)
        }
        return sp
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
        // Телефони: відправник, контакт з тим самим іменем або номер з тексту
        val nums = Phones.forEvent(this, e)
        val callRows = nums.map { n ->
            ui.row("Подзвонити", Phones.pretty(n.number) + if (n.who.isNotEmpty()) " · " + n.who else "",
                ui.tile(R.drawable.ic_phone, ui.c(R.color.green), ui.c(R.color.green_bg)),
                ui.icon(R.drawable.ic_right, ui.ink3, 18)) {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + n.number)))
            }
        }.toMutableList()
        if (nums.isEmpty() && e.sender.isNotBlank() && !Phones.canReadContacts(this)) {
            callRows += ui.row("Знайти номер у контактах", "Потрібен доступ до контактів",
                ui.tile(R.drawable.ic_phone, ui.ink2, ui.chip)) {
                d.dismiss(); pendingEvent = e.id
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 2)
            }
        }
        if (callRows.isNotEmpty()) box.addView(ui.group(callRows), ui.lp(t = 16))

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
            "Групи")
        if (!listenerOn()) banner("Немає доступу до сповіщень", "Увімкнути") { openListenerSettings() }

        if (on.isNotEmpty()) {
            content.addView(ui.section("Відстежую"))
            content.addView(ui.group(on.map { chatRow(it) }))
        }
        if (off.isNotEmpty()) {
            // Одна картка: заголовок-перемикач, а під ним (якщо розгорнуто) самі чати
            val head = ui.row("Інші чати", plural(off.size, "чат", "чати", "чатів") + " · не відстежуються",
                left = ui.tile(R.drawable.ic_chat, ui.c(R.color.gray), ui.c(R.color.gray_bg)),
                right = ui.icon(R.drawable.ic_down, ui.ink3, 18).apply { rotation = if (othersOpen) 180f else 0f }
            ) { othersOpen = !othersOpen; render() }
            content.addView(ui.group(listOf(head) + if (othersOpen) off.map { chatRow(it) } else emptyList()),
                ui.lp(t = if (on.isNotEmpty()) 14 else 0))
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
        val sub = if (ch.enabled) plural(db.eventCount(ch.key), "подія", "події", "подій") + " · " + liveLabel(ch.key)
        else Apps.label(ch.app)
        return ui.row(ch.title, sub, left, ui.switch(ch.enabled) { b -> db.setEnabled(ch.key, b); render() }) { groupSheet(ch) }
    }

    /** «сповіщення 08:57» / «сповіщення вчора» / «сповіщень ще не було» — видно, чи слухач живий. */
    private fun liveLabel(key: String): String {
        val t = prefs.liveAt(key)
        if (t == 0L) return "сповіщень ще не було"
        val d = Dates.day(t); val today = Dates.day(System.currentTimeMillis())
        return "сповіщення " + when (d) {
            today -> Dates.hm(t)
            today.minusDays(1) -> "вчора " + Dates.hm(t)
            else -> Dates.dm(d)
        }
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
                    d.dismiss()
                    confirm("Прибрати групу?", "«${c.title}» і всі її події зникнуть з програми.", "Прибрати") {
                        db.deleteChat(c.key, true); render(); notice("Групу прибрано")
                    }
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
        } + ui.row("Додати звіт", left = ui.tile(R.drawable.ic_plus, ui.ink2, ui.chip), titleColor = ui.ink2) { reportSheet(null) } +
            ui.row("Пошта для звітів", right = ui.value(if (prefs.reportEmail.isEmpty()) "Немає" else "Додано")) { emailDialog() }
        content.addView(ui.group(rows))

        content.addView(ui.section("Що показувати"))
        content.addView(ui.group(Categories.all.map { cat ->
            val sub = when (cat) {
                Categories.BREAKDOWN, Categories.CANCEL, Categories.SHORTAGE -> "Механізми"
                else -> "Пошкодження"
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
            ui.row("Події на старті", right = ui.value(startNames[startModes.indexOf(prefs.startMode).coerceAtLeast(0)])) {
                MaterialAlertDialogBuilder(this).setTitle("Події на старті").setItems(startNames) { _, i ->
                    prefs.startMode = startModes[i]; setPeriod(startModes[i]); render()
                }.show()
            },
            ui.row("Тема", right = ui.value(themeNames[prefs.theme])) {
                MaterialAlertDialogBuilder(this).setTitle("Тема").setItems(themeNames) { _, i ->
                    prefs.theme = i; applyTheme(i)
                }.show()
            },
            ui.row("Значок", right = ui.value(iconNames[currentIcon()])) { iconSheet() },
            ui.row("Журнал сповіщень", "Що дійшло з месенджерів", right = ui.icon(R.drawable.ic_right, ui.ink3, 18)) { logSheet() },
            ui.row("Видалити всі події", titleColor = ui.red) {
                confirm("Видалити всі події?", "Групи й налаштування залишаться. Події можна повернути, завантаживши історії груп.", "Видалити") {
                    db.deleteAllEvents(); render(); notice("Події видалено")
                }
            },
        )))
        // Підпис внизу: назва з версією, автор, «Створено Claude» (Claude — теракотовим)
        val about = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, ui.dp(26), 0, ui.dp(8)) }
        about.addView(ui.text("Суть " + packageManager.getPackageInfo(packageName, 0).versionName, 14, ui.ink, ui.bold)
            .apply { gravity = Gravity.CENTER })
        about.addView(ui.text("Автор: Федір Кавінський", 13, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) })
        val made = android.text.SpannableString("Створено Claude")
        made.setSpan(android.text.style.ForegroundColorSpan(ui.c(R.color.claude)), 9, 15, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        made.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 9, 15, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        about.addView(ui.text(made, 13, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(2), 0, 0) })
        content.addView(about)
    }

    private val startModes = listOf(0, 1, 3, 4, 5)
    private val startNames = arrayOf("Сьогодні", "Тиждень", "Місяць", "Рік", "Усі")
    // ---------- значок програми: увімкнений лише один activity-alias ----------
    private val iconNames = arrayOf("Зелений", "Темний", "Світлий")
    private val iconAliases = arrayOf("IconGreen", "IconDark", "IconLight")
    private val iconRes = arrayOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_dark, R.mipmap.ic_launcher_light)

    private fun currentIcon(): Int = iconAliases.indexOfFirst {
        val st = packageManager.getComponentEnabledSetting(android.content.ComponentName(this, "$packageName.$it"))
        st == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (st == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && it == "IconGreen")
    }.coerceAtLeast(0)

    private fun setIcon(i: Int) {
        // спершу вмикаємо новий, потім вимикаємо інші — щоб ярлик не зникав
        val pm = packageManager
        fun set(alias: String, on: Boolean) = pm.setComponentEnabledSetting(android.content.ComponentName(this, "$packageName.$alias"),
            if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP)
        set(iconAliases[i], true)
        iconAliases.forEachIndexed { k, a -> if (k != i) set(a, false) }
    }

    private fun logSheet() {
        sheet { box, _ ->
            box.addView(ui.text("Журнал сповіщень", 21, ui.ink, ui.bold))
            val pm = getSystemService(android.os.PowerManager::class.java)
            val state = (if (listenerOn()) "Доступ до сповіщень є" else "Немає доступу до сповіщень") + " · " +
                (if (pm.isIgnoringBatteryOptimizations(packageName)) "економія заряду вимкнена" else "економія заряду увімкнена")
            box.addView(ui.text(state, 13.5, ui.ink3), ui.lp(t = 4))
            val logs = db.logs()
            if (logs.isEmpty()) {
                box.addView(ui.text("Ще жодного сповіщення не дійшло. Якщо в групах пишуть, а тут порожньо — сповіщення WhatsApp не показуються на телефоні (група заглушена, відкрита на компʼютері або вимкнені сповіщення).",
                    14, ui.ink2), ui.lp(t = 18))
                return@sheet
            }
            box.addView(ui.group(logs.take(40).map { l ->
                val col = ui.vbox().apply { setPadding(0, ui.dp(11), 0, ui.dp(11)) }
                val top = ui.hbox()
                top.addView(ui.text(l.chat.ifEmpty { "—" }, 14, ui.ink, ui.medium), ui.lp(0, weight = 1f))
                val day = Dates.day(l.ts)
                top.addView(ui.text((if (day == Dates.today()) "" else Dates.dm(day) + " ") + Dates.hm(l.ts), 12.5, ui.ink3))
                col.addView(top)
                col.addView(ui.text((if (l.sender.isNotEmpty()) l.sender + ": " else "") + l.text.replace('\n', ' '), 13, ui.ink2).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                }, ui.lp(t = 3))
                val ok = l.result.startsWith("нових")
                col.addView(ui.text(l.result, 12.5, if (ok) ui.c(R.color.green) else ui.ink3, ui.medium), ui.lp(t = 3))
                col
            }).apply { background = ui.round(ui.c(R.color.bg), 22) }, ui.lp(t = 18))
        }
    }

    private fun iconSheet() {
        sheet { box, d ->
            box.addView(ui.text("Значок", 21, ui.ink, ui.bold))
            box.addView(ui.text("Як програма виглядає на робочому столі", 14, ui.ink3), ui.lp(t = 4))
            val cur = currentIcon()
            box.addView(ui.group(iconNames.indices.map { i ->
                val img = android.widget.ImageView(this).apply {
                    setImageDrawable(androidx.core.content.ContextCompat.getDrawable(this@MainActivity, iconRes[i]))
                    clipToOutline = true; background = ui.round(ui.c(R.color.icon_bg), 14)
                    layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                }
                ui.row(iconNames[i], left = img,
                    right = if (i == cur) ui.icon(R.drawable.ic_check, ui.c(R.color.accent_ink), 20) else null) {
                    d.dismiss()
                    if (i != cur) { setIcon(i); render(); notice("Значок зміниться за кілька секунд") }
                }
            }).apply { background = ui.round(ui.c(R.color.bg), 22) }, ui.lp(t = 20))
        }
    }

    private val themeNames = arrayOf("Світла", "Темна", "Як у системі")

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

    /** Шторка з одним полем вводу: значок, заголовок, пояснення, поле, «Зберегти» і, за потреби, посилання. */
    private fun inputSheet(title: String, sub: String, tile: View, value: String, hint: String, type: Int,
                           link: Pair<String, () -> Unit>? = null, onSave: (String) -> Unit) {
        sheet { box, d ->
            val top = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(tile)
            val col = ui.vbox()
            col.addView(ui.text(title, 19, ui.ink, ui.bold))
            col.addView(ui.text(sub, 13.5, ui.ink3), ui.lp(t = 3))
            top.addView(col, ui.lp(0, l = 14, weight = 1f))
            box.addView(top)
            val input = EditText(this).apply {
                setText(value); this.hint = hint; inputType = type; isSingleLine = true
                typeface = ui.regular; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(ui.ink); setHintTextColor(ui.ink3)
                background = ui.round(ui.c(R.color.bg), 18)
                setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15))
            }
            box.addView(input, ui.lp(t = 20))
            box.addView(ui.button("Зберегти") { d.dismiss(); onSave(input.text.toString().trim()) }, ui.lp(t = 16))
            if (link != null) box.addView(ui.button(link.first, primary = false) { link.second() }, ui.lp(t = 10))
        }
    }

    private fun emailDialog() {
        inputSheet("Пошта для звітів", "Сюди надсилаються звіти кнопкою «На пошту»",
            ui.tile(R.drawable.ic_report, ui.c(R.color.green), ui.c(R.color.green_bg), 46, 22),
            prefs.reportEmail, "name@gmail.com",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) { v ->
            prefs.reportEmail = v; render(); if (v.isNotEmpty()) notice("Пошту збережено")
        }
    }

    private fun keyDialog(kind: String) {
        val gemini = kind == "gemini"
        inputSheet(if (gemini) "Ключ Gemini" else "Ключ Claude",
            if (gemini) "Безкоштовний, для підсумків у звітах" else "Запасний, якщо Gemini не відповів",
            if (gemini) ui.tile(R.drawable.ic_spark, ui.c(R.color.blue), ui.c(R.color.blue_bg), 46, 22)
            else ui.tile(R.drawable.ic_key, ui.c(R.color.amber), ui.c(R.color.amber_bg), 46, 22),
            if (gemini) prefs.geminiKey else prefs.claudeKey, if (gemini) "AIza…" else "sk-ant-…",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            "Де взяти ключ" to {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                    if (gemini) "https://aistudio.google.com/apikey" else "https://platform.claude.com/settings/keys")))
            }) { k ->
            if (gemini) prefs.geminiKey = k else prefs.claudeKey = k
            render()
            if (k.isNotEmpty()) lifecycleScope.launch {
                val err = withContext(Dispatchers.IO) { Ai.check(kind, k) }
                if (err == null) notice("Ключ працює") else toast("Ключ не спрацював: $err")
            }
        }
    }

    private fun reportSheet(existing: Report?) {
        var r = existing ?: Report(System.currentTimeMillis(), Profiles.MECH, setOf(1), 15 * 60, 1, 15 * 60, true, true, 0)
        sheet { box, d ->
            fun draw() {
                box.removeAllViews()
                box.addView(ui.text(if (existing == null) "Новий звіт" else "Звіт", 22, ui.ink, ui.head))
                box.addView(sheetSection("Група"))
                box.addView(ui.seg(listOf("Механізми", "Пошкодження"), if (r.profile == Profiles.ENG) 1 else 0) { i ->
                    r = r.copy(profile = Profiles.all[i]); draw()
                })
                box.addView(sheetSection("Коли надсилати"))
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
                box.addView(sheetSection("Події за період"))
                val per = ui.hbox()
                val fromBox = ui.vbox().apply {
                    background = ui.round(ui.chip, 16); setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(11))
                    addView(ui.text("Від", 12, ui.ink3, ui.medium))
                    addView(ui.text(Reports.dayShort[r.fromDay - 1] + ", " + Prefs.hm(r.fromMinute), 15, ui.ink, ui.bold), ui.lp(t = 2))
                    setOnClickListener {
                        MaterialAlertDialogBuilder(this@MainActivity).setTitle("Від якого дня").setItems(Reports.dayFull.toTypedArray()) { _, i ->
                            pickTime(r.fromMinute) { m -> r = r.copy(fromDay = i + 1, fromMinute = m); draw() }
                        }.show()
                    }
                }
                val toBox = ui.vbox().apply {
                    background = ui.round(ui.chip, 16); setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(11))
                    addView(ui.text("До", 12, ui.ink3, ui.medium))
                    addView(ui.text("час звіту", 15, ui.ink, ui.bold), ui.lp(t = 2))
                }
                per.addView(fromBox, ui.lp(0, ui.WRAP, weight = 1f))
                per.addView(toBox, ui.lp(0, ui.WRAP, l = 10, weight = 1f))
                box.addView(per)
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
        sheet { box, d ->
            box.addView(ui.text("Завантажити історію", 21, ui.ink, ui.bold))
            box.addView(ui.text("Події з минулих повідомлень групи", 14, ui.ink3), ui.lp(t = 4))
            box.addView(ui.group(listOf(
                ui.row("Вибрати файл", "Збережений експорт .txt або .zip",
                    left = ui.tile(R.drawable.ic_download, ui.c(R.color.green), ui.c(R.color.green_bg)),
                    right = ui.icon(R.drawable.ic_right, ui.ink3, 18)) { d.dismiss(); pickFile.launch(arrayOf("*/*")) },
                ui.row("Вставити текст", "Скопійовані повідомлення",
                    left = ui.tile(R.drawable.ic_copy, ui.c(R.color.blue), ui.c(R.color.blue_bg)),
                    right = ui.icon(R.drawable.ic_right, ui.ink3, 18)) { d.dismiss(); pasteDialog() },
            )).apply { background = ui.round(ui.c(R.color.bg), 22) }, ui.lp(t = 20))
        }
    }

    private fun pasteDialog() {
        sheet { box, d ->
            box.addView(ui.text("Вставити текст", 21, ui.ink, ui.bold))
            box.addView(ui.text("Скопіюйте повідомлення з групи і вставте сюди", 14, ui.ink3), ui.lp(t = 4))
            val input = EditText(this).apply {
                minLines = 7; maxLines = 12; gravity = Gravity.TOP; typeface = ui.regular
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f); setTextColor(ui.ink); setHintTextColor(ui.ink3)
                hint = "Текст повідомлень"
                background = ui.round(ui.c(R.color.bg), 18)
                setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
                getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)
                    ?.toString()?.takeIf { it.length > 20 }?.let { setText(it) }
            }
            box.addView(input, ui.lp(t = 18))
            box.addView(ui.button("Далі") {
                val t = input.text.toString()
                if (t.isNotBlank()) { d.dismiss(); importParsed(Importer.parseText("", t)) }
            }, ui.lp(t = 18))
        }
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
            profile = prof
            setPeriod(prefs.startMode)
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
