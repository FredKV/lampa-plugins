package ua.svitlo.monitor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat

/**
 * "Зміни графіка" scale: one point per saved version of the day, oldest on the left.
 * Tap a point to pick that version. Labels under the points ("05.12 21:35"): all of them when
 * there are up to three, otherwise only the first, the last and the selected one.
 */
class VersionBar @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.line); strokeWidth = 2 * d }
    private val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.line) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.bg) }
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.text) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ctx.col(R.color.text_muted)
        textSize = sp(11f)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)
    }
    private val labelSel = Paint(label).apply {
        color = ctx.col(R.color.text)
        typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)
    }

    private var labels: List<String> = emptyList()
    private var selected = 0
    var onSelect: ((Int) -> Unit)? = null

    fun set(labels: List<String>, selected: Int) {
        this.labels = labels; this.selected = selected
        contentDescription = "Версія графіка від ${labels.getOrNull(selected) ?: ""}"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (22 * d + 6 * d + sp(14f)).toInt())
    }

    private val pad get() = label.measureText("00.00 00:00") / 2
    private fun xOf(i: Int): Float {
        val n = labels.size
        if (n <= 1) return width / 2f
        return pad + i * (width - 2 * pad) / (n - 1)
    }

    override fun onDraw(c: Canvas) {
        val n = labels.size
        if (n == 0) return
        val cy = 11 * d
        c.drawLine(0f, cy, width.toFloat(), cy, axis)
        for (i in 0 until n) {
            val x = xOf(i)
            c.drawCircle(x, cy, 9 * d, ring)
            c.drawCircle(x, cy, 7 * d, if (i == selected) sel else point)
        }
        val ly = 22 * d + 6 * d + sp(11f)
        val show = if (n <= 3) (0 until n).toSet() else setOf(0, n - 1, selected)
        // draw the selected label last and skip neighbours it would overlap
        val selX = xOf(selected)
        val selW = labelSel.measureText(labels[selected])
        for (i in show.sorted()) {
            if (i == selected) continue
            val w = label.measureText(labels[i])
            val x = (xOf(i) - w / 2).coerceIn(0f, width - w)
            val sx = (selX - selW / 2).coerceIn(0f, width - selW)
            if (x < sx + selW + 6 * d && sx < x + w + 6 * d) continue
            c.drawText(labels[i], x, ly, label)
        }
        c.drawText(labels[selected], (selX - selW / 2).coerceIn(0f, width - selW), ly, labelSel)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (labels.size < 2) return false
        if (e.action == MotionEvent.ACTION_DOWN) { parent?.requestDisallowInterceptTouchEvent(true); return true }
        if (e.action == MotionEvent.ACTION_UP) {
            val i = (0 until labels.size).minByOrNull { kotlin.math.abs(xOf(it) - e.x) } ?: return true
            if (i != selected) { selected = i; invalidate(); onSelect?.invoke(i) }
            performClick()
            return true
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
