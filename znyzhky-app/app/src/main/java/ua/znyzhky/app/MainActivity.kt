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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import com.google.android.material.snackbar.Snackbar
import androidx.recyclerview.widget.RecyclerView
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
    private var progressFound = 0
    private lateinit var frame: FrameLayout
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
        frame = FrameLayout(this)
        frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            page.setPadding(0, b.top, 0, 0)
            v.setPadding(b.left, 0, b.right, b.bottom)
            ins
        }

        deals = repo.deals().filter { prefs.shown(it.chain) }; hidden = repo.hidden()
        handleIntent(intent)
        show(tab)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        CheckWorker.schedule(this)
        val missing = Chains.withData.any { c -> prefs.enabled(c.key) && prefs.shown(c.key) && deals.none { it.chain == c.key } }
        if (deals.isEmpty() || missing || System.currentTimeMillis() - prefs.lastUpdate > 3 * 3600_000L) refresh()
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
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true) {
            val t = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            i.action = null  // щоб не додати вдруге після повороту екрана
            if (t.isNotBlank()) { tab = 5; page.post { importList(t) } }
        }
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
            Triple(R.drawable.ic_tag, "Акції", 0), Triple(R.drawable.ic_cart, "Кошик", 5), Triple(R.drawable.ic_message, "Розсилки", 1),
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
        page.addView(when (t) { 1 -> promosPage(); 2 -> watchPage(); 3 -> storesPage(); 4 -> settingsPage(); 5 -> basketPage(); else -> dealsPage() })
    }

    // ---------- Оновлення ----------

    private fun refresh() {
        if (loading) return
        loading = true; progressText = "Оновлення…"; progressDone = 0; progressTotal = 0; progressFound = 0
        if (tab == 0) updateStatus()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    repo.refresh(prefs) { done, total, pending, found ->
                        runOnUiThread {
                            progressDone = done; progressTotal = total; progressFound = found
                            progressText = if (pending.isEmpty()) "Зберігаю…" else "Оновлення $done з $total · ${pending.joinToString(", ")}"
                            if (tab == 0) updateStatus()
                        }
                    }
                } catch (e: Exception) { null }
            }
            loading = false
            deals = repo.deals().filter { prefs.shown(it.chain) }
            withContext(Dispatchers.IO) { Images.trim() }
            if (r != null) Notify.fresh(this@MainActivity, prefs, repo, r.fresh.filter { it.id !in hidden })
            if (r == null || r.errors.isNotEmpty()) toast(if (r == null) "Немає з'єднання" else "Не вдалося оновити: ${r.errors.joinToString(", ")}")
            if (tab in 0..3) show(tab)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private var statusView: TextView? = null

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

    private fun header(title: String, vararg actions: View): View = header(ui.text(title, 30, ui.ink, ui.head), *actions)

    private fun header(title: View, vararg actions: View): View {
        val h = ui.hbox().apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(16), ui.dp(14)); gravity = Gravity.CENTER_VERTICAL }
        h.addView(title, ui.lp(0, ui.WRAP, weight = 1f))
        actions.forEachIndexed { i, a -> h.addView(a, ui.lp(ui.dp(44), ui.dp(44), l = if (i > 0) 8 else 0)) }
        return h
    }

    /** Варіант шапки головної: 0 — лише напис, 1 — значок і напис. */
    private var brandStyle = 0

    /** Напис «шопознижка» (склад «по» сірий) з підписом — замість заголовка «Акції». */
    private fun brand(): View {
        val row = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        if (brandStyle == 1) row.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_fg); scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.round(ui.c(R.color.launcher_bg), 12); clipToOutline = true
        }, ui.lp(ui.dp(44), ui.dp(44), r = 10))
        val col = ui.vbox()
        val word = TextView(this).apply {
            val w = android.text.SpannableString("шопознижка")
            w.setSpan(android.text.style.ForegroundColorSpan(ui.ink3), 2, 4, 0)
            text = w; textSize = if (brandStyle == 1) 25f else 28f; setTextColor(ui.ink); typeface = ui.head
            letterSpacing = -0.02f; includeFontPadding = false; maxLines = 1
        }
        val tagText = "— шо по знижках в Івано-Франківську?"
        val tag = ui.text(tagText, 12, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0); maxLines = 1 }
        // підпис — рівно на ширину напису: підбираємо розмір шрифту
        val ww = word.paint.measureText("шопознижка")
        val tw = tag.paint.measureText(tagText)
        if (tw > 0) tag.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, tag.textSize * ww / tw)
        // уточнення за фактичною шириною рядків після розкладки
        tag.post {
            val a = word.layout?.getLineWidth(0) ?: return@post
            val b = tag.layout?.getLineWidth(0) ?: return@post
            if (b > 0 && kotlin.math.abs(a - b) > 1f) tag.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, tag.textSize * a / b)
        }
        col.addView(word, ui.lp(ui.WRAP, ui.WRAP))
        col.addView(tag, ui.lp(ui.WRAP, ui.WRAP))
        row.addView(col)
        return row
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
        col.addView(header(brand(),
            ui.roundButton(R.drawable.ic_refresh, "Оновити") { refresh() },
            ui.roundButton(R.drawable.ic_settings, "Налаштування") { show(4) }))
        val sRow = ui.hbox()
        sRow.addView(searchField("Пошук товару", query, { q -> query = q; refilter() }), ui.lp(0, ui.WRAP, weight = 1f))
        val fb = FrameLayout(this).apply {
            background = ui.round(ui.card, 14)
            contentDescription = "Фільтри"
            addView(ui.icon(R.drawable.ic_sliders, ui.ink, 21), FrameLayout.LayoutParams(ui.dp(21), ui.dp(21), Gravity.CENTER))
            setOnClickListener { openFilters() }
        }
        filterBadge = ui.text("", 11, ui.onAccent, ui.bold).apply {
            gravity = Gravity.CENTER; background = ui.round(ui.accent, 9); minWidth = ui.dp(18)
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
        }
        fb.addView(filterBadge, FrameLayout.LayoutParams(ui.WRAP, ui.dp(18), Gravity.TOP or Gravity.END).apply { setMargins(0, ui.dp(5), ui.dp(5), 0) })
        sRow.addView(fb, ui.lp(ui.dp(50), ui.dp(50), l = 8))
        col.addView(sRow, ui.lp(l = 16, r = 16, b = 8))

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
        hidden = repo.hidden()
        adapter.submit(filtered())
        ItemTouchHelper(SwipeDeals(ui, adapter) { d, left -> onSwipe(d, left) }).attachToRecyclerView(list)

        col.addView(list, ui.lp(h = 0, weight = 1f))
        col.setBackgroundColor(ui.bg)
        return PullLayout(ui, col, { list.canScrollVertically(-1) }, { loading }) { refresh() }
    }

    private var hidden: Set<String> = emptySet()
    private var favIds: Set<String> = emptySet()
    /** На головній — без прихованих і без тих, що вже в обраному. */
    private fun filtered(): List<Deal> {
        favIds = repo.favorites().keys
        return Filter.apply(deals.filter { it.id !in hidden && it.id !in favIds }, query, chain, cat, minPercent, sort)
    }

    private val sorts = listOf(Filter.SORT_PERCENT to "За відсотком", Filter.SORT_SAVING to "За економією", Filter.SORT_PRICE to "Найдешевші")

    private var filterBadge: TextView? = null
    private val pcts = listOf(0, 30, 50, 70)

    private fun activeCount() = listOf(chain != null, cat != null, minPercent > 0).count { it }

    private fun buildFilters() {
        val box = filterBox ?: return
        box.removeAllViews()
        val n = activeCount()
        filterBadge?.apply { text = "$n"; visibility = if (n > 0) View.VISIBLE else View.GONE }
        if (n > 0) {
            val chips = ArrayList<View>()
            fun active(s: String, off: () -> Unit) = ui.hbox().apply {
                background = ui.round(ui.accent, 10)
                setPadding(ui.dp(14), ui.dp(8), ui.dp(10), ui.dp(8))
                addView(ui.text(s, 14, ui.onAccent, ui.medium))
                addView(ui.icon(R.drawable.ic_close, ui.onAccent, 14), ui.lp(ui.dp(14), ui.dp(14), l = 8))
                setOnClickListener { off(); refilter() }
            }
            chain?.let { k -> chips += active(Chains.name(k)) { chain = null } }
            cat?.let { k -> chips += active(Cats.all.firstOrNull { it.first == k }?.second ?: k) { cat = null } }
            if (minPercent > 0) chips += active("від $minPercent%") { minPercent = 0 }
            chips += ui.text("Скинути", 14, ui.ink3, ui.medium).apply {
                paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8))
                setOnClickListener { chain = null; cat = null; minPercent = 0; refilter() }
            }
            box.addView(flow(chips), ui.lp(t = 2, b = 2))
        }

        val line = ui.hbox().apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(10), ui.dp(6)) }
        val status = ui.text(statusLine(), 13, ui.ink3).lines(1)
        statusView = status
        line.addView(status, ui.lp(0, ui.WRAP, weight = 1f))
        val sortBtn = ui.hbox().apply {
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
            addView(ui.icon(R.drawable.ic_sort, ui.ink, 16), ui.lp(ui.dp(16), ui.dp(16), r = 6))
            addView(ui.text(sorts.firstOrNull { it.first == sort }?.second ?: "", 13, ui.ink, ui.medium))
        }
        sortBtn.setOnClickListener { v ->
            val box2 = ui.vbox().apply {
                background = ui.round(ui.card, 16); elevation = ui.dp(8).toFloat()
                setPadding(0, ui.dp(6), 0, ui.dp(6))
            }
            val pw = android.widget.PopupWindow(box2, ui.dp(230), ui.WRAP, true).apply {
                elevation = ui.dp(8).toFloat(); setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            }
            sorts.forEach { (k, n2) ->
                val sel = sort == k
                val r = ui.hbox().apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13))
                    addView(ui.text(n2, 15, ui.ink, if (sel) ui.bold else ui.medium), ui.lp(0, ui.WRAP, weight = 1f))
                    if (sel) addView(ui.icon(R.drawable.ic_check, ui.ink, 18), ui.lp(ui.dp(18), ui.dp(18)))
                    setOnClickListener { pw.dismiss(); if (!sel) { sort = k; refilter() } }
                }
                box2.addView(r)
            }
            pw.showAsDropDown(v, v.width - ui.dp(230), ui.dp(4))
        }
        line.addView(sortBtn)
        box.addView(line)
        progressBar = com.google.android.material.progressindicator.LinearProgressIndicator(this).apply {
            trackCornerRadius = ui.dp(2); trackThickness = ui.dp(4)
            trackStopIndicatorSize = 0; indicatorTrackGapSize = 0
            setIndicatorColor(ui.accent); trackColor = ui.chip
            max = 100
        }
        box.addView(progressBar, ui.lp(l = 18, r = 18, b = 8))
        updateStatus()
        if (deals.isEmpty()) box.addView(ui.text(if (loading) "Завантажую акції…" else "Потягніть униз, щоб оновити", 14, ui.ink2)
            .apply { setPadding(ui.dp(18), ui.dp(16), ui.dp(18), 0) })
    }

    /** Вікно фільтрів: меню з рядків, кожен відкриває свій список. */
    private fun openFilters() {
        var dChain = chain; var dCat = cat; var dMin = minPercent; var dSort = sort
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply {
            background = ui.round(ui.bg, 28)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(20))
        }
        val content = ui.vbox()
        fun count(c: String? = dChain, k: String? = dCat, m: Int = dMin) = Filter.apply(deals, query, c, k, m, dSort).size
        lateinit var main: () -> Unit
        fun titleRow(t: String, back: Boolean, right: View?): View = ui.hbox().apply {
            setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(12))
            if (back) addView(ui.icon(R.drawable.ic_right, ui.ink, 22).apply { rotation = 180f; setOnClickListener { main() } }, ui.lp(ui.dp(22), ui.dp(22), r = 8))
            addView(ui.text(t, 22, ui.ink, ui.head).apply { if (back) setOnClickListener { main() } }, ui.lp(0, ui.WRAP, weight = 1f))
            if (right != null) addView(right)
        }
        fun button(s: String, onClick: () -> Unit) = ui.button(s) { onClick() }
        fun radio(on: Boolean): View = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setStroke(ui.dp(2), if (on) ui.accent else ui.c(R.color.box))
            }
            if (on) addView(View(this@MainActivity).apply { background = ui.round(ui.accent, 5) }, FrameLayout.LayoutParams(ui.dp(10), ui.dp(10), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(ui.dp(22), ui.dp(22))
        }
        fun pick(title: String, items: List<Triple<String?, String, Int?>>, selected: String?, onPick: (String?) -> Unit) {
            content.removeAllViews()
            content.addView(titleRow(title, true, null))
            val rows = items.map { (k, n, c) ->
                ui.row(n, null, left = radio(k == selected), right = if (c != null) ui.text(Fmt.int(c), 14, ui.ink3) else null) { onPick(k); main() }
            }
            val sc = ScrollView(this).apply { addView(ui.group(rows)) }
            content.addView(sc, ui.lp(h = minOf(ui.dp(58) * rows.size + ui.dp(8), (resources.displayMetrics.heightPixels * 0.6).toInt())))
            content.addView(button("Готово") { main() }, ui.lp(t = 16))
        }
        main = {
            content.removeAllViews()
            val reset = ui.text("Скинути", 15, ui.ink3).apply {
                paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                setOnClickListener { dChain = null; dCat = null; dMin = 0; dSort = Filter.SORT_PERCENT; main() }
            }
            content.addView(titleRow("Фільтри", false, reset))
            val chainName = dChain?.let { Chains.name(it) } ?: "Усі"
            val catName = dCat?.let { k -> Cats.all.firstOrNull { it.first == k }?.second } ?: "Усе"
            content.addView(ui.group(listOf(
                ui.row("Магазин", null, right = ui.value(chainName)) {
                    val counts = deals.filter { dCat == null || it.category == dCat }.groupingBy { it.chain }.eachCount()
                    pick("Магазин", listOf(Triple<String?, String, Int?>(null, "Усі", counts.values.sum())) +
                        Chains.withData.filter { prefs.enabled(it.key) && prefs.shown(it.key) }.map { Triple(it.key, it.name, counts[it.key] ?: 0) }, dChain) { dChain = it }
                },
                ui.row("Категорія", null, right = ui.value(catName)) {
                    val counts = deals.filter { dChain == null || it.chain == dChain }.groupingBy { it.category }.eachCount()
                    pick("Категорія", listOf(Triple<String?, String, Int?>(null, "Усе", counts.values.sum())) +
                        Cats.all.filter { (counts[it.first] ?: 0) > 0 }.map { Triple(it.first, it.second, counts[it.first]) }, dCat) { dCat = it }
                },
                ui.row("Сортування", null, right = ui.value(sorts.first { it.first == dSort }.second)) {
                    pick("Сортування", sorts.map { Triple<String?, String, Int?>(it.first.toString(), it.second, null) }, dSort.toString()) { dSort = it?.toInt() ?: Filter.SORT_PERCENT }
                },
            )))
            content.addView(ui.text("ЗНИЖКА", 12, ui.ink3, ui.bold).apply { letterSpacing = 0.12f; setPadding(ui.dp(4), ui.dp(18), 0, ui.dp(8)) })
            content.addView(ui.seg(pcts.map { if (it == 0) "Будь-яка" else "від $it%" }, pcts.indexOf(dMin).coerceAtLeast(0)) { dMin = pcts[it]; main() })
            val n = count()
            content.addView(button(if (n == 0) "Нічого не знайдено" else "Показати ${Fmt.int(n)} ${Fmt.plural(n, "знижку", "знижки", "знижок")}") {
                chain = dChain; cat = dCat; minPercent = dMin; sort = dSort; dlg.dismiss(); refilter()
            }, ui.lp(t = 18))
        }
        col.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 2) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(12) })
        col.addView(content)
        main()
        dlg.setContentView(col)
        dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
        dlg.show()
    }

    private fun refilter() { buildFilters(); adapter.submit(filtered()) }

    /** Змах картки: уліво — сховати назавжди, управо — в обране. */
    private fun onSwipe(d: Deal, left: Boolean) {
        if (left) {
            repo.hide(d.id); hidden = repo.hidden(); refilter()
            Snackbar.make(frame, "Товар приховано", Snackbar.LENGTH_LONG)
                .setAction("Скасувати") { repo.unhide(d.id); hidden = repo.hidden(); refilter() }
                .setBackgroundTint(ui.accent).setTextColor(ui.onAccent).setActionTextColor(ui.onAccent).show()
        } else {
            repo.addFav(d); refilter()
            Snackbar.make(frame, "Додано в обране", Snackbar.LENGTH_LONG)
                .setAction("Скасувати") { repo.toggleFav(d); refilter() }
                .setBackgroundTint(ui.accent).setTextColor(ui.onAccent).setActionTextColor(ui.onAccent).show()
        }
    }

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

        col.addView(stockLine(d.chain), ui.lp(t = 14))
        col.addView(ui.action("Відкрити в магазині", R.drawable.ic_external) { openUrl(d.url) }, ui.lp(t = 14))
        if (d.chain in setOf(Chains.METRO, Chains.TAVRIA, Chains.WINETIME))
            col.addView(ui.text("На сайті оберіть магазин «Івано-Франківськ», інакше він покаже ціни й знижки Києва", 12.5, ui.ink3)
                .apply { gravity = Gravity.CENTER; setPadding(ui.dp(8), ui.dp(8), ui.dp(8), 0) })
        val row = ui.hbox()
        val fav = repo.favorites().containsKey(d.id)
        row.addView(ui.action(if (fav) "В обраному" else "В обране", if (fav) R.drawable.ic_heart_fill else R.drawable.ic_heart, false) {
            repo.toggleFav(d); dlg.dismiss(); toast(if (fav) "Прибрано з обраного" else "Додано в обране"); if (tab == 2) show(2) else if (tab == 0) refilter()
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
        val m = Filter.watchMatches(deals.filter { it.id !in hidden }, words)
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

    // ---------- Кошик: де купити дешевше ----------

    private val basket by lazy { BasketRepo(this) }
    private val basketBusy = mutableSetOf<String>()
    private var basketCol: LinearLayout? = null

    /** Шукає ціни для пунктів у фоні й оновлює список без перебудови сторінки. */
    private fun basketSearch(items: List<BasketItem>) {
        val todo = items.filter { it.id !in basketBusy }
        if (todo.isEmpty()) return
        basketBusy += todo.map { it.id }
        fillBasket()
        val snapshot = deals
        lifecycleScope.launch {
            var failed = 0
            withContext(Dispatchers.IO) {
                // по 4 пункти одночасно, щоб не засипати магазини запитами
                for (chunk in todo.chunked(4)) for ((item, f) in chunk.map { it to Sources.pool.submit<List<Offer>> { Basket.search(it.query, prefs, snapshot) } }) {
                    val r = try { Sources.await(f) } catch (e: Exception) { null }
                    if (r == null) failed++ else basket.update(item.id) { it.copy(offers = r, checked = System.currentTimeMillis()) }
                    withContext(Dispatchers.Main) { basketBusy -= item.id; fillBasket() }
                }
            }
            if (failed > 0) toast("Немає з'єднання — ціни не оновились")
        }
    }

    /** Додає пункти зі списку (з нотаток, месенджера чи «Поділитися»). */
    private fun importList(text: String): Boolean {
        val parsed = Basket.parse(text)
        if (parsed.isEmpty()) { toast("Не знайшов товарів у тексті"); return false }
        val fresh = basket.addParsed(parsed)
        if (fresh.isEmpty()) toast("Усе це вже є в кошику")
        else {
            if (fresh.size > 1) toast("Додано ${fresh.size} ${Fmt.plural(fresh.size, "товар", "товари", "товарів")} — шукаю ціни")
            basketSearch(fresh)
        }
        return true
    }

    private fun basketPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Кошик", ui.roundButton(R.drawable.ic_refresh, "Оновити ціни") { basketSearch(basket.all()) }))

        val add = ui.hbox().apply { gravity = Gravity.TOP }
        val box = ui.hbox().apply { background = ui.round(ui.card, 14); setPadding(ui.dp(14), 0, ui.dp(8), 0) }
        box.addView(ui.icon(R.drawable.ic_plus, ui.ink3, 20))
        val et = EditText(this).apply {
            hint = "Оливки, сир, молоко…"
            setHintTextColor(ui.ink3); setTextColor(ui.ink); textSize = 15f; typeface = ui.regular; background = null
            // кнопка «Готово» на клавіатурі, але вставлений список зберігає переноси рядків
            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setHorizontallyScrolling(false); maxLines = 5
            setPadding(ui.dp(10), ui.dp(14), ui.dp(4), ui.dp(14))
        }
        fun addItems() {
            if (importList(et.text.toString())) et.setText("")
        }
        et.setOnEditorActionListener { _, _, _ -> addItems(); true }
        box.addView(et, ui.lp(0, ui.WRAP, weight = 1f))
        add.addView(box, ui.lp(0, ui.WRAP, weight = 1f))
        add.addView(FrameLayout(this).apply {
            background = ui.round(ui.accent, 14)
            contentDescription = "Додати"
            addView(ui.icon(R.drawable.ic_plus, ui.onAccent, 22), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
            setOnClickListener { addItems() }
        }, ui.lp(ui.dp(50), ui.dp(50), l = 8))
        col.addView(add, ui.lp(l = 16, r = 16))
        col.addView(ui.hbox().apply {
            background = ui.round(ui.chip, 12)
            setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11))
            addView(ui.icon(R.drawable.ic_copy, ui.ink, 18), ui.lp(ui.dp(18), ui.dp(18), r = 10))
            addView(ui.text("Вставити список із буфера", 14, ui.ink, ui.medium), ui.lp(0, ui.WRAP, weight = 1f))
            setOnClickListener {
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                val t = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
                if (t.isBlank()) toast("Буфер порожній — скопіюйте список у нотатках") else importList(t)
            }
        }, ui.lp(l = 16, r = 16, t = 8))

        val list = ui.vbox()
        col.addView(list)
        basketCol = list
        fillBasket()
        val stale = basket.all().filter { !it.done && System.currentTimeMillis() - it.checked > 6 * 3600_000L }
        if (stale.isNotEmpty()) basketSearch(stale)
        return scroll
    }

    private fun perText(o: Offer): String? =
        if (o.perUnit <= 0 || o.per.isEmpty() || (o.per == "шт" && o.size.startsWith("1 ")) || o.size == "кг") null
        else "${if (o.perUnit >= 10) "${Math.round(o.perUnit)} ₴" else Fmt.money(o.perUnit)}/${o.per}"

    private fun offerMeta(o: Offer) = listOfNotNull(Chains.name(o.chain), o.size.ifBlank { null }?.let { if (it == "кг") "за кг" else it }, perText(o)).joinToString(" · ")

    private fun fillBasket() {
        val col = basketCol ?: return
        if (tab != 5) return
        col.removeAllViews()
        val items = basket.all()
        if (items.isEmpty()) {
            col.addView(ui.text("Додайте, що треба купити — «оливки, сир, молоко». Я знайду, де це найдешевше у Франківську, " +
                "а натиснувши на товар, ви зможете вибрати інший.", 14, ui.ink2, lineMult = 1.4f)
                .apply { setPadding(ui.dp(18), ui.dp(18), ui.dp(18), 0) })
            return
        }
        val todo = items.filter { !it.done }
        val chosen = todo.mapNotNull { it.chosen }
        if (chosen.isNotEmpty()) {
            val card = ui.card(18, 16)
            val top = ui.hbox().apply { gravity = Gravity.BOTTOM }
            top.addView(ui.vbox().apply {
                addView(ui.text("Разом", 13, ui.ink3))
                addView(ui.text(Fmt.money(chosen.sumOf { it.price }), 30, ui.ink, ui.head), ui.lp(t = 2))
            }, ui.lp(0, ui.WRAP, weight = 1f))
            val saved = chosen.sumOf { if (it.oldPrice > it.price) it.oldPrice - it.price else 0.0 }
            if (saved >= 1) top.addView(ui.text("економія ${Fmt.money(saved)}", 13, ui.acct, ui.bold), ui.lp(ui.WRAP, ui.WRAP, b = 6))
            card.addView(top)
            val byStore = chosen.groupBy { it.chain }.entries.sortedByDescending { e -> e.value.sumOf { it.price } }
            for ((c, l) in byStore) {
                val r = ui.hbox().apply { setPadding(0, ui.dp(10), 0, 0) }
                r.addView(ui.text(Chains.name(c), 14, ui.ink, ui.medium), ui.lp(0, ui.WRAP, weight = 1f))
                r.addView(ui.text("${l.size} ${Fmt.plural(l.size, "товар", "товари", "товарів")} · ${Fmt.money(l.sumOf { it.price })}", 13.5, ui.ink2))
                card.addView(r)
            }
            val left = todo.size - chosen.size
            if (left > 0 && basketBusy.isEmpty()) card.addView(ui.text("Не знайдено: $left", 12.5, ui.ink3).apply { setPadding(0, ui.dp(10), 0, 0) })
            col.addView(card, ui.lp(l = 16, r = 16, t = 14))
        }
        col.addView(ui.section("Список", "${todo.size}"))
        for (it in todo) col.addView(basketRow(it), ui.lp(l = 16, r = 16, b = 8))
        val done = items.filter { it.done }
        if (done.isNotEmpty()) {
            col.addView(ui.section("Куплено", "${done.size}"))
            for (it in done) col.addView(basketRow(it), ui.lp(l = 16, r = 16, b = 8))
            col.addView(ui.button("Прибрати куплене", false) { basket.clearDone(); fillBasket() }, ui.lp(l = 16, r = 16, t = 6))
        }
    }

    private fun basketRow(b: BasketItem): View {
        val o = b.chosen
        val busy = b.id in basketBusy
        val r = ui.hbox().apply {
            background = ui.round(ui.card, 18)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(10))
            alpha = if (b.done) 0.55f else 1f
        }
        val check = FrameLayout(this).apply {
            contentDescription = if (b.done) "Повернути в список" else "Куплено"
            val ring = FrameLayout(context).apply {
                background = if (b.done) ui.round(ui.accent, 13) else ui.round(0, 13, ui.ink3, 1.6)
                if (b.done) addView(ui.icon(R.drawable.ic_tick, ui.onAccent, 16), FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
            }
            addView(ring, FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.CENTER))
            setOnClickListener { v ->
                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                basket.update(b.id) { it.copy(done = !it.done) }; fillBasket()
            }
        }
        r.addView(check, LinearLayout.LayoutParams(ui.dp(40), ui.dp(56)))
        val tile = FrameLayout(this).apply { background = ui.round(ui.c(R.color.img_bg), 12) }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        tile.addView(img, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH).apply { val m = ui.dp(5); setMargins(m, m, m, m) })
        if (o != null && o.image.isNotBlank()) Images.load(img, o.image, 160)
        else tile.addView(ui.icon(R.drawable.ic_cart, ui.onImg, 22), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
        r.addView(tile, ui.lp(ui.dp(56), ui.dp(56), l = 2, r = 12))

        val mid = ui.vbox()
        val tag = when {
            busy -> "шукаю…"
            b.pickMissing -> "вибраного нема — найдешевше"
            b.pick != null -> "ваш вибір"
            o != null && b.ranked.first.isEmpty() -> "схоже — перевірте"
            else -> null
        }
        mid.addView(ui.text(listOfNotNull(b.query.lowercase(), b.note.ifBlank { null }, tag).joinToString(" · "), 12, ui.ink3, ui.medium).lines(1))
        val title = when {
            o != null -> o.title
            busy -> "Порівнюю ціни в магазинах…"
            b.checked > 0 -> "Не знайшли у франківських магазинах"
            else -> "Ще не шукали"
        }
        mid.addView(ui.text(title, 14, if (o != null) ui.ink else ui.ink2, lineMult = 1.25f).lines(2).apply {
            if (b.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        }, ui.lp(t = 3))
        if (o != null) mid.addView(ui.text(offerMeta(o), 12, ui.ink3).lines(1), ui.lp(t = 3))
        r.addView(mid, ui.lp(0, ui.WRAP, weight = 1f))
        if (o != null) r.addView(ui.vbox().apply {
            gravity = Gravity.END
            addView(ui.text(Fmt.money(o.price), 17, ui.ink, ui.head))
            if (o.oldPrice > o.price) addView(ui.text(Fmt.money(o.oldPrice), 12, ui.ink3).apply { paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG })
        }, ui.lp(ui.WRAP, ui.WRAP, l = 10))
        r.setOnClickListener { openBasketItem(b) }
        return r
    }

    private fun openBasketItem(item: BasketItem) {
        val b = basket.all().firstOrNull { it.id == item.id } ?: return
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply {
            background = ui.round(ui.card, 28)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(28))
        }
        col.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 2) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(14) })
        val (best, similar) = b.ranked
        val all = best + similar
        col.addView(ui.text(b.query.replaceFirstChar { it.uppercase() }, 24, ui.ink, ui.head).apply { setPadding(ui.dp(4), 0, ui.dp(4), 0) })
        val stores = all.map { it.chain }.distinct()
        col.addView(ui.text(if (all.isEmpty()) "Нічого не знайшли — спробуйте інше слово" else
            "${all.size} ${Fmt.plural(all.size, "варіант", "варіанти", "варіантів")} у ${stores.size} ${Fmt.plural(stores.size, "магазині", "магазинах", "магазинах")} · від найдешевшого",
            13, ui.ink3).apply { setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0) })
        if (b.pickMissing) col.addView(ui.text("«${b.pick!!.title}» зараз нема в наявності — показую найдешевше", 13, ui.ink2)
            .apply { background = ui.round(ui.chip, 12); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)) }, ui.lp(t = 12))

        val current = b.chosen?.id
        val listBox = ui.vbox()
        var store: String? = null
        val chipsHost = FrameLayout(this)
        fun pick(o: Offer?) {
            basket.update(b.id) { it.copy(pick = o) }
            dlg.dismiss(); fillBasket()
        }
        fun offerRow(o: Offer): View {
            val on = o.id == current
            val r = ui.hbox().apply {
                background = if (on) ui.round(ui.chip, 16, ui.accent, 1.5) else ui.round(ui.chip, 16)
                setPadding(ui.dp(8), ui.dp(8), ui.dp(12), ui.dp(8))
            }
            val tile = FrameLayout(this).apply { background = ui.round(ui.c(R.color.img_bg), 11) }
            val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            tile.addView(img, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH).apply { val m = ui.dp(4); setMargins(m, m, m, m) })
            if (o.image.isNotBlank()) Images.load(img, o.image, 160)
            r.addView(tile, ui.lp(ui.dp(52), ui.dp(52), r = 12))
            val mid = ui.vbox()
            mid.addView(ui.text(o.title, 13.5, ui.ink, lineMult = 1.25f).lines(2))
            mid.addView(ui.text(offerMeta(o), 12, ui.ink3).lines(1), ui.lp(t = 3))
            r.addView(mid, ui.lp(0, ui.WRAP, weight = 1f))
            r.addView(ui.vbox().apply {
                gravity = Gravity.END
                addView(ui.text(Fmt.money(o.price), 16, ui.ink, ui.head))
                if (o.percent > 0) addView(ui.text("−${o.percent}%", 12, ui.acct, ui.bold))
            }, ui.lp(ui.WRAP, ui.WRAP, l = 8))
            r.setOnClickListener { v -> v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); pick(o) }
            r.setOnLongClickListener { openUrl(o.url); true }
            return r
        }
        fun fill() {
            listBox.removeAllViews()
            val a = best.filter { store == null || it.chain == store }.take(60)
            val s = similar.filter { store == null || it.chain == store }.take(40)
            a.forEach { listBox.addView(offerRow(it), ui.lp(b = 8)) }
            if (s.isNotEmpty()) {
                listBox.addView(ui.text("Схожі товари", 14, ui.ink2, ui.bold).apply { setPadding(ui.dp(4), ui.dp(12), 0, ui.dp(8)) })
                s.forEach { listBox.addView(offerRow(it), ui.lp(b = 8)) }
            }
        }
        fun chips() {
            chipsHost.removeAllViews()
            if (stores.size < 2) return
            chipsHost.addView(chipRow(listOf(chip("Усі", store == null) { store = null; chips(); fill() }) +
                stores.map { c -> chip(Chains.name(c), store == c) { store = c; chips(); fill() } }))
        }
        chips(); fill()
        col.addView(chipsHost, ui.lp(t = 12, b = 4))
        if (b.pick != null) col.addView(ui.action("Брати найдешевше автоматично", R.drawable.ic_sort, false) { pick(null) }, ui.lp(t = 8, b = 4))
        col.addView(listBox, ui.lp(t = 8))
        col.addView(ui.text("Натисніть, щоб вибрати · утримуйте, щоб відкрити на сайті", 12, ui.ink3)
            .apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, ui.dp(10)) })
        val row = ui.hbox()
        b.chosen?.let { o -> row.addView(ui.action("На сайті", R.drawable.ic_external, false) { openUrl(o.url) }, ui.lp(0, ui.WRAP, r = 4, weight = 1f)) }
        row.addView(ui.action("Прибрати", R.drawable.ic_trash, false) { basket.remove(b.id); dlg.dismiss(); fillBasket() },
            ui.lp(0, ui.WRAP, l = if (b.chosen != null) 4 else 0, weight = 1f))
        col.addView(row)
        dlg.setContentView(ScrollView(this).apply { addView(col) })
        dlg.behavior.skipCollapsed = true
        dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dlg.show()
    }

    // ---------- Магазини ----------

    private fun storesPage(): View {
        val scroll = ScrollView(this)
        val col = ui.vbox().apply { setPadding(0, 0, 0, ui.dp(24)) }
        scroll.addView(col)
        col.addView(header("Магазини"))
        val mine = repo.myChannels()
        col.addView(ui.section("Мої канали", if (mine.isEmpty()) null else "${mine.size}"))
        fun kindIcon(k: String) = if (k.contains("Viber")) R.drawable.ic_message else R.drawable.ic_send
        val chRows = ArrayList<View>()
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
            ui.row(c.name, storeAddress(c), left = ui.mono(c.name),
                right = ui.value(when { !prefs.enabled(c.key) -> "вимк."; !prefs.shown(c.key) -> "сховано"; else -> "$n" })) { openStore(c) }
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
            ui.row("Інші застосунки", "Магазини й банки, не лише месенджери", left = ui.tile(R.drawable.ic_store),
                right = ui.switch(prefs.readAllApps) { prefs.readAllApps = it }),
        )), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Магазини"))
        col.addView(ui.group(listOf(
            ui.row("Лише те, що є у Франківську", "Сховати АТБ, Епіцентр і Сімі — вони не показують наявність", left = ui.tile(R.drawable.ic_check),
                right = ui.switch(prefs.onlyInStock) { prefs.onlyInStock = it; deals = repo.deals().filter { d -> prefs.shown(d.chain) }; if (!it) refresh() }),
        )), ui.lp(l = 16, r = 16, b = 10))
        col.addView(storesGroup(), ui.lp(l = 16, r = 16))

        col.addView(ui.section("Інше"))
        col.addView(ui.group(listOf(
            ui.row("Приховані товари", repo.hidden().size.let { if (it == 0) "Немає. Змахніть картку вліво, щоб сховати" else "$it шт. · торкніться, щоб показати знову" },
                left = ui.tile(R.drawable.ic_trash), right = if (repo.hidden().isEmpty()) null else ui.value("")) {
                if (repo.hidden().isNotEmpty()) AlertDialog.Builder(this).setTitle("Показати приховані товари знову?")
                    .setPositiveButton("Показати") { _, _ -> repo.clearHidden(); hidden = emptySet(); refilter(); show(4) }
                    .setNegativeButton("Ні", null).show()
            },
            ui.field("Скільки акцій завантажувати", ui.seg(listOf("Швидко", "Звичайно", "Повно"), prefs.depth) { prefs.depth = it; show(4) }),
            ui.field("Тема", ui.seg(listOf("Системна", "Світла", "Темна"), prefs.theme) {
                prefs.theme = it
                AppCompatDelegate.setDefaultNightMode(when (it) {
                    1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                })
            }),
        )), ui.lp(l = 16, r = 16))

        val foot = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, ui.dp(28), 0, ui.dp(8)) }
        foot.addView(TextView(this).apply {
            // напис L1: «шо·по·знижка», склад «по» сірий
            val w = android.text.SpannableString("шопознижка")
            w.setSpan(android.text.style.ForegroundColorSpan(ui.ink3), 2, 4, 0)
            text = w; textSize = 26f; setTextColor(ui.ink); typeface = ui.head; gravity = Gravity.CENTER; letterSpacing = -0.02f
        })
        foot.addView(ui.text("— шо по знижках в Івано-Франківську?", 13, ui.ink3).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(2), 0, ui.dp(16)) })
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

    private var storesOpen = false

    /** Список магазинів, що розкривається: спершу лише підсумок. */
    private fun storesGroup(): View {
        val list = Chains.withData
        fun summary() = "Увімкнено ${list.count { prefs.enabled(it.key) }} з ${list.size}"
        val arrow = ui.icon(R.drawable.ic_right, ui.ink3, 18).apply { rotation = if (storesOpen) 270f else 90f }
        val head = ui.row("Звідки брати знижки", summary(), left = ui.tile(R.drawable.ic_store), right = arrow)
        val sub = ((head as ViewGroup).getChildAt(head.childCount - 2) as ViewGroup).getChildAt(1) as TextView
        val body = ui.vbox().apply { visibility = if (storesOpen) View.VISIBLE else View.GONE }
        list.forEach { c ->
            body.addView(ui.divider())
            body.addView(ui.row(c.name, null, left = ui.mono(c.name), right = ui.switch(prefs.enabled(c.key)) {
                prefs.setEnabled(c.key, it); sub.text = summary()
            }))
        }
        head.setOnClickListener {
            storesOpen = !storesOpen
            body.visibility = if (storesOpen) View.VISIBLE else View.GONE
            arrow.animate().rotation(if (storesOpen) 270f else 90f).setDuration(160).start()
        }
        return ui.group(listOf(head)).apply { addView(body) }
    }

    /** Позначка наявності: «Є в Івано-Франківську · адреса» або що наявність не перевіряється. */
    private fun stockLine(chain: String): View {
        val ok = chain in Chains.stockChecked
        val row = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL; background = ui.round(ui.chip, 12)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        }
        row.addView(ui.icon(if (ok) R.drawable.ic_check else R.drawable.ic_pin, ui.ink, 18), ui.lp(ui.dp(18), ui.dp(18), r = 10))
        val col = ui.vbox()
        col.addView(ui.text(if (ok) "Є в Івано-Франківську" else "Перевірте наявність", 14, ui.ink, ui.bold))
        col.addView(ui.text(if (ok) (Chains.place(chain, prefs.silpoBranch) ?: "") else "Акція мережі — уточніть наявність у магазині вашого міста", 12.5, ui.ink3)
            .apply { setPadding(0, ui.dp(2), 0, 0) })
        row.addView(col, ui.lp(0, ui.WRAP, weight = 1f))
        return row
    }

    /** Адреса магазину для підпису: для Сільпо — вибране відділення. */
    private fun storeAddress(c: Chain): String =
        if (c.key == Chains.SILPO) Chains.silpoBranches.firstOrNull { it.first == prefs.silpoBranch }?.second ?: c.kind
        else c.addresses.firstOrNull() ?: c.kind

    /** Вікно магазину: показати його знижки, вибрати адресу, увімкнути чи вимкнути. */
    private fun openStore(c: Chain) {
        val dlg = BottomSheetDialog(this)
        val col = ui.vbox().apply {
            background = ui.round(ui.bg, 28)
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(24))
        }
        col.addView(View(this).apply { background = ui.round(ui.c(R.color.box), 2) },
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(16) })
        val n = deals.count { it.chain == c.key && it.id !in hidden }
        val head = ui.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(ui.dp(4), 0, ui.dp(4), 0) }
        head.addView(ui.mono(c.name), ui.lp(ui.dp(52), ui.dp(52), r = 14))
        val hc = ui.vbox()
        hc.addView(ui.text(c.name, 24, ui.ink, ui.head))
        hc.addView(ui.text("${c.kind} · $n ${Fmt.plural(n, "знижка", "знижки", "знижок")}", 13.5, ui.ink3).apply { setPadding(0, ui.dp(3), 0, 0) })
        head.addView(hc, ui.lp(0, ui.WRAP, weight = 1f))
        col.addView(head)

        col.addView(stockLine(c.key), ui.lp(t = 16))
        col.addView(ui.action("Показати знижки", R.drawable.ic_tag) {
            dlg.dismiss(); chain = c.key; cat = null; query = ""; minPercent = 0; show(0); refilter()
        }, ui.lp(t = 18))

        if (c.key == Chains.SILPO) {
            col.addView(ui.text("АДРЕСА ДЛЯ ЦІН", 12, ui.ink3, ui.bold).apply { letterSpacing = 0.12f; setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(4)) })
            col.addView(ui.text("Ціни й наявність у Сільпо різні в кожному магазині", 13, ui.ink3).apply { setPadding(ui.dp(4), 0, 0, ui.dp(10)) })
            col.addView(ui.group(Chains.silpoBranches.map { (id, addr) ->
                val sel = id == prefs.silpoBranch
                ui.row(addr, null, left = ui.tile(R.drawable.ic_pin),
                    right = if (sel) ui.icon(R.drawable.ic_check, ui.ink, 20).apply { layoutParams = ui.lp(ui.dp(20), ui.dp(20)) } else null) {
                    if (!sel) { prefs.silpoBranch = id; dlg.dismiss(); show(3); refresh() }
                }
            }))
        } else {
            col.addView(ui.text("АДРЕСА", 12, ui.ink3, ui.bold).apply { letterSpacing = 0.12f; setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(10)) })
            col.addView(ui.group(c.addresses.map { a ->
                val real = a.startsWith("вул") || a.startsWith("бульв")
                ui.row(a, if (real) "Відкрити на карті" else null, left = ui.tile(R.drawable.ic_pin),
                    right = if (real) ui.value("") else null) {
                    if (real) openUrl("https://www.google.com/maps/search/" + Uri.encode("${c.name} $a Івано-Франківськ"))
                }
            }))
        }

        col.addView(ui.group(listOf(
            ui.row("Показувати в програмі", null, left = ui.tile(R.drawable.ic_store),
                right = ui.switch(prefs.enabled(c.key)) { prefs.setEnabled(c.key, it); show(3) }),
            ui.row("Сайт магазину", null, left = ui.tile(R.drawable.ic_external), right = ui.value("")) { openUrl(c.site) },
        )), ui.lp(t = 14))

        dlg.setContentView(col)
        dlg.setOnShowListener {
            dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
                com.google.android.material.bottomsheet.BottomSheetBehavior.from(it).apply {
                    state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED; skipCollapsed = true
                }
            }
        }
        dlg.show()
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
        root.background = ui.round(ui.bg, 18) // щоб підкладка змаху не просвічувала крізь текст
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
    fun at(position: Int): Deal? = items.getOrNull(position - 1)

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

/** Змахи карток у сітці акцій з легкою вібрацією, як у клавіатури. */
class SwipeDeals(private val ui: Ui, private val adapter: DealGridAdapter, private val onSwiped: (Deal, Boolean) -> Unit) :
    ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val red = android.graphics.Color.parseColor("#D2453D")
    private val heart = androidx.core.content.ContextCompat.getDrawable(ui.ctx, R.drawable.ic_heart_fill)!!.mutate()
    private val trash = androidx.core.content.ContextCompat.getDrawable(ui.ctx, R.drawable.ic_trash)!!.mutate()
    private var armed: RecyclerView.ViewHolder? = null
    private var past = false

    init {
        heart.setTint(ui.onAccent); trash.setTint(android.graphics.Color.WHITE)
    }

    override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
        if (vh is DealGridAdapter.Holder) super.getSwipeDirs(rv, vh) else 0
    override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
    override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 0.4f
    override fun getSwipeEscapeVelocity(defaultValue: Float) = defaultValue * 3

    override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
        val d = adapter.at(vh.bindingAdapterPosition) ?: return
        onSwiped(d, direction == ItemTouchHelper.LEFT)
    }

    private fun tick(v: View) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP,
            android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }

    override fun onChildDraw(c: android.graphics.Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
                             dX: Float, dY: Float, state: Int, active: Boolean) {
        val v = vh.itemView
        if (state == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
            val limit = v.width * getSwipeThreshold(vh)
            if (armed !== vh) { armed = vh; past = false; if (active) tick(v) }
            val now = kotlin.math.abs(dX) >= limit
            if (active && now != past) tick(v)
            past = now
            val left = dX < 0
            val k = (kotlin.math.abs(dX) / limit).coerceIn(0f, 1f)
            paint.color = if (left) red else ui.accent
            paint.alpha = (80 + 175 * k).toInt()
            // підкладка лише на звільненому місці, з проміжком від картки
            val gap = ui.dp(8)
            val l = if (left) v.right + dX + gap else v.left.toFloat()
            val rr = if (left) v.right.toFloat() else v.left + dX - gap
            if (rr - l > 1f) {
                rect.set(l, v.top.toFloat(), rr, v.bottom.toFloat())
                val r = minOf(ui.dp(18).toFloat(), (rr - l) / 2)
                c.drawRoundRect(rect, r, r, paint)
            }
            val ic = if (left) trash else heart
            val s = ui.dp(26)
            val cy = v.top + v.height / 2
            val x = (((l + rr) / 2) - s / 2f).toInt()
            ic.setBounds(x, cy - s / 2, x + s, cy + s / 2)
            ic.alpha = if (rr - l > s + ui.dp(12)) (255 * k).toInt() else 0
            val sc = 0.7f + 0.3f * k
            if (ic.alpha > 0) { c.save(); c.scale(sc, sc, x + s / 2f, cy.toFloat()); ic.draw(c); c.restore() }
        }
        super.onChildDraw(c, rv, vh, dX, dY, state, active)
    }

    override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
        super.clearView(rv, vh); if (armed === vh) armed = null
    }
}
