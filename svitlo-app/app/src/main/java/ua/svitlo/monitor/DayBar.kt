package ua.svitlo.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.res.ResourcesCompat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** 24-hour strip: soft green = power on, red = planned outage, line = now, hour labels below. */
class DayBar @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.green_soft) }
    private val unknown = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.tile) }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.red_dot) }
    private val nowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.text); strokeWidth = 2f * d }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.text_muted)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)
    }
    private val bar = RectF()
    private val seg = RectF()

    private var date: LocalDate = LocalDate.now(KYIV)
    private var outages: List<Outage>? = null

    fun bind(date: LocalDate, outages: List<Outage>?) {
        this.date = date; this.outages = outages; invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (44 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val barH = 24 * d
        val r = 8 * d
        bar.set(0f, 0f, w, barH)
        c.drawRoundRect(bar, r, r, if (outages == null) unknown else on)

        val dayStart = date.atStartOfDay(KYIV)
        val dayLen = Duration.between(dayStart, date.plusDays(1).atStartOfDay(KYIV)).seconds.toFloat()
        fun x(t: ZonedDateTime): Float =
            (Duration.between(dayStart, t).seconds / dayLen).coerceIn(0f, 1f) * w

        c.save()
        c.clipRect(bar)
        for (o in outages.orEmpty()) {
            seg.set(x(o.start), 0f, x(o.end), barH)
            c.drawRect(seg, off)
        }
        c.restore()

        val now = ZonedDateTime.now(KYIV)
        if (now.toLocalDate() == date) {
            val nx = x(now).coerceIn(1 * d, w - 1 * d)
            c.drawLine(nx, 0f, nx, barH, nowP)
        }
        val y = barH + 16 * d
        val labels = listOf("00", "06", "12", "18", "24")
        labels.forEachIndexed { i, s ->
            label.textAlign = when (i) {
                0 -> Paint.Align.LEFT
                labels.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            c.drawText(s, i / 4f * w, y, label)
        }
    }
}
