package ua.svitlo.monitor

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

fun Context.col(id: Int): Int = ContextCompat.getColor(this, id)

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())

fun Context.rounded(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Float = 1f) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
    }

fun Context.oval(color: Int, strokeColor: Int? = null, strokeDp: Float = 0f) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
}

fun Activity.applySystemBars() {
    val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !night
        isAppearanceLightNavigationBars = !night
    }
}

object ThemeMode {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    fun apply(mode: Int) = AppCompatDelegate.setDefaultNightMode(
        when (mode) {
            LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    )
}

class SvitloApp : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeMode.apply(Store(this).theme)
        // one-time switch of the launcher icon to the graphite background (bulb colour kept)
        val p = getSharedPreferences("svitlo", MODE_PRIVATE)
        if (!p.getBoolean("icon_graphite_v1", false)) {
            runCatching { AppIcons.apply(this, 1, Store(this).iconBulb) }
            p.edit().putBoolean("icon_graphite_v1", true).apply()
        }
    }
}

/**
 * Bottom sheets draw edge-to-edge, so their dim also greys the status bar.
 * Keep the system bars in the app's background colour and icon style instead.
 */
fun com.google.android.material.bottomsheet.BottomSheetDialog.keepSystemBars(activity: Activity) {
    val w = window ?: return
    val night = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    @Suppress("DEPRECATION")
    w.statusBarColor = activity.col(R.color.bg)
    WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars = !night
    blurBehind(activity)
}

/**
 * Soft blur of the app behind a dialog or sheet. The app's own content is blurred with RenderEffect
 * (Android 12+), which works even when the system disables window blur (e.g. battery saver).
 * Also keeps the status-bar icons in the app's style while the dialog has focus.
 */
fun android.app.Dialog.blurBehind(activity: Activity) {
    val w = window ?: return
    val night = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    WindowCompat.getInsetsController(w, w.decorView).apply {
        isAppearanceLightStatusBars = !night
        isAppearanceLightNavigationBars = !night
    }
    w.setDimAmount(0.18f)
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val target = activity.findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
    val maxR = activity.dp(16).toFloat()
    fun set(r: Float) {
        target.setRenderEffect(if (r < 0.5f) null
            else android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP))
    }
    val anim = android.animation.ValueAnimator.ofFloat(0f, maxR).apply {
        duration = 220
        addUpdateListener { set(it.animatedValue as Float) }
    }
    setOnShowListener { anim.start() }
    setOnDismissListener {
        anim.cancel()
        android.animation.ValueAnimator.ofFloat(maxR, 0f).apply {
            duration = 160
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
    }
}

/** Show a Material alert dialog with the app's plain surface colour and a blurred background. */
fun com.google.android.material.dialog.MaterialAlertDialogBuilder.showStyled(activity: Activity): androidx.appcompat.app.AlertDialog {
    setBackground(activity.rounded(activity.col(R.color.surface), 28f))
    val d = create()
    d.blurBehind(activity)
    d.show()
    return d
}
