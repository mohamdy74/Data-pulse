package com.datapulse.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.datapulse.app.R

/** 2x1 Compact Live Devices Counter widget. */
class DataPulseDevicesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val p = WidgetPrefs.get(context)
        val online = p.getInt("online", 0)
        val maxC = p.getInt("max", 32)
        val status = p.getString("status", "—") ?: "—"
        val ssid = p.getString("ssid", "").orEmpty()
        val channel = p.getString("channel", "").orEmpty()
        val pi = WidgetPrefs.launchPendingIntent(context)

        val meta = buildString {
            if (ssid.isNotBlank()) append(ssid) else append("Wi-Fi")
            if (channel.isNotBlank()) append(" · CH $channel")
        }

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_devices).apply {
                setImageViewResource(R.id.wd_dot, WidgetPrefs.statusDotFor(status))
                setTextViewText(R.id.wd_online, online.toString())
                setTextViewText(R.id.wd_max, "/$maxC")
                setTextViewText(R.id.wd_wifi_meta, meta)
                setOnClickPendingIntent(R.id.widget_devices_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }
}
