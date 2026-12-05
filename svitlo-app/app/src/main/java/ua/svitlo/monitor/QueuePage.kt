package ua.svitlo.monitor

import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/** Data shown on one carousel page. Each queue has its own instance; pages never share data. */
data class QueueState(
    val queue: String,
    val days: List<Day>?,
    val lastFetch: Long,
    val error: String? = null,
    val loading: Boolean = false,
)

/**
 * One queue page: the main-screen layout (page_queue.xml) bound to a [QueueState].
 * Static parts are re-rendered only when data or the current period changes; the clock bubble,
 * the countdown and the progress bar are updated every second by [tick].
 */
class QueuePage(val root: View) {
    private val ctx: Context = root.context
    val swipe: SwipeRefreshLayout = root.findViewById(R.id.swipe)
    val queueBtn: View = root.findViewById(R.id.queue_btn)
    private val queueNum: TextView = root.findViewById(R.id.queue_num)
    val settingsBtn: ImageButton = root.findViewById(R.id.btn_settings)
    private val dateText: TextView = root.findViewById(R.id.date_text)
    private val bulbView: StatusBulb = root.findViewById(R.id.status_icon_box)
    private val statusTitle: TextView = root.findViewById(R.id.status_title)
    private val statusSub: TextView = root.findViewById(R.id.status_sub)
    private val tileTotal: TextView = root.findViewById(R.id.tile_total)
    private val tileNext: TextView = root.findViewById(R.id.tile_next)
    private val error: TextView = root.findViewById(R.id.error_text)
    private val todayBar: DayBar = root.findViewById(R.id.today_bar)
    private val timeline: LinearLayout = root.findViewById(R.id.timeline)
    private val dayIndicator: View = root.findViewById(R.id.day_indicator)
    private val dayToday: TextView = root.findViewById(R.id.day_today)
    private val dayTomorrow: TextView = root.findViewById(R.id.day_tomorrow)
    private val dayContent: View = root.findViewById(R.id.day_content)
    private val dayDate: TextView = root.findViewById(R.id.day_date)
    private val daySwitch: View = root.findViewById(R.id.day_switch)
    private val histBtn: TextView = root.findViewById(R.id.hist_btn)
    private val histStripScroll: View = root.findViewById(R.id.hist_strip_scroll)
    private val histStrip: LinearLayout = root.findViewById(R.id.hist_strip)
    private val histBox: View = root.findViewById(R.id.hist_box)
    private val histCount: TextView = root.findViewById(R.id.hist_count)
    private val histVersions: VersionBar = root.findViewById(R.id.hist_versions)
    private val histDiff: LinearLayout = root.findViewById(R.id.hist_diff)

    // history mode: a strip of saved days, the versions of the picked day and what changed
    private var historyMode = false
    private var histDate: LocalDate? = null
    private var histVersion = -1          // -1 = the latest saved version

    /** 0 = today, 1 = tomorrow */
    private var selectedDay = 0
    private val meta: TextView = root.findViewById(R.id.meta_text)

    var state: QueueState? = null
        private set

    // live parts of the current period, refreshed every second
    private var currentSeg: Segment? = null
    private var countdown: TextView? = null
    private var progress: View? = null
    private var countdownLabel = ""
    private val showLight get() = Store(ctx).showLightHours
    private var pulse: ValueAnimator? = null
    private var renderedKey: String? = null
    private var renderedMinute = -1L
    private var animationsOn = true

    init {
        swipe.setColorSchemeColors(ctx.col(R.color.on_knob))
        swipe.setProgressBackgroundColorSchemeColor(ctx.col(R.color.on_track))
        timeline.clipChildren = false
        timeline.clipToPadding = false
        dayToday.setOnClickListener { selectDay(0) }
        dayTomorrow.setOnClickListener { selectDay(1) }
        histBtn.setOnClickListener { setHistory(!historyMode) }
        histVersions.onSelect = { i -> histVersion = i; swapContent(0f) { } }
        histDiff.background = ctx.rounded(ctx.col(R.color.surface), 18f)
        paintHistoryBtn()
        // keep the indicator on the selected half whenever the pill gets (re)laid out
        dayIndicator.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ ->
            if (r - l != or_ - ol) placeIndicator(animate = false)
        }
        paintSwitch()
    }

    // ---- today / tomorrow switch ----

    private fun placeIndicator(animate: Boolean) {
        val x = (dayIndicator.width * selectedDay).toFloat()
        dayIndicator.animate().cancel()
        if (animate) dayIndicator.animate().translationX(x).setDuration(260)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        else dayIndicator.translationX = x
    }

    private fun paintSwitch() {
        listOf(dayToday, dayTomorrow).forEachIndexed { i, v ->
            v.setTextColor(ctx.col(if (i == selectedDay) R.color.seg_on_text else R.color.text_muted))
        }
    }

    private fun selectDay(d: Int) {
        if (historyMode) {
            selectedDay = d
            paintSwitch(); placeIndicator(animate = true)
            setHistory(false)
            return
        }
        if (d == selectedDay) return
        val dir = if (d > selectedDay) 1f else -1f
        selectedDay = d
        paintSwitch()
        placeIndicator(animate = true)
        val shift = ctx.dp(24) * dir
        dayContent.animate().cancel()
        dayDate.animate().alpha(0f).setDuration(130).withEndAction {
            dayDate.animate().alpha(1f).setDuration(220).start()
        }.start()
        dayContent.animate().alpha(0f).translationX(-shift).setDuration(130)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                renderedKey = null
                render(ZonedDateTime.now(KYIV))
                dayContent.translationX = shift
                dayContent.animate().alpha(1f).translationX(0f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }.start()
    }

    // ---- history ----

    private fun paintHistoryBtn() {
        histBtn.background = ctx.rounded(ctx.col(if (historyMode) R.color.seg_on else R.color.surface), 17f)
        val c = ctx.col(if (historyMode) R.color.seg_on_text else R.color.text)
        histBtn.setTextColor(c)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(histBtn, android.content.res.ColorStateList.valueOf(c))
        // the pill steps back while history is open; tapping it returns to today / tomorrow
        daySwitch.animate().alpha(if (historyMode) 0.45f else 1f).setDuration(200).start()
    }

    private fun setHistory(on: Boolean) {
        if (on == historyMode) return
        historyMode = on
        if (on) {
            histDate = ZonedDateTime.now(KYIV).toLocalDate().plusDays(selectedDay.toLong())
            histVersion = -1
        }
        paintHistoryBtn()
        swapContent(0f) {
            histStripScroll.visibility = if (on) View.VISIBLE else View.GONE
            histBox.visibility = if (on) View.VISIBLE else View.GONE
        }
    }

    /** Fade the day content out, apply [change], re-render and fade back in (slide by [dir] if non-zero). */
    private fun swapContent(dir: Float, change: () -> Unit) {
        val shift = ctx.dp(24) * dir
        dayContent.animate().cancel()
        dayContent.animate().alpha(0f).translationX(-shift).setDuration(130)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                change()
                renderedKey = null
                render(ZonedDateTime.now(KYIV))
                dayContent.translationX = shift
                dayContent.animate().alpha(1f).translationX(0f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }.start()
    }

    private fun renderHistory(s: QueueState, now: ZonedDateTime) {
        val today = now.toLocalDate()
        s.days?.let { History.record(ctx, s.queue, it, if (s.lastFetch > 0) s.lastFetch else System.currentTimeMillis()) }
        val log = History.log(ctx, s.queue)
        val dates = (log.keys + today).toSortedSet().toList()
        val date = histDate?.takeIf { it in dates } ?: today
        histDate = date
        dayDate.visibility = View.INVISIBLE

        // strip of days
        histStrip.removeAllViews()
        var selView: View? = null
        dates.forEachIndexed { i, d ->
            val on = d == date
            val had = log[d]?.lastOrNull()?.outages?.isNotEmpty() == true
            val tile = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ctx.rounded(ctx.col(if (on) R.color.seg_on else R.color.surface), 12f)
                isClickable = true
                contentDescription = Schedule.dayLabel(d, today)
                setOnClickListener {
                    if (d != histDate) {
                        val dir = if (d.isAfter(histDate)) 1f else -1f
                        swapContent(dir) { histDate = d; histVersion = -1 }
                    }
                }
            }
            val fg = ctx.col(if (on) R.color.seg_on_text else R.color.text)
            val wrap = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            tile.addView(TextView(ctx).apply {
                text = Schedule.weekday(d); textSize = 11f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(if (on) fg else ctx.col(R.color.text_muted))
            }, LinearLayout.LayoutParams(wrap))
            tile.addView(TextView(ctx).apply {
                text = "%02d".format(d.dayOfMonth); textSize = 15f
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = ResourcesCompat.getFont(ctx, R.font.eukrainehead_medium)
                setTextColor(fg)
            }, LinearLayout.LayoutParams(wrap).apply { topMargin = ctx.dp(3) })
            tile.addView(View(ctx).apply {
                background = ctx.oval(ctx.col(R.color.red_dot))
                visibility = if (had) View.VISIBLE else View.INVISIBLE
            }, LinearLayout.LayoutParams(ctx.dp(4), ctx.dp(4)).apply { topMargin = ctx.dp(4) })
            histStrip.addView(tile, LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(58)).apply {
                if (i > 0) marginStart = ctx.dp(6)
            })
            if (on) selView = tile
        }
        selView?.let { v -> histStripScroll.post { (histStripScroll as android.widget.HorizontalScrollView)
            .smoothScrollTo((v.left - histStripScroll.width / 2 + v.width / 2).coerceAtLeast(0), 0) } }

        val versions = log[date].orEmpty()
        if (versions.isEmpty()) {
            todayBar.bind(date, null)
            histBox.visibility = View.GONE
            release(); currentSeg = null; countdown = null; progress = null
            timeline.removeAllViews()
            timeline.addView(text("За цей день немає збереженого графіка", R.color.text_muted, 15f).apply {
                setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            })
            return
        }
        histBox.visibility = View.VISIBLE
        val vi = if (histVersion in versions.indices) histVersion else versions.lastIndex
        val v = versions[vi]
        val outs = HistoryLog.toOutages(date, v.outages)
        todayBar.bind(date, outs)
        histCount.text = plural(versions.size, "версія", "версії", "версій")
        histVersions.set(versions.mapIndexed { i, x -> History.whenLabel(x, versions.getOrNull(i - 1)) }, vi)

        // what changed compared with the previous version
        histDiff.removeAllViews()
        val whenText = History.whenLabel(v, versions.getOrNull(vi - 1))
        if (vi == 0) {
            histDiff.addView(text("Перша збережена версія · $whenText", R.color.text_muted, 12f).apply { setPadding(0, 0, 0, 0) })
        } else {
            histDiff.addView(text("Версія від $whenText", R.color.text_muted, 12f).apply { setPadding(0, 0, 0, 0) })
            val (added, removed) = HistoryLog.diff(versions[vi - 1].outages, v.outages)
            added.forEach { (a, b) ->
                histDiff.addView(text("+ ${HistoryLog.label(a)}–${HistoryLog.label(b)} додано", R.color.red, 13f))
            }
            removed.forEach { (a, b) ->
                histDiff.addView(text("− ${HistoryLog.label(a)}–${HistoryLog.label(b)} скасовано", R.color.text_muted, 13f))
            }
        }

        // the list of that version; live countdown only for today's latest version
        val live = date == today && vi == versions.lastIndex
        val day = Day(date, outs, null, null)
        renderTimeline(day, date, listOf(day), if (live) now else date.minusDays(2).atStartOfDay(KYIV))
    }

    private fun plural(n: Int, one: String, few: String, many: String): String {
        val w = when {
            n % 10 == 1 && n % 100 != 11 -> one
            n % 10 in 2..4 && n % 100 !in 12..14 -> few
            else -> many
        }
        return "$n $w"
    }

    fun bind(s: QueueState) {
        val dataChanged = state?.let { it.queue != s.queue || it.days !== s.days || it.lastFetch != s.lastFetch } ?: true
        // a page reused for another queue starts again on "Сьогодні"
        if (state != null && state?.queue != s.queue && historyMode) {
            historyMode = false
            histStripScroll.visibility = View.GONE; histBox.visibility = View.GONE
            paintHistoryBtn()
        }
        if (state != null && state?.queue != s.queue && selectedDay != 0) {
            selectedDay = 0
            dayContent.animate().cancel(); dayContent.alpha = 1f; dayContent.translationX = 0f
            dayDate.animate().cancel(); dayDate.alpha = 1f
            paintSwitch()
            placeIndicator(animate = false)
        }
        state = s
        swipe.isRefreshing = s.loading
        if (s.error != null) {
            error.text = "Не вдалося оновити: ${s.error}." + if (s.days != null) " Показано збережений графік." else ""
            error.visibility = View.VISIBLE
        } else error.visibility = View.GONE
        if (dataChanged) renderedKey = null
        render(ZonedDateTime.now(KYIV))
    }

    /** Called every second while the page is attached and the screen is in the foreground. */
    fun tick(now: ZonedDateTime) {
        val key = keyFor(now)
        if (key != renderedKey) { render(now); return }
        val minute = now.toEpochSecond() / 60
        if (minute != renderedMinute) { renderStatus(now); renderedMinute = minute }
        todayBar.invalidate()                 // clock bubble with seconds
        updateLive(now)
    }

    fun setAnimationsEnabled(on: Boolean) {
        animationsOn = on
        bulbView.setAnimating(on)
        if (on) pulse?.let { if (it.isPaused) it.resume() else if (!it.isStarted) it.start() }
        else pulse?.pause()
    }

    fun release() {
        pulse?.cancel(); pulse = null
    }

    // ---- rendering ----

    private fun keyFor(now: ZonedDateTime): String {
        val s = state ?: return "none"
        val today = now.toLocalDate()
        val idx = s.days?.firstOrNull { it.date == today }?.outages?.let {
            Schedule.segments(today, Schedule.merged(s.days)).indexOfFirst { seg ->
                !now.isBefore(seg.start) && now.isBefore(seg.end)
            }
        } ?: -2
        return "${s.queue}|${s.lastFetch}|${System.identityHashCode(s.days)}|$today|$idx|$selectedDay|$showLight|$historyMode|$histDate|$histVersion|${History.revision}"
    }

    private fun render(now: ZonedDateTime) {
        val s = state ?: return
        val today = now.toLocalDate()
        dateText.text = Schedule.longDate(today)
        queueNum.text = s.queue
        queueBtn.contentDescription = "Черга ${s.queue}, змінити"
        renderStatus(now)
        renderedMinute = now.toEpochSecond() / 60
        if (historyMode) renderHistory(s, now) else {
            val date = today.plusDays(selectedDay.toLong())
            val day = s.days?.firstOrNull { it.date == date }
            dayDate.text = Schedule.dayLabel(date, today).substringAfter(", ")
            // today's date is already in the header: show it here only for tomorrow
            dayDate.visibility = if (selectedDay == 0) View.INVISIBLE else View.VISIBLE
            todayBar.bind(date, day?.outages)
            renderTimeline(day, date, s.days, now)
        }
        val fetched = if (s.lastFetch > 0) Schedule.hm(Instant.ofEpochMilli(s.lastFetch).atZone(KYIV)) else "—"
        val approved = s.days?.lastOrNull()?.approvedSince?.let { a ->
            val p = a.split(" ")
            if (p.size == 2) "${p[0].take(5)} о ${p[1]}" else a
        }
        meta.text = buildString {
            if (approved != null) append("Затверджено $approved\n")
            append("Перевірено о $fetched")
        }
        renderedKey = keyFor(now)
        updateLive(now)
    }

    private fun setIcon(st: Boolean?) {
        bulbView.state = st
    }

    private fun renderStatus(now: ZonedDateTime) {
        val list = state?.days
        val today = now.toLocalDate()
        if (list == null) {
            setIcon(null)
            statusTitle.text = "Немає даних"
            statusSub.text = "Потягніть вниз, щоб завантажити"
            statusSub.setTextColor(ctx.col(R.color.text_muted))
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
                statusSub.setTextColor(ctx.col(R.color.red))
            }
            !s.hasData -> {
                setIcon(null)
                statusTitle.text = "Немає даних"
                statusSub.text = "Графік ще не опубліковано"
                statusSub.setTextColor(ctx.col(R.color.text_muted))
            }
            else -> {
                setIcon(true)
                statusTitle.text = "Світло є"
                if (s.next != null) {
                    statusSub.text = "вимкнення через ${Schedule.duration(Duration.between(now, s.next.start))}"
                    statusSub.setTextColor(ctx.col(R.color.text_muted))
                } else {
                    statusSub.text = "вимкнень не заплановано"
                    statusSub.setTextColor(ctx.col(R.color.green))
                }
            }
        }
        val todayOut = list.firstOrNull { it.date == today }?.outages
        tileTotal.text = todayOut?.let { o ->
            Schedule.duration(o.fold(Duration.ZERO) { acc, x -> acc + Duration.between(x.start, x.end) })
        } ?: "—"
        tileNext.text = s.next?.let {
            Schedule.shortWhen(it.start, today)
        } ?: "—"
    }

    private fun renderTimeline(day: Day?, date: LocalDate, list: List<Day>?, now: ZonedDateTime) {
        release()
        currentSeg = null; countdown = null; progress = null
        timeline.removeAllViews()
        val outages = day?.outages
        if (outages == null) {
            timeline.addView(text("Графік ще не опубліковано", R.color.text_muted, 15f).apply {
                setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            })
            return
        }
        val all = Schedule.segments(day.date, Schedule.merged(list.orEmpty()))
        // setting "Години зі світлом" off: list only the outages (the day scale above stays full)
        val segs = if (showLight) all else all.filter { it.off }
        if (segs.isEmpty()) {
            timeline.addView(text("Вимкнень не заплановано", R.color.green, 15f).apply {
                setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            })
            return
        }
        segs.forEachIndexed { i, seg ->
            val current = !now.isBefore(seg.start) && now.isBefore(seg.end)
            val outageNext = all.getOrNull(all.indexOf(seg) + 1)?.off == true
            timeline.addView(timelineRow(seg, day.date, current, i == segs.lastIndex, now, outageNext))
        }
    }

    private fun timelineRow(seg: Segment, date: LocalDate, current: Boolean, last: Boolean, now: ZonedDateTime,
                            outageNext: Boolean): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        val dotColor = ctx.col(if (seg.off) R.color.red_dot else R.color.green_dot)

        val left = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ctx.dp(20), LinearLayout.LayoutParams.MATCH_PARENT)
        }
        if (current && seg.off) {
            // active outage: a red dot that slowly pulses with a soft red glow
            val box = FrameLayout(ctx).apply {
                clipChildren = false
                layoutParams = LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20))
            }
            val glow = View(ctx).apply { background = ctx.oval(dotColor); alpha = 0f }
            val dot = View(ctx).apply { background = ctx.oval(dotColor) }
            box.addView(glow, FrameLayout.LayoutParams(ctx.dp(14), ctx.dp(14), Gravity.CENTER))
            box.addView(dot, FrameLayout.LayoutParams(ctx.dp(14), ctx.dp(14), Gravity.CENTER))
            left.addView(box)
            pulse = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2400
                repeatCount = ValueAnimator.INFINITE
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    glow.scaleX = 1f + 1.1f * f
                    glow.scaleY = 1f + 1.1f * f
                    glow.alpha = 0.45f * (1f - f)
                    val breathe = 1f + 0.08f * kotlin.math.sin(f * Math.PI).toFloat()
                    dot.scaleX = breathe; dot.scaleY = breathe
                }
                if (animationsOn) start()
            }
        } else {
            val dotSize = if (current) 20 else 12
            left.addView(View(ctx).apply {
                background = if (current) ctx.oval(dotColor, ctx.col(R.color.green_soft), 4f) else ctx.oval(dotColor)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(dotSize), ctx.dp(dotSize)).apply {
                    topMargin = ctx.dp(if (current) 0 else 4)
                }
            })
        }
        if (!last) left.addView(View(ctx).apply {
            setBackgroundColor(ctx.col(R.color.line))
            layoutParams = LinearLayout.LayoutParams(ctx.dp(2), 0, 1f)
        })
        row.addView(left)

        val right = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(12), 0, 0, if (last) 0 else ctx.dp(18))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        right.addView(text("${Schedule.hm(seg.start)} – ${Schedule.endLabel(seg.end, date)}", R.color.text, 15f,
            medium = current).apply { setPadding(0, 0, 0, 0) })
        val len = Schedule.duration(Duration.between(seg.start, seg.end))
        right.addView(text(if (seg.off) "Вимкнення · $len" else "Світло є", if (seg.off) R.color.red else R.color.green, 13f))
        if (current) {
            currentSeg = seg
            // countdown to the end of the period: until power is back, or until the next outage
            if (seg.off || outageNext) {
                countdownLabel = if (seg.off) "До ввімкнення: " else "До вимкнення: "
                countdown = text("", R.color.text, 13f).also { right.addView(it) }
            }
            val track = LinearLayout(ctx).apply {
                background = ctx.rounded(ctx.col(R.color.line), 3f)
                weightSum = 1f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ctx.dp(6)).apply {
                    topMargin = ctx.dp(8)
                }
            }
            progress = View(ctx).apply {
                background = ctx.rounded(dotColor, 3f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.02f)
            }
            track.addView(progress)
            right.addView(track)
        }
        row.addView(right)
        return row
    }

    /** Countdown "До ввімкнення: HH:MM:SS" and the progress bar of the current period. */
    private fun updateLive(now: ZonedDateTime) {
        val seg = currentSeg ?: return
        countdown?.text = countdownLabel + QueueList.hms(Duration.between(now, seg.end).seconds)
        progress?.let { v ->
            val frac = Duration.between(seg.start, now).seconds.toFloat() /
                Duration.between(seg.start, seg.end).seconds.coerceAtLeast(1)
            val lp = v.layoutParams as LinearLayout.LayoutParams
            val w = frac.coerceIn(0.02f, 1f)
            if (kotlin.math.abs(lp.weight - w) > 0.001f) { lp.weight = w; v.layoutParams = lp }
        }
    }


    private fun text(s: String, color: Int, size: Float, medium: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(ctx.col(color))
        if (medium) typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)
        setPadding(0, ctx.dp(2), 0, 0)
    }
}
