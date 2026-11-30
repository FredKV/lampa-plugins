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

/**
 * 24-hour strip: soft green = power on, red = planned outage.
 * Hour ticks below, labels every 3 hours; for today a "now" line with a time bubble above.
 */
private val HMS: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")

class DayBar @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.green_soft) }
    private val unknown = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.tile) }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.red_dot) }
    private val nowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.text); strokeWidth = 2f * d }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.text_muted); strokeWidth = 1f * d; alpha = 170 }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.text_muted)
        textSize = sp(11f)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)
    }
    private val bubbleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.text) }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.bg)
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)
    }
    private val rect = RectF()

    private var date: LocalDate = LocalDate.now(KYIV)
    private var outages: List<Outage>? = null

    private val isToday get() = date == ZonedDateTime.now(KYIV).toLocalDate()
    private val bubbleH get() = 24 * d     // same height for every day: no jump when switching days

    fun bind(date: LocalDate, outages: List<Outage>?) {
        this.date = date; this.outages = outages
        requestLayout(); invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // bubble + bar 24 + ticks 8 + gap 3 + labels
        val h = bubbleH + 24 * d + 8 * d + 3 * d + sp(13f)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h.toInt() + 1)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val top = bubbleH
        val barH = 24 * d
        val r = 8 * d
        rect.set(0f, top, w, top + barH)
        c.drawRoundRect(rect, r, r, if (outages == null) unknown else on)

        val dayStart = date.atStartOfDay(KYIV)
        val dayLen = Duration.between(dayStart, date.plusDays(1).atStartOfDay(KYIV)).seconds.toFloat()
        fun x(t: ZonedDateTime): Float = (Duration.between(dayStart, t).seconds / dayLen).coerceIn(0f, 1f) * w

        c.save()
        c.clipRect(0f, top, w, top + barH)
        for (o in outages.orEmpty()) {
            c.drawRect(x(o.start), top, x(o.end), top + barH, off)
        }
        c.restore()

        // hour ticks: long every 3 h, short otherwise
        val tickTop = top + barH + 2 * d
        for (h in 1..23) {
            val tx = h / 24f * w
            c.drawLine(tx, tickTop, tx, tickTop + if (h % 3 == 0) 6 * d else 3 * d, tick)
        }
        // labels every 3 hours
        val ly = tickTop + 6 * d + 3 * d + sp(11f)
        for (h in 0..24 step 3) {
            label.textAlign = when (h) {
                0 -> Paint.Align.LEFT
                24 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            c.drawText(h.toString().padStart(2, '0'), h / 24f * w, ly, label)
        }

        if (isToday) {
            val now = ZonedDateTime.now(KYIV)
            val nx = x(now).coerceIn(1 * d, w - 1 * d)
            c.drawLine(nx, top, nx, top + barH, nowP)
            val txt = now.format(HMS)
            // width from a fixed sample so the bubble does not jitter as digits change
            val bw = bubbleText.measureText("00:00:00") + 14 * d
            val bh = 18 * d
            val bx = (nx - bw / 2).coerceIn(0f, w - bw)
            rect.set(bx, 0f, bx + bw, bh)
            c.drawRoundRect(rect, bh / 2, bh / 2, bubbleBg)
            val fm = bubbleText.fontMetrics
            c.drawText(txt, bx + bw / 2, bh / 2 - (fm.ascent + fm.descent) / 2, bubbleText)
        }
    }
}
