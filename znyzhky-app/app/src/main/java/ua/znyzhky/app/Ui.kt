package ua.znyzhky.app

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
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

/** Нейтральні кольори акценту: заливка, текст на заливці, текст акценту на фоні. */
object Palette {
    class P(val fill: Int, val on: Int, val text: Int)
    val keys = listOf("graphite" to "Графіт", "steel" to "Сталь", "sand" to "Пісок")
    private fun c(s: String) = Color.parseColor(s)
    fun get(key: String, night: Boolean): P = when (key) {
        "steel" -> if (night) P(c("#A9B8C2"), c("#0E1215"), c("#B4C2CB")) else P(c("#4A5A66"), Color.WHITE, c("#3F4E59"))
        "sand" -> if (night) P(c("#D6CDBE"), c("#17130D"), c("#D6CDBE")) else P(c("#6B6153"), Color.WHITE, c("#5E5547"))
        else -> if (night) P(c("#E4E7E6"), c("#0E1110"), c("#E4E7E6")) else P(c("#1D2321"), Color.WHITE, c("#1D2321"))
    }
}

fun TextView.lines(n: Int) = apply { maxLines = n; ellipsize = TextUtils.TruncateAt.END }

/** Квадратний контейнер: висота дорівнює ширині. */
class SquareFrame(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

/** Помічники для побудови інтерфейсу кодом. */
class Ui(val ctx: Context) {
    val regular: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_regular)!!
    val medium: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_medium)!!
    val bold: Typeface = ResourcesCompat.getFont(ctx, R.font.eukraine_bold)!!
    val head: Typeface = ResourcesCompat.getFont(ctx, R.font.eukrainehead_bold)!!

    val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val pal = Palette.get(Prefs(ctx).accent, night)

    fun c(id: Int) = ContextCompat.getColor(ctx, id)
    fun dp(v: Number) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    val ink get() = c(R.color.ink)
    val ink2 get() = c(R.color.ink2)
    val ink3 get() = c(R.color.ink3)
    val card get() = c(R.color.card)
    val line get() = c(R.color.line)
    /** Другий рівень поверхні: чипи, плитки іконок, сегменти. */
    val chip get() = c(R.color.chip)
    val bg get() = c(R.color.bg)
    val accent get() = pal.fill
    val onAccent get() = pal.on
    /** Колір акценту для тексту й іконок на фоні. */
    val acct get() = pal.text
    val red get() = c(R.color.red)
    /** Колір іконок на білій плитці з фото (однаковий у світлій і темній темі). */
    val onImg = Color.parseColor("#5A6460")

    val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    fun background() = GradientDrawable().apply { setColor(bg) }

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

    fun space(h: Number) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

    /** Лінійна іконка. */
    fun icon(res: Int, color: Int = ink, size: Number = 22) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Іконка в квадратику другого рівня. */
    fun tile(res: Int, fg: Int = acct, bgc: Int = chip, size: Number = 40, iconSize: Number = 20): View = FrameLayout(ctx).apply {
        background = round(bgc, 12)
        addView(icon(res, fg, iconSize), FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Перша літера назви в квадратику. */
    fun mono(name: String): View = text(name.take(1), 16, ink, head).apply {
        gravity = Gravity.CENTER
        background = round(chip, 12)
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
    }

    /** Квадратна кнопка-іконка в шапці. */
    fun roundButton(res: Int, label: String = "", onClick: () -> Unit): View = FrameLayout(ctx).apply {
        background = round(card, 14)
        contentDescription = label
        addView(icon(res, ink, 21), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    fun card(padH: Number = 16, padV: Number = 14) = vbox().apply {
        background = round(card, 18)
        setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
    }

    fun section(s: String, right: String? = null): View {
        val r = hbox().apply { setPadding(dp(20), dp(22), dp(20), dp(10)) }
        r.addView(text(s.uppercase(), 12, ink3, bold).apply { letterSpacing = 0.12f }, lp(0, WRAP, weight = 1f))
        if (right != null) r.addView(text(right, 13, ink3))
        return r
    }

    fun label(s: String, fg: Int, bgc: Int) = text(s, 12, fg, medium).apply {
        background = round(bgc, 8)
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    /** Сегментований перемикач. */
    fun seg(options: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(chip, 13)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        options.forEachIndexed { i, s ->
            val on = i == selected
            row.addView(text(s, 13.5, if (on) onAccent else ink, if (on) bold else medium).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(11), dp(4), dp(11))
                lines(1)
                if (on) background = round(accent, 10)
                setOnClickListener { if (!on) onSelect(i) }
            }, lp(0, WRAP, weight = 1f))
        }
        return row
    }

    fun button(s: String, primary: Boolean = true, onClick: () -> Unit) = action(s, null, primary, onClick)

    /** Кнопка з іконкою. */
    fun action(s: String, iconRes: Int?, primary: Boolean = true, onClick: () -> Unit): View {
        val fg = if (primary) onAccent else ink
        return hbox().apply {
            gravity = Gravity.CENTER
            background = round(if (primary) accent else chip, 14)
            minimumHeight = dp(52)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            if (iconRes != null) addView(icon(iconRes, fg, 20), lp(dp(20), dp(20), r = 8))
            addView(text(s, 15, fg, bold).lines(1))
            setOnClickListener { onClick() }
        }
    }

    fun switch(on: Boolean, onChange: (Boolean) -> Unit) = MaterialSwitch(ctx).apply {
        isChecked = on
        thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(onAccent, ink3))
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, c(R.color.box)))
        trackDecorationTintList = ColorStateList.valueOf(0)
        setOnCheckedChangeListener { _, b -> onChange(b) }
    }

    /** Невелика кнопка-«пігулка» праворуч у рядку. */
    fun pill(s: String, onClick: () -> Unit) = text(s, 13, onAccent, bold).apply {
        background = round(accent, 18)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        setOnClickListener { onClick() }
    }

    fun divider() = View(ctx).apply { setBackgroundColor(line); layoutParams = lp(h = 1) }

    /** Рядок: [ліворуч] заголовок / підпис · праворуч. */
    fun row(title: String, sub: String? = null, left: View? = null, right: View? = null,
            titleColor: Int = ink, onClick: (() -> Unit)? = null): View {
        val r = hbox().apply { setPadding(0, dp(9), 0, dp(9)); minimumHeight = dp(58) }
        if (left != null) r.addView(left, (left.layoutParams as? LinearLayout.LayoutParams ?: lp(WRAP, WRAP)).apply { marginEnd = dp(12) })
        val col = vbox()
        col.addView(text(title, 15, titleColor, medium))
        if (sub != null) col.addView(text(sub, 12.5, ink3).apply { setPadding(0, dp(3), 0, 0) })
        r.addView(col, lp(0, WRAP, weight = 1f))
        if (right != null) r.addView(right, (right.layoutParams as? LinearLayout.LayoutParams ?: lp(WRAP, WRAP)).apply { marginStart = dp(10) })
        if (onClick != null) r.setOnClickListener { onClick() }
        return r
    }

    /** Значення праворуч зі стрілкою. */
    fun value(s: String): View = hbox().apply {
        if (s.isNotEmpty()) addView(text(s, 13.5, ink, bold))
        addView(icon(R.drawable.ic_right, ink3, 18), lp(dp(18), dp(18), l = 4))
    }

    /** Картка-група з рядків, розділених лініями. */
    fun group(rows: List<View>): LinearLayout {
        val g = card(16, 2)
        rows.forEachIndexed { i, v -> if (i > 0) g.addView(divider()); g.addView(v) }
        return g
    }

    /** Підпис і елемент керування всередині групи. */
    fun field(caption: String?, control: View): View = vbox().apply {
        setPadding(0, dp(10), 0, dp(14))
        if (caption != null) addView(text(caption, 13, ink3).apply { setPadding(0, 0, 0, dp(8)) })
        addView(control)
    }
}
