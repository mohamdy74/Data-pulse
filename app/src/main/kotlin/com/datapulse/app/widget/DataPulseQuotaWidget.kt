package com.datapulse.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.datapulse.app.R
import java.util.Locale

/** 2x2 Monthly Quota & Bill Tracker widget. */
class DataPulseQuotaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val p = WidgetPrefs.get(context)
        val pct = p.getInt("quota_pct", -1)
        val usedGb = java.lang.Double.longBitsToDouble(p.getLong("quota_used_gb", 0L))
        val totalGb = p.getInt("quota_total_gb", 0)
        val remGb = java.lang.Double.longBitsToDouble(p.getLong("quota_rem_gb", 0L))
        val daysLeft = p.getInt("quota_days_left", -1)
        val cycleLeft = p.getInt("quota_cycle_left", -1)
        val pi = WidgetPrefs.launchPendingIntent(context)

        val pctColor = when {
            pct >= 90 -> 0xFFEF4444.toInt()
            pct >= 75 -> 0xFFF59E0B.toInt()
            else -> 0xFFF1F5F9.toInt()
        }
        val remColor = when {
            pct >= 90 -> 0xFFEF4444.toInt()
            pct >= 75 -> 0xFFF59E0B.toInt()
            else -> 0xFF22C55E.toInt()
        }

        val pctText = if (pct >= 0) "$pct%" else "—"
        val cycleText = if (cycleLeft >= 0) context.getString(R.string.widget_cycle_short, cycleLeft) else "—"
        val remText = if (totalGb > 0) context.getString(R.string.widget_rem_short, "%.1f".format(Locale.US, remGb)) else "—"
        val usedText = if (totalGb > 0) context.getString(R.string.quota_used, "%.1f".format(Locale.US, usedGb), totalGb) else "—"
        val daysText = if (daysLeft >= 0) context.getString(R.string.quota_days_left, daysLeft) else "—"

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_quota).apply {
                setTextViewText(R.id.wq_cycle, cycleText)
                setTextViewText(R.id.wq_percent, pctText)
                setTextColor(R.id.wq_percent, pctColor)
                setTextViewText(R.id.wq_remaining, remText)
                setTextColor(R.id.wq_remaining, remColor)
                setProgressBar(R.id.wq_progress, 100, pct.coerceIn(0, 100), false)
                setInt(R.id.wq_progress, "setProgressDrawable", WidgetPrefs.progressDrawableFor(pct.coerceAtLeast(0)))
                setTextViewText(R.id.wq_used_total, usedText)
                setTextViewText(R.id.wq_days_left, daysText)
                setOnClickPendingIntent(R.id.widget_quota_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }
}
