package com.datapulse.app.router

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

data class UsagePair(val todayBytes: Long, val monthBytes: Long)

/** Home usage accumulated from router WAN counter deltas; skips disk writes when values are unchanged. */
class HomeUsageStore(context: Context) {
    private val prefs = context.getSharedPreferences("home_usage", Context.MODE_PRIVATE)
    @Volatile private var lastCounterCache: Long? = null
    @Volatile private var lastDayCache: String? = null
    @Volatile private var lastMonthCache: String? = null
    @Volatile private var todayBytesCache: Long = 0L
    @Volatile private var monthBytesCache: Long = 0L
    @Volatile private var loaded: Boolean = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            if (prefs.contains("lastCounter")) {
                lastCounterCache = prefs.getLong("lastCounter", -1L)
                lastDayCache = prefs.getString("day", "")
                lastMonthCache = prefs.getString("month", "")
                todayBytesCache = prefs.getLong("today", 0L)
                monthBytesCache = prefs.getLong("monthBytes", 0L)
            }
            loaded = true
        }
    }

    fun record(counterBytes: Long?): UsagePair? {
        ensureLoaded()
        if (counterBytes == null) return current()
        val today = LocalDate.now().toString()
        val month = today.substring(0, 7)
        val last = lastCounterCache
        if (last != null && last == counterBytes && lastDayCache == today && lastMonthCache == month) {
            return UsagePair(todayBytesCache, monthBytesCache)
        }
        var todayBytes = if (lastDayCache == today) todayBytesCache else 0L
        var monthBytes = if (lastMonthCache == month) monthBytesCache else 0L
        if (last != null && last >= 0L) {
            val delta = if (counterBytes >= last) counterBytes - last else counterBytes
            todayBytes += delta
            monthBytes += delta
        }
        lastCounterCache = counterBytes
        lastDayCache = today
        lastMonthCache = month
        todayBytesCache = todayBytes
        monthBytesCache = monthBytes
        prefs.edit()
            .putLong("lastCounter", counterBytes)
            .putString("day", today)
            .putString("month", month)
            .putLong("today", todayBytes)
            .putLong("monthBytes", monthBytes)
            .apply()
        return UsagePair(todayBytes, monthBytes)
    }

    private fun current(): UsagePair? =
        if (lastCounterCache != null) UsagePair(todayBytesCache, monthBytesCache) else null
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
