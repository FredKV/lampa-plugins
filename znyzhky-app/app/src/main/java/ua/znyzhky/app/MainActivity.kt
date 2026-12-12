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
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.ChipGroup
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
    private var progressDone = 0
    private var progressTotal = 0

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
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !ui.night; isAppearanceLightNavigationBars = !ui.night
        }
        repo = Repo(this)
        Images.cacheDir = cacheDir
        Notify.channels(this)
        savedInstanceState?.let { tab = it.getInt("tab", 0) }

        val root = ui.vbox().apply { background = ui.background() }
        page = FrameLayout(this).apply {
            // Щоб поле пошуку не забирало фокус і не відкривало клавіатуру.
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS; isFocusableInTouchMode = true
        }
        root.addView(page, ui.lp(h = 0, weight = 1f))
        root.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = 1))
        nav = ui.hbox().apply { setBackgroundColor(ui.bg) }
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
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
            val on = i == tab || (i == 0 && tab == 4)
            val col = ui.vbox().apply {
                gravity = Gravity.CENTER
                contentDescription = label
                setPadding(0, ui.dp(12), 0, ui.dp(10))
                addView(ui.icon(icon, if (on) ui.acct else ui.ink3, 24), LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
                addView(View(context).apply { if (on) background = ui.round(ui.acct, 2) },
                    LinearLayout.LayoutParams(ui.dp(20), ui.dp(3)).apply { topMargin = ui.dp(7) })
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
        loading = true; progressText = "Оновлення…"; progressDone = 0; progressTotal = 0
        if (tab == 0) updateStatus()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    repo.refresh(prefs) { done, total, pending ->
                        runOnUiThread {
                            progressDone = done; progressTotal = total
                            progressText = if (pending.isEmpty()) "Зберігаю…" else "Оновлення $done з $total · ${pending.joinToString(", ")}"
                            if (tab == 0) updateStatus()
                        }
                    }
                } catch (e: Exception) { null }
            }
            loading = false
            deals = repo.deals()
            withContext(Dispatchers.IO) { Images.trim() }
            if (r != null) Notify.fresh(this@MainActivity, prefs, repo, r.fresh)
            if (r == null || r.errors.isNotEmpty()) toast(if (r == null) "Немає з'єднання" else "Не вдалося оновити: ${r.errors.joinToString(", ")}")
            if (tab in 0..3) show(tab)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private var statusView: TextView? = null
    private var swipe: SwipeRefreshLayout? = null

    private fun statusLine(): String {
        if (loading) return progressText
        if (deals.isEmpty()) return "Немає даних"
        val n = filtered().size
        if (prefs.lastUpdate == 0L) return "$n ${Fmt.plural(n, "знижка", "знижки", "знижок")}"
        val d = Date(prefs.lastUpdate)
        val today = SimpleDateFormat("ddMMyy", Locale.US).format(Date()) == SimpleDateFormat("ddMMyy", Locale.US).format(d)
        val time = SimpleDateFormat(if (today) "HH:mm" else "d.MM", Locale.US).format(d)
        return "$n ${Fmt.plural(n, "знижка", "знижки", "знижок")} · $time"
    }

    private var progressBar: com.google.android.material.progressindicator.LinearProgressIndicator? = null

    private fun updateStatus() {
        statusView?.text = statusLine()
        progressBar?.let { b ->
            b.visibility = if (loading) View.VISIBLE else View.GONE
            if (loading) {
                // Невелика частка одразу, щоб було видно, що процес пішов.
                val pct = if (progressTotal == 0) 3 else (3 + 97 * progressDone / progressTotal)
                b.setProgressCompat(pct, true)
            }
        }
    }

    // ---------- Загальні елементи ----------

    private fun header(title: String, vararg actions: View): View {
        val h = ui.hbox().apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(16), ui.dp(14)) }
        h.addView(ui.text(title, 30, ui.ink, ui.head), ui.lp(0, ui.WRAP, weight = 1f))
        actions.forEachIndexed { i, a -> h.addView(a, ui.lp(ui.dp(44), ui.dp(44), l = if (i > 0) 8 else 0)) }
        return h
    }

    private fun searchField(hint: String, value: String, onChange: (String) -> Unit, onDone: ((String) -> Unit)? = null): View {
        val box = ui.hbox().apply {
            background = ui.round(ui.card, 14)
            setPadding(ui.dp(14), 0, ui.dp(4), 0)
        }
        box.addView(ui.icon(R.drawable.ic_search, ui.ink3, 20))
        val et = EditText(this).apply {
            setText(value); this.hint = hint
            setHintTextColor(ui.ink3); setTextColor(ui.ink); textSize = 15f; typeface = ui.regular
            background = null; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(ui.dp(10), ui.dp(14), ui.dp(4), ui.dp(14))
            addTextChangedListener(watcher { onChange(it) })
            setOnEditorActionListener { v, _, _ -> onDone?.invoke(v.text.toString()); onDone != null }
        }
        box.addView(et, ui.lp(0, ui.WRAP, weight = 1f))
        val clear = FrameLayout(this).apply {
            contentDescription = "Очистити"
            addView(ui.icon(R.drawable.ic_close, ui.ink3, 18), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER))
            visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { et.setText("") }
        }
        et.addTextChangedListener(watcher { clear.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE })
        box.addView(clear, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        return box
    }

    private fun watcher(f: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { f(s?.toString().orEmpty()) }
    }

    private fun chip(s: String, on: Boolean, onClick: () -> Unit) = ui.text(s, 14, if (on) ui.onAccent else ui.ink, ui.medium).apply {
        background = ui.round(if (on) ui.accent else ui.card, 10)
        setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
        setOnClickListener { onClick() }
    }

    private fun chipRow(chips: List<View>): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        val row = ui.hbox().apply { setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4)) }
        chips.forEach { row.addView(it, ui.lp(ui.WRAP, ui.WRAP, r = 8)) }
        addView(row)
    }

    /** Переноситься на новий рядок, коли не влазить. */
    private fun flow(views: List<View>): View = ChipGroup(this).apply {
        chipSpacingHorizontal = ui.dp(8); chipSpacingVertical = ui.dp(8)
        setPadding(ui.dp(16), 0, ui.dp(16), 0)
        views.forEach { addView(it) }
    }

    /** Сітка карток у два стовпці (для сторінок, що прокручуються). */
    private fun grid(list: List<Deal>, ended: Set<String> = emptySet()): View {
        val box = ui.vbox().apply { setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        list.chunked(2).forEach { pair ->
            val r = ui.hbox().apply { gravity = Gravity.TOP }
            pair.forEachIndexed { i, d ->
                val card = DealCard(ui, repo) { openDeal(it) }
                card.bind(d, d.id in ended)
                r.addView(card.root, ui.lp(0, ui.WRAP, l = if (i == 1) 6 else 0, r = if (i == 0) 6 else 0, weight = 1f))
            }
            if (pair.size == 1) r.addView(View(this), ui.lp(0, 1, l = 6, weight = 1f))
            box.addView(r, ui.lp(b = 18))
        }
        return box
    }

    // ---------- Сторінка «Акції» ----------

    private lateinit var adapter: DealGridAdapter
    private var filterBox: LinearLayout? = null

    private fun dealsPage(): View {
        val col = ui.vbox()
        col.addView(header("Акції",
            ui.roundButton(R.drawable.ic_refresh, "Оновити") { refresh() },
            ui.roundButton(R.drawable.ic_sliders, "Налаштування") { show(4) }))
        col.addView(searchField("Пошук товару", query, { q -> query = q; refilter() }), ui.lp(l = 16, r = 16, b = 8))

        val list = RecyclerView(this).apply {
            clipToPadding = false
            setPadding(0, 0, 0, ui.dp(12))
        }
        val glm = GridLayoutManager(this, 2)
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) 2 else 1
        }
        list.layoutManager = glm
        filterBox = ui.vbox()
        buildFilters()
        adapter = DealGridAdapter(ui, filterBox!!, repo) { openDeal(it) }
        list.adapter = adapter
        adapter.submit(filtered())

        swipe = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(ui.onAccent)
            setProgressBackgroundColorSchemeColor(ui.accent)
            addView(list)
            setOnRefreshListener { isRefreshing = false; refresh() }
        }
        col.addView(swipe, ui.lp(h = 0, weight = 1f))
        return col
    }

    private fun filtered() = Filter.apply(deals, query, chain, cat, minPercent, sort)

    private val sorts = listOf(Filter.SORT_PERCENT to "За відсотком", Filter.SORT_SAVING to "За економією", Filter.SORT_PRICE to "Найдешевші")

    private fun buildFilters() {
        val box = filterBox ?: return
        box.removeAllViews()
        val stores = mutableListOf<View>(chip("Усі", chain == null) { chain = null; refilter() })
        Chains.withData.filter { prefs.enabled(it.key) }.forEach { c ->
            stores += chip(c.name, chain == c.key) { chain = if (chain == c.key) null else c.key; refilter() }
        }
        box.addView(chipRow(stores))
        val catCounts = deals.filter { chain == null || it.chain == chain }.groupingBy { it.category }.eachCount()
        val cats = mutableListOf<View>(chip("Усе", cat == null) { cat = null; refilter() })
        Cats.all.filter { (catCounts[it.first] ?: 0) > 0 }.forEach { (k, n) ->
            cats += chip(n, cat == k) { cat = if (cat == k) null else k; refilter() }
        }
        box.addView(chipRow(cats))

        val line = ui.hbox().apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(10), ui.dp(6)) }
        val status = ui.text(statusLine(), 13, ui.ink3).lines(1)
        statusView = status
        line.addView(status, ui.lp(0, ui.WRAP, weight = 1f))
        val sortLabel = (sorts.firstOrNull { it.first == sort }?.second ?: "") + (if (minPercent > 0) " · від $minPercent%" else "")
        val sortBtn = ui.hbox().apply {
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
            addView(ui.icon(R.drawable.ic_sort, ui.ink, 16), ui.lp(ui.dp(16), ui.dp(16), r = 6))
            addView(ui.text(sortLabel, 13, ui.ink, ui.medium))
        }
        sortBtn.setOnClickListener { v ->
            val pm = PopupMenu(this, v)
            sorts.forEachIndexed { i, (k, n) -> pm.menu.add(0, i, i, (if (sort == k) "✓  " else "") + n) }
            listOf(0, 30, 50).forEachIndexed { i, p ->
                pm.menu.add(1, 10 + i, 10 + i, (if (minPercent == p) "✓  " else "") + (if (p == 0) "Усі знижки" else "Від $p%"))
            }
            pm.setOnMenuItemClickListener { mi ->
                if (mi.itemId < 10) sort = sorts[mi.itemId].first else minPercent = listOf(0, 30, 50)[mi.itemId - 10]
                refilter(); true
            }
            pm.show()
        }
        line.addView(sortBtn)
        box.addView(line)
        progressBar = com.google.android.material.progressindicator.LinearProgressIndicator(this).apply {
            trackCornerRadius = ui.dp(2); trackThickness = ui.dp(4)
            setIndicatorColor(ui.accent); trackColor = ui.chip
            max = 100
        }
        box.addView(progressBar, ui.lp(l = 18, r = 18, b = 8))
        updateStatus()
        if (deals.isEmpty()) box.addView(ui.text(if (loading) "Завантажую акції…" else "Потягніть униз, щоб оновити", 14, ui.ink2)
            .apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(18), 0) })
    }

    private fun refilter() { buildFilters(); adapter.submit(filtered()) }

    // ---------- Картка товару ----------

    private fun openDeal(d: Deal) {
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply {
            background = ui.round(ui.card, 28)
            setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(28))
        }
        col.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 2) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(14) })
        val tile = FrameLayout(this).apply { background = ui.round(ui.c(R.color.img_bg), 20) }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        tile.addView(img, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH).apply { setMargins(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12)) })
        tile.addView(badge(d.percent, 18), FrameLayout.LayoutParams(ui.WRAP, ui.WRAP).apply { setMargins(ui.dp(12), ui.dp(12), 0, 0) })
        col.addView(tile, ui.lp(h = ui.dp(220)))
        Images.load(img, d.image, 500)

        val c = Chains.withData.firstOrNull { it.key == d.chain }
        val place = if (d.chain == Chains.SILPO) Chains.silpoBranches.firstOrNull { it.first == prefs.silpoBranch }?.second else null
        col.addView(ui.text(listOfNotNull(c?.name, d.unit.ifBlank { null }, d.until.ifBlank { null }, place).joinToString(" · "), 13, ui.ink3)
            .apply { setPadding(0, ui.dp(16), 0, 0) })
        col.addView(ui.text(d.title, 22, ui.ink, ui.head, 1.2f).apply { setPadding(0, ui.dp(6), 0, 0) })
        val prices = ui.hbox().apply { setPadding(0, ui.dp(14), 0, 0); gravity = Gravity.BOTTOM }
        prices.addView(ui.text(Fmt.money(d.price), 32, ui.ink, ui.head))
        prices.addView(ui.text(Fmt.money(d.oldPrice), 16, ui.ink3).apply {
            paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG; setPadding(ui.dp(10), 0, 0, ui.dp(4))
        })
        prices.addView(View(this), ui.lp(0, 1, weight = 1f))
        prices.addView(ui.text("−${Fmt.money(d.saving)}", 14, ui.ink, ui.bold).apply { setPadding(0, 0, 0, ui.dp(4)) })
        col.addView(prices)

        col.addView(ui.action("Відкрити в магазині", R.drawable.ic_external) { openUrl(d.url) }, ui.lp(t = 18))
        val row = ui.hbox()
        val fav = repo.favorites().containsKey(d.id)
        row.addView(ui.action(if (fav) "В обраному" else "В обране", if (fav) R.drawable.ic_heart_fill else R.drawable.ic_heart, false) {
            repo.toggleFav(d); dlg.dismiss(); toast(if (fav) "Прибрано з обраного" else "Додано в обране"); if (tab == 2) show(2)
        }, ui.lp(0, ui.WRAP, r = 4, weight = 1f))
        row.addView(ui.action("Поділитися", R.drawable.ic_share, false) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Notify.line(d) + "\n" + d.url), "Поділитися"))
        }, ui.lp(0, ui.WRAP, l = 4, weight = 1f))
        col.addView(row, ui.lp(t = 8))
        val word = suggestWord(d.title)
        if (word.isNotEmpty() && repo.watch().none { it.equals(word, true) }) {
            val w = ui.hbox().apply {
                background = ui.round(ui.chip, 14)
                setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15))
                addView(ui.icon(R.drawable.ic_bell, ui.ink, 20), ui.lp(ui.dp(20), ui.dp(20), r = 12))
                addView(ui.text("Стежити за «$word»", 15, ui.ink, ui.medium), ui.lp(0, ui.WRAP, weight = 1f))
                addView(ui.icon(R.drawable.ic_plus, ui.ink, 20))
                setOnClickListener { repo.addWatch(word); dlg.dismiss(); toast("Додано в мій список"); if (tab == 2) show(2) }
            }
            col.addView(w, ui.lp(t = 8))
        }
        dlg.setContentView(ScrollView(this).apply { addView(col) })
        dlg.show()
    }

    /** Перше змістовне слово назви: «Кава Lavazza…» → «кава». */
    private fun suggestWord(title: String): String =
        title.split(' ', ',').map { it.trim('«', '»', '"', '(', ')') }.firstOrNull { it.length >= 3 && it.any(Char::isLetter) }
            ?.lowercase().orEmpty()

    fun badge(p: Int, size: Number = 13) = ui.text("−$p%", size, ui.onAccent, ui.head).apply {
        background = ui.round(ui.accent, 10)
        setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5))
    }

    private fun openUrl(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) { toast("Немає браузера") }
    }

    // ---------- Розсилки: SMS і месенджери ----------

    private val promoRepo by lazy { PromoRepo(this) }
    private var promoSource: String? = null
    private var promoQuery = ""
    private var promoSearch = false
    private var promoCodes = false

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { promoRepo.importSms() }
            if (n > 0) toast("Знайдено акцій у SMS: $n")
            if (tab == 1 || tab == 4) show(tab)
        }
    }

    override fun onResume() {
        super.onResume()
        if (tab == 1 || tab == 4) show(tab)
    }

    private fun timeAgo(t: Long): String {
        val d = Date(t)
        val today = SimpleDateFormat("ddMMyy", Locale.US).format(Date()) == SimpleDateFormat("ddMMyy", Locale.US).format(d)
        return if (today) "сьогодні, " + SimpleDateFormat("HH:mm", Locale.US).format(d) else SimpleDateFormat("d.MM, HH:mm", Locale.US).format(d)
    }

    private fun sourceIcon(name: String) = when (name) {
        "SMS" -> R.drawable.ic_phone; "Telegram" -> R.drawable.ic_send
        "Viber", "WhatsApp", "Signal", "Messenger" -> R.drawable.ic_message; else -> R.drawable.ic_bell
    }

    private fun promosPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        val smsOk = PromoRepo.smsAllowed(this)
        val notifOk = PromoRepo.listenerAllowed(this)
        col.addView(header("Розсилки", ui.roundButton(if (promoSearch) R.drawable.ic_close else R.drawable.ic_search, "Пошук") {
            promoSearch = !promoSearch; if (!promoSearch) promoQuery = ""; show(1)
        }))
        if (promoSearch) col.addView(searchField("Пошук у розсилках", promoQuery, { q -> promoQuery = q }, { show(1) }), ui.lp(l = 16, r = 16, b = 8))

        if (!smsOk || !notifOk) {
            val rows = ArrayList<View>()
            if (!smsOk) rows += ui.row("SMS", "Дозволити читати акції", left = ui.tile(R.drawable.ic_phone), right = ui.value("")) {
                requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), 2)
            }
            if (!notifOk) rows += ui.row("Viber, Telegram та інші", "Дозволити доступ до сповіщень", left = ui.tile(R.drawable.ic_message), right = ui.value("")) {
                try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) { }
            }
            col.addView(ui.group(rows), ui.lp(l = 16, r = 16, b = 12))
        }

        val all = promoRepo.all()
        val sources = all.groupingBy { PromoRepo.sourceName(it.source) }.eachCount().entries.sortedByDescending { it.value }
        val chips = mutableListOf<View>(chip("Усі", promoSource == null && !promoCodes) { promoSource = null; promoCodes = false; show(1) })
        sources.forEach { (name, _) -> chips += chip(name, promoSource == name) { promoSource = if (promoSource == name) null else name; show(1) } }
        if (all.any { it.code.isNotEmpty() }) chips += chip("З кодом", promoCodes) { promoCodes = !promoCodes; show(1) }
        if (all.isNotEmpty()) col.addView(chipRow(chips), ui.lp(b = 10))

        val list = all.filter { (promoSource == null || PromoRepo.sourceName(it.source) == promoSource) &&
            (!promoCodes || it.code.isNotEmpty()) &&
            (promoQuery.isBlank() || Filter.norm(it.text + " " + it.sender).contains(Filter.norm(promoQuery.trim()))) }
        if (list.isEmpty()) {
            col.addView(ui.text(if (all.isEmpty()) (if (smsOk || notifOk) "Поки немає повідомлень зі знижками" else "Дайте доступ вище")
                else "Нічого не знайдено", 14, ui.ink2).apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(18), 0) })
        }
        list.take(300).forEach { p -> col.addView(promoCard(p), ui.lp(l = 16, r = 16, b = 10)) }
        return scroll
    }

    private fun promoCard(p: Promo): View {
        val card = ui.card(16, 16)
        val src = PromoRepo.sourceName(p.source)
        val top = ui.hbox()
        top.addView(ui.tile(sourceIcon(src)))
        val names = ui.vbox()
        names.addView(ui.text(p.sender.ifBlank { src }, 15, ui.ink, ui.bold).lines(1))
        names.addView(ui.text("$src · ${timeAgo(p.time)}", 12, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
        top.addView(names, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        if (p.percent > 0) top.addView(ui.text("−${p.percent}%", 24, ui.acct, ui.head), ui.lp(ui.WRAP, ui.WRAP, l = 8))
        card.addView(top)
        val body = ui.text(if (p.until.isNotEmpty() && !p.text.contains(p.until.removePrefix("до ").trim())) "${p.text} · ${p.until}" else p.text, 14, ui.ink, lineMult = 1.35f).lines(4)
        card.addView(body, ui.lp(t = 12))
        if (p.code.isNotEmpty()) {
            val code = ui.hbox().apply {
                background = ui.round(ui.chip, 12)
                setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
                addView(ui.text(p.code, 15, ui.acct, ui.bold).apply { letterSpacing = 0.15f }, ui.lp(0, ui.WRAP, weight = 1f))
                addView(ui.icon(R.drawable.ic_copy, ui.acct, 18))
                contentDescription = "Скопіювати код ${p.code}"
                setOnClickListener { copy(p.code) }
            }
            card.addView(code, ui.lp(t = 12))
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
        val col = ui.vbox().apply { background = ui.round(ui.card, 28); setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(28)) }
        val src = PromoRepo.sourceName(p.source)
        val top = ui.hbox()
        top.addView(ui.tile(sourceIcon(src)))
        val names = ui.vbox()
        names.addView(ui.text(p.sender.ifBlank { src }, 18, ui.ink, ui.head))
        names.addView(ui.text("$src · ${SimpleDateFormat("d.MM.yyyy, HH:mm", Locale.US).format(Date(p.time))}", 13, ui.ink3)
            .apply { setPadding(0, ui.dp(4), 0, 0) })
        top.addView(names, ui.lp(0, ui.WRAP, l = 12, weight = 1f))
        if (p.percent > 0) top.addView(ui.text("−${p.percent}%", 26, ui.acct, ui.head))
        col.addView(top)
        col.addView(ui.text(p.text, 15, ui.ink, lineMult = 1.4f).apply { setPadding(0, ui.dp(16), 0, 0); setTextIsSelectable(true) })
        if (p.code.isNotEmpty()) col.addView(ui.action("Скопіювати ${p.code}", R.drawable.ic_copy) { copy(p.code) }, ui.lp(t = 18))
        val row = ui.hbox()
        row.addView(ui.action("Поділитися", R.drawable.ic_share, false) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, p.text), "Поділитися"))
        }, ui.lp(0, ui.WRAP, r = 4, weight = 1f))
        row.addView(ui.action("Видалити", R.drawable.ic_trash, false) { promoRepo.remove(p.id); dlg.dismiss(); show(1) },
            ui.lp(0, ui.WRAP, l = 4, weight = 1f))
        col.addView(row, ui.lp(t = 8))
        dlg.setContentView(ScrollView(this).apply { addView(col) })
        dlg.show()
    }

    // ---------- Мій список ----------

    private fun watchPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Мій список"))

        val add = ui.hbox()
        var typed = ""
        fun addWord() { if (typed.trim().length >= 2) { repo.addWatch(typed); show(2) } }
        add.addView(searchField("Слово, напр. «підгузки»", "", { typed = it }, { typed = it; addWord() }), ui.lp(0, ui.WRAP, weight = 1f))
        add.addView(FrameLayout(this).apply {
            background = ui.round(ui.accent, 14)
            contentDescription = "Додати"
            addView(ui.icon(R.drawable.ic_plus, ui.onAccent, 22), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
            setOnClickListener { addWord() }
        }, ui.lp(ui.dp(48), ui.dp(48), l = 8))
        col.addView(add, ui.lp(l = 16, r = 16))

        val words = repo.watch()
        val m = Filter.watchMatches(deals, words)
        if (words.isEmpty()) {
            col.addView(ui.text("Додайте товари, які купуєте часто — я сповіщу про знижку", 14, ui.ink2)
                .apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(18), 0) })
        } else {
            col.addView(flow(words.map { w ->
                val n = m[w].orEmpty().size
                ui.hbox().apply {
                    background = ui.round(ui.card, 10)
                    setPadding(ui.dp(14), 0, ui.dp(4), 0)
                    minimumHeight = ui.dp(40)
                    addView(ui.text(w, 14, ui.ink, ui.medium))
                    addView(ui.text("$n", 12, if (n == 0) ui.ink3 else ui.acct, ui.bold), ui.lp(ui.WRAP, ui.WRAP, l = 8))
                    addView(FrameLayout(context).apply {
                        contentDescription = "Прибрати $w"
                        addView(ui.icon(R.drawable.ic_close, ui.ink3, 16), FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
                        setOnClickListener { repo.removeWatch(w); show(2) }
                    }, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
                    setOnClickListener { query = w; chain = null; cat = null; minPercent = 0; show(0) }
                }
            }), ui.lp(t = 12))
            val matches = words.flatMap { m[it].orEmpty() }.distinctBy { it.id }.sortedByDescending { it.percent }
            col.addView(ui.section("Збіги", "${matches.size}"))
            if (matches.isEmpty()) col.addView(ui.text("Зараз без знижок", 14, ui.ink3).apply { setPadding(ui.dp(18), 0, ui.dp(18), 0) })
            else col.addView(grid(matches.take(40)))
        }

        val favs = repo.favorites().values.toList()
        if (favs.isNotEmpty()) {
            col.addView(ui.section("Обране", "${favs.size}"))
            val current = deals.associateBy { it.id }
            val shown = favs.map { current[it.id] ?: it }
            col.addView(grid(shown, favs.filter { it.id !in current }.map { it.id }.toSet()))
        }
        return scroll
    }

    // ---------- Магазини ----------

    private fun storesPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Магазини"))
        val mine = repo.myChannels()
        col.addView(ui.section("Канали магазинів", "${Channels.official.size + mine.size}"))
        fun kindIcon(k: String) = if (k.contains("Viber")) R.drawable.ic_message else R.drawable.ic_send
        val chRows = ArrayList<View>()
        Channels.official.forEach { c ->
            chRows += ui.row(c.store, c.kind, left = ui.tile(kindIcon(c.kind)), right = ui.pill("Підписатися") { openUrl(c.url) }) { openUrl(c.url) }
        }
        mine.forEach { c ->
            chRows += ui.row(c.store, c.kind, left = ui.tile(kindIcon(c.kind)), right = ui.pill("Відкрити") { openUrl(c.url) }) { openUrl(c.url) }.apply {
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("Видалити «${c.store}»?")
                        .setPositiveButton("Видалити") { _, _ -> repo.removeChannel(c); show(3) }
                        .setNegativeButton("Скасувати", null).show()
                    true
                }
            }
        }
        chRows += ui.row("Додати канал", null, left = ui.tile(R.drawable.ic_plus)) { addChannelDialog() }
        col.addView(ui.group(chRows), ui.lp(l = 16, r = 16))

        val counts = deals.groupingBy { it.chain }.eachCount()
        col.addView(ui.section("В програмі", "${deals.size} ${Fmt.plural(deals.size, "знижка", "знижки", "знижок")}"))
        col.addView(ui.group(Chains.withData.map { c ->
            val n = counts[c.key] ?: 0
            ui.row(c.name, c.addresses.firstOrNull() ?: c.kind, left = ui.mono(c.name),
                right = ui.value(if (prefs.enabled(c.key)) "$n" else "вимк.")) {
                chain = c.key; cat = null; query = ""; minPercent = 0; show(0)
            }
        }), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Інші розпродажі"))
        col.addView(flow(Chains.links.map { c ->
            ui.hbox().apply {
                background = ui.round(ui.card, 10)
                setPadding(ui.dp(14), ui.dp(10), ui.dp(12), ui.dp(10))
                addView(ui.text(c.name, 14, ui.ink, ui.medium))
                addView(ui.icon(R.drawable.ic_external, ui.ink3, 14), ui.lp(ui.dp(14), ui.dp(14), l = 6))
                setOnClickListener { openUrl(c.site) }
            }
        }))
        return scroll
    }

    private fun addChannelDialog() {
        val box = ui.vbox().apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0) }
        fun field(h: String) = EditText(this).apply {
            hint = h; isSingleLine = true; typeface = ui.regular; textSize = 15f
            setTextColor(ui.ink); setHintTextColor(ui.ink3)
        }
        val name = field("Магазин, напр. EVA")
        val link = field("t.me/… або invite.viber.com/…").apply { inputType = InputType.TYPE_TEXT_VARIATION_URI }
        box.addView(name); box.addView(link)
        AlertDialog.Builder(this).setTitle("Новий канал").setView(box)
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
        col.addView(header("Налаштування", ui.roundButton(R.drawable.ic_close, "Закрити") { show(0) }))

        val hours = listOf(3, 6, 12, 24)
        col.addView(ui.section("Перевірка"))
        col.addView(ui.group(listOf(
            ui.row("Автоперевірка", "Кожні ${prefs.hours} год", left = ui.tile(R.drawable.ic_refresh),
                right = ui.switch(prefs.auto) { prefs.auto = it; CheckWorker.schedule(this) }),
            ui.row("Лише Wi‑Fi", null, left = ui.tile(R.drawable.ic_clock),
                right = ui.switch(prefs.wifiOnly) { prefs.wifiOnly = it; CheckWorker.schedule(this) }),
            ui.field(null, ui.seg(hours.map { "$it год" }, hours.indexOf(prefs.hours).coerceAtLeast(0)) {
                prefs.hours = hours[it]; CheckWorker.schedule(this); show(4)
            }),
        )), ui.lp(l = 16, r = 16))

        val ps = listOf(30, 40, 50, 70)
        col.addView(ui.section("Сповіщення"))
        col.addView(ui.group(listOf(
            ui.row("Збіги зі списком", null, left = ui.tile(R.drawable.ic_bell), right = ui.switch(prefs.notifyWatch) { prefs.notifyWatch = it }),
            ui.row("Великі знижки", "Від ${prefs.bigPercent}%", left = ui.tile(R.drawable.ic_tag), right = ui.switch(prefs.notifyBig) { prefs.notifyBig = it }),
            ui.field(null, ui.seg(ps.map { "$it%" }, ps.indexOf(prefs.bigPercent).coerceAtLeast(0)) { prefs.bigPercent = ps[it]; show(4) }),
        )), ui.lp(l = 16, r = 16))

        val smsOk = PromoRepo.smsAllowed(this)
        val notifOk = PromoRepo.listenerAllowed(this)
        col.addView(ui.section("Розсилки"))
        col.addView(ui.group(listOf(
            ui.row("SMS", if (smsOk) "Дозволено" else "Немає доступу", left = ui.tile(R.drawable.ic_phone),
                right = if (smsOk) null else ui.value("")) {
                if (!smsOk) requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS), 2)
            },
            ui.row("Viber, Telegram та інші", if (notifOk) "Доступ до сповіщень" else "Немає доступу", left = ui.tile(R.drawable.ic_message),
                right = ui.value("")) {
                try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) { }
            },
            ui.row("Усі застосунки", "Також застосунки магазинів і банків", left = ui.tile(R.drawable.ic_store),
                right = ui.switch(prefs.readAllApps) { prefs.readAllApps = it }),
        )), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Магазини"))
        col.addView(ui.group(Chains.withData.map { c ->
            ui.row(c.name, null, left = ui.mono(c.name), right = ui.switch(prefs.enabled(c.key)) { prefs.setEnabled(c.key, it) })
        }), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Інше"))
        val branch = Chains.silpoBranches.firstOrNull { it.first == prefs.silpoBranch }?.second ?: ""
        col.addView(ui.group(listOf(
            ui.row("Відділення Сільпо", branch, left = ui.tile(R.drawable.ic_pin), right = ui.value("")) { pickBranch() },
            ui.field("Глибина", ui.seg(listOf("Швидко", "Звичайно", "Повно"), prefs.depth) { prefs.depth = it; show(4) }),
            ui.field("Тема", ui.seg(listOf("Системна", "Світла", "Темна"), prefs.theme) {
                prefs.theme = it
                AppCompatDelegate.setDefaultNightMode(when (it) {
                    1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                })
            }),
            ui.field("Колір", swatches()),
        )), ui.lp(l = 16, r = 16))

        val foot = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, ui.dp(28), 0, ui.dp(8)) }
        foot.addView(ui.text("Автор: Федір Кавінський", 12.5, ui.ink3).apply { gravity = Gravity.CENTER })
        foot.addView(TextView(this).apply {
            val s = android.text.SpannableString("Створено з Claude")
            s.setSpan(android.text.style.ForegroundColorSpan(ui.c(R.color.claude)), 11, 17, 0)
            s.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 11, 17, 0)
            text = s; textSize = 12.5f; setTextColor(ui.ink3); typeface = ui.regular; gravity = Gravity.CENTER
            setPadding(0, ui.dp(4), 0, 0)
        })
        foot.addView(ui.text("Шрифт e-Ukraine © Мінцифри, CC BY 4.0", 12.5, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) })
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { null }
        if (ver != null) foot.addView(ui.text("Версія $ver", 12.5, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) })
        col.addView(foot, ui.lp())
        return scroll
    }

    private fun swatches(): View {
        val row = ui.hbox()
        Palette.keys.forEach { (k, name) ->
            val sel = k == prefs.accent
            val p = Palette.get(k, ui.night)
            val item = ui.vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = name
                val dot = View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(p.fill)
                        setStroke(ui.dp(if (sel) 3 else 1), if (sel) ui.ink else ui.line)
                    }
                }
                addView(dot, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
                addView(ui.text(name, 12, if (sel) ui.ink else ui.ink3, if (sel) ui.bold else ui.medium).apply { setPadding(0, ui.dp(6), 0, 0) })
                setOnClickListener { if (!sel) { prefs.accent = k; recreate() } }
            }
            row.addView(item, ui.lp(ui.dp(64), ui.WRAP, r = 16))
        }
        return row
    }

    private fun pickBranch() {
        val list = Chains.silpoBranches
        val cur = list.indexOfFirst { it.first == prefs.silpoBranch }
        AlertDialog.Builder(this).setTitle("Відділення Сільпо")
            .setSingleChoiceItems(list.map { it.second }.toTypedArray(), cur) { d, i ->
                d.dismiss()
                if (list[i].first != prefs.silpoBranch) { prefs.silpoBranch = list[i].first; show(4); refresh() }
            }.show()
    }
}

/** Картка товару для сітки: фото на білому квадраті, знижка, ціна, назва. */
class DealCard(private val ui: Ui, private val repo: Repo, private val onClick: (Deal) -> Unit) {
    val root: LinearLayout = ui.vbox()
    private val img = ImageView(ui.ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val badge = ui.text("", 15, ui.onAccent, ui.head).apply {
        background = ui.round(ui.accent, 10); setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5))
    }
    private val heart = ImageView(ui.ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
        contentDescription = "В обране"
    }
    private val price = ui.text("", 20, ui.ink, ui.head)
    private val old = ui.text("", 12, ui.ink3).apply { paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }
    private val title = ui.text("", 13, ui.ink, lineMult = 1.3f).apply { maxLines = 2; minLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val meta = ui.text("", 12, ui.ink3).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    /** Заглушка, поки фото вантажиться або коли магазин його не віддає. */
    private val noPhoto = ui.text("", 14, ui.onImg, ui.head, lineMult = 1.25f).apply {
        gravity = Gravity.CENTER; maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END
    }

    init {
        val tile = SquareFrame(ui.ctx).apply { background = ui.round(ui.c(R.color.img_bg), 18) }
        tile.addView(noPhoto, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH).apply { val m = ui.dp(14); setMargins(m, ui.dp(44), m, m) })
        tile.addView(img, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH).apply { val m = ui.dp(22); setMargins(m, m, m, m) })
        tile.addView(badge, FrameLayout.LayoutParams(ui.WRAP, ui.WRAP).apply { setMargins(ui.dp(8), ui.dp(8), 0, 0) })
        tile.addView(heart, FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.END or Gravity.TOP).apply { setMargins(0, ui.dp(2), ui.dp(2), 0) })
        root.addView(tile, ui.lp())
        val pr = ui.hbox().apply { gravity = Gravity.BOTTOM; setPadding(ui.dp(2), ui.dp(10), ui.dp(2), 0) }
        pr.addView(price)
        pr.addView(old, ui.lp(ui.WRAP, ui.WRAP, l = 6, b = 2))
        root.addView(pr)
        root.addView(title, ui.lp(l = 2, r = 2, t = 6))
        root.addView(meta, ui.lp(l = 2, r = 2, t = 4))
    }

    fun bind(d: Deal, ended: Boolean = false) {
        badge.text = "−${d.percent}%"
        price.text = Fmt.money(d.price)
        old.text = Fmt.money(d.oldPrice)
        title.text = d.title
        meta.text = if (ended) "${Chains.name(d.chain)} · закінчилась"
            else listOf(Chains.name(d.chain), d.until).filter { it.isNotBlank() }.joinToString(" · ")
        root.alpha = if (ended) 0.55f else 1f
        noPhoto.text = d.title
        noPhoto.visibility = View.GONE
        Images.load(img, d.image, 300) { ok -> noPhoto.visibility = if (ok) View.GONE else View.VISIBLE }
        fun paintHeart() {
            val fav = repo.favorites().containsKey(d.id)
            heart.setImageResource(if (fav) R.drawable.ic_heart_fill else R.drawable.ic_heart)
            heart.imageTintList = android.content.res.ColorStateList.valueOf(if (fav) android.graphics.Color.parseColor("#101413") else ui.onImg)
        }
        paintHeart()
        heart.setOnClickListener { repo.toggleFav(d); paintHeart() }
        root.setOnClickListener { onClick(d) }
    }
}

/** Сітка акцій із шапкою фільтрів. */
class DealGridAdapter(private val ui: Ui, private val headerView: View, private val repo: Repo, private val onClick: (Deal) -> Unit) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var items: List<Deal> = emptyList()

    fun submit(list: List<Deal>) { items = list; notifyDataSetChanged() }

    override fun getItemCount() = items.size + 1
    override fun getItemViewType(position: Int) = if (position == 0) 0 else 1

    class Holder(val card: DealCard) : RecyclerView.ViewHolder(card.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            (headerView.parent as? ViewGroup)?.removeView(headerView)
            headerView.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return object : RecyclerView.ViewHolder(headerView) {}
        }
        val card = DealCard(ui, repo, onClick)
        card.root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return Holder(card)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder !is Holder) return
        val left = (position - 1) % 2 == 0
        (holder.itemView.layoutParams as RecyclerView.LayoutParams).setMargins(
            ui.dp(if (left) 16 else 6), ui.dp(6), ui.dp(if (left) 6 else 16), ui.dp(12))
        holder.card.bind(items[position - 1])
    }
}
