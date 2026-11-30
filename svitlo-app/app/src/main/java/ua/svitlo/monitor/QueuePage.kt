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
    private val iconBox: FrameLayout = root.findViewById(R.id.status_icon_box)
    private val icon: ImageView = root.findViewById(R.id.status_icon)
    private val statusTitle: TextView = root.findViewById(R.id.status_title)
    private val statusSub: TextView = root.findViewById(R.id.status_sub)
    private val tileTotal: TextView = root.findViewById(R.id.tile_total)
    private val tileNext: TextView = root.findViewById(R.id.tile_next)
    private val error: TextView = root.findViewById(R.id.error_text)
    private val todayBar: DayBar = root.findViewById(R.id.today_bar)
    private val timeline: LinearLayout = root.findViewById(R.id.timeline)
    private val otherDays: LinearLayout = root.findViewById(R.id.other_days)
    private val meta: TextView = root.findViewById(R.id.meta_text)

    var state: QueueState? = null
        private set

    // live parts of the current period, refreshed every second
    private var currentSeg: Segment? = null
    private var countdown: TextView? = null
    private var progress: View? = null
    private var pulse: ValueAnimator? = null
    private var renderedKey: String? = null
    private var renderedMinute = -1L
    private var animationsOn = true

    init {
        swipe.setColorSchemeColors(ctx.col(R.color.on_knob))
        swipe.setProgressBackgroundColorSchemeColor(ctx.col(R.color.on_track))
        timeline.clipChildren = false
        timeline.clipToPadding = false
    }

    fun bind(s: QueueState) {
        val dataChanged = state?.let { it.queue != s.queue || it.days !== s.days || it.lastFetch != s.lastFetch } ?: true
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
        return "${s.queue}|${s.lastFetch}|${System.identityHashCode(s.days)}|$today|$idx"
    }

    private fun render(now: ZonedDateTime) {
        val s = state ?: return
        val today = now.toLocalDate()
        dateText.text = Schedule.longDate(today)
        queueNum.text = s.queue
        queueBtn.contentDescription = "Черга ${s.queue}, змінити"
        renderStatus(now)
        renderedMinute = now.toEpochSecond() / 60
        val todayDay = s.days?.firstOrNull { it.date == today }
        todayBar.bind(today, todayDay?.outages)
        renderTimeline(todayDay, s.days, now)
        renderOtherDays(s.days, today)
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
        val (bg, tint, res) = when (st) {
            false -> Triple(R.color.red_soft, R.color.red_dot, R.drawable.ic_bulb_off)
            true -> Triple(R.color.green_soft, R.color.green_dot, R.drawable.ic_bulb_on)
            null -> Triple(R.color.tile, R.color.text_muted, R.drawable.ic_bulb_on)
        }
        iconBox.background = ctx.oval(ctx.col(bg))
        icon.setImageResource(res)
        icon.setColorFilter(ctx.col(tint))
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
            if (it.start.toLocalDate() == today) Schedule.hm(it.start) else Schedule.whenLabel(it.start, today)
        } ?: "—"
    }

    private fun renderTimeline(day: Day?, list: List<Day>?, now: ZonedDateTime) {
        release()
        currentSeg = null; countdown = null; progress = null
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
            if (seg.off) countdown = text("", R.color.text, 13f).also { right.addView(it) }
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
        countdown?.text = "До ввімкнення: " + QueueList.hms(Duration.between(now, seg.end).seconds)
        progress?.let { v ->
            val frac = Duration.between(seg.start, now).seconds.toFloat() /
                Duration.between(seg.start, seg.end).seconds.coerceAtLeast(1)
            val lp = v.layoutParams as LinearLayout.LayoutParams
            val w = frac.coerceIn(0.02f, 1f)
            if (kotlin.math.abs(lp.weight - w) > 0.001f) { lp.weight = w; v.layoutParams = lp }
        }
    }


    private fun renderOtherDays(list: List<Day>?, today: LocalDate) {
        otherDays.removeAllViews()
        val future = list.orEmpty().filter { it.date.isAfter(today) }.toMutableList()
        if (future.none { it.date == today.plusDays(1) }) future.add(0, Day(today.plusDays(1), null, null, null))
        for (d in future) {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = ctx.rounded(ctx.col(R.color.surface), 20f)
                setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(16))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(16) }
            }
            val pending = d.outages == null
            if (pending) {
                // no schedule yet: flat, faded card that reads as inactive
                card.background = ctx.rounded(0, 20f, ctx.col(R.color.line), 1f)
                card.alpha = 0.6f
            }
            card.addView(text(Schedule.dayLabel(d.date, today), if (pending) R.color.text_muted else R.color.text,
                15f, medium = true).apply { setPadding(0, 0, 0, 0) })
            when {
                pending -> card.addView(text("Графік ще не опубліковано", R.color.text_muted, 13f))
                d.outages.isEmpty() -> card.addView(text("Вимкнень не заплановано", R.color.green, 13f))
                else -> {
                    card.addView(DayBar(ctx).apply {
                        bind(d.date, d.outages)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) }
                    })
                    val total = d.outages.fold(Duration.ZERO) { acc, o -> acc + Duration.between(o.start, o.end) }
                    card.addView(text(d.outages.joinToString(", ") { Schedule.range(it) } +
                        " · ${Schedule.duration(total)}", R.color.red, 13f))
                }
            }
            otherDays.addView(card)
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
