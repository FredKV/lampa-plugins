package ua.svitlo.monitor

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.materialswitch.MaterialSwitch

/** Notification & app settings, opened from the gear on the main screen. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var root: LinearLayout
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(col(R.color.bg))
            addView(root)
        })
        applySystemBars()
        build()
    }

    override fun onResume() {
        super.onResume()
        build() // permissions may have changed in system settings
    }

    private fun build() {
        root.removeAllViews()

        // Header
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageButton(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(col(R.color.text))
                background = oval(col(R.color.surface))
                contentDescription = "Назад"
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { finish() }
            })
            addView(TextView(this@SettingsActivity).apply {
                text = "Сповіщення"
                textSize = 22f
                typeface = font(R.font.eukrainehead_bold)
                setTextColor(col(R.color.text))
                setPadding(dp(12), 0, 0, 0)
            })
        })

        // Outage
        section("Вимкнення світла")
        card {
            val chips = segmented(listOf("15 хв", "30 хв", "1 год", "2 год"),
                listOf(15, 30, 60, 120).indexOf(store.leadMinutes).coerceAtLeast(1), outlined = true) { i ->
                store.leadMinutes = listOf(15, 30, 60, 120)[i]
                rearm()
            }
            chips.visibility = if (store.remindEnabled) View.VISIBLE else View.GONE
            chips.setPadding(0, 0, 0, dp(12))
            addView(switchRow("Нагадати заздалегідь", "Звук «вимкнення»", store.remindEnabled) { on ->
                store.remindEnabled = on
                chips.visibility = if (on) View.VISIBLE else View.GONE
                rearm()
            })
            addView(chips)
            addView(divider())
            addView(switchRow("Коли світло вимкнули", "Звук «вимкнення»", store.notifyOff,
                play = { Notifier.playSound(this@SettingsActivity, false) }) { store.notifyOff = it })
        }

        section("Увімкнення світла")
        card {
            addView(switchRow("Коли світло з'явилося", "Звук «увімкнення»", store.notifyRestore,
                play = { Notifier.playSound(this@SettingsActivity, true) }) { store.notifyRestore = it })
        }

        section("Коли сповіщати")
        card {
            val quietSub = "${hm(store.quietStart)} – ${hm(store.quietEnd)} · без звуку · змінити"
            val quietRow = switchRow("Тихі години", quietSub, store.quietEnabled) { store.quietEnabled = it }
            quietRow.findViewWithTag<TextView>("sub").apply {
                setTextColor(col(R.color.text))
                setOnClickListener { pickQuiet() }
            }
            addView(quietRow)
            addView(divider())
            addView(switchRow("Зміни графіка", "Коли обленерго оновило графік", store.notifyChanges) {
                store.notifyChanges = it
            })
            addView(divider())
            val monitorExtra = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(12))
                visibility = if (store.monitorEnabled) View.VISIBLE else View.GONE
                addView(segmented(listOf("кожні 5 хв", "кожні 10 хв"),
                    if (store.monitorInterval == 10) 1 else 0, outlined = true) { i ->
                    store.monitorInterval = if (i == 1) 10 else 5
                    MonitorService.start(this@SettingsActivity)
                })
                val pm = getSystemService(PowerManager::class.java)
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    addView(linkButton("Не обмежувати батарею для застосунку") {
                        try {
                            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:$packageName")))
                        } catch (_: Exception) {
                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    })
                }
            }
            addView(switchRow("Частий моніторинг", "Стан світла постійно у шторці", store.monitorEnabled) { on ->
                store.monitorEnabled = on
                monitorExtra.visibility = if (on) View.VISIBLE else View.GONE
                if (on) {
                    if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this@SettingsActivity)) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    MonitorService.start(this@SettingsActivity)
                } else MonitorService.stop(this@SettingsActivity)
            })
            addView(monitorExtra)
        }

        if (!Alarms.canExact(this) || (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this))) {
            section("Дозволи")
            card {
                setPadding(dp(18), dp(10), dp(18), dp(10))
                if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this@SettingsActivity)) {
                    addView(linkButton("Дозволити сповіщення") {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    })
                }
                if (!Alarms.canExact(this@SettingsActivity) && Build.VERSION.SDK_INT >= 31) {
                    addView(linkButton("Дозволити точні нагадування") {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")))
                    })
                }
            }
        }

        section("Тема")
        root.addView(segmented(listOf("Як у системі", "Світла", "Темна"), store.theme, outlined = false) { i ->
            store.theme = i
            ThemeMode.apply(i)
        })

        root.addView(TextView(this).apply {
            text = "Шрифт e-Ukraine © Мінцифри, ліцензія CC BY 4.0.\nДані: svitlo.oe.if.ua"
            textSize = 12f
            setTextColor(col(R.color.text_muted))
            setPadding(dp(4), dp(24), dp(4), 0)
        })
    }

    private fun rearm() {
        store.cachedDays()?.let { Alarms.reschedule(this, it) }
    }

    private fun hm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

    private fun pickQuiet() {
        val is24 = true
        TimePickerDialog(this, { _, h, m ->
            store.quietStart = h * 60 + m
            TimePickerDialog(this, { _, h2, m2 ->
                store.quietEnd = h2 * 60 + m2
                build()
            }, store.quietEnd / 60, store.quietEnd % 60, is24).apply { setTitle("Кінець тихих годин") }.show()
        }, store.quietStart / 60, store.quietStart % 60, is24).apply { setTitle("Початок тихих годин") }.show()
    }

    // ---- small view builders ----

    private fun font(id: Int) = ResourcesCompat.getFont(this, id)

    private fun section(title: String) {
        root.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(col(R.color.text_muted))
            setPadding(dp(4), dp(18), dp(4), dp(8))
        })
    }

    private fun card(content: LinearLayout.() -> Unit) {
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(col(R.color.surface), 24f)
            setPadding(dp(18), dp(4), dp(18), dp(4))
            content()
        })
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(col(R.color.line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun switchRow(
        title: String, sub: String, checked: Boolean,
        play: (() -> Unit)? = null, onChange: (Boolean) -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SettingsActivity).apply {
                text = title
                textSize = 15f
                typeface = font(R.font.eukraine_medium)
                setTextColor(col(R.color.text))
            })
            addView(TextView(this@SettingsActivity).apply {
                tag = "sub"
                text = sub
                textSize = 12f
                setTextColor(col(R.color.text_muted))
                setPadding(0, dp(2), 0, 0)
            })
        })
        if (play != null) addView(ImageButton(this@SettingsActivity).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(col(R.color.text))
            background = oval(col(R.color.tile))
            contentDescription = "Прослухати: $sub"
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) }
            setOnClickListener { play() }
        })
        addView(MaterialSwitch(this@SettingsActivity).apply {
            isChecked = checked
            contentDescription = title
            setOnCheckedChangeListener { _, c -> onChange(c) }
        })
    }

    /** Pill chips (outlined) or a segmented control on a card background. */
    private fun segmented(options: List<String>, selected: Int, outlined: Boolean, onSelect: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            if (!outlined) {
                background = rounded(col(R.color.surface), 24f)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
        }
        val views = ArrayList<TextView>()
        fun paint(sel: Int) = views.forEachIndexed { i, v ->
            val on = i == sel
            v.background = when {
                on -> rounded(col(R.color.on_track), 22f)
                outlined -> rounded(0, 22f, col(R.color.line), 1f)
                else -> null
            }
            v.setTextColor(col(if (on) R.color.on_knob else if (outlined) R.color.text else R.color.text_muted))
            v.typeface = font(if (on) R.font.eukraine_medium else R.font.eukraine_regular)
            v.isSelected = on
        }
        options.forEachIndexed { i, label ->
            val v = TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(if (outlined) 44 else 40), 1f).apply {
                    if (outlined && i > 0) marginStart = dp(8)
                }
                setOnClickListener { paint(i); onSelect(i) }
            }
            views += v
            box.addView(v)
        }
        paint(selected)
        return box
    }

    private fun linkButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        typeface = font(R.font.eukraine_medium)
        setTextColor(col(R.color.on_knob))
        background = rounded(col(R.color.on_track), 22f)
        gravity = Gravity.CENTER
        setPadding(dp(16), 0, dp(16), 0)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
            topMargin = dp(10)
        }
        setOnClickListener { onClick() }
    }
}
