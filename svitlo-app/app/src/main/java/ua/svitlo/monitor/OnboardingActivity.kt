package ua.svitlo.monitor

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat

/**
 * First launch: a welcome screen where the user picks their own queue.
 * Nothing is fetched or scheduled until a queue is chosen.
 */
class OnboardingActivity : AppCompatActivity() {
    private var chosen: String? = null
    private val tiles = mutableMapOf<String, TextView>()
    private lateinit var button: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chosen = savedInstanceState?.getString("chosen")
        val font = { id: Int -> ResourcesCompat.getFont(this, id) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(col(R.color.bg))
            setPadding(dp(20), dp(56), dp(20), dp(20))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        setContentView(scroll)
        applySystemBars()

        // logo: the launcher bulb on a black disc
        root.addView(ImageView(this).apply {
            background = oval(col(R.color.ic_bg_black))
            setImageResource(R.drawable.ic_launcher_fg_black_w)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(64), dp(64)))

        root.addView(TextView(this).apply {
            text = "Вітаємо у\nСвітло ІФ"
            textSize = 30f
            typeface = font(R.font.eukrainehead_bold)
            setTextColor(col(R.color.text))
            setLineSpacing(0f, 1.05f)
            setPadding(0, dp(20), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "Графіки вимкнень світла в Івано-Франківській області. Оберіть свою чергу, щоб отримувати сповіщення."
            textSize = 15f
            setTextColor(col(R.color.text_muted))
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(10), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "Ваша черга"
            textSize = 13f
            typeface = font(R.font.eukraine_medium)
            setTextColor(col(R.color.text_muted))
            setPadding(dp(2), dp(26), 0, dp(10))
        })

        // 4 × 3 grid of queues
        Api.QUEUES.chunked(4).forEachIndexed { r, rowQs ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowQs.forEachIndexed { i, q ->
                val t = TextView(this).apply {
                    text = q
                    textSize = 17f
                    gravity = Gravity.CENTER
                    typeface = font(R.font.eukrainehead_medium)
                    isClickable = true
                    contentDescription = "Черга $q"
                    setOnClickListener { choose(q) }
                }
                tiles[q] = t
                row.addView(t, LinearLayout.LayoutParams(0, dp(52), 1f).apply { if (i > 0) marginStart = dp(8) })
            }
            root.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = dp(8) })
        }

        root.addView(TextView(this).apply {
            text = "Як дізнатися свою чергу? ›"
            textSize = 14f
            setTextColor(col(R.color.notif_link))
            setPadding(dp(2), dp(16), 0, dp(16))
            setOnClickListener {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://svitlo.oe.if.ua/"))) }
            }
        })

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        button = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            typeface = font(R.font.eukraine_medium)
            setOnClickListener { finishOnboarding() }
        }
        root.addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply {
            topMargin = dp(12)
        })
        paint()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("chosen", chosen)
    }

    private fun choose(q: String) {
        chosen = q
        paint()
    }

    private fun paint() {
        tiles.forEach { (q, t) ->
            val on = q == chosen
            t.background = rounded(col(if (on) R.color.seg_on else R.color.surface), 16f)
            t.setTextColor(col(if (on) R.color.seg_on_text else R.color.text))
        }
        val q = chosen
        button.isEnabled = q != null
        button.text = if (q == null) "Оберіть чергу" else "Продовжити з чергою $q"
        button.background = rounded(col(if (q == null) R.color.line else R.color.seg_on), 28f)
        button.setTextColor(col(if (q == null) R.color.text_muted else R.color.seg_on_text))
    }

    private fun finishOnboarding() {
        val q = chosen ?: return
        val store = Store(this)
        store.queue = q
        store.extraQueues = QueueList.onMainChanged(q, store.extraQueues)
        store.onboarded = true
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}
