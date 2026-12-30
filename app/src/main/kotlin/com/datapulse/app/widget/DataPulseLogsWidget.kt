package com.datapulse.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.datapulse.app.R

/** 4x2 Security & Logs Digest widget displaying today's aggregated router log intelligence. */
class DataPulseLogsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val p = WidgetPrefs.get(context)
        val joins = p.getInt("log_joins", 0)
        val drops = p.getInt("log_drops", 0)
        val security = p.getInt("log_security", 0)
        val changes = p.getInt("log_changes", 0)
        val admin = p.getInt("log_admin", 0)
        val cwmp = p.getInt("log_cwmp", 0)
        val peak = p.getString("log_peak", "").orEmpty()
        val stored = p.getInt("log_stored", 0)
        val pi = WidgetPrefs.launchPendingIntent(context)

        val peakText = if (peak.isNotBlank()) context.getString(R.string.widget_peak_short, peak) else "—"
        val secColor = if (security > 0) 0xFFF59E0B.toInt() else 0xFF9A9AA8.toInt()
        val chgColor = if (changes > 0) 0xFFEF4444.toInt() else 0xFF22C55E.toInt()

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_logs).apply {
                setTextViewText(R.id.wg_peak, peakText)
                setTextViewText(R.id.wg_devices, "+$joins / -$drops")
                setTextViewText(R.id.wg_security, security.toString())
                setTextColor(R.id.wg_security, secColor)
                setTextViewText(R.id.wg_changes, changes.toString())
                setTextColor(R.id.wg_changes, chgColor)
                setTextViewText(R.id.wg_admin_cwmp, "Admin $admin · CWMP $cwmp")
                setTextViewText(R.id.wg_stored, "$stored / 2000")
                setOnClickPendingIntent(R.id.widget_logs_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }
}
