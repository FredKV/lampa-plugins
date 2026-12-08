package ua.sut.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.materialswitch.MaterialSwitch

/** Помічники для побудови інтерфейсу кодом. */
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
    val card get() = c(R.color.card)
    val line get() = c(R.color.line)
    val chip get() = c(R.color.chip)
    val accent get() = c(R.color.accent)
    val onAccent get() = c(R.color.on_accent)
    val red get() = c(R.color.red)

    val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    fun background() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(c(R.color.bg_top), c(R.color.bg), c(R.color.bg_bottom)))

    fun round(color: Int, radius: Number, stroke: Int? = null, strokeW: Number = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(strokeW), stroke)
    }

    fun text(s: CharSequence, size: Number, color: Int = ink, face: Typeface = regular, lineMult: Float = 1.25f) =
        TextView(ctx).apply {
            text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat()); setTextColor(color)
            typeface = face; setLineSpacing(0f, lineMult); includeFontPadding = false
        }

    fun TextView.lines(n: Int) = apply { maxLines = n; ellipsize = TextUtils.TruncateAt.END }

    fun vbox() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun hbox() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
           l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }

    fun space(h: Number) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    /** Лінійна іконка. */
    fun icon(res: Int, color: Int = ink, size: Number = 22) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Іконка в кольоровому квадратику. */
    fun tile(res: Int, fg: Int, bgc: Int, size: Number = 40, iconSize: Number = 19): View = FrameLayout(ctx).apply {
        background = round(bgc, size.toFloat() / 3.1f)
        addView(icon(res, fg, iconSize), FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Кругла біла кнопка з іконкою (як у шапці). */
    fun roundButton(res: Int, onClick: () -> Unit): View = FrameLayout(ctx).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(card) }
        elevation = dp(1).toFloat()
        addView(icon(res, ink, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { onClick() }
    }

    /** Біла картка з великим заокругленням. */
    fun card(padH: Number = 18, padV: Number = 16) = vbox().apply {
        background = round(card, 26)
        setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
    }

    fun section(s: String) = text(s.uppercase(), 12, ink3, medium).apply {
        letterSpacing = 0.06f
        setPadding(dp(22), dp(18), dp(22), dp(8))
    }

    /** Ярлик категорії: м'який фон + текст. */
    fun label(s: String, fg: Int, bgc: Int) = text(s, 11.5, fg, medium).apply {
        background = round(bgc, 9)
        setPadding(dp(9), dp(4), dp(9), dp(4))
    }

    /** Сегментований перемикач. */
    fun seg(options: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(chip, 20)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        options.forEachIndexed { i, s ->
            val on = i == selected
            row.addView(text(s, 14, if (on) ink else ink2, if (on) bold else medium).apply {
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(11), dp(6), dp(11))
                lines(1)
                if (on) { background = round(card, 16); elevation = dp(1).toFloat() }
                setOnClickListener { if (!on) onSelect(i) }
            }, lp(0, WRAP, weight = 1f))
        }
        return row
    }

    fun button(s: String, primary: Boolean = true, onClick: () -> Unit) =
        text(s, 14.5, if (primary) onAccent else ink, bold).apply {
            gravity = Gravity.CENTER
            background = round(if (primary) accent else chip, 16)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            setOnClickListener { onClick() }
        }

    fun switch(on: Boolean, onChange: (Boolean) -> Unit) = MaterialSwitch(ctx).apply {
        isChecked = on
        thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(c(R.color.on_accent), c(R.color.card)))
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, c(R.color.box)))
        trackDecorationTintList = ColorStateList.valueOf(0)
        setOnCheckedChangeListener { _, b -> onChange(b) }
    }

    /** Розділювач між рядками всередині картки. */
    fun divider() = View(ctx).apply { setBackgroundColor(line); layoutParams = lp(h = 1) }

    /** Рядок налаштувань / списку: [іконка] заголовок / підпис · праворуч. */
    fun row(title: String, sub: String? = null, left: View? = null, right: View? = null,
            titleColor: Int = ink, onClick: (() -> Unit)? = null): View {
        val r = hbox().apply { setPadding(0, dp(13), 0, dp(13)); minimumHeight = dp(54) }
        if (left != null) r.addView(left, (left.layoutParams as? LinearLayout.LayoutParams ?: lp(WRAP, WRAP)).apply { marginEnd = dp(12) })
        val col = vbox()
        col.addView(text(title, 15, titleColor, medium))
        if (sub != null) col.addView(text(sub, 12.5, ink3).apply { setPadding(0, dp(4), 0, 0) })
        r.addView(col, lp(0, WRAP, weight = 1f))
        if (right != null) r.addView(right, (right.layoutParams as? LinearLayout.LayoutParams ?: lp(WRAP, WRAP)).apply { marginStart = dp(10) })
        if (onClick != null) r.setOnClickListener { onClick() }
        return r
    }

    /** Значення праворуч зі стрілкою. */
    fun value(s: String): View = hbox().apply {
        addView(text(s, 14, ink3))
        addView(icon(R.drawable.ic_right, ink3, 18), lp(dp(18), dp(18), l = 4))
    }

    /** Картка-група з рядків, розділених лініями. */
    fun group(rows: List<View>): LinearLayout {
        val g = card(18, 2)
        rows.forEachIndexed { i, v -> if (i > 0) g.addView(divider()); g.addView(v) }
        return g
    }
}

/** Кольори та іконки категорій. */
object Look {
    fun icon(cat: String) = when (cat) {
        Categories.BREAKDOWN -> R.drawable.ic_wrench
        Categories.CANCEL -> R.drawable.ic_ban
        Categories.INCIDENT -> R.drawable.ic_zap
        Categories.SHORTAGE -> R.drawable.ic_truck
        else -> R.drawable.ic_check
    }

    fun fg(cat: String) = when (cat) {
        Categories.BREAKDOWN -> R.color.amber
        Categories.CANCEL -> R.color.red
        Categories.INCIDENT -> R.color.blue
        Categories.SHORTAGE -> R.color.gray
        else -> R.color.green
    }

    fun bg(cat: String) = when (cat) {
        Categories.BREAKDOWN -> R.color.amber_bg
        Categories.CANCEL -> R.color.red_bg
        Categories.INCIDENT -> R.color.blue_bg
        Categories.SHORTAGE -> R.color.gray_bg
        else -> R.color.green_bg
    }

    fun group(profile: String) = if (profile == Profiles.ENG) R.drawable.ic_zap else R.drawable.ic_truck
    fun groupFg(profile: String) = if (profile == Profiles.ENG) R.color.blue else R.color.amber
    fun groupBg(profile: String) = if (profile == Profiles.ENG) R.color.blue_bg else R.color.amber_bg
}
