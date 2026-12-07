package ua.sut.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.materialswitch.MaterialSwitch

/** Невеликі помічники для побудови інтерфейсу кодом. */
class Ui(val ctx: Context) {
    val regular: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)!!
    val medium: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)!!
    val bold: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_bold)!!
    val head: Typeface = ResourcesCompat.getFont(ctx, R.font.eukrainehead_bold)!!

    fun c(id: Int) = ContextCompat.getColor(ctx, id)
    fun dp(v: Number) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    val ink get() = c(R.color.ink)
    val ink2 get() = c(R.color.ink2)
    val ink3 get() = c(R.color.ink3)
    val bg get() = c(R.color.bg)
    val card get() = c(R.color.card)
    val line get() = c(R.color.line)
    val red get() = c(R.color.red)
    val redBg get() = c(R.color.red_bg)
    val chip get() = c(R.color.chip)

    fun round(color: Int, radius: Number, stroke: Int? = null, strokeW: Number = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(strokeW), stroke)
    }

    fun text(s: CharSequence, size: Number, color: Int = ink, face: Typeface = regular, lineMult: Float = 1.25f) =
        TextView(ctx).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat()); setTextColor(color)
            typeface = face; setLineSpacing(0f, lineMult); includeFontPadding = false
        }

    fun vbox() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun hbox() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
           l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }

    val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    fun section(s: String) = text(s.uppercase(), 12, ink3, medium).apply {
        letterSpacing = 0.06f
        setPadding(dp(18), dp(16), dp(18), dp(7))
    }

    fun dot(color: Int, size: Int = 8) = View(ctx).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(6) }
    }

    fun pill(s: String, fg: Int, bgc: Int, face: Typeface = medium, size: Number = 11) = text(s, size, fg, face).apply {
        background = round(bgc, 8)
        setPadding(dp(7), dp(3), dp(7), dp(3))
    }

    fun checkbox(on: Boolean): View = FrameLayout(ctx).apply {
        background = if (on) round(ink, 7) else round(0, 7, c(R.color.box), 2)
        if (on) addView(text("✓", 13, c(R.color.on_ink), bold).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun switch(on: Boolean, onChange: (Boolean) -> Unit) = MaterialSwitch(ctx).apply {
        isChecked = on
        thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(c(R.color.on_ink), c(R.color.card)))
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(ink, c(R.color.box)))
        trackDecorationTintList = ColorStateList.valueOf(0)
        setOnCheckedChangeListener { _, b -> onChange(b) }
    }

    fun strike(tv: TextView) { tv.paintFlags = tv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }
}
