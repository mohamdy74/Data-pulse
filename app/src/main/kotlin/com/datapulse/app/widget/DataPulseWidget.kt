package com.datapulse.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.datapulse.app.MainActivity
import com.datapulse.app.R
import java.util.Locale

/** Lightweight classic home-screen widget displaying DSL status, online devices, and today's usage. */
class DataPulseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val online = prefs.getInt("online", 0)
        val maxC = prefs.getInt("max", 32)
        val today = prefs.getLong("today", 0L)
        val status = prefs.getString("status", "—") ?: "—"

        val launch = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_datapulse).apply {
                setTextViewText(R.id.widget_status, status)
                setTextViewText(R.id.widget_devices, "$online/$maxC")
                setTextViewText(R.id.widget_usage, formatBytesCompact(today))
                setOnClickPendingIntent(R.id.widget_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }

    companion object {
        private const val PREFS = "widget_snapshot"

        fun saveSnapshot(
            context: Context,
            onlineCount: Int,
            maxClients: Int,
            todayBytes: Long,
            status: String,
        ) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("online", onlineCount)
                .putInt("max", maxClients)
                .putLong("today", todayBytes)
                .putString("status", status)
                .apply()
        }

        fun refreshAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val cn = ComponentName(context, DataPulseWidget::class.java)
            val ids = mgr.getAppWidgetIds(cn)
            if (ids.isNotEmpty()) {
                val intent = Intent(context, DataPulseWidget::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                context.sendBroadcast(intent)
            }
        }

        private fun formatBytesCompact(bytes: Long): String = when {
            bytes >= 1_000_000_000L -> "%.1f GB".format(Locale.US, bytes / 1e9)
            bytes >= 1_000_000L -> "%.0f MB".format(Locale.US, bytes / 1e6)
            bytes >= 1_000L -> "%.0f KB".format(Locale.US, bytes / 1e3)
            else -> "$bytes B"
        }
    }
}
