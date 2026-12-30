package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class LineHealthSample(
    val timestampMs: Long,
    val downMbps: Double,
    val snrDown: Double?,
    val crcDown: Long,
)

/**
 * Rolling 7-day hourly snapshots of DSL sync rate, SNR margin, and CRC errors.
 * Keeps up to 168 samples locally to document line degradation over time.
 */
class LineHealthStore(context: Context) {
    private val prefs = context.getSharedPreferences("line_health_history", Context.MODE_PRIVATE)

    fun record(
        downMbps: Double?,
        snrDownRaw: String?,
        crcDown: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (downMbps == null || downMbps <= 0.0 || !downMbps.isFinite()) return
        val lastAt = prefs.getLong("last_sample_at", 0L)
        if (nowMs - lastAt < SAMPLE_INTERVAL_MS) return

        val snrNum = snrDownRaw
            ?.replace(Regex("[^0-9.-]"), "")
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() }

        val list = load().toMutableList()
        list.add(LineHealthSample(nowMs, downMbps, snrNum, (crcDown ?: 0L).coerceAtLeast(0L)))
        val cutoff = nowMs - MAX_AGE_MS
        val trimmed = list.filter { it.timestampMs >= cutoff }.takeLast(MAX_SAMPLES)

        val arr = JSONArray()
        for (s in trimmed) {
            val o = JSONObject()
                .put("t", s.timestampMs)
                .put("d", s.downMbps)
                .put("c", s.crcDown)
            if (s.snrDown != null) o.put("s", s.snrDown)
            arr.put(o)
        }
        prefs.edit()
            .putString("samples", arr.toString())
            .putLong("last_sample_at", nowMs)
            .apply()
    }

    fun load(): List<LineHealthSample> {
        val raw = prefs.getString("samples", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LineHealthSample>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                LineHealthSample(
                    timestampMs = o.optLong("t", 0L),
                    downMbps = o.optDouble("d", 0.0),
                    snrDown = if (o.has("s") && !o.isNull("s")) o.optDouble("s") else null,
                    crcDown = o.optLong("c", 0L),
                )
            )
        }
        return out
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 3_600_000L // 1 hour
        private const val MAX_AGE_MS = 7L * 24L * 3_600_000L // 7 days
        private const val MAX_SAMPLES = 168
    }
}
