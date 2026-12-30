package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

enum class LogCategory { DEVICES, SECURITY, CHANGES, ADMIN, CWMP, OTHER }

@Immutable
data class SecurityBreakdown(
    val synFlood: Int = 0,
    val icmpFlood: Int = 0,
    val arpAttack: Int = 0,
    val intrusionDrop: Int = 0,
    val other: Int = 0,
    val peakHour: String? = null,
    val isSpike: Boolean = false,
) {
    val total: Int get() = synFlood + icmpFlood + arpAttack + intrusionDrop + other
}

@Immutable
data class AdminAuditSummary(
    val todayLogins: Int = 0,
    val failedLogins: Int = 0,
    val duplicateLogins: Int = 0,
    val unusualHourLogins: Int = 0,
    val latestEvents: List<String> = emptyList(),
)

@Immutable
data class CwmpAuditSummary(
    val todayEvents: Int = 0,
    val totalEvents: Int = 0,
    val sntpSyncs: Int = 0,
    val lastSeenAt: String? = null,
    val changesAfterCwmp: Int = 0,
)

@Immutable
data class StabilitySummary(
    val longestGapMinutes: Int = 0,
    val longestGapWindow: String? = null,
    val systemEventsToday: Int = 0,
    val disconnectsLast24h: Int = 0,
)

@Immutable
data class LogDigest(
    val totalStored: Int = 0,
    val deviceJoins: Int = 0,
    val deviceDrops: Int = 0,
    val securityDrops: Int = 0,
    val configChanges: Int = 0,
    val adminLogins: Int = 0,
    val cwmpEvents: Int = 0,
    val peakHour: String? = null,
    val latestChanges: List<String> = emptyList(),
    val hourlyActivity: List<Int> = List(24) { 0 },
    val flappingBursts: Int = 0,
    val security: SecurityBreakdown = SecurityBreakdown(),
    val adminAudit: AdminAuditSummary = AdminAuditSummary(),
    val cwmpAudit: CwmpAuditSummary = CwmpAuditSummary(),
    val stability: StabilitySummary = StabilitySummary(),
    val daysCovered: Int = 0,
)

/**
 * Local rolling store for ALREADY-REDACTED HG630 V2 router log entries.
 * Breaks past the router firmware's 200-line ring buffer (capped at 2,000 entries).
 * Computes smart categories, daily digest, 24h activity profile, Wi-Fi flapping bursts,
 * security attack breakdown & spike detection, admin login audit, CWMP/ISP audit,
 * and silent-gap stability correlation.
 */
class RouterLogStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_logs_rolling", Context.MODE_PRIVATE)

    companion object {
        private const val MAX_ENTRIES = 2000
        private val DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private fun parseDateTime(raw: String): LocalDateTime? {
            if (raw.length < 19) return null
            val clean = raw.take(19).replace('T', ' ')
            return runCatching { LocalDateTime.parse(clean, DT_FMT) }.getOrNull()
        }

        fun classify(entry: RouterLogEntry): LogCategory {
            val c = entry.content.lowercase()
            return when {
                "modify " in c -> LogCategory.CHANGES
                "login" in c && ("admin" in c || "user" in c || "fail" in c || "duplicate" in c) -> LogCategory.ADMIN
                "connected" in c || "disconnected" in c || "wireless device" in c -> LogCategory.DEVICES
                entry.type.equals("Security", ignoreCase = true) ||
                    "intrusion" in c || "drop" in c || "flood" in c || "attack" in c -> LogCategory.SECURITY
                "cwmp" in c || "sntp" in c || "acs" in c || entry.type.equals("System", ignoreCase = true) -> LogCategory.CWMP
                else -> LogCategory.OTHER
            }
        }

        fun buildDigest(
            entries: List<RouterLogEntry>,
            disconnectTimestampsMs: List<Long> = emptyList(),
        ): LogDigest {
            if (entries.isEmpty()) return LogDigest()
            val today = LocalDate.now()
            val todayPrefix = today.toString()
            val nowMs = System.currentTimeMillis()
            val cutoff24hMs = nowMs - 86_400_000L
            val disconnects24h = disconnectTimestampsMs.count { it >= cutoff24hMs }

            var joins = 0
            var drops = 0
            var secDrops = 0
            var changes = 0
            var admins = 0
            var cwmp = 0
            var systemToday = 0

            val hourCounts = IntArray(24)
            val secHourCounts = IntArray(24)
            val daysSet = HashSet<String>()
            val changeLines = ArrayList<String>(5)
            val adminEvents = ArrayList<String>(5)

            var syn = 0
            var icmp = 0
            var arp = 0
            var intrusion = 0
            var secOther = 0
            var secTotalAllDays = 0

            var adminFailed = 0
            var adminDuplicate = 0
            var adminUnusual = 0

            var cwmpTotal = 0
            var sntpCount = 0
            var lastCwmpAt: String? = null

            val deviceTimes = ArrayList<LocalDateTime>()
            val cwmpTimes = ArrayList<LocalDateTime>()
            val changeTimes = ArrayList<LocalDateTime>()
            val last24hTimes = ArrayList<LocalDateTime>()
            val nowDt = LocalDateTime.now()
            val cutoff24hDt = nowDt.minusHours(24)

            for (e in entries) {
                val isToday = e.date.startsWith(todayPrefix)
                if (e.date.length >= 10) daysSet.add(e.date.take(10))
                val dt = parseDateTime(e.date)
                val hr = if (e.date.length >= 13) e.date.substring(11, 13).toIntOrNull() else null
                val cat = classify(e)
                val c = e.content.lowercase()

                if (dt != null && !dt.isBefore(cutoff24hDt)) {
                    last24hTimes.add(dt)
                }

                when (cat) {
                    LogCategory.CHANGES -> {
                        if (changeLines.size < 5) {
                            changeLines.add("${e.date.takeLast(8)} · ${e.content.take(90)}")
                        }
                        if (dt != null) changeTimes.add(dt)
                        if (isToday) changes++
                    }
                    LogCategory.DEVICES -> {
                        if (hr != null && hr in 0..23) hourCounts[hr]++
                        if (dt != null) deviceTimes.add(dt)
                        if (isToday) {
                            if ("disconnected" in c) drops++ else joins++
                        }
                    }
                    LogCategory.SECURITY -> {
                        secTotalAllDays++
                        if (hr != null && hr in 0..23) secHourCounts[hr]++
                        when {
                            "syn" in c && "flood" in c -> syn++
                            "icmp" in c && "flood" in c -> icmp++
                            "arp" in c -> arp++
                            "intrusion" in c || "drop" in c -> intrusion++
                            else -> secOther++
                        }
                        if (isToday) secDrops++
                    }
                    LogCategory.ADMIN -> {
                        if (adminEvents.size < 4) {
                            adminEvents.add("${e.date.takeLast(8)} · ${e.content.take(80)}")
                        }
                        if ("fail" in c || "wrong" in c || "error" in c) adminFailed++
                        if ("duplicate" in c) adminDuplicate++
                        if (hr != null && hr in 1..5) adminUnusual++
                        if (isToday) admins++
                    }
                    LogCategory.CWMP -> {
                        if ("cwmp" in c || "acs" in c) {
                            cwmpTotal++
                            if (lastCwmpAt == null) lastCwmpAt = e.date.take(16)
                            if (dt != null) cwmpTimes.add(dt)
                        }
                        if ("sntp" in c || "ntp" in c) sntpCount++
                        if (isToday) {
                            cwmp++
                            if (e.type.equals("System", ignoreCase = true)) systemToday++
                        }
                    }
                    LogCategory.OTHER -> {}
                }
            }

            // Peak Wi-Fi hour
            var bestHour = -1
            var bestCount = 0
            for (h in 0..23) {
                if (hourCounts[h] > bestCount) {
                    bestCount = hourCounts[h]
                    bestHour = h
                }
            }
            val peakHourStr = if (bestHour >= 0 && bestCount > 0) String.format("%02d:00", bestHour) else null

            // Peak Security hour
            var bestSecHour = -1
            var bestSecCount = 0
            for (h in 0..23) {
                if (secHourCounts[h] > bestSecCount) {
                    bestSecCount = secHourCounts[h]
                    bestSecHour = h
                }
            }
            val secPeakStr = if (bestSecHour >= 0 && bestSecCount > 0) String.format("%02d:00", bestSecHour) else null

            val daysCovered = daysSet.size.coerceAtLeast(1)
            val dailySecAvg = secTotalAllDays.toDouble() / daysCovered.toDouble()
            val secSpike = daysCovered >= 2 && secDrops >= 5 && secDrops >= dailySecAvg * 2.0

            // Detect Wi-Fi flapping bursts (3+ device events within 5 minutes)
            var flappingBursts = 0
            if (deviceTimes.size >= 3) {
                val sortedDev = deviceTimes.sorted()
                var i = 0
                while (i + 2 < sortedDev.size) {
                    val spanMin = Duration.between(sortedDev[i], sortedDev[i + 2]).toMinutes()
                    if (spanMin in 0..5) {
                        flappingBursts++
                        i += 3
                    } else {
                        i++
                    }
                }
            }

            // Detect config changes occurring within 10 min after a CWMP event
            var changesAfterCwmp = 0
            if (cwmpTimes.isNotEmpty() && changeTimes.isNotEmpty()) {
                for (ct in changeTimes) {
                    val correlated = cwmpTimes.any { cw ->
                        val diff = Duration.between(cw, ct).toMinutes()
                        diff in 0..10 || abs(diff) <= 1
                    }
                    if (correlated) changesAfterCwmp++
                }
            }

            // Silent gap analysis in last 24h
            var longestGapMin = 0
            var longestGapWin: String? = null
            if (last24hTimes.size >= 2) {
                val sorted24 = last24hTimes.sorted()
                for (i in 0 until sorted24.size - 1) {
                    val gap = Duration.between(sorted24[i], sorted24[i + 1]).toMinutes().toInt()
                    if (gap > longestGapMin) {
                        longestGapMin = gap
                        val a = String.format("%02d:%02d", sorted24[i].hour, sorted24[i].minute)
                        val b = String.format("%02d:%02d", sorted24[i + 1].hour, sorted24[i + 1].minute)
                        longestGapWin = "$a → $b"
                    }
                }
            }

            return LogDigest(
                totalStored = entries.size,
                deviceJoins = joins,
                deviceDrops = drops,
                securityDrops = secDrops,
                configChanges = changes,
                adminLogins = admins,
                cwmpEvents = cwmp,
                peakHour = peakHourStr,
                latestChanges = changeLines,
                hourlyActivity = hourCounts.toList(),
                flappingBursts = flappingBursts,
                security = SecurityBreakdown(
                    synFlood = syn,
                    icmpFlood = icmp,
                    arpAttack = arp,
                    intrusionDrop = intrusion,
                    other = secOther,
                    peakHour = secPeakStr,
                    isSpike = secSpike,
                ),
                adminAudit = AdminAuditSummary(
                    todayLogins = admins,
                    failedLogins = adminFailed,
                    duplicateLogins = adminDuplicate,
                    unusualHourLogins = adminUnusual,
                    latestEvents = adminEvents,
                ),
                cwmpAudit = CwmpAuditSummary(
                    todayEvents = cwmp,
                    totalEvents = cwmpTotal,
                    sntpSyncs = sntpCount,
                    lastSeenAt = lastCwmpAt,
                    changesAfterCwmp = changesAfterCwmp,
                ),
                stability = StabilitySummary(
                    longestGapMinutes = longestGapMin,
                    longestGapWindow = longestGapWin,
                    systemEventsToday = systemToday,
                    disconnectsLast24h = disconnects24h,
                ),
                daysCovered = daysCovered,
            )
        }
    }

    /** Merges newly fetched (already-redacted) router log entries, deduplicated, newest first. */
    fun merge(incoming: List<RouterLogEntry>): List<RouterLogEntry> {
        val seen = LinkedHashMap<String, RouterLogEntry>(MAX_ENTRIES)
        fun putAll(list: List<RouterLogEntry>) {
            for (e in list) {
                val key = "${e.date}|${e.type}|${e.level}|${e.content}"
                if (key !in seen) seen[key] = e
            }
        }
        putAll(incoming)
        putAll(load())
        val merged = seen.values.take(MAX_ENTRIES)
        save(merged)
        return merged
    }

    fun load(): List<RouterLogEntry> {
        val raw = prefs.getString("entries_json", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<RouterLogEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                RouterLogEntry(
                    date = o.optString("d"),
                    type = o.optString("t"),
                    level = o.optString("l"),
                    content = o.optString("c"),
                )
            )
        }
        return out
    }

    private fun save(entries: List<RouterLogEntry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject()
                    .put("d", e.date)
                    .put("t", e.type)
                    .put("l", e.level)
                    .put("c", e.content)
            )
        }
        prefs.edit().putString("entries_json", arr.toString()).apply()
    }
}
