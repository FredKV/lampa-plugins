package ua.svitlo.monitor

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

class MainActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var dateText: TextView
    private lateinit var queueBtn: TextView
    private lateinit var iconBox: FrameLayout
    private lateinit var icon: ImageView
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var tileTotal: TextView
    private lateinit var tileNext: TextView
    private lateinit var error: TextView
    private lateinit var todayBar: DayBar
    private lateinit var timeline: LinearLayout
    private lateinit var otherDays: LinearLayout
    private lateinit var meta: TextView
    private var days: List<Day>? = null
    private var ticker: Job? = null

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBars()
        store = Store(this)
        Notifier.createChannels(this)

        swipe = findViewById(R.id.swipe)
        dateText = findViewById(R.id.date_text)
        queueBtn = findViewById(R.id.queue_btn)
        iconBox = findViewById(R.id.status_icon_box)
        icon = findViewById(R.id.status_icon)
        statusTitle = findViewById(R.id.status_title)
        statusSub = findViewById(R.id.status_sub)
        tileTotal = findViewById(R.id.tile_total)
        tileNext = findViewById(R.id.tile_next)
        error = findViewById(R.id.error_text)
        todayBar = findViewById(R.id.today_bar)
        timeline = findViewById(R.id.timeline)
        otherDays = findViewById(R.id.other_days)
        meta = findViewById(R.id.meta_text)

        swipe.setColorSchemeColors(col(R.color.on_knob))
        swipe.setProgressBackgroundColorSchemeColor(col(R.color.on_track))
        swipe.setOnRefreshListener { refresh() }
        queueBtn.setOnClickListener { pickQueue() }
        findViewById<ImageButton>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        CheckWorker.schedule(this)
        if (store.monitorEnabled) MonitorService.start(this)

        days = store.cachedDays()
        render()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        days = store.cachedDays() ?: days
        render()
        ticker = lifecycleScope.launch {
            while (isActive) {
                delay(30_000)
                render()
            }
        }
        if (System.currentTimeMillis() - store.lastFetch > 5 * 60_000) refresh()
    }

    override fun onPause() {
        super.onPause()
        ticker?.cancel()
    }

    private fun pickQueue() {
        val labels = Api.QUEUES.map { "Черга $it" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Ваша черга")
            .setSingleChoiceItems(labels, Api.QUEUES.indexOf(store.queue)) { dlg, which ->
                val q = Api.QUEUES[which]
                if (q != store.queue) {
                    store.queue = q
                    days = store.cachedDays()
                    render()
                    refresh()
                }
                dlg.dismiss()
            }
            .show()
    }

    private fun refresh() {
        swipe.isRefreshing = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Sync.run(applicationContext) } }
            swipe.isRefreshing = false
            result.onSuccess {
                days = it
                error.visibility = View.GONE
            }.onFailure {
                error.text = "Не вдалося оновити: ${it.message ?: it.javaClass.simpleName}." +
                    if (days != null) " Показано збережений графік." else ""
                error.visibility = View.VISIBLE
            }
            render()
        }
    }

    private fun render() {
        val now = ZonedDateTime.now(KYIV)
        val today = now.toLocalDate()
        dateText.text = Schedule.longDate(today)
        queueBtn.text = "Черга ${store.queue}"
        val list = days
        renderStatus(list, now)

        val todayDay = list?.firstOrNull { it.date == today }
        todayBar.bind(today, todayDay?.outages)
        renderTimeline(todayDay, list, now)
        renderOtherDays(list, today)

        val fetched = if (store.lastFetch > 0) Schedule.hm(Instant.ofEpochMilli(store.lastFetch).atZone(KYIV)) else "—"
        val approved = list?.lastOrNull()?.approvedSince?.let { a ->
            val p = a.split(" ")
            if (p.size == 2) "${p[0].take(5)} о ${p[1]}" else a
        }
        meta.text = buildString {
            if (approved != null) append("Затверджено $approved\n")
            append("Перевірено о $fetched")
        }
    }

    private fun setIcon(state: Boolean?) {
        val (bg, tint, res) = when (state) {
            false -> Triple(R.color.red_soft, R.color.red_dot, R.drawable.ic_bulb_off)
            true -> Triple(R.color.green_soft, R.color.green_dot, R.drawable.ic_bulb_on)
            null -> Triple(R.color.tile, R.color.text_muted, R.drawable.ic_bulb_on)
        }
        iconBox.background = oval(col(bg))
        icon.setImageResource(res)
        icon.setColorFilter(col(tint))
    }

    private fun renderStatus(list: List<Day>?, now: ZonedDateTime) {
        val today = now.toLocalDate()
        if (list == null) {
            setIcon(null)
            statusTitle.text = "Немає даних"
            statusSub.text = "Потягніть вниз, щоб завантажити"
            statusSub.setTextColor(col(R.color.text_muted))
            tileTotal.text = "—"; tileNext.text = "—"
            return
        }
        val s = Schedule.status(list, now)
        when {
            s.current != null -> {
                setIcon(false)
                statusTitle.text = "Світла немає"
                val until = if (s.current.end.toLocalDate() == today) "до ${Schedule.hm(s.current.end)}"
                else Schedule.untilLabel(s.current.end, today)
                statusSub.text = "$until · ще ${Schedule.duration(Duration.between(now, s.current.end))}"
                statusSub.setTextColor(col(R.color.red))
            }
            !s.hasData -> {
                setIcon(null)
                statusTitle.text = "Немає даних"
                statusSub.text = "Графік ще не опубліковано"
                statusSub.setTextColor(col(R.color.text_muted))
            }
            else -> {
                setIcon(true)
                statusTitle.text = "Світло є"
                if (s.next != null) {
                    statusSub.text = "вимкнення через ${Schedule.duration(Duration.between(now, s.next.start))}"
                    statusSub.setTextColor(col(R.color.text_muted))
                } else {
                    statusSub.text = "вимкнень не заплановано"
                    statusSub.setTextColor(col(R.color.green))
                }
            }
        }
        val todayOut = list.firstOrNull { it.date == today }?.outages
        tileTotal.text = todayOut?.let { o ->
            Schedule.duration(o.fold(Duration.ZERO) { acc, x -> acc + Duration.between(x.start, x.end) })
        } ?: "—"
        tileNext.text = s.next?.let {
            if (it.start.toLocalDate() == today) Schedule.hm(it.start) else Schedule.whenLabel(it.start, today)
        } ?: "—"
    }

    private fun renderTimeline(day: Day?, list: List<Day>?, now: ZonedDateTime) {
        timeline.removeAllViews()
        val outages = day?.outages
        if (outages == null) {
            timeline.addView(text("Графік на сьогодні ще не опубліковано", R.color.text_muted, 14f))
            return
        }
        val segs = Schedule.segments(day.date, Schedule.merged(list.orEmpty()))
        segs.forEachIndexed { i, seg ->
            val current = !now.isBefore(seg.start) && now.isBefore(seg.end)
            timeline.addView(timelineRow(seg, day.date, current, i == segs.lastIndex, now))
        }
    }

    private fun timelineRow(seg: Segment, date: LocalDate, current: Boolean, last: Boolean, now: ZonedDateTime): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dotColor = col(if (seg.off) R.color.red_dot else R.color.green_dot)

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(20), LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val dotSize = if (current) 20 else 12
        left.addView(View(this).apply {
            background = if (current) oval(dotColor, col(if (seg.off) R.color.red_soft else R.color.green_soft), 4f)
            else oval(dotColor)
            layoutParams = LinearLayout.LayoutParams(dp(dotSize), dp(dotSize)).apply {
                topMargin = dp(if (current) 0 else 4)
            }
        })
        if (!last) left.addView(View(this).apply {
            setBackgroundColor(col(R.color.line))
            layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f)
        })
        row.addView(left)

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, if (last) 0 else dp(18))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(text("${Schedule.hm(seg.start)} – ${Schedule.endLabel(seg.end, date)}", R.color.text, 15f,
            medium = current).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, 0, 0, 0)
        })
        if (current) top.addView(TextView(this).apply {
            text = "зараз"
            textSize = 12f
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.eukraine_medium)
            setTextColor(col(R.color.chip_text))
            background = rounded(col(R.color.chip_bg), 10f)
            setPadding(dp(8), dp(2), dp(8), dp(2))
        })
        right.addView(top)
        val len = Schedule.duration(Duration.between(seg.start, seg.end))
        right.addView(text(if (seg.off) "Вимкнення · $len" else "Світло є", if (seg.off) R.color.red else R.color.green, 13f))
        if (current) {
            val frac = Duration.between(seg.start, now).seconds.toFloat() /
                Duration.between(seg.start, seg.end).seconds.coerceAtLeast(1)
            val track = LinearLayout(this).apply {
                background = rounded(col(R.color.line), 3f)
                weightSum = 1f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6)).apply {
                    topMargin = dp(8)
                }
            }
            track.addView(View(this).apply {
                background = rounded(dotColor, 3f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, frac.coerceIn(0.02f, 1f))
            })
            right.addView(track)
        }
        row.addView(right)
        return row
    }

    private fun renderOtherDays(list: List<Day>?, today: LocalDate) {
        otherDays.removeAllViews()
        val future = list.orEmpty().filter { it.date.isAfter(today) }.toMutableList()
        if (future.none { it.date == today.plusDays(1) }) future.add(0, Day(today.plusDays(1), null, null, null))
        for (d in future) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(col(R.color.surface), 20f)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) }
            }
            card.addView(text(Schedule.dayLabel(d.date, today), R.color.text, 15f, medium = true).apply { setPadding(0, 0, 0, 0) })
            when {
                d.outages == null -> card.addView(text("Графік ще не опубліковано", R.color.text_muted, 13f))
                d.outages.isEmpty() -> card.addView(text("Вимкнень не заплановано", R.color.green, 13f))
                else -> {
                    card.addView(DayBar(this).apply {
                        bind(d.date, d.outages)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
                    })
                    val total = d.outages.fold(Duration.ZERO) { acc, o -> acc + Duration.between(o.start, o.end) }
                    card.addView(text(d.outages.joinToString(", ") { Schedule.range(it) } +
                        " · ${Schedule.duration(total)}", R.color.red, 13f))
                }
            }
            otherDays.addView(card)
        }
    }

    private fun text(s: String, color: Int, size: Float, medium: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(col(color))
        if (medium) typeface = ResourcesCompat.getFont(this@MainActivity, R.font.eukraine_medium)
        setPadding(0, dp(2), 0, 0)
    }
}
