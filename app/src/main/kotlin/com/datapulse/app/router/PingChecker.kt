package com.datapulse.app.router

import android.content.Context
import android.net.wifi.WifiManager
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

data class PingStats(
    val routerMs: Long?,
    val internetMs: Long?,
    val jitterMs: Long?,
)

/** Lightweight TCP RTT probe (router vs internet) so users can isolate Wi-Fi lag vs ISP lag. */
object PingChecker {
    private fun tcpRttMs(host: String, port: Int, timeoutMs: Int = 1200): Long? {
        val start = System.nanoTime()
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }.getOrNull()
    }

    fun measure(routerIp: String): PingStats {
        val rSamples = ArrayList<Long>(3)
        repeat(3) {
            val r = tcpRttMs(routerIp, 80, 900) ?: tcpRttMs(routerIp, 443, 900)
            if (r != null) rSamples.add(r)
        }
        val routerAvg = if (rSamples.isNotEmpty()) rSamples.average().toLong() else null
        val jitter = if (rSamples.size >= 2) {
            var diffSum = 0L
            for (i in 1 until rSamples.size) diffSum += abs(rSamples[i] - rSamples[i - 1])
            diffSum / (rSamples.size - 1)
        } else null
        val internet = tcpRttMs("1.1.1.1", 53, 1500) ?: tcpRttMs("8.8.8.8", 53, 1500)
        return PingStats(routerMs = routerAvg, internetMs = internet, jitterMs = jitter)
    }
}

data class ChannelAdvice(val recommended: Int, val crowdedNote: String?)

/** Suggests the least congested non-overlapping 2.4 GHz channel (1, 6, or 11). */
object ChannelAdvisor {
    @Suppress("DEPRECATION")
    fun suggest(context: Context, currentChannel: String?): ChannelAdvice {
        val bestFallback = when (currentChannel) {
            "1" -> 6
            "6" -> 11
            else -> 1
        }
        return runCatching {
            val wm = context.applicationContext.getSystemService(WifiManager::class.java)
                ?: return ChannelAdvice(bestFallback, null)
            val scans = wm.scanResults ?: return ChannelAdvice(bestFallback, null)
            if (scans.isEmpty()) return ChannelAdvice(bestFallback, null)
            val counts = intArrayOf(0, 0, 0) // ch 1, 6, 11
            for (sr in scans) {
                val freq = sr.frequency
                if (freq !in 2400..2485) continue
                val ch = ((freq - 2407) / 5).coerceIn(1, 13)
                when {
                    abs(ch - 1) <= 2 -> counts[0]++
                    abs(ch - 6) <= 2 -> counts[1]++
                    abs(ch - 11) <= 2 -> counts[2]++
                }
            }
            val minIdx = counts.indices.minByOrNull { counts[it] } ?: 0
            val best = intArrayOf(1, 6, 11)[minIdx]
            ChannelAdvice(best, "Ch1:${counts[0]} · Ch6:${counts[1]} · Ch11:${counts[2]}")
        }.getOrDefault(ChannelAdvice(bestFallback, null))
    }
}
