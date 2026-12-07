package ua.svitlo.monitor

import android.app.Activity
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.NestedScrollView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * «Тривоги»: map of Ukraine on top, then only Ivano-Frankivsk oblast — its current state,
 * today's alerts on the same day scale as the power page, and the list of periods.
 */
class AlertsPage(private val act: Activity, private val scope: CoroutineScope) {
    private val store = Store(act)
    private val font = { id: Int -> ResourcesCompat.getFont(act, id) }

    val root = SwipeRefreshLayout(act)
    private val col = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(24))
    }
    private val subtitle = text("", R.color.text_muted, 12f)
    private val map = UaMapView(act)
    private val legend = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val statusDot = View(act)
    private val statusGlow = FrameLayout(act)
    private val statusText = text("", R.color.text_muted, 13f)
    private val dayTitle = text("Івано-Франківська обл.\nсьогодні", R.color.text, 15f, medium = true)
    private val daySummary = text("", R.color.text_muted, 13f)
    private val bar = DayBar(act)
    private val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val keyBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val errorText = text("", R.color.red, 13f)

    private var active: List<AlertItem> = emptyList()
    private var history: List<AlertItem> = emptyList()
    private var job: Job? = null
    private var lastMinute = -1L

    init {
        root.setColorSchemeColors(act.col(R.color.text))
        root.setProgressBackgroundColorSchemeColor(act.col(R.color.surface))
        root.setOnRefreshListener { refresh(force = true) }
        val scroll = NestedScrollView(act).apply { isFillViewport = true }
        scroll.addView(col)
        root.addView(scroll)

        // header
        col.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(4), act.dp(4), act.dp(4), 0)
            addView(TextView(act).apply {
                text = "Тривоги"; textSize = 22f; typeface = font(R.font.eukrainehead_bold)
                setTextColor(act.col(R.color.text))
            })
            addView(subtitle.apply { setPadding(0, 0, 0, 0) })
        })

        col.addView(errorText.apply { visibility = View.GONE; setPadding(act.dp(4), act.dp(8), act.dp(4), 0) })
        col.addView(keyBox, lp(top = 12))

        // map card
        col.addView(card().apply {
            addView(map, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(legend, lp(top = 10))
        }, lp(top = 12))

        // Ivano-Frankivsk now
        col.addView(card().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            statusGlow.addView(statusDot, FrameLayout.LayoutParams(act.dp(22), act.dp(22), Gravity.CENTER))
            addView(statusGlow, LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(act.dp(14), 0, 0, 0)
                addView(text("Івано-Франківська обл.", R.color.text, 16f, medium = true).apply { setPadding(0, 0, 0, 0) })
                addView(statusText)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, lp(top = 12))

        // today: title + summary, the day scale, the periods
        col.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(act.dp(4), 0, act.dp(4), 0)
            addView(dayTitle.apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(daySummary.apply { gravity = Gravity.END; setPadding(act.dp(12), act.dp(2), 0, 0) })
        }, lp(top = 18))
        col.addView(bar, lp(top = 12))
        col.addView(list, lp(top = 16).apply { marginStart = act.dp(4) })

        col.addView(text("Дані: alerts.in.ua · карта © OpenStreetMap", R.color.text_muted, 11f).apply {
            gravity = Gravity.CENTER; alpha = 0.8f
        }, lp(top = 24))

        loadCached()
        render(ZonedDateTime.now(KYIV))
    }

    // ---- data ----

    private fun loadCached() {
        active = store.alertsActive?.let { runCatching { Alerts.parse(it) }.getOrNull() } ?: emptyList()
        history = store.alertsHistory?.let { runCatching { Alerts.parse(it) }.getOrNull() } ?: emptyList()
    }

    /** Active alerts at most every 30 s, the oblast history every 3 min (API limits). */
    fun refresh(force: Boolean = false) {
        val token = store.alertsToken
        if (token.isBlank()) { root.isRefreshing = false; render(ZonedDateTime.now(KYIV)); return }
        if (job?.isActive == true) return
        val now = System.currentTimeMillis()
        val needActive = force || now - store.alertsActiveAt > 30_000
        val needHistory = force && now - store.alertsHistoryAt > 60_000 || now - store.alertsHistoryAt > 180_000
        if (!needActive && !needHistory) { root.isRefreshing = false; return }
        job = scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    if (needActive) store.alertsActive = Alerts.fetchActive(token)
                    if (needHistory) store.alertsHistory = Alerts.fetchHistory(token)
                }.exceptionOrNull()
            }
            root.isRefreshing = false
            errorText.text = err?.let { it.message ?: it.javaClass.simpleName } ?: ""
            errorText.visibility = if (err == null) View.GONE else View.VISIBLE
            loadCached()
            render(ZonedDateTime.now(KYIV))
        }
    }

    /** Called every second while visible. */
    fun tick(now: ZonedDateTime) {
        val minute = now.toEpochSecond() / 60
        if (minute != lastMinute) render(now)
        if (now.second % 30 == 0) refresh()
    }

    // ---- view ----

    private fun render(now: ZonedDateTime) {
        lastMinute = now.toEpochSecond() / 60
        val updated = store.alertsActiveAt
        val dateStr = DATE.format(now).replaceFirstChar { it.titlecase(UK) }
        subtitle.text = if (updated > 0)
            "$dateStr · оновлено " + Schedule.hm(ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(updated), KYIV))
        else dateStr

        renderKeyBox()
        val regions = Alerts.regions(active)
        map.bind(regions)
        renderLegend(regions)

        val ifAll = Alerts.ifAlerts(active, history)
        val ifActive = ifAll.filter { it.end == null }
        val since = ifActive.minOfOrNull { it.start }
        val glowColor: Int
        if (store.alertsToken.isBlank() && active.isEmpty()) {
            statusText.text = "Немає даних"
            statusText.setTextColor(act.col(R.color.text_muted))
            glowColor = act.col(R.color.off_border)
        } else if (since != null) {
            val where = ifActive.filter { it.level != "oblast" }.map { it.title }.distinct()
            statusText.text = "Повітряна тривога · " + Schedule.duration(Duration.between(since, now)) +
                if (where.isNotEmpty() && ifActive.none { it.level == "oblast" }) "\n" + where.joinToString(", ") else ""
            statusText.setTextColor(act.col(R.color.red))
            glowColor = act.col(R.color.red_dot)
        } else {
            val lastEnd = ifAll.mapNotNull { it.end }.maxOrNull()
            statusText.text = "Тривоги немає" + (lastEnd?.let { " · відбій " + whenLabel(it, now) } ?: "")
            statusText.setTextColor(act.col(R.color.green))
            glowColor = act.col(R.color.green_dot)
        }
        statusDot.background = act.oval(glowColor)
        statusGlow.background = act.oval(androidx.core.graphics.ColorUtils.setAlphaComponent(glowColor, 50))

        val today = now.toLocalDate()
        val periods = Alerts.periods(ifAll, today, now)
        bar.bind(today, periods)
        val total = periods.fold(Duration.ZERO) { acc, o -> acc + Duration.between(o.start, o.end) }
        daySummary.text = if (periods.isEmpty()) "без тривог"
            else "${periods.size} ${plural(periods.size, "тривога", "тривоги", "тривог")} · ${Schedule.duration(total)}"

        list.removeAllViews()
        if (periods.isEmpty()) {
            list.addView(text(if (history.isEmpty() && store.alertsToken.isBlank()) "Немає даних" else "Сьогодні тривог не було",
                if (history.isEmpty() && store.alertsToken.isBlank()) R.color.text_muted else R.color.green, 15f))
        }
        val ongoing = since != null
        periods.forEachIndexed { i, o ->
            val live = ongoing && i == periods.lastIndex
            list.addView(periodRow(o, live, i == periods.lastIndex))
        }
    }

    private fun whenLabel(t: ZonedDateTime, now: ZonedDateTime): String =
        if (t.toLocalDate() == now.toLocalDate()) "о " + Schedule.hm(t)
        else t.format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", UK))

    private fun periodRow(o: Outage, live: Boolean, last: Boolean): View {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(act.dp(20), LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val dotSize = if (live) 20 else 12
        left.addView(View(act).apply {
            background = if (live) act.oval(act.col(R.color.red_dot), act.col(R.color.red_soft), 4f)
                else act.oval(act.col(R.color.red_dot))
            layoutParams = LinearLayout.LayoutParams(act.dp(dotSize), act.dp(dotSize)).apply {
                topMargin = act.dp(if (live) 0 else 4)
            }
        })
        if (!last) left.addView(View(act).apply {
            setBackgroundColor(act.col(R.color.line))
            layoutParams = LinearLayout.LayoutParams(act.dp(2), 0, 1f)
        })
        row.addView(left)
        val right = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(12), 0, 0, if (last) 0 else act.dp(18))
        }
        right.addView(text(Schedule.hm(o.start) + " – " + (if (live) "триває" else Schedule.hm(o.end)),
            R.color.text, 15f, medium = live).apply { setPadding(0, 0, 0, 0) })
        right.addView(text("Тривога · " + Schedule.duration(Duration.between(o.start, o.end)), R.color.red, 13f))
        row.addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun renderLegend(regions: Map<String, RegionState>) {
        legend.removeAllViews()
        val items = ArrayList<Pair<Int, String>>()
        items += R.color.alert_fill to "тривога"
        if (regions.values.any { it.partial && !it.airRaid }) items += -1 to "частково"
        if (regions.values.any { Threat.MISSILE in it.threats }) items += R.color.missile to "ракети"
        if (regions.values.any { Threat.DRONE in it.threats }) items += R.color.drone to "ударні БпЛА"
        if (regions.values.any { it.shelling }) items += R.color.shell_fill to "артобстріл"
        var line: LinearLayout? = null
        items.forEachIndexed { i, (c, label) ->
            if (i % 3 == 0) line = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (i == 0) 0 else act.dp(6), 0, 0)
            }.also { legend.addView(it) }
            val dotColor = if (c == -1) androidx.core.graphics.ColorUtils.setAlphaComponent(act.col(R.color.alert_fill), 120)
                else act.col(c)
            line!!.addView(View(act).apply { background = act.oval(dotColor) },
                LinearLayout.LayoutParams(act.dp(10), act.dp(10)).apply { marginEnd = act.dp(6) })
            line!!.addView(text(label, R.color.text_muted, 13f).apply { setPadding(0, 0, act.dp(14), 0) })
        }
    }

    private fun renderKeyBox() {
        keyBox.removeAllViews()
        if (store.alertsToken.isNotBlank()) { keyBox.visibility = View.GONE; return }
        keyBox.visibility = View.VISIBLE
        keyBox.addView(card().apply {
            addView(text("Потрібен ключ alerts.in.ua", R.color.text, 15f, medium = true).apply { setPadding(0, 0, 0, 0) })
            addView(text("Отримайте безкоштовний ключ на alerts.in.ua і введіть його тут. Він зберігається лише на цьому телефоні.",
                R.color.text_muted, 13f).apply { setPadding(0, act.dp(4), 0, 0) })
            addView(TextView(act).apply {
                text = "Ввести ключ"; textSize = 14f; typeface = font(R.font.eukraine_medium)
                setTextColor(act.col(R.color.seg_on_text)); gravity = Gravity.CENTER
                background = act.rounded(act.col(R.color.seg_on), 14f)
                setPadding(act.dp(16), act.dp(10), act.dp(16), act.dp(10))
                setOnClickListener { promptKey(act) { refresh(force = true) } }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = act.dp(12)
            })
        })
    }

    private fun card() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = act.rounded(act.col(R.color.surface), 24f)
        setPadding(act.dp(14), act.dp(14), act.dp(14), act.dp(14))
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = act.dp(top) }

    private fun text(s: String, color: Int, size: Float, medium: Boolean = false) = TextView(act).apply {
        text = s
        textSize = size
        setTextColor(act.col(color))
        if (medium) typeface = font(R.font.eukraine_medium)
        setPadding(0, act.dp(2), 0, 0)
    }

    companion object {
        private val UK = Locale.forLanguageTag("uk")
        private val DATE = DateTimeFormatter.ofPattern("EEE, d MMMM", UK)

        fun plural(n: Int, one: String, few: String, many: String): String {
            val m10 = n % 10; val m100 = n % 100
            return when {
                m10 == 1 && m100 != 11 -> one
                m10 in 2..4 && m100 !in 12..14 -> few
                else -> many
            }
        }

        /** Dialog to enter or change the alerts.in.ua token. */
        fun promptKey(act: Activity, done: () -> Unit) {
            val store = Store(act)
            val input = EditText(act).apply {
                setText(store.alertsToken)
                hint = "Ключ API"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                isSingleLine = true
                textSize = 14f
            }
            val box = FrameLayout(act).apply {
                setPadding(act.dp(24), act.dp(8), act.dp(24), 0)
                addView(input)
            }
            MaterialAlertDialogBuilder(act)
                .setTitle("Ключ тривог")
                .setMessage("Ключ від alerts.in.ua. Зберігається лише на цьому телефоні.")
                .setView(box)
                .setNegativeButton("Скасувати", null)
                .setNeutralButton("Видалити") { _, _ -> store.alertsToken = ""; done() }
                .setPositiveButton("Зберегти") { _, _ -> store.alertsToken = input.text.toString(); done() }
                .showStyled(act)
        }
    }
}
