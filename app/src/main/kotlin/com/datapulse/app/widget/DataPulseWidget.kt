package com.datapulse.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.widget.RemoteViews
import com.datapulse.app.MainActivity
import com.datapulse.app.R
import java.util.Locale

internal object WidgetPrefs {
    const val NAME = "widget_snapshot"

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun launchPendingIntent(context: Context): PendingIntent {
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun formatBytesCompact(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> "%.1f GB".format(Locale.US, bytes / 1e9)
        bytes >= 1_000_000L -> "%.0f MB".format(Locale.US, bytes / 1e6)
        bytes >= 1_000L -> "%.0f KB".format(Locale.US, bytes / 1e3)
        else -> "$bytes B"
    }

    fun formatMbps(mbps: Double): String =
        if (mbps <= 0.0 || !mbps.isFinite()) "—" else "%.1f".format(Locale.US, mbps)

    fun formatUptimeShort(sec: Long): String {
        if (sec <= 0L) return "—"
        val days = sec / 86_400L
        val hours = (sec % 86_400L) / 3_600L
        val mins = (sec % 3_600L) / 60L
        return when {
            days > 0L -> "${days}d ${hours}h"
            hours > 0L -> "${hours}h ${mins}m"
            else -> "${mins}m"
        }
    }

    fun progressDrawableFor(pct: Int): Int = when {
        pct >= 90 -> R.drawable.widget_progress_danger
        pct >= 75 -> R.drawable.widget_progress_warn
        else -> R.drawable.widget_progress_ok
    }

    fun statusDotFor(status: String): Int {
        val s = status.lowercase(Locale.US)
        return when {
            "up" in s || "ok" in s || "showtime" in s || "connected" in s -> R.drawable.widget_dot_green
            "init" in s || "train" in s || "hand" in s -> R.drawable.widget_dot_amber
            s == "—" || s.isBlank() -> R.drawable.widget_dot_amber
            else -> R.drawable.widget_dot_red
        }
    }

    fun statusColorFor(status: String): Int {
        val s = status.lowercase(Locale.US)
        return when {
            "up" in s || "ok" in s || "showtime" in s || "connected" in s -> 0xFF22C55E.toInt()
            "init" in s || "train" in s || "hand" in s || s == "—" || s.isBlank() -> 0xFFF59E0B.toInt()
            else -> 0xFFEF4444.toInt()
        }
    }
}

/** 4x1 Summary home-screen widget: DSL status, online devices, today's usage, sync rate & quota bar. */
class DataPulseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val p = WidgetPrefs.get(context)
        val online = p.getInt("online", 0)
        val maxC = p.getInt("max", 32)
        val today = p.getLong("today", 0L)
        val status = p.getString("status", "—") ?: "—"
        val downMbps = java.lang.Double.longBitsToDouble(p.getLong("down_mbps", 0L))
        val upMbps = java.lang.Double.longBitsToDouble(p.getLong("up_mbps", 0L))
        val quotaPct = p.getInt("quota_pct", -1)
        val pi = WidgetPrefs.launchPendingIntent(context)

        val syncText = if (downMbps > 0.0 || upMbps > 0.0) {
            "↓ ${WidgetPrefs.formatMbps(downMbps)} / ↑ ${WidgetPrefs.formatMbps(upMbps)}"
        } else {
            "— / —"
        }

        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_datapulse).apply {
                setImageViewResource(R.id.widget_status_dot, WidgetPrefs.statusDotFor(status))
                setTextViewText(R.id.widget_status, status)
                setTextViewText(R.id.widget_sync_rate, syncText)
                setTextViewText(R.id.widget_devices, "$online/$maxC")
                setTextViewText(R.id.widget_usage, WidgetPrefs.formatBytesCompact(today))
                if (quotaPct >= 0) {
                    setTextViewText(R.id.widget_quota_pct, "$quotaPct%")
                    setProgressBar(R.id.widget_quota_bar, 100, quotaPct.coerceIn(0, 100), false)
                    setInt(R.id.widget_quota_bar, "setProgressDrawable", WidgetPrefs.progressDrawableFor(quotaPct))
                } else {
                    setTextViewText(R.id.widget_quota_pct, "—")
                    setProgressBar(R.id.widget_quota_bar, 100, 0, false)
                }
                setOnClickPendingIntent(R.id.widget_root, pi)
            }
            mgr.updateAppWidget(id, views)
        }
    }

    companion object {
        fun saveSnapshot(
            context: Context,
            onlineCount: Int,
            maxClients: Int,
            todayBytes: Long,
            status: String,
            downMbps: Double = 0.0,
            upMbps: Double = 0.0,
            snrDown: String = "",
            snrUp: String = "",
            attenDown: String = "",
            attenUp: String = "",
            crcDown: Long = -1L,
            uptimeSec: Long = -1L,
            ssid: String = "",
            channel: String = "",
            quotaPct: Int = -1,
            quotaUsedGb: Double = 0.0,
            quotaTotalGb: Int = 0,
            quotaRemainingGb: Double = 0.0,
            quotaDaysLeft: Int = -1,
            quotaCycleLeft: Int = -1,
            logJoins: Int = 0,
            logDrops: Int = 0,
            logSecurity: Int = 0,
            logChanges: Int = 0,
            logAdmin: Int = 0,
            logCwmp: Int = 0,
            logPeakHour: String = "",
            logStoredTotal: Int = 0,
        ) {
            WidgetPrefs.get(context).edit()
                .putInt("online", onlineCount)
                .putInt("max", maxClients)
                .putLong("today", todayBytes)
                .putString("status", status)
                .putLong("down_mbps", java.lang.Double.doubleToRawLongBits(downMbps))
                .putLong("up_mbps", java.lang.Double.doubleToRawLongBits(upMbps))
                .putString("snr_down", snrDown)
                .putString("snr_up", snrUp)
                .putString("atten_down", attenDown)
                .putString("atten_up", attenUp)
                .putLong("crc_down", crcDown)
                .putLong("uptime_sec", uptimeSec)
                .putString("ssid", ssid)
                .putString("channel", channel)
                .putInt("quota_pct", quotaPct)
                .putLong("quota_used_gb", java.lang.Double.doubleToRawLongBits(quotaUsedGb))
                .putInt("quota_total_gb", quotaTotalGb)
                .putLong("quota_rem_gb", java.lang.Double.doubleToRawLongBits(quotaRemainingGb))
                .putInt("quota_days_left", quotaDaysLeft)
                .putInt("quota_cycle_left", quotaCycleLeft)
                .putInt("log_joins", logJoins)
                .putInt("log_drops", logDrops)
                .putInt("log_security", logSecurity)
                .putInt("log_changes", logChanges)
                .putInt("log_admin", logAdmin)
                .putInt("log_cwmp", logCwmp)
                .putString("log_peak", logPeakHour)
                .putInt("log_stored", logStoredTotal)
                .apply()
        }

        fun refreshAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val providers = listOf(
                DataPulseWidget::class.java,
                DataPulseQuotaWidget::class.java,
                DataPulseLineWidget::class.java,
                DataPulseDevicesWidget::class.java,
                DataPulseLogsWidget::class.java,
            )
            for (cls in providers) {
                val cn = ComponentName(context, cls)
                val ids = mgr.getAppWidgetIds(cn)
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, cls).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            }
        }
    }
}
