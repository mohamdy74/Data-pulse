package com.datapulse.app.router

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

data class UsagePair(val todayBytes: Long, val monthBytes: Long)

/** Home usage accumulated from router WAN counter deltas; counting starts at first reading. */
class HomeUsageStore(context: Context) {
    private val prefs = context.getSharedPreferences("home_usage", Context.MODE_PRIVATE)

    fun record(counterBytes: Long?): UsagePair? {
        if (counterBytes == null) return current()
        val today = LocalDate.now().toString()
        val month = today.substring(0, 7)
        var todayBytes = if (prefs.getString("day", "") == today) prefs.getLong("today", 0) else 0L
        var monthBytes = if (prefs.getString("month", "") == month) prefs.getLong("monthBytes", 0) else 0L
        val last = prefs.getLong("lastCounter", -1)
        if (last >= 0) {
            val delta = if (counterBytes >= last) counterBytes - last else counterBytes
            todayBytes += delta; monthBytes += delta
        }
        prefs.edit().putLong("lastCounter", counterBytes).putString("day", today)
            .putString("month", month).putLong("today", todayBytes)
            .putLong("monthBytes", monthBytes).apply()
        return UsagePair(todayBytes, monthBytes)
    }

    private fun current(): UsagePair? =
        if (prefs.contains("lastCounter"))
            UsagePair(prefs.getLong("today", 0), prefs.getLong("monthBytes", 0)) else null
}

/** Phone usage via NetworkStatsManager; needs Usage Access granted by the user. */
object PhoneUsage {
    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun read(context: Context): Pair<UsagePair, UsagePair>? {
        if (!hasAccess(context)) return null
        val mgr = context.getSystemService(NetworkStatsManager::class.java)
        fun sum(type: Int, from: LocalDate): Long = try {
            val start = from.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val bucket = mgr.querySummaryForDevice(type, null, start, System.currentTimeMillis())
            bucket.rxBytes + bucket.txBytes
        } catch (e: Exception) { 0L }
        val today = LocalDate.now()
        val monthStart = today.withDayOfMonth(1)
        @Suppress("DEPRECATION")
        val wifi = UsagePair(sum(ConnectivityManager.TYPE_WIFI, today),
            sum(ConnectivityManager.TYPE_WIFI, monthStart))
        @Suppress("DEPRECATION")
        val mobile = UsagePair(sum(ConnectivityManager.TYPE_MOBILE, today),
            sum(ConnectivityManager.TYPE_MOBILE, monthStart))
        return wifi to mobile
    }
}
