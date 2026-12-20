package com.datapulse.app.router

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Lightweight real download speed test (5 MB HTTPS cap, 10s timeout) using Cloudflare edge.
 */
object SpeedTester {
    private const val TEST_URL = "https://speed.cloudflare.com/__down?bytes=5000000"

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun measureDownloadMbps(): Double? {
        return runCatching {
            val startNs = System.nanoTime()
            var totalBytes = 0L
            val req = Request.Builder()
                .url(TEST_URL)
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val stream = resp.body?.byteStream() ?: return null
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    totalBytes += read
                }
            }
            val sec = (System.nanoTime() - startNs) / 1e9
            if (sec <= 0.05 || totalBytes < 50_000L) null
            else (totalBytes * 8.0 / sec) / 1e6
        }.getOrNull()
    }
}
