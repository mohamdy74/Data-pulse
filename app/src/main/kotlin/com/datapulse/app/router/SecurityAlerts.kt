package com.datapulse.app.router

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.datapulse.app.R

/**
 * Cooldown-throttled background alerts for:
 * - Router config drift (external setting modifications)
 * - Security attack spikes (today's drops >= 2x daily avg)
 * - DSL line disconnects / router reboots
 */
class SecurityAlerts(private val context: Context) {
    private val prefs = context.getSharedPreferences("security_alerts_state", Context.MODE_PRIVATE)
    @Volatile private var channelCreated = false

    private fun ensureChannel(mgr: NotificationManager) {
        if (channelCreated) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Router security & stability",
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        channelCreated = true
    }

    private fun canNotify(key: String, cooldownMs: Long, nowMs: Long): Boolean {
        val last = prefs.getLong(key, 0L)
        return nowMs - last >= cooldownMs
    }

    private fun markNotified(key: String, nowMs: Long) {
        prefs.edit().putLong(key, nowMs).apply()
    }

    fun checkConfigDrift(diffs: List<DriftItem>, nowMs: Long = System.currentTimeMillis()) {
        if (diffs.isEmpty()) return
        val signature = diffs.joinToString("|") { "${it.field}:${it.actual}" }
        val prevSig = prefs.getString("last_drift_sig", "")
        if (signature == prevSig && !canNotify("drift_at", 6 * 3_600_000L, nowMs)) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(mgr)
        val summary = diffs.take(2).joinToString(" · ") { "${it.field}: ${it.expected} → ${it.actual}" }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.alert_drift_title, diffs.size))
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(ID_DRIFT, n) }
        prefs.edit().putString("last_drift_sig", signature).putLong("drift_at", nowMs).apply()
    }

    fun checkSecuritySpike(digest: LogDigest, nowMs: Long = System.currentTimeMillis()) {
        if (!digest.security.isSpike) return
        if (!canNotify("sec_spike_at", 3 * 3_600_000L, nowMs)) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(mgr)
        val text = context.getString(R.string.alert_spike_body, digest.securityDrops)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.alert_spike_title))
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(ID_SPIKE, n) }
        markNotified("sec_spike_at", nowMs)
    }

    fun checkLineDrop(disconnects: List<DisconnectEvent>, nowMs: Long = System.currentTimeMillis()) {
        val latest = disconnects.firstOrNull() ?: return
        val lastAlertedTs = prefs.getLong("last_drop_ts", 0L)
        if (lastAlertedTs == 0L) {
            // Seed silently on first observation so historical drops don't spam.
            prefs.edit().putLong("last_drop_ts", latest.timestampMs).apply()
            return
        }
        if (latest.timestampMs <= lastAlertedTs) return
        if (!canNotify("drop_at", 10 * 60_000L, nowMs)) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(mgr)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(context.getString(R.string.alert_drop_title))
            .setContentText(context.getString(R.string.alert_drop_body, latest.formatted))
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(ID_DROP, n) }
        prefs.edit().putLong("last_drop_ts", latest.timestampMs).putLong("drop_at", nowMs).apply()
    }

    companion object {
        private const val CHANNEL_ID = "router_security_alerts"
        private const val ID_DRIFT = 4101
        private const val ID_SPIKE = 4102
        private const val ID_DROP = 4103
    }
}
