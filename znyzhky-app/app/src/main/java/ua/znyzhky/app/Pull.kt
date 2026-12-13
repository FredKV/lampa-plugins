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
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * «Потягнути, щоб оновити»: сторінка м'яко їде вниз за пальцем (повільніше за палець, з опором),
 * у щілині кружечок замикається; на порозі він стає темним зі стрілкою оновлення і легко «тукає».
 * Відпустили — сторінка плавно повертається, кружечок гасне, далі видно лише смужку оновлення.
 */
class PullLayout(
    private val ui: Ui,
    private val content: View,
    private val canScrollUp: () -> Boolean,
    private val busy: () -> Boolean,
    private val onRefresh: () -> Unit,
) : FrameLayout(ui.ctx) {
    private val slop = ViewConfiguration.get(ui.ctx).scaledTouchSlop
    private val trigger = ui.dp(76).toFloat()
    private val maxPull = ui.dp(130).toFloat()
    private var startY = 0f; private var startX = 0f
    private var dragging = false
    private var armed = false
    private var anim: ValueAnimator? = null

    private val ring = Ring(ui.ctx)
    private val hint = ui.text("", 12.5, ui.ink3, ui.medium)
    private val top = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = 0f
        addView(ring, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
        addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
    }

    init {
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = ui.dp(12) })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startY = e.y; startX = e.x; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - startY; val dx = e.x - startX
                if (!dragging && dy > slop && dy > abs(dx) * 1.5f && !canScrollUp()) {
                    anim?.cancel()
                    dragging = true; armed = false
                    // продовжуємо з того місця, де сторінка зараз (якщо ще поверталась)
                    startY = e.y - unrubber(content.translationY)
                    hint.text = if (busy()) "Уже оновлюється…" else "Потягніть, щоб оновити"
                }
            }
        }
        return dragging
    }

    /** Опір: спершу сторінка йде за пальцем удвічі повільніше, далі ще повільніше. */
    private fun rubber(raw: Float) = maxPull * (1 - 1 / (raw * 0.5f / maxPull + 1))
    private fun unrubber(y: Float) = if (y <= 0f) 0f else (1 / (1 - (y / maxPull).coerceAtMost(0.99f)) - 1) * maxPull / 0.5f

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) set(rubber((e.y - startY).coerceAtLeast(0f)))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                val go = armed
                back()
                if (go) onRefresh()
            }
        }
        return true
    }

    private fun set(y: Float) {
        val v = y.coerceIn(0f, maxPull)
        content.translationY = v
        ring.progress = (v / trigger).coerceIn(0f, 1f)
        top.alpha = ((v - ui.dp(14)) / (trigger * 0.45f)).coerceIn(0f, 1f)
        top.translationY = (v - trigger) * 0.35f
        val now = v >= trigger && !busy()
        if (now != armed && dragging) {
            armed = now
            ring.done = now
            if (now) {
                hint.text = "Відпустіть, щоб оновити"
                ring.animate().cancel()
                ring.scaleX = 0.8f; ring.scaleY = 0.8f
                ring.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(3f)).start()
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
            } else if (!busy()) hint.text = "Потягніть, щоб оновити"
        }
    }

    private fun back() {
        anim = ValueAnimator.ofFloat(content.translationY, 0f).apply {
            duration = 340; interpolator = DecelerateInterpolator(2f)
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
    }

    /** Кружечок: замикається, поки тягнете; на порозі — темне коло зі стрілкою оновлення. */
    private inner class Ring(ctx: Context) : View(ctx) {
        var progress = 0f; set(v) { field = v; invalidate() }
        var done = false; set(v) { field = v; invalidate() }
        private val sw = ui.dp(3).toFloat()
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; color = ui.line }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; color = ui.ink; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ui.accent }
        private val icon = ContextCompat.getDrawable(ctx, R.drawable.ic_refresh)!!.mutate().apply { setTint(ui.onAccent) }
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val p = sw / 2 + ui.dp(1)
            r.set(p, p, width - p, height - p)
            if (done) {
                c.drawCircle(width / 2f, height / 2f, width / 2f - ui.dp(1), fill)
                val s = ui.dp(20); val x = (width - s) / 2; val y = (height - s) / 2
                icon.setBounds(x, y, x + s, y + s); icon.draw(c)
                return
            }
            c.drawOval(r, track)
            if (progress > 0f) {
                c.save(); c.rotate(-90f + 200f * progress, width / 2f, height / 2f)
                c.drawArc(r, 0f, 330f * progress, false, arc)
                c.restore()
            }
        }
    }
}
