package ua.svitlo.monitor

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

/**
 * Main screen: a horizontal carousel of queue pages.
 * Page 0 is the main queue (unchanged behaviour: notifications, reminders and widget follow it),
 * then any extra queues the user added, then the "Додати чергу" page.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var pager: ViewPager2
    private lateinit var dots: LinearLayout
    private val adapter = PagesAdapter()
    private val states = HashMap<String, QueueState>()      // one isolated state per queue
    private val loading = HashMap<String, Job>()
    private val attached = LinkedHashSet<QueuePage>()
    private var ticker: Job? = null
    private var resumed = false
    private var alerts: AlertsPage? = null

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val mainQueue get() = store.queue
    private fun queues(): List<String> = listOf(mainQueue) + store.extraQueues

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // first launch: let the user pick a queue before anything is fetched or scheduled
        if (!Store(this).onboarded) {
            startActivity(android.content.Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        applySystemBars()
        store = Store(this)
        Notifier.createChannels(this)

        pager = findViewById(R.id.pager)
        dots = findViewById(R.id.dots)
        pager.adapter = adapter
        // keep the page dots in sync with any change of the page list
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { dots.post { renderDots() } }
        })
        pager.offscreenPageLimit = 1
        // neighbour page fades in gently while swiping
        pager.setPageTransformer { page, position ->
            page.alpha = 1f - 0.35f * kotlin.math.abs(position).coerceAtMost(1f)
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                store.lastPage = position
                renderDots()
            }
        })

        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        CheckWorker.schedule(this)
        if (store.monitorEnabled) MonitorService.start(this)

        findViewById<View>(R.id.tab_light).setOnClickListener { setTab(0) }
        findViewById<View>(R.id.tab_alerts).setOnClickListener { setTab(1) }
        setTab(store.tab)

        loadCached()
        adapter.submit(queues())
        pager.setCurrentItem(store.lastPage.coerceIn(0, adapter.itemCount - 1), false)
        renderDots()
        queues().forEach { refresh(it) }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        dots.post { renderDots() }
        loadCached(onlyMissing = false, keepErrors = true)
        attached.forEach { p -> p.state?.queue?.let { q -> states[q]?.let(p::bind) }; p.setAnimationsEnabled(true) }
        ticker = lifecycleScope.launch {
            while (isActive) {
                // align to the next whole second so the clock changes evenly
                delay(1000 - System.currentTimeMillis() % 1000)
                val now = ZonedDateTime.now(KYIV)
                attached.forEach { it.tick(now) }
                if (store.tab == 1) alerts?.tick(now)
            }
        }
        if (store.tab == 1) alerts?.refresh()
        queues().forEach { q -> if (System.currentTimeMillis() - (states[q]?.lastFetch ?: 0) > 5 * 60_000) refresh(q) }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        ticker?.cancel()
        attached.forEach { it.setAnimationsEnabled(false) }
    }

    // ---- bottom switch: Світло | Тривоги ----

    private fun setTab(t: Int) {
        store.tab = t
        val alertsOn = t == 1
        findViewById<View>(R.id.light_box).visibility = if (alertsOn) View.GONE else View.VISIBLE
        val box = findViewById<android.widget.FrameLayout>(R.id.alerts_box)
        box.visibility = if (alertsOn) View.VISIBLE else View.GONE
        if (alertsOn) {
            val page = alerts ?: AlertsPage(this, lifecycleScope).also {
                alerts = it
                box.addView(it.root)
            }
            page.refresh()
        }
        listOf(R.id.tab_light, R.id.tab_alerts).forEachIndexed { i, id ->
            val v = findViewById<TextView>(id)
            val on = i == t
            v.background = if (on) rounded(col(R.color.seg_on), 20f) else null
            v.setTextColor(col(if (on) R.color.seg_on_text else R.color.text_muted))
            v.typeface = ResourcesCompat.getFont(this, if (on) R.font.eukraine_medium else R.font.eukraine_regular)
            v.isSelected = on
        }
    }

    // ---- data (each queue isolated) ----

    private fun loadCached(onlyMissing: Boolean = false, keepErrors: Boolean = false) {
        for (q in queues()) {
            if (onlyMissing && states.containsKey(q)) continue
            val old = states[q]
            val days = if (q == mainQueue) store.cachedDays() else store.extraDays(q)
            val fetch = if (q == mainQueue) (if (store.cachedQueue == q) store.lastFetch else 0L) else store.extraFetch(q)
            val sameData = old != null && old.lastFetch == fetch
            states[q] = QueueState(q, if (sameData) old!!.days else days, fetch,
                error = if (keepErrors) old?.error else null, loading = old?.loading ?: false)
        }
    }

    private fun refresh(q: String) {
        if (loading[q]?.isActive == true) return
        update(q) { it.copy(loading = true) }
        loading[q] = lifecycleScope.launch {
            val isMain = q == mainQueue
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (isMain) Sync.run(applicationContext)          // unchanged main-queue logic
                    else Api.fetchScheduleJson(q).also { store.saveExtra(q, it) }.let { Schedule.parse(it, q) }
                        .also { History.record(applicationContext, q, it) }
                }
            }
            result.onSuccess { days ->
                val fetch = if (isMain) store.lastFetch else store.extraFetch(q)
                states[q] = QueueState(q, days, fetch)
            }.onFailure { e ->
                update(q) { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
            }
            pushState(q)
        }
    }

    private fun update(q: String, f: (QueueState) -> QueueState) {
        states[q] = f(states[q] ?: QueueState(q, null, 0))
        pushState(q)
    }

    private fun pushState(q: String) {
        val s = states[q] ?: return
        attached.filter { it.state?.queue == q }.forEach { it.bind(s) }
    }

    // ---- queues ----

    private fun changeMainQueue(q: String) {
        if (q == mainQueue) return
        val extras = store.extraQueues
        store.queue = q
        store.extraQueues = QueueList.onMainChanged(q, extras)   // never show one queue twice
        states.clear()
        loadCached()
        adapter.submit(queues())
        renderDots()
        pager.setCurrentItem(0, true)
        refresh(q)
    }

    /**
     * The single queue sheet (design 2): a segmented switch "Моя черга" / "Додати ще" over the same grid.
     * [fromExtra] — opened from an added queue's page: shows a "Видалити чергу X" action.
     */
    private fun showQueuesSheet(addMode: Boolean, fromExtra: String? = null) {
        val sheet = BottomSheetDialog(this)
        var add = addMode
        var chosen: String? = null
        val font = { id: Int -> ResourcesCompat.getFont(this, id) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(16))
            background = rounded(col(R.color.surface), 24f)
        }
        root.addView(View(this).apply { background = rounded(col(R.color.off_track), 2f) },
            LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })
        root.addView(TextView(this).apply {
            text = "Черги"; textSize = 18f; typeface = font(R.font.eukrainehead_bold)
            setTextColor(col(R.color.text))
        })

        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(col(R.color.tile), 18f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val segViews = listOf("Моя черга", "Додати ще").mapIndexed { i, t ->
            TextView(this).apply {
                text = t; textSize = 14f; gravity = Gravity.CENTER; isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            }.also { seg.addView(it) }
        }
        root.addView(seg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val hint = TextView(this).apply {
            textSize = 13f; setTextColor(col(R.color.text_muted)); setPadding(0, dp(10), 0, dp(8))
        }
        root.addView(hint)

        val okBtn = TextView(this)
        val chips = ArrayList<TextView>()
        fun enabled(q: String) = if (add) q in QueueList.free(mainQueue, store.extraQueues) else true
        fun paint() {
            segViews.forEachIndexed { i, v ->
                val on = (i == 1) == add
                v.background = if (on) rounded(col(R.color.seg_on), 14f) else null
                v.setTextColor(col(if (on) R.color.seg_on_text else R.color.text_muted))
                v.typeface = font(if (on) R.font.eukraine_medium else R.font.eukraine_regular)
            }
            val free = QueueList.free(mainQueue, store.extraQueues)
            hint.text = when {
                !add -> "Основна черга: для неї приходять сповіщення"
                free.isEmpty() -> "Усі черги вже додано"
                else -> "Оберіть ще одну чергу, щоб стежити за графіком"
            }
            chips.forEach { c ->
                val q = c.tag as String
                val sel = q == chosen
                val en = enabled(q)
                c.isEnabled = en
                c.alpha = if (en) 1f else 0.3f
                c.background = if (sel) rounded(col(R.color.seg_on), 14f)
                else rounded(col(R.color.tile), 14f, col(R.color.line), 1f)
                c.setTextColor(col(if (sel) R.color.seg_on_text else R.color.text))
                c.typeface = font(if (sel) R.font.eukraine_medium else R.font.eukraine_regular)
                c.contentDescription = "Черга $q" + if (!en) ", вже додано" else ""
            }
            okBtn.text = if (add) "Додати" else "Готово"
            val ready = if (add) chosen != null else chosen != null && chosen != mainQueue
            okBtn.isEnabled = ready
            okBtn.alpha = if (ready) 1f else 0.4f
        }
        fun setMode(a: Boolean) { add = a; chosen = if (a) null else mainQueue; paint() }
        segViews[0].setOnClickListener { setMode(false) }
        segViews[1].setOnClickListener { setMode(true) }

        val grid = GridLayout(this).apply { columnCount = 4 }
        Api.QUEUES.forEach { q ->
            val c = TextView(this).apply {
                tag = q; text = q; textSize = 15f; gravity = Gravity.CENTER
                setOnClickListener { chosen = q; paint() }
            }
            chips += c
            grid.addView(c, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; height = dp(46); setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        root.addView(grid)

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
            if (fromExtra != null) addView(TextView(this@MainActivity).apply {
                text = "Видалити $fromExtra"; textSize = 14f; setTextColor(col(R.color.red))
                typeface = font(R.font.eukraine_medium)
                setPadding(dp(4), dp(10), dp(14), dp(10))
                setOnClickListener { sheet.dismiss(); confirmRemove(fromExtra) }
            })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(TextView(this@MainActivity).apply {
                text = "Скасувати"; textSize = 15f; setTextColor(col(R.color.text_muted))
                typeface = font(R.font.eukraine_medium)
                setPadding(dp(14), dp(10), dp(14), dp(10)); setOnClickListener { sheet.dismiss() }
            })
            addView(okBtn.apply {
                textSize = 15f; setTextColor(col(R.color.text)); typeface = font(R.font.eukraine_medium)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener {
                    val q = chosen ?: return@setOnClickListener
                    sheet.dismiss()
                    if (add) addQueue(q) else changeMainQueue(q)
                }
            })
        })
        setMode(addMode)
        sheet.setContentView(root)
        (root.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        sheet.keepSystemBars(this)
        sheet.show()
    }

    private fun addQueue(q: String) {
        val next = QueueList.add(mainQueue, store.extraQueues, q)
        if (next == store.extraQueues) return                    // duplicate or main queue
        store.extraQueues = next
        loadCached(onlyMissing = true)
        adapter.submit(queues())
        renderDots()
        pager.setCurrentItem(queues().indexOf(q), true)
        refresh(q)
    }

    private fun confirmRemove(q: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Видалити чергу $q?")
            .setMessage("Сторінку черги $q буде прибрано. Основна черга ${mainQueue} залишиться.")
            .setNegativeButton("Скасувати", null)
            .setPositiveButton("Видалити") { _, _ ->
                val idx = queues().indexOf(q)
                store.extraQueues = QueueList.remove(store.extraQueues, q)
                store.dropExtra(q)
                states.remove(q)
                loading.remove(q)?.cancel()
                adapter.submit(queues())
                pager.setCurrentItem(QueueList.pageAfterRemoval(idx), true)
                renderDots()
            }
            .showStyled(this)
    }

    // ---- page dots ----

    private fun renderDots() {
        dots.removeAllViews()
        val n = adapter.itemCount
        val cur = pager.currentItem
        for (i in 0 until n) {
            val on = i == cur
            val isAdd = i == n - 1
            val v: View = if (isAdd) TextView(this).apply {
                text = "+"
                textSize = 15f
                gravity = Gravity.CENTER
                typeface = ResourcesCompat.getFont(this@MainActivity, R.font.eukraine_medium)
                setTextColor(col(if (on) R.color.text else R.color.off_border))
            } else View(this).apply {
                background = rounded(col(if (on) R.color.text else R.color.off_border), 4f)
            }
            v.contentDescription = if (isAdd) "Сторінка додавання черги" else "Сторінка ${i + 1}"
            v.setOnClickListener { pager.setCurrentItem(i, true) }
            val w = if (isAdd) 20 else if (on) 22 else 8
            val h = if (isAdd) 20 else 8
            dots.addView(v, LinearLayout.LayoutParams(dp(w), dp(h)).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
    }

    // ---- pager adapter ----

    private inner class PagesAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var pages: List<String> = emptyList()     // queue pages; the add page comes last

        fun submit(qs: List<String>) {
            pages = qs
            notifyDataSetChanged()
        }

        override fun getItemCount() = pages.size + 1
        override fun getItemViewType(position: Int) = if (position < pages.size) 0 else 1
        override fun getItemId(position: Int) = if (position < pages.size) pages[position].hashCode().toLong() else -1L

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return if (viewType == 0) {
                val v = inf.inflate(R.layout.page_queue, parent, false)
                QueueVH(QueuePage(v))
            } else {
                val v = inf.inflate(R.layout.page_add, parent, false)
                v.findViewById<View>(R.id.add_button).setOnClickListener { showQueuesSheet(addMode = true) }
                object : RecyclerView.ViewHolder(v) {}
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder !is QueueVH) return
            val q = pages[position]
            val page = holder.page
            page.bind(states[q] ?: QueueState(q, null, 0))
            page.swipe.setOnRefreshListener { refresh(q) }
            page.queueBtn.setOnClickListener { showQueuesSheet(addMode = false, fromExtra = q.takeIf { it != mainQueue }) }
            page.settingsBtn.setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }

        override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
            if (holder is QueueVH) {
                attached += holder.page
                holder.page.setAnimationsEnabled(resumed)
            }
        }

        override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) {
            if (holder is QueueVH) {
                attached -= holder.page
                holder.page.setAnimationsEnabled(false)
            }
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            if (holder is QueueVH) holder.page.release()
        }
    }

    private class QueueVH(val page: QueuePage) : RecyclerView.ViewHolder(page.root)
}
