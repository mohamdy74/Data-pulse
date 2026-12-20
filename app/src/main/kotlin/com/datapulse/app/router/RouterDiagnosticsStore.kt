package com.datapulse.app.router

import android.content.Context
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

data class DisconnectEvent(val timestampMs: Long, val formatted: String)
data class PeakToday(val peakDownMbps: Double, val peakHourLabel: String)

/**
 * Tracks router uptime drops (reboots/disconnects) and peak daily download speed locally.
 */
class RouterDiagnosticsStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_diag", Context.MODE_PRIVATE)
    @Volatile private var lastUptimeSec: Long = -1L
    @Volatile private var peakDay: String = ""
    @Volatile private var peakMbps: Double = 0.0
    @Volatile private var peakAtLabel: String = ""
    @Volatile private var loaded = false

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            lastUptimeSec = prefs.getLong("last_uptime", -1L)
            peakDay = prefs.getString("peak_day", "") ?: ""
            peakMbps = java.lang.Double.longBitsToDouble(prefs.getLong("peak_mbps", 0L))
            peakAtLabel = prefs.getString("peak_at", "") ?: ""
            loaded = true
        }
    }

    fun recordUptime(uptimeSec: Long?, nowMs: Long = System.currentTimeMillis()): List<DisconnectEvent> {
        ensureLoaded()
        if (uptimeSec == null || uptimeSec < 0L) return disconnects()
        val prev = lastUptimeSec
        // Uptime reset/dropped significantly -> router rebooted or line dropped & reconnected.
        if (prev > 60L && uptimeSec + 30L < prev) {
            val list = loadDisconnectMillis().toMutableList()
            list.add(0, nowMs)
            val trimmed = list.take(15)
            prefs.edit()
                .putString("disconnects", trimmed.joinToString(","))
                .putLong("last_uptime", uptimeSec)
                .apply()
            lastUptimeSec = uptimeSec
        } else if (prev != uptimeSec) {
            lastUptimeSec = uptimeSec
            prefs.edit().putLong("last_uptime", uptimeSec).apply()
        }
        return disconnects()
    }

    fun disconnects(): List<DisconnectEvent> =
        loadDisconnectMillis().map { DisconnectEvent(it, synchronized(timeFmt) { timeFmt.format(Date(it)) }) }

    private fun loadDisconnectMillis(): List<Long> {
        val raw = prefs.getString("disconnects", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(',').mapNotNull { it.toLongOrNull() }
    }

    fun recordSpeedSample(downMbps: Double, nowMs: Long = System.currentTimeMillis()): PeakToday? {
        ensureLoaded()
        val today = LocalDate.now().toString()
        if (peakDay != today) {
            peakDay = today
            peakMbps = 0.0
            peakAtLabel = ""
        }
        if (downMbps > peakMbps && downMbps.isFinite()) {
            peakMbps = downMbps
            peakAtLabel = synchronized(timeFmt) { timeFmt.format(Date(nowMs)) }
            prefs.edit()
                .putString("peak_day", peakDay)
                .putLong("peak_mbps", java.lang.Double.doubleToRawLongBits(peakMbps))
                .putString("peak_at", peakAtLabel)
                .apply()
        }
        return peakToday()
    }

    fun peakToday(): PeakToday? {
        ensureLoaded()
        val today = LocalDate.now().toString()
        return if (peakDay == today && peakMbps > 0.0) PeakToday(peakMbps, peakAtLabel) else null
    }

    fun clearAll() {
        synchronized(this) {
            lastUptimeSec = -1L
            peakDay = ""
            peakMbps = 0.0
            peakAtLabel = ""
        }
        prefs.edit().clear().apply()
    }
}
