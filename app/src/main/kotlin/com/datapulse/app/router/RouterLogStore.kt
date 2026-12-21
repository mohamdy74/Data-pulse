package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class LogCategory { DEVICES, SECURITY, CHANGES, ADMIN, CWMP, OTHER }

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
)

/**
 * Local rolling store for ALREADY-REDACTED HG630 V2 router log entries.
 * Breaks past the router firmware's 200-line ring buffer (capped at 2,000 entries).
 * Computes smart categories, daily digest, peak Wi-Fi hour, and config-change alerts.
 */
class RouterLogStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_logs_rolling", Context.MODE_PRIVATE)

    companion object {
        private const val MAX_ENTRIES = 2000

        fun classify(entry: RouterLogEntry): LogCategory {
            val c = entry.content.lowercase()
            return when {
                "modify " in c -> LogCategory.CHANGES
                "login" in c && "admin" in c -> LogCategory.ADMIN
                "connected" in c || "disconnected" in c || "wireless device" in c -> LogCategory.DEVICES
                entry.type.equals("Security", ignoreCase = true) ||
                    "intrusion" in c || "drop" in c || "flood" in c || "attack" in c -> LogCategory.SECURITY
                "cwmp" in c || "sntp" in c || entry.type.equals("System", ignoreCase = true) -> LogCategory.CWMP
                else -> LogCategory.OTHER
            }
        }

        fun buildDigest(entries: List<RouterLogEntry>): LogDigest {
            if (entries.isEmpty()) return LogDigest()
            val todayPrefix = LocalDate.now().toString()
            var joins = 0
            var drops = 0
            var secDrops = 0
            var changes = 0
            var admins = 0
            var cwmp = 0
            val hourCounts = IntArray(24)
            val changeLines = ArrayList<String>(3)

            for (e in entries) {
                val isToday = e.date.startsWith(todayPrefix)
                val cat = classify(e)
                val c = e.content.lowercase()
                if (cat == LogCategory.CHANGES && changeLines.size < 3) {
                    changeLines.add("${e.date.takeLast(8)} · ${e.content.take(90)}")
                }
                if (cat == LogCategory.DEVICES && e.date.length >= 13) {
                    val hr = e.date.substring(11, 13).toIntOrNull()
                    if (hr != null && hr in 0..23) hourCounts[hr]++
                }
                if (!isToday) continue
                when (cat) {
                    LogCategory.DEVICES -> {
                        if ("disconnected" in c) drops++ else joins++
                    }
                    LogCategory.SECURITY -> secDrops++
                    LogCategory.CHANGES -> changes++
                    LogCategory.ADMIN -> admins++
                    LogCategory.CWMP -> cwmp++
                    LogCategory.OTHER -> {}
                }
            }
            var bestHour = -1
            var bestCount = 0
            for (h in 0..23) {
                if (hourCounts[h] > bestCount) {
                    bestCount = hourCounts[h]
                    bestHour = h
                }
            }
            val peakHourStr = if (bestHour >= 0 && bestCount > 0) String.format("%02d:00", bestHour) else null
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
