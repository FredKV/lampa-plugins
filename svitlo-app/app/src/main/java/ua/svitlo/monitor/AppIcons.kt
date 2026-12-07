package ua.svitlo.monitor

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Launcher icon = background colour x bulb colour, switched by enabling one activity-alias at a time. */
object AppIcons {
    data class Bg(val key: String, val title: String, val color: Int, val light: Boolean)

    val BGS = listOf(
        Bg("black", "Чорний", 0xFF0F1113.toInt(), false),
        Bg("graphite", "Графіт", 0xFF1C1C1E.toInt(), false),
        Bg("steel", "Сталевий синій", 0xFF22395C.toInt(), false),
        Bg("slate", "Сланцевий", 0xFF4A5568.toInt(), false),
        Bg("white", "Білий", 0xFFFFFFFF.toInt(), true),
        Bg("lightgrey", "Світло-сірий", 0xFFE6E8EB.toInt(), true),
    )
    const val DEFAULT_BG = 1          // graphite
    const val BULB_YELLOW = 0
    const val BULB_PLAIN = 1          // white on dark backgrounds, black on light ones
    const val DEFAULT_BULB = BULB_PLAIN

    fun bulbTitle(bg: Int, bulb: Int): String =
        if (bulb == BULB_YELLOW) "Жовта" else if (BGS[bg].light) "Чорна" else "Біла"

    private fun alias(bg: Int, bulb: Int) = "Launcher_${BGS[bg].key}_${if (bulb == BULB_YELLOW) "y" else "w"}"

    fun iconRes(ctx: Context, bg: Int, bulb: Int): Int = ctx.resources.getIdentifier(
        "ic_launcher_${BGS[bg].key}_${if (bulb == BULB_YELLOW) "y" else "w"}", "mipmap", ctx.packageName)

    fun apply(ctx: Context, bg: Int, bulb: Int) {
        val pm = ctx.packageManager
        val target = alias(bg, bulb)
        for (b in BGS.indices) for (l in listOf(BULB_YELLOW, BULB_PLAIN)) {
            val name = alias(b, l)
            pm.setComponentEnabledSetting(
                ComponentName(ctx, "${ctx.packageName}.$name"),
                if (name == target) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        Store(ctx).apply { iconBg = bg; iconBulb = bulb }
    }
}
