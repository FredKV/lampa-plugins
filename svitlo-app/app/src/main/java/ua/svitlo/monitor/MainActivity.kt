package ua.svitlo.monitor

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var statusCard: MaterialCardView
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var daysBox: LinearLayout
    private lateinit var meta: TextView
    private lateinit var error: TextView
    private lateinit var btnExact: MaterialButton
    private lateinit var btnBattery: MaterialButton
    private lateinit var intervalRow: View
    private var days: List<Day>? = null
    private var ticker: Job? = null

    private val leadOptions = listOf(0 to "Не нагадувати", 15 to "За 15 хв", 30 to "За 30 хв", 60 to "За 1 год", 120 to "За 2 год")

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)
        Notifier.createChannels(this)

        swipe = findViewById(R.id.swipe)
        statusCard = findViewById(R.id.status_card)
        statusTitle = findViewById(R.id.status_title)
        statusSub = findViewById(R.id.status_sub)
        daysBox = findViewById(R.id.days_container)
        meta = findViewById(R.id.meta_text)
        error = findViewById(R.id.error_text)
        btnExact = findViewById(R.id.btn_exact)
        btnBattery = findViewById(R.id.btn_battery)
        intervalRow = findViewById(R.id.monitor_interval_row)

        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.brand))
        swipe.setOnRefreshListener { refresh() }

        setupQueueSpinner()
        setupSettings()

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
        btnExact.visibility = if (Alarms.canExact(this)) View.GONE else View.VISIBLE
        updateMonitorUi()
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

    private fun setupQueueSpinner() {
        val spinner = findViewById<Spinner>(R.id.queue_spinner)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            Api.QUEUES.map { "черга $it" })
        spinner.setSelection(Api.QUEUES.indexOf(store.queue).coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val q = Api.QUEUES[pos]
                if (q != store.queue) {
                    store.queue = q
                    days = store.cachedDays()
                    render()
                    refresh()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun setupSettings() {
        val lead = findViewById<Spinner>(R.id.lead_spinner)
        lead.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, leadOptions.map { it.second })
        lead.setSelection(leadOptions.indexOfFirst { it.first == store.leadMinutes }.coerceAtLeast(0))
        lead.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val m = leadOptions[pos].first
                if (m != store.leadMinutes) {
                    store.leadMinutes = m
                    days?.let { Alarms.reschedule(this@MainActivity, it) }
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        findViewById<MaterialSwitch>(R.id.switch_off).apply {
            isChecked = store.notifyOff
            setOnCheckedChangeListener { _, c -> store.notifyOff = c }
        }
        findViewById<MaterialSwitch>(R.id.switch_restore).apply {
            isChecked = store.notifyRestore
            setOnCheckedChangeListener { _, c -> store.notifyRestore = c }
        }
        findViewById<MaterialSwitch>(R.id.switch_changes).apply {
            isChecked = store.notifyChanges
            setOnCheckedChangeListener { _, c -> store.notifyChanges = c }
        }
        val intervals = listOf(5, 10)
        val intervalSpinner = findViewById<Spinner>(R.id.monitor_interval)
        intervalSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            intervals.map { "кожні $it хв" })
        intervalSpinner.setSelection(intervals.indexOf(store.monitorInterval).coerceAtLeast(0))
        intervalSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val m = intervals[pos]
                if (m != store.monitorInterval) {
                    store.monitorInterval = m
                    if (store.monitorEnabled) MonitorService.start(this@MainActivity)
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        findViewById<MaterialSwitch>(R.id.switch_monitor).apply {
            isChecked = store.monitorEnabled
            setOnCheckedChangeListener { _, c ->
                store.monitorEnabled = c
                if (c) {
                    if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this@MainActivity)) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    MonitorService.start(this@MainActivity)
                } else {
                    MonitorService.stop(this@MainActivity)
                }
                updateMonitorUi()
            }
        }
        btnBattery.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        btnExact.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun updateMonitorUi() {
        val on = store.monitorEnabled
        intervalRow.visibility = if (on) View.VISIBLE else View.GONE
        val ignoring = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        btnBattery.visibility = if (on && !ignoring) View.VISIBLE else View.GONE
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
        val list = days
        val now = ZonedDateTime.now(KYIV)
        val today = now.toLocalDate()
        if (list == null) {
            setCard(null)
            statusTitle.text = "Немає даних"
            statusSub.text = "Потягніть вниз, щоб завантажити графік"
            daysBox.removeAllViews()
            meta.text = ""
            return
        }
        val s = Schedule.status(list, now)
        when {
            s.current != null -> {
                setCard(false)
                statusTitle.text = "Світла немає"
                statusSub.text = "За графіком до ${Schedule.whenLabel(s.current.end, today)} " +
                    "(ще ${Schedule.duration(Duration.between(now, s.current.end))})"
            }
            !s.hasData -> {
                setCard(null)
                statusTitle.text = "Немає даних"
                statusSub.text = "Графік для черги ${store.queue} ще не опубліковано"
            }
            else -> {
                setCard(true)
                statusTitle.text = "Світло є"
                statusSub.text = s.next?.let {
                    "Наступне вимкнення ${Schedule.whenLabel(it.start, today)}–${Schedule.hm(it.end)} " +
                        "(через ${Schedule.duration(Duration.between(now, it.start))})"
                } ?: "Вимкнень за графіком не заплановано"
            }
        }

        daysBox.removeAllViews()
        val visible = list.filter { !it.date.isBefore(today) }
        if (visible.isEmpty()) {
            daysBox.addView(text("На сьогодні графік ще не опубліковано", R.color.text_muted, 15f))
        }
        for (d in visible) daysBox.addView(dayView(d, today))

        val last = list.lastOrNull()
        val fetched = if (store.lastFetch > 0)
            SimpleDateFormat("dd.MM HH:mm", Locale("uk")).format(Date(store.lastFetch)) else "—"
        meta.text = buildString {
            last?.approvedSince?.let { append("Графік затверджено: $it\n") }
            last?.createdAt?.let { append("Створено: $it\n") }
            append("Перевірено: $fetched")
        }
    }

    private fun setCard(on: Boolean?) {
        val color = when (on) {
            true -> R.color.power_on_soft
            false -> R.color.power_off_soft
            null -> R.color.track
        }
        statusCard.setCardBackgroundColor(ContextCompat.getColor(this, color))
    }

    private fun dayView(d: Day, today: LocalDate): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        box.addView(text(Schedule.dayLabel(d.date, today), R.color.text, 18f).apply {
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.eukrainehead_medium)
        })
        box.addView(DayBar(this).apply {
            bind(d)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        })
        when {
            d.outages == null -> box.addView(text("Немає даних для черги ${store.queue}", R.color.text_muted, 15f))
            d.outages.isEmpty() -> box.addView(text("Вимкнень не заплановано", R.color.power_on, 15f))
            else -> {
                val total = d.outages.fold(Duration.ZERO) { acc, o -> acc + Duration.between(o.start, o.end) }
                for (o in d.outages) {
                    box.addView(text("⚡ ${Schedule.range(o)}  ·  ${Schedule.duration(Duration.between(o.start, o.end))}",
                        R.color.power_off, 16f))
                }
                box.addView(text("Разом без світла: ${Schedule.duration(total)}", R.color.text_muted, 13f))
            }
        }
        return box
    }

    private fun text(s: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(ContextCompat.getColor(this@MainActivity, color))
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, 0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
