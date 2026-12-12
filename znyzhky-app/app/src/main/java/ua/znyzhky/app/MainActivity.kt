package ua.znyzhky.app

import android.Manifest
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var ui: Ui
    private lateinit var prefs: Prefs
    private lateinit var repo: Repo

    private lateinit var page: FrameLayout
    private lateinit var nav: LinearLayout
    private var tab = 0

    private var deals: List<Deal> = emptyList()
    private var loading = false
    private var progressText = ""

    // Фільтри стрічки
    private var query = ""
    private var chain: String? = null
    private var cat: String? = null
    private var minPercent = 0
    private var sort = Filter.SORT_PERCENT

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        AppCompatDelegate.setDefaultNightMode(when (prefs.theme) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ui = Ui(this)
        repo = Repo(this)
        Images.cacheDir = cacheDir
        Notify.channels(this)

        val root = ui.vbox().apply { background = ui.background() }
        page = FrameLayout(this).apply {
            // Щоб поле пошуку не забирало фокус і не відкривало клавіатуру.
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS; isFocusableInTouchMode = true
        }
        root.addView(page, ui.lp(h = 0, weight = 1f))
        nav = ui.hbox().apply { setBackgroundColor(ui.c(R.color.nav)); setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6)) }
        root.addView(nav, ui.lp())
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            page.setPadding(0, b.top, 0, 0)
            v.setPadding(b.left, 0, b.right, b.bottom)
            ins
        }

        deals = repo.deals()
        handleIntent(intent)
        show(tab)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        CheckWorker.schedule(this)
        if (deals.isEmpty() || System.currentTimeMillis() - prefs.lastUpdate > 3 * 3600_000L) refresh()
        lifecycleScope.launch { withContext(Dispatchers.IO) { PromoRepo(this@MainActivity).importSms() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent); show(tab)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        tab = i.getIntExtra("tab", tab)
        i.getStringExtra("q")?.let { query = it; chain = null; cat = null; minPercent = 0 }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab != 0) show(0)
        else if (query.isNotEmpty() || chain != null || cat != null || minPercent > 0) {
            query = ""; chain = null; cat = null; minPercent = 0; show(0)
        } else super.onBackPressed()
    }

    // ---------- Навігація ----------

    private fun buildNav() {
        nav.removeAllViews()
        val items = listOf(
            Triple(R.drawable.ic_tag, "Акції", 0), Triple(R.drawable.ic_message, "Розсилки", 1),
            Triple(R.drawable.ic_bookmark, "Мій список", 2), Triple(R.drawable.ic_store, "Магазини", 3),
        )
        for ((icon, label, i) in items) {
            val on = i == tab
            val col = ui.vbox().apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(6), 0, ui.dp(4))
                val pill = FrameLayout(context).apply {
                    if (on) background = ui.round(ui.c(R.color.chip), 14)
                    addView(ui.icon(icon, if (on) ui.ink else ui.ink3, 22), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
                }
                addView(pill, LinearLayout.LayoutParams(ui.dp(58), ui.dp(30)).apply { gravity = Gravity.CENTER_HORIZONTAL })
                addView(ui.text(label, 11.5, if (on) ui.ink else ui.ink3, if (on) ui.bold else ui.medium).apply {
                    gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0)
                })
                setOnClickListener { show(i) }
            }
            nav.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        }
    }

    private fun show(t: Int) {
        tab = t
        buildNav()
        page.removeAllViews()
        page.requestFocus()
        page.addView(when (t) { 1 -> promosPage(); 2 -> watchPage(); 3 -> storesPage(); 4 -> settingsPage(); else -> dealsPage() })
    }

    // ---------- Оновлення ----------

    private fun refresh() {
        if (loading) return
        loading = true; progressText = "Оновлення…"
        if (tab == 0) updateStatus()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    repo.refresh(prefs) { name -> runOnUiThread { progressText = "Оновлення: $name…"; if (tab == 0) updateStatus() } }
                } catch (e: Exception) { null }
            }
            loading = false
            deals = repo.deals()
            withContext(Dispatchers.IO) { Images.trim() }
            if (r != null) Notify.fresh(this@MainActivity, prefs, repo, r.fresh)
            if (r == null || r.errors.isNotEmpty()) toast(if (r == null) "Немає з'єднання" else "Не вдалося оновити: ${r.errors.joinToString(", ")}")
            if (tab == 0) show(0) else if (tab in 1..3) show(tab)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private var statusView: TextView? = null
    private var swipe: SwipeRefreshLayout? = null

    private fun statusLine(): String {
        if (loading) return progressText
        if (prefs.lastUpdate == 0L) return "Ще не оновлено"
        val d = Date(prefs.lastUpdate)
        val today = SimpleDateFormat("ddMMyy", Locale.US).format(Date()) == SimpleDateFormat("ddMMyy", Locale.US).format(d)
        val time = SimpleDateFormat(if (today) "HH:mm" else "d.MM, HH:mm", Locale.US).format(d)
        return "${deals.size} акцій · оновлено ${if (today) "о " else ""}$time"
    }

    private fun updateStatus() {
        statusView?.text = statusLine()
        swipe?.isRefreshing = loading
    }

    // ---------- Сторінка «Акції» ----------

    private fun header(title: String, sub: String?, action: View? = null): View {
        val h = ui.hbox().apply { setPadding(ui.dp(22), ui.dp(14), ui.dp(16), ui.dp(10)) }
        val col = ui.vbox()
        col.addView(ui.text(title, 26, ui.ink, ui.head))
        if (sub != null) {
            val s = ui.text(sub, 13, ui.ink3).apply { setPadding(0, ui.dp(5), 0, 0) }
            col.addView(s)
            if (tab == 0) statusView = s
        }
        h.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        if (action != null) h.addView(action)
        return h
    }

    private fun searchField(hint: String, value: String, onChange: (String) -> Unit, onDone: ((String) -> Unit)? = null): View {
        val box = ui.hbox().apply {
            background = ui.round(ui.card, 18)
            setPadding(ui.dp(14), 0, ui.dp(6), 0)
        }
        box.addView(ui.icon(R.drawable.ic_search, ui.ink3, 20))
        val et = EditText(this).apply {
            setText(value); this.hint = hint
            setHintTextColor(ui.ink3); setTextColor(ui.ink); textSize = 15f; typeface = ui.regular
            background = null; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(ui.dp(10), ui.dp(14), ui.dp(4), ui.dp(14))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString().orEmpty()) }
            })
            setOnEditorActionListener { v, _, _ -> onDone?.invoke(v.text.toString()); onDone != null }
        }
        box.addView(et, ui.lp(0, ui.WRAP, weight = 1f))
        val clear = FrameLayout(this).apply {
            addView(ui.icon(R.drawable.ic_close, ui.ink3, 18), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { et.setText("") }
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE }
        })
        box.addView(clear, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        return box
    }

    private fun chip(s: String, on: Boolean, onClick: () -> Unit) = ui.text(s, 13.5, if (on) ui.onAccent else ui.ink, ui.medium).apply {
        background = ui.round(if (on) ui.accent else ui.card, 14)
        setPadding(ui.dp(13), ui.dp(9), ui.dp(13), ui.dp(9))
        setOnClickListener { onClick() }
    }

    private fun chipRow(chips: List<View>): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        val row = ui.hbox().apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(4)) }
        chips.forEach { row.addView(it, ui.lp(ui.WRAP, ui.WRAP, r = 7)) }
        addView(row)
    }

    private lateinit var adapter: DealAdapter
    private var filterBox: LinearLayout? = null

    private fun dealsPage(): View {
        val col = ui.vbox()
        val btns = ui.hbox()
        btns.addView(ui.roundButton(R.drawable.ic_sliders) { show(4) })
        btns.addView(ui.roundButton(R.drawable.ic_refresh) { refresh() }, ui.lp(ui.dp(48), ui.dp(48), l = 8))
        col.addView(header("Знижки ІФ", statusLine(), btns))
        col.addView(searchField("Що шукаємо? Кава, сир, порошок…", query, { q ->
            query = q; refilter()
        }), ui.lp(l = 18, r = 18, b = 6))

        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, ui.dp(16))
        }
        filterBox = ui.vbox()
        buildFilters()
        adapter = DealAdapter(ui, filterBox!!, repo, { openDeal(it) })
        list.adapter = adapter
        adapter.submit(filtered())

        swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(ui.accent)
            setProgressBackgroundColorSchemeColor(ui.card)
            addView(list)
            setOnRefreshListener { refresh() }
            isRefreshing = loading
        }
        col.addView(swipe, ui.lp(h = 0, weight = 1f))
        return col
    }

    private fun filtered() = Filter.apply(deals, query, chain, cat, minPercent, sort)

    private fun buildFilters() {
        val box = filterBox ?: return
        box.removeAllViews()
        val counts = deals.groupingBy { it.chain }.eachCount()
        val stores = mutableListOf<View>(chip("Усі магазини", chain == null) { chain = null; refilter() })
        Chains.withData.filter { prefs.enabled(it.key) }.forEach { c ->
            stores += chip("${c.name} ${counts[c.key] ?: 0}", chain == c.key) { chain = if (chain == c.key) null else c.key; refilter() }
        }
        box.addView(chipRow(stores))
        val catCounts = deals.filter { chain == null || it.chain == chain }.groupingBy { it.category }.eachCount()
        val cats = mutableListOf<View>(chip("Усе", cat == null) { cat = null; refilter() })
        Cats.all.filter { (catCounts[it.first] ?: 0) > 0 }.forEach { (k, n) ->
            cats += chip(n, cat == k) { cat = if (cat == k) null else k; refilter() }
        }
        box.addView(chipRow(cats))
        val sorts = listOf(Filter.SORT_PERCENT to "Найбільша знижка", Filter.SORT_SAVING to "Найбільша економія", Filter.SORT_PRICE to "Найдешевші")
        val row = mutableListOf<View>()
        sorts.forEach { (k, n) -> row += chip(n, sort == k) { sort = k; refilter() } }
        listOf(30, 50).forEach { p -> row += chip("від $p%", minPercent == p) { minPercent = if (minPercent == p) 0 else p; refilter() } }
        box.addView(chipRow(row))
        val n = filtered().size
        box.addView(ui.text(if (deals.isEmpty()) (if (loading) "Завантажую акції…" else "Немає даних. Потягніть униз, щоб оновити.")
            else "Знайдено: $n", 12.5, ui.ink3).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), ui.dp(4)) })
    }

    private fun refilter() { buildFilters(); adapter.submit(filtered()) }

    // ---------- Картка товару ----------

    private fun openDeal(d: Deal) {
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply {
            background = ui.round(ui.card, 28)
            setPadding(ui.dp(22), ui.dp(12), ui.dp(22), ui.dp(26))
        }
        col.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 3) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(14) })
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ui.round(ui.c(R.color.img_bg), 20)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            clipToOutline = true
        }
        col.addView(img, ui.lp(h = ui.dp(190)))
        Images.load(img, d.image, 500)
        col.addView(ui.text(d.title, 18, ui.ink, ui.bold).apply { setPadding(0, ui.dp(16), 0, 0) })
        val c = Chains.withData.firstOrNull { it.key == d.chain }
        col.addView(ui.text(listOfNotNull(c?.name, Cats.name(d.category), d.until.ifBlank { null }).joinToString(" · "), 13, ui.ink3)
            .apply { setPadding(0, ui.dp(6), 0, 0) })
        val prices = ui.hbox().apply { setPadding(0, ui.dp(14), 0, 0) }
        prices.addView(ui.text(Fmt.money(d.price), 26, ui.ink, ui.head))
        prices.addView(ui.text(Fmt.money(d.oldPrice), 15, ui.ink3).apply {
            paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG; setPadding(ui.dp(10), 0, 0, 0)
        })
        prices.addView(View(this), ui.lp(0, 1, weight = 1f))
        prices.addView(badge(d.percent, 15))
        col.addView(prices)
        col.addView(ui.text("за ${d.unit} · економія ${Fmt.money(d.saving)}", 13, ui.ink2).apply { setPadding(0, ui.dp(6), 0, 0) })
        if (c != null && c.addresses.isNotEmpty())
            col.addView(ui.text(if (d.chain == Chains.SILPO) "Ціни магазину: " + (Chains.silpoBranches.firstOrNull { it.first == prefs.silpoBranch }?.second ?: "")
                else c.addresses.joinToString("\n"), 12.5, ui.ink3).apply { setPadding(0, ui.dp(10), 0, 0) })

        col.addView(ui.button("Відкрити на сайті магазину") { openUrl(d.url) }, ui.lp(t = 18))
        val row = ui.hbox()
        val fav = repo.favorites().containsKey(d.id)
        row.addView(ui.button(if (fav) "В обраному" else "В обране", false) { repo.toggleFav(d); dlg.dismiss(); toast(if (fav) "Прибрано з обраного" else "Додано в обране") },
            ui.lp(0, ui.WRAP, r = 5, weight = 1f))
        row.addView(ui.button("Поділитися", false) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Notify.line(d) + "\n" + d.url), "Поділитися"))
        }, ui.lp(0, ui.WRAP, l = 5, weight = 1f))
        col.addView(row, ui.lp(t = 10))
        val word = suggestWord(d.title)
        if (word.isNotEmpty() && repo.watch().none { it.equals(word, true) })
            col.addView(ui.button("Стежити за «$word»", false) { repo.addWatch(word); dlg.dismiss(); toast("Додано в мій список") }, ui.lp(t = 10))
        dlg.setContentView(ScrollView(this).apply { addView(col) })
        dlg.show()
    }

    /** Перше змістовне слово назви: «Кава Lavazza…» → «кава». */
    private fun suggestWord(title: String): String =
        title.split(' ', ',').map { it.trim('«', '»', '"', '(', ')') }.firstOrNull { it.length >= 3 && it.any(Char::isLetter) }
            ?.lowercase().orEmpty()

    fun badge(p: Int, size: Number = 12.5) = ui.text("−$p%", size, ui.c(R.color.on_sale), ui.bold).apply {
        background = ui.round(ui.c(R.color.sale), 10)
        setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
    }

    private fun openUrl(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) { toast("Немає браузера") }
    }

    // ---------- Розсилки: SMS і месенджери ----------

    private val promoRepo by lazy { PromoRepo(this) }
    private var promoSource: String? = null
    private var promoQuery = ""

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { promoRepo.importSms() }
            if (n > 0) toast("Знайдено акцій у SMS: $n")
            if (tab == 1) show(1)
        }
    }

    override fun onResume() {
        super.onResume()
        if (tab == 1) show(1)
    }

    private fun timeAgo(t: Long): String {
        val d = Date(t)
        val today = SimpleDateFormat("ddMMyy", Locale.US).format(Date()) == SimpleDateFormat("ddMMyy", Locale.US).format(d)
        return SimpleDateFormat(if (today) "HH:mm" else "d.MM", Locale.US).format(d)
    }

    private fun promosPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        val smsOk = PromoRepo.smsAllowed(this)
        val notifOk = PromoRepo.listenerAllowed(this)
        col.addView(header("Розсилки", "Знижки з SMS, Viber, Telegram і застосунків"))

        if (!smsOk || !notifOk) {
            val card = ui.card(18, 6)
            val rows = ArrayList<View>()
            if (!smsOk) rows += ui.row("Читати SMS", "Акції від магазинів за останні 60 днів і нові",
                right = ui.value("Дозволити")) {
                requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), 2)
            }
            if (!notifOk) rows += ui.row("Читати сповіщення", "Viber, Telegram, WhatsApp, застосунки магазинів — з цього моменту",
                right = ui.value("Дозволити")) {
                try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) { }
            }
            rows.forEachIndexed { i, v -> if (i > 0) card.addView(ui.divider()); card.addView(v) }
            col.addView(card, ui.lp(l = 16, r = 16, b = 8))
        }

        col.addView(searchField("Пошук у розсилках", promoQuery, { q -> promoQuery = q }, { show(1) }), ui.lp(l = 18, r = 18, b = 6))

        val all = promoRepo.all()
        val sources = all.groupingBy { PromoRepo.sourceName(it.source) }.eachCount().entries.sortedByDescending { it.value }
        if (sources.size > 1) {
            val chips = mutableListOf<View>(chip("Усі ${all.size}", promoSource == null) { promoSource = null; show(1) })
            sources.forEach { (name, n) -> chips += chip("$name $n", promoSource == name) { promoSource = if (promoSource == name) null else name; show(1) } }
            col.addView(chipRow(chips))
        }
        val list = all.filter { (promoSource == null || PromoRepo.sourceName(it.source) == promoSource) &&
            (promoQuery.isBlank() || Filter.norm(it.text + " " + it.sender).contains(Filter.norm(promoQuery.trim()))) }
        if (list.isEmpty()) {
            col.addView(ui.text(if (all.isEmpty()) (if (smsOk || notifOk) "Поки немає повідомлень зі знижками." else "Дайте доступ вище, і тут з'являться акції, які вам надсилають.")
                else "Нічого не знайдено", 14, ui.ink2).apply { setPadding(ui.dp(22), ui.dp(16), ui.dp(22), 0) })
        }
        list.take(300).forEach { p -> col.addView(promoCard(p), ui.lp(l = 16, r = 16, b = 8)) }
        return scroll
    }

    private fun promoCard(p: Promo): View {
        val card = ui.card(18, 14)
        val top = ui.hbox()
        top.addView(ui.text(p.sender.ifBlank { PromoRepo.sourceName(p.source) }, 15, ui.ink, ui.bold).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, ui.lp(0, ui.WRAP, weight = 1f))
        top.addView(ui.text("${PromoRepo.sourceName(p.source)} · ${timeAgo(p.time)}", 12, ui.ink3), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        card.addView(top)
        val body = ui.text(p.text, 13.5, ui.ink2).apply { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(8), 0, 0) }
        card.addView(body)
        if (p.percent > 0 || p.code.isNotEmpty() || p.until.isNotEmpty()) {
            val tags = ui.hbox().apply { setPadding(0, ui.dp(10), 0, 0) }
            if (p.percent > 0) tags.addView(badge(p.percent), ui.lp(ui.WRAP, ui.WRAP, r = 6))
            if (p.code.isNotEmpty()) tags.addView(ui.label("Код ${p.code}", ui.ink, ui.c(R.color.chip)).apply {
                setOnClickListener { copy(p.code) }
            }, ui.lp(ui.WRAP, ui.WRAP, r = 6))
            if (p.until.isNotEmpty()) tags.addView(ui.label(p.until, ui.ink2, ui.c(R.color.chip)))
            card.addView(tags)
        }
        card.setOnClickListener { openPromo(p) }
        return card
    }

    private fun copy(s: String) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("код", s))
        toast("Скопійовано: $s")
    }

    private fun openPromo(p: Promo) {
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply { background = ui.round(ui.card, 28); setPadding(ui.dp(22), ui.dp(18), ui.dp(22), ui.dp(26)) }
        col.addView(ui.text(p.sender.ifBlank { PromoRepo.sourceName(p.source) }, 18, ui.ink, ui.bold))
        col.addView(ui.text("${PromoRepo.sourceName(p.source)} · ${SimpleDateFormat("d.MM.yyyy, HH:mm", Locale.US).format(Date(p.time))}", 13, ui.ink3)
            .apply { setPadding(0, ui.dp(5), 0, 0) })
        col.addView(ui.text(p.text, 15, ui.ink).apply { setPadding(0, ui.dp(14), 0, 0); setTextIsSelectable(true) })
        if (p.code.isNotEmpty()) col.addView(ui.button("Скопіювати код ${p.code}") { copy(p.code) }, ui.lp(t = 18))
        val row = ui.hbox()
        row.addView(ui.button("Поділитися", false) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, p.text), "Поділитися"))
        }, ui.lp(0, ui.WRAP, r = 5, weight = 1f))
        row.addView(ui.button("Видалити", false) { promoRepo.remove(p.id); dlg.dismiss(); show(1) }, ui.lp(0, ui.WRAP, l = 5, weight = 1f))
        col.addView(row, ui.lp(t = 10))
        dlg.setContentView(ScrollView(this).apply { addView(col) })
        dlg.show()
    }

    // ---------- Мій список ----------

    private fun watchPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Мій список", "Сповіщу, коли з'явиться знижка"))
        col.addView(searchField("Додати: кава, памперси, сир…", "", {}, { w ->
            if (w.trim().length < 2) return@searchField
            repo.addWatch(w); show(2)
        }), ui.lp(l = 18, r = 18, b = 6))

        val words = repo.watch()
        if (words.isEmpty()) {
            col.addView(ui.text("Додайте товари, які купуєте часто. Після кожного оновлення програма перевірить усі магазини.",
                14, ui.ink2).apply { setPadding(ui.dp(22), ui.dp(16), ui.dp(22), 0) })
        } else {
            col.addView(ui.section("Стежу"))
            val m = Filter.watchMatches(deals, words)
            words.forEach { w ->
                val list = m[w].orEmpty()
                val card = ui.card(18, 14)
                val top = ui.hbox()
                val t = ui.vbox()
                t.addView(ui.text(w.replaceFirstChar { it.uppercase() }, 16.5, ui.ink, ui.bold))
                t.addView(ui.text(if (list.isEmpty()) "Зараз без знижок" else "${list.size} пропозицій · до −${list.maxOf { it.percent }}%",
                    12.5, if (list.isEmpty()) ui.ink3 else ui.c(R.color.green)).apply { setPadding(0, ui.dp(4), 0, 0) })
                top.addView(t, ui.lp(0, ui.WRAP, weight = 1f))
                top.addView(FrameLayout(this).apply {
                    addView(ui.icon(R.drawable.ic_trash, ui.ink3, 19), FrameLayout.LayoutParams(ui.dp(19), ui.dp(19), Gravity.CENTER))
                    setOnClickListener { repo.removeWatch(w); show(2) }
                }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
                card.addView(top)
                list.take(3).forEach { d ->
                    card.addView(ui.divider(), ui.lp(h = 1, t = 10))
                    val r = ui.hbox().apply { setPadding(0, ui.dp(10), 0, 0); setOnClickListener { openDeal(d) } }
                    val tc = ui.vbox()
                    tc.addView(ui.text(d.title, 13.5, ui.ink).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    tc.addView(ui.text("${Chains.name(d.chain)} · ${Fmt.money(d.price)}", 12, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
                    r.addView(tc, ui.lp(0, ui.WRAP, weight = 1f))
                    r.addView(badge(d.percent), ui.lp(ui.WRAP, ui.WRAP, l = 8))
                    card.addView(r)
                }
                if (list.size > 3) card.addView(ui.text("Показати всі ${list.size}", 13.5, ui.accent, ui.bold).apply {
                    setPadding(0, ui.dp(12), 0, ui.dp(2))
                    setOnClickListener { query = w; chain = null; cat = null; minPercent = 0; show(0) }
                })
                col.addView(card, ui.lp(l = 16, r = 16, b = 10))
            }
        }

        val favs = repo.favorites().values.toList()
        if (favs.isNotEmpty()) {
            col.addView(ui.section("Обране"))
            val current = deals.associateBy { it.id }
            val rows = favs.map { f ->
                val now = current[f.id]
                ui.row(f.title, if (now != null) "${Chains.name(f.chain)} · ${Fmt.money(now.price)} · −${now.percent}%" else "${Chains.name(f.chain)} · акція закінчилась",
                    right = if (now != null) badge(now.percent) else null) { openDeal(now ?: f) }
            }
            col.addView(ui.group(rows), ui.lp(l = 16, r = 16))
        }
        return scroll
    }

    // ---------- Магазини ----------

    private fun storesPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Магазини", "Івано-Франківськ"))
        col.addView(ui.section("Канали магазинів"))
        col.addView(ui.text("Підпишіться — акції з каналів з'являться в «Розсилках»", 12.5, ui.ink3)
            .apply { setPadding(ui.dp(22), 0, ui.dp(22), ui.dp(8)) })
        val chRows = ArrayList<View>()
        Channels.official.forEach { c ->
            chRows += ui.row(c.store, c.kind, right = ui.value("Підписатися")) { openUrl(c.url) }
        }
        repo.myChannels().forEach { c ->
            chRows += ui.row(c.store, c.kind + " · додано вами", right = ui.value("Відкрити")) { openUrl(c.url) }.apply {
                setOnLongClickListener {
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity).setTitle("Видалити «${c.store}»?")
                        .setPositiveButton("Видалити") { _, _ -> repo.removeChannel(c); show(3) }
                        .setNegativeButton("Скасувати", null).show()
                    true
                }
            }
        }
        chRows += ui.row("Додати канал", "Посилання на Telegram або Viber магазину",
            left = ui.icon(R.drawable.ic_plus, ui.ink, 20), titleColor = ui.ink) { addChannelDialog() }
        col.addView(ui.group(chRows), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Акції в програмі"))
        val counts = deals.groupingBy { it.chain }.eachCount()
        col.addView(ui.group(Chains.withData.map { c ->
            val n = counts[c.key] ?: 0
            ui.row(c.name, c.kind + "\n" + c.addresses.joinToString("\n"), right = ui.value(if (prefs.enabled(c.key)) "$n" else "вимк.")) {
                chain = c.key; cat = null; query = ""; minPercent = 0; show(0)
            }
        }), ui.lp(l = 16, r = 16))
        col.addView(ui.section("Розпродажі інших магазинів"))
        col.addView(ui.group(Chains.links.map { c ->
            ui.row(c.name, c.kind, right = ui.icon(R.drawable.ic_external, ui.ink3, 18)) { openUrl(c.site) }
        }), ui.lp(l = 16, r = 16))
        return scroll
    }

    private fun addChannelDialog() {
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0) }
        fun field(h: String) = EditText(this).apply {
            hint = h; isSingleLine = true; typeface = ui.regular; textSize = 15f
            setTextColor(ui.ink); setHintTextColor(ui.ink3)
        }
        val name = field("Магазин, напр. EVA")
        val link = field("Посилання: t.me/… або invite.viber.com/…").apply { inputType = InputType.TYPE_TEXT_VARIATION_URI }
        box.addView(name); box.addView(link)
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Новий канал").setView(box)
            .setPositiveButton("Додати") { _, _ ->
                val n = name.text.toString().trim(); val u = link.text.toString().trim()
                if (n.isNotEmpty() && u.contains('.')) { repo.addChannel(n, u); show(3) } else toast("Вкажіть назву й посилання")
            }
            .setNegativeButton("Скасувати", null).show()
    }

    // ---------- Налаштування ----------

    private fun settingsPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Налаштування", null, ui.roundButton(R.drawable.ic_close) { show(0) }))

        col.addView(ui.section("Перевірка"))
        col.addView(ui.group(listOf(
            ui.row("Автоматично перевіряти", null, right = ui.switch(prefs.auto) { prefs.auto = it; CheckWorker.schedule(this) }),
            ui.row("Лише через Wi‑Fi", null, right = ui.switch(prefs.wifiOnly) { prefs.wifiOnly = it; CheckWorker.schedule(this) }),
        )), ui.lp(l = 16, r = 16))
        val hours = listOf(3, 6, 12, 24)
        col.addView(ui.seg(hours.map { "$it год" }, hours.indexOf(prefs.hours).coerceAtLeast(0)) {
            prefs.hours = hours[it]; CheckWorker.schedule(this); show(4)
        }, ui.lp(l = 16, r = 16, t = 10))

        col.addView(ui.section("Сповіщення"))
        col.addView(ui.group(listOf(
            ui.row("Мій список", "Нова знижка на товар зі списку", right = ui.switch(prefs.notifyWatch) { prefs.notifyWatch = it }),
            ui.row("Великі знижки", "Нові товари зі знижкою від ${prefs.bigPercent}%", right = ui.switch(prefs.notifyBig) { prefs.notifyBig = it }),
        )), ui.lp(l = 16, r = 16))
        val ps = listOf(30, 40, 50, 70)
        col.addView(ui.seg(ps.map { "від $it%" }, ps.indexOf(prefs.bigPercent).coerceAtLeast(0)) { prefs.bigPercent = ps[it]; show(4) },
            ui.lp(l = 16, r = 16, t = 10))

        col.addView(ui.section("Розсилки"))
        col.addView(ui.group(listOf(
            ui.row("Сповіщення всіх застосунків", "Не лише месенджерів: акції з застосунків магазинів, банків",
                right = ui.switch(prefs.readAllApps) { prefs.readAllApps = it }),
            ui.row("Доступ до SMS і сповіщень", null, right = ui.value(if (PromoRepo.smsAllowed(this) && PromoRepo.listenerAllowed(this)) "є" else "налаштувати")) { show(1) },
        )), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Магазини"))
        col.addView(ui.group(Chains.withData.map { c ->
            ui.row(c.name, null, right = ui.switch(prefs.enabled(c.key)) { prefs.setEnabled(c.key, it) })
        }), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Ціни Сільпо за магазином"))
        col.addView(ui.group(Chains.silpoBranches.map { (id, addr) ->
            ui.row(addr, null, right = if (id == prefs.silpoBranch) ui.icon(R.drawable.ic_check, ui.accent, 20) else null) {
                if (prefs.silpoBranch != id) { prefs.silpoBranch = id; show(4); refresh() }
            }
        }), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Обсяг завантаження"))
        col.addView(ui.seg(listOf("Швидко", "Звичайно", "Усе"), prefs.depth) { prefs.depth = it; show(4) }, ui.lp(l = 16, r = 16))

        col.addView(ui.section("Тема"))
        col.addView(ui.seg(listOf("Як у системі", "Світла", "Темна"), prefs.theme) {
            prefs.theme = it
            AppCompatDelegate.setDefaultNightMode(when (it) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            })
        }, ui.lp(l = 16, r = 16))

        val foot = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, ui.dp(30), 0, 0) }
        foot.addView(ui.text("Автор: Федір Кавінський", 12.5, ui.ink3).apply { gravity = Gravity.CENTER })
        foot.addView(TextView(this).apply {
            val s = android.text.SpannableString("Створено з Claude")
            s.setSpan(android.text.style.ForegroundColorSpan(ui.c(R.color.claude)), 11, 17, 0)
            text = s; textSize = 12.5f; setTextColor(ui.ink3); typeface = ui.regular; gravity = Gravity.CENTER
            setPadding(0, ui.dp(4), 0, 0)
        })
        foot.addView(ui.text("Шрифт e-Ukraine © Мінцифри, CC BY 4.0", 12.5, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) })
        col.addView(foot, ui.lp())
        return scroll
    }
}

/** Список акцій із шапкою фільтрів. */
class DealAdapter(private val ui: Ui, private val headerView: View, private val repo: Repo, private val onClick: (Deal) -> Unit) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var items: List<Deal> = emptyList()

    fun submit(list: List<Deal>) { items = list; notifyDataSetChanged() }

    override fun getItemCount() = items.size + 1
    override fun getItemViewType(position: Int) = if (position == 0) 0 else 1

    class Holder(v: View, val img: ImageView, val title: TextView, val meta: TextView, val price: TextView, val old: TextView, val badge: TextView) :
        RecyclerView.ViewHolder(v)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            (headerView.parent as? ViewGroup)?.removeView(headerView)
            headerView.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return object : RecyclerView.ViewHolder(headerView) {}
        }
        val ctx = parent.context
        val row = ui.hbox().apply {
            background = ui.round(ui.card, 22)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(10))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4))
            }
        }
        val img = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = ui.round(ui.c(R.color.img_bg), 16)
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            clipToOutline = true
        }
        row.addView(img, LinearLayout.LayoutParams(ui.dp(76), ui.dp(76)))
        val col = ui.vbox()
        val title = ui.text("", 14, ui.ink, ui.medium).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        val meta = ui.text("", 12, ui.ink3).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(4), 0, 0) }
        val pr = ui.hbox().apply { setPadding(0, ui.dp(7), 0, 0) }
        val price = ui.text("", 16, ui.ink, ui.bold)
        val old = ui.text("", 12.5, ui.ink3).apply { paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG; setPadding(ui.dp(8), 0, 0, 0) }
        val badge = ui.text("", 12.5, ui.c(R.color.on_sale), ui.bold).apply {
            background = ui.round(ui.c(R.color.sale), 10); setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
        }
        pr.addView(price); pr.addView(old)
        pr.addView(View(ctx), ui.lp(0, 1, weight = 1f))
        pr.addView(badge)
        col.addView(title); col.addView(meta); col.addView(pr)
        row.addView(col, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        return Holder(row, img, title, meta, price, old, badge)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder !is Holder) return
        val d = items[position - 1]
        holder.title.text = d.title
        holder.meta.text = listOf(Chains.name(d.chain), d.unit, d.until).filter { it.isNotBlank() }.joinToString(" · ")
        holder.price.text = Fmt.money(d.price)
        holder.old.text = Fmt.money(d.oldPrice)
        holder.badge.text = "−${d.percent}%"
        Images.load(holder.img, d.image, 220)
        holder.itemView.setOnClickListener { onClick(d) }
    }
}
