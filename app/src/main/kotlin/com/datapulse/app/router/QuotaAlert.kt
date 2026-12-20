package com.datapulse.app.router

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.datapulse.app.R
import java.time.LocalDate

/** Sends one-time-per-cycle alerts when monthly quota usage crosses 80% or 95%. */
class QuotaAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("quota_alerts", Context.MODE_PRIVATE)
    @Volatile private var channelCreated = false

    fun check(stats: QuotaStats?, resetDay: Int) {
        if (stats == null) return
        val pct = (stats.fraction * 100f).toInt()
        val threshold = when {
            pct >= 95 -> 95
            pct >= 80 -> 80
            else -> return
        }
        val today = LocalDate.now()
        val cycleId = if (today.dayOfMonth >= resetDay) {
            "${today.year}-${today.monthValue}"
        } else {
            val prev = today.minusMonths(1)
            "${prev.year}-${prev.monthValue}"
        }
        val key = "alerted_${cycleId}_$threshold"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()

        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (!channelCreated) {
            mgr.createNotificationChannel(
                NotificationChannel("quota_alerts", "Quota alerts", NotificationManager.IMPORTANCE_DEFAULT)
            )
            channelCreated = true
        }
        val n = NotificationCompat.Builder(context, "quota_alerts")
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(context.getString(R.string.quota_alert_title, threshold))
            .setContentText(context.getString(R.string.quota_remaining, "%.1f".format(java.util.Locale.US, stats.remainingGb)))
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(8000 + threshold, n) }
    }
}
