package com.datapulse.app.router

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

data class UsagePair(val todayBytes: Long, val monthBytes: Long)
data class DailyUsagePoint(val dayLabel: String, val bytes: Long)

/**
 * Delta for a uint32 byte counter (HG630 wan_st wraps at 4 GiB per direction).
 * Decrease without reboot = wrap; decrease with reboot (uptime went backwards) = counter
 * restarted at boot, so current value is the traffic since boot.
 */
object CounterDelta {
    private const val UINT32 = 4294967296L
    fun delta(last: Long, current: Long, rebooted: Boolean): Long = when {
        current >= last -> current - last
        rebooted -> current
        last < UINT32 -> (UINT32 - last) + current
        else -> current
    }
}

/** Home usage accumulated from router WAN counter deltas + 7-day daily history; skips redundant disk writes. */
class HomeUsageStore(context: Context) {
    private val prefs = context.getSharedPreferences("home_usage", Context.MODE_PRIVATE)
    @Volatile private var lastRxCache: Long? = null
    @Volatile private var lastTxCache: Long? = null
    @Volatile private var lastUptimeCache: Long? = null
    @Volatile private var lastDayCache: String? = null
    @Volatile private var lastMonthCache: String? = null
    @Volatile private var todayBytesCache: Long = 0L
    @Volatile private var monthBytesCache: Long = 0L
    @Volatile private var loaded: Boolean = false
    @Volatile private var cachedHistoryDay: String? = null
    @Volatile private var cachedHistoryToday: Long = -1L
    @Volatile private var cachedHistory: List<DailyUsagePoint> = emptyList()

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            // Old builds stored a single "lastCounter" (receive only, send was missed);
            // it cannot seed rx/tx deltas, so first new reading is baseline only.
            if (prefs.contains("lastRx") && prefs.contains("lastTx")) {
                lastRxCache = prefs.getLong("lastRx", -1L).takeIf { it >= 0L }
                lastTxCache = prefs.getLong("lastTx", -1L).takeIf { it >= 0L }
                lastUptimeCache = prefs.getLong("lastUptime", -1L).takeIf { it >= 0L }
            }
            lastDayCache = prefs.getString("day", "")
            lastMonthCache = prefs.getString("month", "")
            todayBytesCache = prefs.getLong("today", 0L)
            monthBytesCache = prefs.getLong("monthBytes", 0L)
            loaded = true
        }
    }

    fun record(rxBytes: Long?, txBytes: Long?, uptimeSec: Long? = null): UsagePair? {
        ensureLoaded()
        if (rxBytes == null || txBytes == null) return current()
        val today = LocalDate.now().toString()
        val month = today.substring(0, 7)
        val lastRx = lastRxCache
        val lastTx = lastTxCache
        if (lastRx == rxBytes && lastTx == txBytes && lastDayCache == today && lastMonthCache == month) {
            return UsagePair(todayBytesCache, monthBytesCache)
        }
        var todayBytes = if (lastDayCache == today) todayBytesCache else 0L
        var monthBytes = if (lastMonthCache == month) monthBytesCache else 0L
        if (lastRx != null && lastTx != null && lastRx >= 0L && lastTx >= 0L) {
            val rebooted = uptimeSec != null && lastUptimeCache != null && uptimeSec < lastUptimeCache!!
            val delta = CounterDelta.delta(lastRx, rxBytes, rebooted) +
                CounterDelta.delta(lastTx, txBytes, rebooted)
            todayBytes += delta
            monthBytes += delta
        }
        lastRxCache = rxBytes
        lastTxCache = txBytes
        if (uptimeSec != null) lastUptimeCache = uptimeSec
        lastDayCache = today
        lastMonthCache = month
        todayBytesCache = todayBytes
        monthBytesCache = monthBytes
        prefs.edit()
            .putLong("lastRx", rxBytes)
            .putLong("lastTx", txBytes)
            .putLong("lastUptime", lastUptimeCache ?: -1L)
            .remove("lastCounter")
            .putString("day", today)
            .putString("month", month)
            .putLong("today", todayBytes)
            .putLong("monthBytes", monthBytes)
            .putLong("hist_$today", todayBytes)
            .apply()
        return UsagePair(todayBytes, monthBytes)
    }

    fun last7Days(): List<DailyUsagePoint> {
        ensureLoaded()
        val todayDate = LocalDate.now()
        val today = todayDate.toString()
        if (cachedHistoryDay == today && cachedHistoryToday == todayBytesCache && cachedHistory.isNotEmpty()) {
            return cachedHistory
        }
        val out = ArrayList<DailyUsagePoint>(7)
        for (offset in 6 downTo 0) {
            val d = todayDate.minusDays(offset.toLong())
            out.add(DailyUsagePoint("${d.dayOfMonth}/${d.monthValue}", prefs.getLong("hist_$d", 0L)))
        }
        cachedHistoryDay = today; cachedHistoryToday = todayBytesCache; cachedHistory = out
        return out
    }

    private fun current(): UsagePair? =
        if (lastRxCache != null) UsagePair(todayBytesCache, monthBytesCache) else null
}

/** Phone usage via NetworkStatsManager; needs Usage Access granted by the user. */
object PhoneUsage {
    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun read(context: Context): Pair<UsagePair, UsagePair>? {
        if (!hasAccess(context)) return null
        val mgr = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun sum(type: Int, start: Long): Long = try {
            val bucket = mgr.querySummaryForDevice(type, null, start, now)
            bucket.rxBytes + bucket.txBytes
        } catch (e: Exception) { 0L }
        @Suppress("DEPRECATION")
        val wifi = UsagePair(
            sum(ConnectivityManager.TYPE_WIFI, todayStart),
            sum(ConnectivityManager.TYPE_WIFI, monthStart)
        )
        @Suppress("DEPRECATION")
        val mobile = UsagePair(
            sum(ConnectivityManager.TYPE_MOBILE, todayStart),
            sum(ConnectivityManager.TYPE_MOBILE, monthStart)
        )
        return wifi to mobile
    }
}
