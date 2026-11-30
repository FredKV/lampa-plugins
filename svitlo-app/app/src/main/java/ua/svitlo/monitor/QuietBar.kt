package ua.svitlo.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import androidx.core.content.res.ResourcesCompat

/** 24-hour strip for the quiet-hours sheet: the quiet span is highlighted, labels every 6 hours. */
class QuietBar(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.tile) }
    private val quiet = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.seg_on) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.text_muted)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)
    }
    private val inBar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.seg_on_text)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)
    }
    private val rect = RectF()
    private var start = 23 * 60
    private var end = 7 * 60

    fun set(startMin: Int, endMin: Int) { start = startMin; end = endMin; invalidate() }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), (30 * d + 22 * d).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = 30 * d
        val r = h / 2
        rect.set(0f, 0f, w, h)
        c.drawRoundRect(rect, r, r, track)
        c.save()
        val clip = android.graphics.Path().apply { addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
        c.clipPath(clip)
        fun x(m: Int) = m / 1440f * w
        val segs = when {
            start == end -> emptyList()
            start < end -> listOf(start to end)
            else -> listOf(start to 1440, 0 to end)
        }
        for ((a, b) in segs) c.drawRect(x(a), 0f, x(b), h, quiet)
        c.restore()
        // "тиша" label inside the longest quiet piece, if it fits
        segs.maxByOrNull { it.second - it.first }?.let { (a, b) ->
            val text = "🌙 тиша"
            val tw = inBar.measureText(text)
            if (x(b) - x(a) > tw + 16 * d) {
                val fm = inBar.fontMetrics
                c.drawText(text, (x(a) + x(b) - tw) / 2, h / 2 - (fm.ascent + fm.descent) / 2, inBar)
            }
        }
        val ly = h + 16 * d
        listOf(0, 6, 12, 18, 24).forEachIndexed { i, hr ->
            label.textAlign = when (i) { 0 -> Paint.Align.LEFT; 4 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            c.drawText(hr.toString().padStart(2, '0'), hr / 24f * w, ly, label)
        }
    }
}
