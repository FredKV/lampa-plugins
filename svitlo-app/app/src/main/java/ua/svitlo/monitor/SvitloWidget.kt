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
            val st = StatusText.of(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val sep = st.text.indexOf(" · ")
            v.setTextViewText(R.id.w_queue, if (sep > 0) st.text.substring(0, sep) else "")
            v.setTextViewText(R.id.w_status, st.title)
            v.setTextViewText(R.id.w_next, if (sep > 0) st.text.substring(sep + 3).replaceFirstChar { it.uppercase() } else st.text)
            v.setInt(R.id.widget_root, "setBackgroundResource", when (st.powerOn) {
                true -> R.drawable.widget_bg_on
                false -> R.drawable.widget_bg_off
                null -> R.drawable.widget_bg_unknown
            })
            val pi = PendingIntent.getActivity(
                ctx, 1, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(ids, v)
        }
    }
}
