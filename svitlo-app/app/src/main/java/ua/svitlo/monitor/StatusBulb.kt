package ua.svitlo.monitor

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos

/**
 * Animated status bulb (design A1 "М'яке сяйво").
 * Power on: yellow bulb with a highlight and a warm glow that slowly breathes.
 * Power off: empty red outline that gently fades in and out. Unknown: static grey outline.
 */
class StatusBulb @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    /** true = power on, false = off, null = unknown */
    var state: Boolean? = null
        set(v) { if (field != v) { field = v; updateAnimator(); invalidate() } }

    private var phase = 0f
    private var running = true
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bulb = Path().apply {          // 24-unit bulb, same shape as the app's icons
        moveTo(12f, 2f); cubicTo(8.1f, 2f, 5f, 5.1f, 5f, 9f); cubicTo(5f, 11.4f, 6.2f, 13.5f, 8f, 14.7f)
        lineTo(8f, 17f); lineTo(16f, 17f); lineTo(16f, 14.7f)
        cubicTo(17.8f, 13.5f, 19f, 11.4f, 19f, 9f); cubicTo(19f, 5.1f, 15.9f, 2f, 12f, 2f); close()
    }

    // created once per size, reused on every frame
    private val clip = Path()
    private var glowShader: RadialGradient? = null
    private val bulbShader = LinearGradient(0f, 2f, 0f, 17f, 0xFFFFE07A.toInt(), 0xFFFFC93C.toInt(), Shader.TileMode.CLAMP)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = minOf(w, h) / 2f
        clip.reset(); clip.addCircle(w / 2f, h / 2f, r, Path.Direction.CW)
        // unit glow; breathing is done by scaling the canvas and changing the paint alpha
        glowShader = RadialGradient(0f, 0f, r * 0.88f, intArrayOf(0xFFFFC93C.toInt(), 0x00FFC93C), null, Shader.TileMode.CLAMP)
    }

    /** Pause/resume with the screen (no work while the app is in the background). */
    fun setAnimating(on: Boolean) { running = on; updateAnimator() }

    private fun updateAnimator() {
        val want = running && state != null && isAttachedToWindow
        if (want && !anim.isStarted) anim.start()
        else if (want && anim.isPaused) anim.resume()
        else if (!want && anim.isRunning) anim.pause()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); updateAnimator() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h / 2; val r = minOf(w, h) / 2
        val k = 0.5f - 0.5f * cos(2 * Math.PI * phase).toFloat()        // 0..1..0
        val ctx = context
        disc.color = ctx.col(when (state) { true -> R.color.green_soft; false -> R.color.red_soft; null -> R.color.tile })
        c.drawCircle(cx, cy, r, disc)

        val s = r * 2 / 24f * 0.62f                                       // bulb ~62% of the circle
        if (state == true) {
            glow.shader = glowShader
            glow.alpha = ((0.45f + 0.4f * k) * 255).toInt()
            val sc = 0.75f + 0.25f * k
            c.save(); c.clipPath(clip)
            c.translate(cx, cy - r * 0.12f); c.scale(sc, sc)
            c.drawCircle(0f, 0f, r * 0.88f, glow)
            c.restore()
        }
        c.save()
        c.translate(cx - 12 * s, cy - 12 * s); c.scale(s, s)
        when (state) {
            true -> {
                fill.shader = bulbShader
                c.drawPath(bulb, fill)
                stroke.shader = null; stroke.color = 0xFFE9A800.toInt(); stroke.strokeWidth = 0.8f
                c.drawPath(bulb, stroke)
                shine.color = argb(0.55f + 0.25f * k, 0xFFFFFF)
                c.save(); c.rotate(-28f, 9.6f, 7.2f); c.drawOval(8.3f, 4.8f, 10.9f, 9.6f, shine); c.restore()
                drawBase(c, ctx.col(R.color.green_dot), 1f)
            }
            false -> {
                val a = 0.55f + 0.35f * k
                fill.shader = null; fill.color = withAlpha(ctx.col(R.color.red_dot), 0.06f); c.drawPath(bulb, fill)
                stroke.color = withAlpha(ctx.col(R.color.red_dot), a); stroke.strokeWidth = 1.7f
                c.drawPath(bulb, stroke)
                drawBase(c, ctx.col(R.color.red_dot), a)
            }
            null -> {
                stroke.color = ctx.col(R.color.text_muted); stroke.strokeWidth = 1.7f
                c.drawPath(bulb, stroke)
                drawBase(c, ctx.col(R.color.text_muted), 1f)
            }
        }
        c.restore()
    }

    private fun drawBase(c: Canvas, color: Int, alpha: Float) {
        stroke.shader = null; stroke.color = withAlpha(color, alpha); stroke.strokeWidth = 1.9f
        c.drawLine(9f, 19.6f, 15f, 19.6f, stroke)
        c.drawLine(10f, 22f, 14f, 22f, stroke)
    }

    private fun argb(a: Float, rgb: Int) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (rgb and 0xFFFFFF)
    private fun withAlpha(color: Int, a: Float) = argb(a * ((color ushr 24) / 255f), color)
}
