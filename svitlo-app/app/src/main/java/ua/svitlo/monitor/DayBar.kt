package ua.svitlo.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** 24-hour strip: green = power on, red = planned outage, dark line = now. */
class DayBar(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.power_on_soft) }
    private val unknown = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.track) }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.power_off) }
    private val nowP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.text); strokeWidth = 2.5f * d
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.text_muted); textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        typeface = androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.eukraine_regular)
    }

    private var date: LocalDate = LocalDate.now(KYIV)
    private var outages: List<Outage>? = null

    fun bind(day: Day) {
        date = day.date; outages = day.outages; invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (40 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val barH = 22 * d
        val r = 8 * d
        val bar = RectF(0f, 0f, w, barH)
        c.drawRoundRect(bar, r, r, if (outages == null) unknown else on)

        val dayStart = date.atStartOfDay(KYIV)
        val dayLen = Duration.between(dayStart, date.plusDays(1).atStartOfDay(KYIV)).seconds.toFloat()
        fun x(t: ZonedDateTime): Float =
            (Duration.between(dayStart, t).seconds / dayLen).coerceIn(0f, 1f) * w

        c.save()
        c.clipRect(bar)
        for (o in outages.orEmpty()) {
            c.drawRoundRect(RectF(x(o.start), 0f, x(o.end), barH), r / 2, r / 2, off)
        }
        c.restore()

        val now = ZonedDateTime.now(KYIV)
        if (now.toLocalDate() == date) {
            val nx = x(now)
            c.drawLine(nx, -2 * d, nx, barH + 2 * d, nowP)
        }
        for (h in 0..24 step 6) {
            val lx = (h / 24f * w).coerceIn(8 * d, w - 8 * d)
            c.drawText(h.toString().padStart(2, '0'), lx, barH + 14 * d, label)
        }
    }
}
