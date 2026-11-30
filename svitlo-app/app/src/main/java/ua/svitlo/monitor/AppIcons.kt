package ua.svitlo.monitor

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Launcher icon variants, switched by enabling one activity-alias at a time. */
object AppIcons {
    data class Variant(val alias: String, val title: String, val icon: Int)

    val ALL = listOf(
        Variant("Launcher_navy", "Темно-синя", R.mipmap.ic_launcher_navy),
        Variant("Launcher_black", "Чорна", R.mipmap.ic_launcher_black),
        Variant("Launcher_graphite", "Графіт", R.mipmap.ic_launcher_graphite),
        Variant("Launcher_steel", "Сталева синя", R.mipmap.ic_launcher_steel),
    )
    const val DEFAULT = 3

    fun apply(ctx: Context, index: Int) {
        val pm = ctx.packageManager
        ALL.forEachIndexed { i, v ->
            pm.setComponentEnabledSetting(
                ComponentName(ctx, "${ctx.packageName}.${v.alias}"),
                if (i == index) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        Store(ctx).iconVariant = index
    }
}
