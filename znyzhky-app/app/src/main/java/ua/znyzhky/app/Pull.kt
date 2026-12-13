package ua.znyzhky.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * «Потягнути, щоб оновити»: сторінка їде вниз за пальцем, у щілині зверху заповнюється кружечок.
 * Відпустили — сторінка повертається, кружечок зникає, далі видно лише смужку оновлення.
 */
class PullLayout(
    private val ui: Ui,
    private val content: View,
    private val canScrollUp: () -> Boolean,
    private val onRefresh: () -> Unit,
) : FrameLayout(ui.ctx) {
    private val slop = ViewConfiguration.get(ui.ctx).scaledTouchSlop
    private val trigger = ui.dp(72).toFloat()
    private val maxPull = ui.dp(110).toFloat()
    private var startY = 0f; private var startX = 0f
    private var dragging = false
    private var armed = false
    private var anim: ValueAnimator? = null

    private val ring = Ring(ui.ctx)
    private val hint = ui.text("Потягніть ще", 12, ui.ink3, ui.medium)
    private val top = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = 0f
        addView(ring, LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)))
        addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
    }

    init {
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = ui.dp(14) })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startY = e.y; startX = e.x; dragging = false; anim?.cancel() }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - startY; val dx = e.x - startX
                if (!dragging && dy > slop && dy > abs(dx) * 1.5f && !canScrollUp()) {
                    dragging = true; startY = e.y - slop; armed = false
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) {
                // опір: чим далі тягнете, тим повільніше їде
                val raw = (e.y - startY).coerceAtLeast(0f)
                set(maxPull * (1 - 1 / (raw / maxPull * 0.9f + 1)) * 1.6f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                val go = content.translationY >= trigger
                back()
                if (go) onRefresh()
            }
        }
        return true
    }

    private fun set(y: Float) {
        val v = y.coerceIn(0f, maxPull)
        content.translationY = v
        val k = (v / trigger).coerceIn(0f, 1f)
        ring.progress = k
        top.alpha = (v / (trigger * 0.5f)).coerceIn(0f, 1f)
        top.translationY = (v - trigger) * 0.3f
        val now = v >= trigger
        if (now != armed) {
            armed = now
            hint.text = if (now) "Відпустіть, щоб оновити" else "Потягніть ще"
            if (now) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
        }
    }

    private fun back() {
        anim = ValueAnimator.ofFloat(content.translationY, 0f).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
    }

    /** Кружечок, що замикається, поки тягнете. */
    private inner class Ring(ctx: Context) : View(ctx) {
        var progress = 0f; set(v) { field = v; invalidate() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(3).toFloat(); color = ui.line }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = ui.dp(3).toFloat(); color = ui.ink; strokeCap = Paint.Cap.ROUND
        }
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val p = ui.dp(3).toFloat()
            r.set(p, p, width - p, height - p)
            c.drawOval(r, track)
            if (progress > 0f) c.drawArc(r, -90f + 120f * progress, 360f * progress * 0.92f, false, arc)
        }
    }
}
