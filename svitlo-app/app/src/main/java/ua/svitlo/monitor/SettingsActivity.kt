package ua.svitlo.monitor

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** Compact settings (design S1): two cards of one-line rows with inline values. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var root: LinearLayout
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { build() }

    private val leadOptions = listOf(15, 30, 60, 120)
    private val themeNames = listOf("Як у системі", "Світла", "Темна")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFillViewport = true
            setBackgroundColor(col(R.color.bg))
            addView(root, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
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

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
            addView(ImageButton(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(col(R.color.text))
                background = oval(col(R.color.surface))
                contentDescription = "Назад"
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { finish() }
            })
            addView(TextView(this@SettingsActivity).apply {
                text = "Налаштування"
                textSize = 22f
                typeface = font(R.font.eukrainehead_bold)
                setTextColor(col(R.color.text))
                setPadding(dp(12), 0, 0, 0)
            })
        })

        // Card 1: what to notify about
        card {
            addView(row(R.drawable.ic_bell, R.color.red, "Нагадування",
                value = "за ${leadLabel(store.leadMinutes)} до вимкнення", onValue = ::pickLead,
                checked = store.remindEnabled) { store.remindEnabled = it; rearm() })
            addView(divider())
            addView(row(R.drawable.ic_bulb_off, R.color.red, "Світло вимкнули",
                checked = store.notifyOff) { store.notifyOff = it })
            addView(divider())
            addView(row(R.drawable.ic_bulb_on, R.color.green, "Світло з'явилося",
                checked = store.notifyRestore) { store.notifyRestore = it })
            addView(divider())
            addView(row(R.drawable.ic_calendar, R.color.text, "Графік змінився",
                checked = store.notifyChanges) { store.notifyChanges = it })
            addView(divider())
            addView(row(R.drawable.ic_bell, R.color.red, "Повітряна тривога",
                value = "Івано-Франківська обл.", onValue = { askAlertKey(store.alertNotify) },
                checked = store.alertNotify) { on ->
                if (on && store.alertsToken.isBlank()) askAlertKey(true)
                else store.alertNotify = on
            })
        }

        // Card 2: when / how
        gap(12)
        card {
            addView(row(R.drawable.ic_moon, R.color.text, "Тихі години",
                value = "з ${hm(store.quietStart)} до ${hm(store.quietEnd)}", onValue = ::pickQuiet,
                checked = store.quietEnabled) { store.quietEnabled = it })
            addView(divider())
            addView(row(R.drawable.ic_clock, R.color.text, "Години зі світлом",
                value = "показувати в списку графіка",
                checked = store.showLightHours) { store.showLightHours = it })
            addView(divider())
            addView(row(R.drawable.ic_activity, R.color.text, "Частий моніторинг",
                value = "кожні ${store.monitorInterval} хв", onValue = ::pickInterval,
                checked = store.monitorEnabled) { on ->
                store.monitorEnabled = on
                if (on) {
                    askNotifications()
                    MonitorService.start(this@SettingsActivity)
                } else MonitorService.stop(this@SettingsActivity)
                build()
            })
            if (store.monitorEnabled) {
                addView(divider())
                addView(row(R.drawable.ic_bulb_on, R.color.text, "Значок у рядку стану",
                    value = "лампочка біля годинника",
                    checked = store.statusIcon) { on ->
                    store.statusIcon = on
                    // re-post the ongoing notification on the other channel
                    MonitorService.stop(this@SettingsActivity)
                    MonitorService.start(this@SettingsActivity)
                })
            }
            addView(divider())
            addView(row(R.drawable.ic_theme, R.color.text, "Тема",
                value = themeNames[store.theme.coerceIn(0, 2)], onValue = ::pickTheme, chevron = true))
            addView(divider())
            addView(row(R.drawable.ic_bulb_on, R.color.text, "Іконка",
                onValue = ::pickIcon, chevron = true,
                preview = AppIcons.iconRes(this@SettingsActivity, store.iconBg, store.iconBulb)))
        }

        // Only what is missing
        val needNotif = Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this)
        val needExact = Build.VERSION.SDK_INT >= 31 && !Alarms.canExact(this)
        val needBattery = store.monitorEnabled &&
            !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        if (needNotif || needExact || needBattery) {
            gap(12)
            card {
                if (needNotif) {
                    addView(row(R.drawable.ic_bell, R.color.red, "Дозволити сповіщення", chevron = true,
                        onValue = ::askNotifications))
                }
                if (needExact) {
                    if (childCount > 0) addView(divider())
                    addView(row(R.drawable.ic_bell, R.color.red, "Точні нагадування", chevron = true, onValue = {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    }))
                }
                if (needBattery) {
                    if (childCount > 0) addView(divider())
                    addView(row(R.drawable.ic_activity, R.color.red, "Не обмежувати батарею", chevron = true, onValue = {
                        try {
                            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:$packageName")))
                        } catch (_: Exception) {
                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }))
                }
            }
        }

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        // credits: author · made with Claude, version, font and data sources
        fun small(t: String, size: Float = 12f) = TextView(this).apply {
            text = t
            textSize = size
            setTextColor(col(R.color.text_muted))
        }
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
        root.addView(small("Світло ІФ $version").apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) })
        // "Claude" in bold terracotta (text only, no logo)
        val credit = android.text.SpannableString("Автор: Федір Кавінський · створено з Claude")
        val at = credit.indexOf("Claude")
        val bold = font(R.font.eukraine_bold)
        credit.setSpan(object : android.text.style.MetricAffectingSpan() {
            override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = bold }
            override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = bold }
        }, at, credit.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        credit.setSpan(android.text.style.ForegroundColorSpan(col(R.color.claude_terracotta)),
            at, credit.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        root.addView(small("").apply {
            text = credit
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
        root.addView(small("Шрифт e-Ukraine © Мінцифри, CC BY 4.0 · дані svitlo.oe.if.ua", 11f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
    }

    // ---- actions ----

    private fun rearm() {
        store.cachedDays()?.let { Alarms.reschedule(this, it) }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(this)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Key from alerts.in.ua: asked once when the alert switch is turned on (tap the row to change it). */
    private fun askAlertKey(enable: Boolean) {
        val input = android.widget.EditText(this).apply {
            setText(store.alertsToken)
            hint = "Ключ API alerts.in.ua"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        val box = android.widget.FrameLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(input) }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Ключ тривог")
            .setMessage("Для сповіщень потрібен безкоштовний ключ з alerts.in.ua. Він зберігається лише на цьому телефоні.")
            .setView(box)
            .setNegativeButton("Скасувати") { _, _ -> build() }
            .setPositiveButton("Зберегти") { _, _ ->
                store.alertsToken = input.text.toString()
                if (store.alertsToken.isNotBlank() && enable) {
                    store.alertNotify = true
                    askNotifications()
                    Thread { AirAlert.check(applicationContext) }.start()
                }
                build()
            }
            .setOnCancelListener { build() }
            .showStyled(this)
    }

    private fun leadLabel(m: Int) = if (m >= 60) "${m / 60} год" else "$m хв"

    private fun hm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

    private fun pickLead() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Нагадати до вимкнення")
            .setSingleChoiceItems(leadOptions.map { "за " + leadLabel(it) }.toTypedArray(),
                leadOptions.indexOf(store.leadMinutes)) { d, i ->
                store.leadMinutes = leadOptions[i]
                store.remindEnabled = true
                rearm(); d.dismiss(); build()
            }.showStyled(this)
    }

    private fun pickInterval() {
        val opts = listOf(5, 10)
        MaterialAlertDialogBuilder(this)
            .setTitle("Перевіряти графік")
            .setSingleChoiceItems(opts.map { "кожні $it хв" }.toTypedArray(), opts.indexOf(store.monitorInterval)) { d, i ->
                store.monitorInterval = opts[i]
                if (store.monitorEnabled) MonitorService.start(this)
                d.dismiss(); build()
            }.showStyled(this)
    }

    private fun pickTheme() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Тема")
            .setSingleChoiceItems(themeNames.toTypedArray(), store.theme) { d, i ->
                store.theme = i
                d.dismiss()
                ThemeMode.apply(i)
            }.showStyled(this)
    }

    private fun pickIcon() {
        var bg = store.iconBg
        var bulb = store.iconBulb
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), 0)
        }
        fun label(t: String) = TextView(this).apply {
            text = t; textSize = 13f; setTextColor(col(R.color.text_muted))
            setPadding(0, dp(12), 0, dp(10))
        }
        val swatches = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val bulbSeg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(col(R.color.tile), 22f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val segViews = List(2) { i ->
            TextView(this).apply {
                textSize = 14f; gravity = Gravity.CENTER; isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
                setOnClickListener { bulb = i; refreshAll() }
            }.also { bulbSeg.addView(it) }
        }
        val preview = ImageView(this)
        val previewText = TextView(this).apply { textSize = 14f; setTextColor(col(R.color.text)) }

        val dots = AppIcons.BGS.mapIndexed { i, b ->
            View(this).apply {
                isClickable = true
                contentDescription = b.title
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = if (i < AppIcons.BGS.lastIndex) dp(8) else 0 }
                setOnClickListener { bg = i; refreshAll() }
            }.also { swatches.addView(it) }
        }

        fun refresh() {
            dots.forEachIndexed { i, d ->
                val b = AppIcons.BGS[i]
                d.background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(b.color)
                    when {
                        i == bg -> setStroke(dp(3), col(R.color.on_track))
                        b.light -> setStroke(dp(1), col(R.color.line))
                    }
                }
            }
            segViews.forEachIndexed { i, v ->
                v.text = AppIcons.bulbTitle(bg, i)
                val on = i == bulb
                v.background = if (on) rounded(col(R.color.seg_on), 18f) else null
                v.setTextColor(col(if (on) R.color.seg_on_text else R.color.text_muted))
                v.typeface = font(if (on) R.font.eukraine_medium else R.font.eukraine_regular)
            }
            preview.setImageResource(AppIcons.iconRes(this, bg, bulb))
            previewText.text = "${AppIcons.BGS[bg].title}, ${AppIcons.bulbTitle(bg, bulb).lowercase()}"
        }
        refreshAllHook = ::refresh

        view.addView(label("Фон"))
        view.addView(swatches)
        view.addView(label("Лампочка"))
        view.addView(bulbSeg)
        view.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(18), 0, dp(4))
            addView(preview, LinearLayout.LayoutParams(dp(52), dp(52)))
            addView(previewText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(14)
            })
        })
        refresh()

        MaterialAlertDialogBuilder(this)
            .setTitle("Іконка застосунку")
            .setView(view)
            .setNegativeButton("Скасувати", null)
            .setPositiveButton("Готово") { _, _ ->
                if (bg != store.iconBg || bulb != store.iconBulb) {
                    AppIcons.apply(this, bg, bulb)
                    android.widget.Toast.makeText(this,
                        "Іконку змінено. Лаунчер оновить її за кілька секунд.", android.widget.Toast.LENGTH_LONG).show()
                    build()
                }
            }
            .showStyled(this)
    }

    private var refreshAllHook: (() -> Unit)? = null
    private fun refreshAll() = refreshAllHook?.invoke()

    /** Quiet hours: "З" and "До" wheels side by side, a 24-hour bar underneath shows the quiet span. */
    private fun pickQuiet() {
        val steps = (0 until 48).map { it * 30 }               // every 30 minutes
        val labels = steps.map { hm(it) }.toTypedArray()
        fun idx(m: Int) = steps.indexOfFirst { it >= m }.let { if (it < 0) 0 else it }

        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(16))
            background = rounded(col(R.color.surface), 24f)
        }
        root.addView(View(this).apply { background = rounded(col(R.color.off_track), 2f) },
            LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })
        root.addView(TextView(this).apply {
            text = "Тихі години"; textSize = 18f; typeface = font(R.font.eukrainehead_bold)
            setTextColor(col(R.color.text))
        })

        val bar = QuietBar(this).apply { set(store.quietStart, store.quietEnd) }
        fun wheel(start: Int) = android.widget.NumberPicker(this).apply {
            minValue = 0; maxValue = labels.lastIndex
            displayedValues = labels
            value = idx(start)
            wrapSelectorWheel = true
            descendantFocusability = android.widget.NumberPicker.FOCUS_BLOCK_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 29) {
                textColor = col(R.color.text)
                textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 17f, resources.displayMetrics)
                selectionDividerHeight = dp(1)
            }
        }
        val from = wheel(store.quietStart)
        val to = wheel(store.quietEnd)
        val update = android.widget.NumberPicker.OnValueChangeListener { _, _, _ -> bar.set(steps[from.value], steps[to.value]) }
        from.setOnValueChangedListener(update)
        to.setOnValueChangedListener(update)

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
            listOf("З" to from, "До" to to).forEachIndexed { i, (title, picker) ->
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    // label above the wheel, outside its rounded box
                    addView(TextView(this@SettingsActivity).apply {
                        text = title; textSize = 13f; setTextColor(col(R.color.text_muted))
                        gravity = Gravity.CENTER
                        setPadding(0, 0, 0, dp(6))
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                    addView(android.widget.FrameLayout(this@SettingsActivity).apply {
                        background = rounded(col(R.color.tile), 16f)
                        setPadding(0, dp(2), 0, dp(2))
                        addView(picker, android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT, dp(128)))
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i == 1) marginStart = dp(12)
                })
            }
        })
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(16), 0, 0)
            fun btn(t: String, color: Int, action: () -> Unit) = TextView(this@SettingsActivity).apply {
                text = t; textSize = 15f; typeface = font(R.font.eukraine_medium)
                setTextColor(col(color)); gravity = Gravity.CENTER
                setPadding(dp(14), dp(10), dp(14), dp(10)); isClickable = true
                setOnClickListener { action() }
            }
            addView(btn("Скасувати", R.color.text_muted) { sheet.dismiss() })
            addView(btn("Готово", R.color.text) {
                store.quietStart = steps[from.value]
                store.quietEnd = steps[to.value]
                store.quietEnabled = true
                sheet.dismiss()
                build()
            })
        })
        sheet.setContentView(root)
        (root.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        sheet.keepSystemBars(this)
        sheet.show()
    }

    // ---- view builders ----

    /** Low iOS-style switch: 48×24 track, round knob with a soft shadow. */
    private fun styleSwitch(s: MaterialSwitch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        s.trackDrawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.sw_track)
        s.trackTintList = android.content.res.ColorStateList(states, intArrayOf(col(R.color.on_track), col(R.color.sw_off_track)))
        s.trackDecorationDrawable = null
        s.thumbDrawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.sw_thumb)
        s.thumbTintList = null
        s.thumbIconDrawable = null
        s.minimumHeight = 0
    }

    private fun font(id: Int) = ResourcesCompat.getFont(this, id)

    private fun gap(h: Int) = root.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))

    private fun card(content: LinearLayout.() -> Unit) {
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(col(R.color.surface), 22f)
            setPadding(dp(16), 0, dp(12), 0)
            content()
        })
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(col(R.color.line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            marginStart = dp(32)
        }
    }

    /** One 56dp row: icon · label · [value pill | ▶ | value ›] · [switch]. */
    private fun row(
        iconRes: Int, iconColor: Int, label: String,
        value: String? = null, onValue: (() -> Unit)? = null, chevron: Boolean = false,
        preview: Int? = null,
        checked: Boolean? = null, onChange: ((Boolean) -> Unit)? = null,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(0, dp(6), 0, dp(6))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT)

        addView(ImageView(this@SettingsActivity).apply {
            setImageResource(iconRes)
            setColorFilter(col(iconColor))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(20), dp(20)))

        val sub = if (!chevron) value else null
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            addView(TextView(this@SettingsActivity).apply {
                text = label
                textSize = 15f
                setTextColor(col(R.color.text))
            })
            if (sub != null) addView(TextView(this@SettingsActivity).apply {
                text = sub
                textSize = 12.5f
                setTextColor(col(R.color.text_muted))
                setPadding(0, dp(2), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (sub != null && onValue != null) {
            isClickable = true
            background = android.util.TypedValue().let { tv ->
                context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                androidx.core.content.ContextCompat.getDrawable(context, tv.resourceId)
            }
            contentDescription = "$label: $sub, змінити"
            setOnClickListener { onValue() }
        }

        if (preview != null) addView(ImageView(this@SettingsActivity).apply {
            setImageResource(preview)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) })

        if (chevron) {
            if (value != null) addView(TextView(this@SettingsActivity).apply {
                text = value
                textSize = 14f
                setTextColor(col(R.color.text_muted))
            })
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(col(R.color.text_muted))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) })
            isClickable = true
            setOnClickListener { onValue?.invoke() }
        }

        if (checked != null && onChange != null) addView(MaterialSwitch(this@SettingsActivity).apply {
            styleSwitch(this)
            isChecked = checked
            contentDescription = label
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(6)
        })
    }
}
