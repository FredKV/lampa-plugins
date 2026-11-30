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
}
