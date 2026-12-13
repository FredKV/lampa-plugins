package ua.znyzhky.app

import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import com.google.android.material.progressindicator.LinearProgressIndicator

/** Розмитий екран з ходом оновлення по центру (варіант R2). */
class RefreshOverlay(private val ui: Ui, private val parent: FrameLayout, private val blurred: View, private val onHide: () -> Unit) {
    private val root = FrameLayout(ui.ctx)
    private val pct = ui.text("0%", 72, ui.ink, ui.head).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    private val bar = LinearProgressIndicator(ui.ctx).apply {
        max = 100; trackThickness = ui.dp(6); trackCornerRadius = ui.dp(3); trackStopIndicatorSize = 0
        setIndicatorColor(ui.accent); trackColor = ui.line
    }
    private val names = ui.text("Починаю…", 17, ui.ink, ui.medium).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val sub = ui.text("", 14, ui.ink3).apply { gravity = Gravity.CENTER }
    private val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    init {
        root.setBackgroundColor(ColorUtils.setAlphaComponent(ui.bg, if (canBlur) 140 else 235))
        root.isClickable = true; root.isFocusable = true
        val col = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(ui.dp(32), 0, ui.dp(32), 0) }
        col.addView(pct, ui.lp(ui.WRAP, ui.WRAP))
        col.addView(bar, ui.lp(ui.dp(220), ui.WRAP, t = 18, b = 14))
        col.addView(names, ui.lp(ui.WRAP, ui.WRAP))
        col.addView(sub, ui.lp(ui.WRAP, ui.WRAP, t = 4))
        col.addView(ui.text("Сховати, оновлювати у фоні", 15, ui.ink, ui.medium).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(14))
            setOnClickListener { close(); onHide() }
        }, ui.lp(ui.WRAP, ui.WRAP, t = 10))
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        parent.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (canBlur) blurred.setRenderEffect(RenderEffect.createBlurEffect(ui.dp(14).toFloat(), ui.dp(14).toFloat(), Shader.TileMode.CLAMP))
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(180).start()
    }

    fun update(done: Int, total: Int, pending: List<String>, found: Int) {
        val p = if (total == 0) 0 else 100 * done / total
        pct.text = "$p%"
        bar.setProgressCompat(maxOf(p, 2), true)
        names.text = when {
            total == 0 -> "Починаю…"
            pending.isEmpty() -> "Зберігаю…"
            else -> pending.joinToString(", ")
        }
        sub.text = if (total == 0) "" else "готово $done з $total · знайдено ${Fmt.int(found)}"
    }

    fun close() {
        if (canBlur) blurred.setRenderEffect(null)
        root.animate().alpha(0f).setDuration(160).withEndAction { parent.removeView(root) }.start()
    }
}
