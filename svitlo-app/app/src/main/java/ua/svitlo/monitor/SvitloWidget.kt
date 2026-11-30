package ua.svitlo.monitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class SvitloWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        updateAll(ctx)
        WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<CheckWorker>().build())
    }

    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SvitloWidget::class.java))
            if (ids.isEmpty()) return
            val store = Store(ctx)
            val days = store.cachedDays()
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.w_queue, "Черга ${store.queue}")
            if (days == null) {
                v.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_unknown)
                v.setTextViewText(R.id.w_status, "Немає даних")
                v.setTextViewText(R.id.w_next, "Відкрийте застосунок")
            } else {
                val s = Schedule.status(days)
                when {
                    s.current != null -> {
                        v.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_off)
                        v.setTextViewText(R.id.w_status, "Світла немає")
                        v.setTextViewText(R.id.w_next, "До ${Schedule.whenLabel(s.current.end)}")
                    }
                    else -> {
                        v.setInt(
                            R.id.widget_root, "setBackgroundResource",
                            if (s.hasData) R.drawable.widget_bg_on else R.drawable.widget_bg_unknown
                        )
                        v.setTextViewText(R.id.w_status, if (s.hasData) "Світло є" else "Немає даних")
                        v.setTextViewText(
                            R.id.w_next,
                            s.next?.let { "Вимкнення ${Schedule.whenLabel(it.start)}–${Schedule.hm(it.end)}" }
                                ?: "Вимкнень не заплановано"
                        )
                    }
                }
            }
            val pi = PendingIntent.getActivity(
                ctx, 1, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(ids, v)
        }
    }
}
