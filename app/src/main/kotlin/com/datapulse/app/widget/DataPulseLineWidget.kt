package com.datapulse.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.datapulse.app.R

/** 2x2 DSL Line Health widget: sync speed, SNR, attenuation, CRC errors, and uptime. */
class DataPulseLineWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val p = WidgetPrefs.get(context)
        val status = p.getString("status", "—") ?: "—"
        val downMbps = java.lang.Double.longBitsToDouble(p.getLong("down_mbps", 0L))
        val upMbps = java.lang.Double.longBitsToDouble(p.getLong("up_mbps", 0L))
        val snrDown = p.getString("snr_down", "").orEmpty().ifBlank { "—" }
        val snrUp = p.getString("snr_up", "").orEmpty().ifBlank { "—" }
        val attenDown = p.getString("atten_down", "").orEmpty().ifBlank { "—" }
        val attenUp = p.getString("atten_up", "").orEmpty().ifBlank { "—" }
        val crcDown = p.getLong("crc_down", -1L)
        val uptimeSec = p.getLong("uptime_sec", -1L)
        val pi = WidgetPrefs.launchPendingIntent(context)

        val downStr = if (downMbps > 0.0) "${WidgetPrefs.formatMbps(downMbps)}M" else "—"
        val upStr = if (upMbps > 0.0) "${WidgetPrefs.formatMbps(upMbps)}M" else "—"
        val crcPart = if (crcDown >= 0L) " · CRC $crcDown" else ""

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_line).apply {
                setImageViewResource(R.id.wl_dot, WidgetPrefs.statusDotFor(status))
                setTextViewText(R.id.wl_status, status)
                setTextColor(R.id.wl_status, WidgetPrefs.statusColorFor(status))
                setTextViewText(R.id.wl_uptime, WidgetPrefs.formatUptimeShort(uptimeSec))
                setTextViewText(R.id.wl_down, downStr)
                setTextViewText(R.id.wl_up, upStr)
                setTextViewText(R.id.wl_snr, "SNR ↓ $snrDown / ↑ $snrUp")
                setTextViewText(R.id.wl_atten_crc, "Atten $attenDown/$attenUp$crcPart")
                setOnClickPendingIntent(R.id.widget_line_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }
}
