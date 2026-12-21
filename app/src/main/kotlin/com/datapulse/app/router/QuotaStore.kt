package com.datapulse.app.router

import android.content.Context
import android.net.ConnectivityManager
import java.net.Inet4Address
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Monthly DSL quota configuration & burn-rate projections. */
data class QuotaStats(
    val quotaGb: Int,
    val usedGb: Double,
    val remainingGb: Double,
    val fraction: Float,
    val dailyAvgGb: Double,
    val daysLeft: Int?,
    val daysInCycleLeft: Int,
    val offsetGb: Double = 0.0,
)

class QuotaStore(context: Context) {
    private val prefs = context.getSharedPreferences("quota_prefs", Context.MODE_PRIVATE)
    @Volatile private var cachedQuotaGb: Int? = null
    @Volatile private var cachedResetDay: Int? = null
    @Volatile private var cachedOffsetGb: Double? = null

    fun quotaGb(): Int = cachedQuotaGb ?: prefs.getInt("quota_gb", 150).also { cachedQuotaGb = it }
    fun resetDay(): Int = cachedResetDay ?: prefs.getInt("reset_day", 17).coerceIn(1, 28).also { cachedResetDay = it }
    fun offsetGb(): Double = cachedOffsetGb ?: prefs.getFloat("offset_gb", 0f).toDouble().coerceAtLeast(0.0).also { cachedOffsetGb = it }

    fun save(quotaGb: Int, resetDay: Int, offsetGb: Double = offsetGb()) {
        val safeQuota = quotaGb.coerceIn(10, 5000)
        val safeDay = resetDay.coerceIn(1, 28)
        val safeOffset = offsetGb.coerceIn(0.0, safeQuota.toDouble())
        cachedQuotaGb = safeQuota
        cachedResetDay = safeDay
        cachedOffsetGb = safeOffset
        prefs.edit()
            .putInt("quota_gb", safeQuota)
            .putInt("reset_day", safeDay)
            .putFloat("offset_gb", safeOffset.toFloat())
            .apply()
    }

    fun compute(usedBytes: Long): QuotaStats {
        val qGb = quotaGb()
        val off = offsetGb()
        val usedGb = (off + (usedBytes / 1e9)).coerceAtLeast(0.0)
        val remainingGb = (qGb - usedGb).coerceAtLeast(0.0)
        val fraction = (usedGb / qGb.toDouble()).toFloat().coerceIn(0f, 1f)

        val today = LocalDate.now()
        val rDay = resetDay()
        val cycleStart = if (today.dayOfMonth >= rDay) {
            today.withDayOfMonth(rDay)
        } else {
            today.minusMonths(1).withDayOfMonth(rDay)
        }
        val nextReset = cycleStart.plusMonths(1)
        val elapsedDays = (ChronoUnit.DAYS.between(cycleStart, today).toInt() + 1).coerceAtLeast(1)
        val daysInCycleLeft = ChronoUnit.DAYS.between(today, nextReset).toInt().coerceAtLeast(0)
        val dailyAvgGb = usedGb / elapsedDays.toDouble()
        val daysLeft = if (dailyAvgGb > 0.05) (remainingGb / dailyAvgGb).toInt().coerceAtMost(999) else null
        return QuotaStats(
            quotaGb = qGb,
            usedGb = usedGb,
            remainingGb = remainingGb,
            fraction = fraction,
            dailyAvgGb = dailyAvgGb,
            daysLeft = daysLeft,
            daysInCycleLeft = daysInCycleLeft,
            offsetGb = off,
        )
    }
}

/** Detects the active Wi-Fi network's default IPv4 gateway (router IP) locally. */
object GatewayDetector {
    fun detect(context: Context): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val net = cm.activeNetwork ?: return null
        val lp = cm.getLinkProperties(net) ?: return null
        val routeGw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        if (!routeGw.isNullOrBlank() && routeGw != "0.0.0.0") return routeGw
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val dhcp = lp.dhcpServerAddress
            if (dhcp is Inet4Address) return dhcp.hostAddress
        }
        null
    }.getOrNull()
}
