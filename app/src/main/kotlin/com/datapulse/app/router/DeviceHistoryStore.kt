package com.datapulse.app.router

import android.content.Context

enum class DeviceKind { PHONE, LAPTOP, TV, OTHER }

/** Lightweight local device kind classifier based on hostname/custom name hints. */
fun classifyDevice(name: String, customName: String?): DeviceKind {
    val s = "${customName.orEmpty()} $name".lowercase()
    return when {
        anyOf(s, "iphone", "ipad", "android", "galaxy", "redmi", "xiaomi", "poco", "vivo", "oppo", "realme", "pixel", "oneplus", "huawei", "honor", "phone", "mobile", "موبايل") -> DeviceKind.PHONE
        anyOf(s, "tv", "samsung", "lg", "bravia", "chromecast", "firetv", "mi-box", "mibox", "appletv", "roku", "webos", "tizen", "تلفزيون", "شاشة") -> DeviceKind.TV
        anyOf(s, "laptop", "desktop", "macbook", "imac", "windows", "ubuntu", "linux", "thinkpad", "dell", "hp", "lenovo", "asus", "acer", "pc", "لاب", "كمبيوتر") -> DeviceKind.LAPTOP
        else -> DeviceKind.OTHER
    }
}

private fun anyOf(text: String, vararg needles: String): Boolean {
    for (n in needles) if (n in text) return true
    return false
}

/** Tracks last-seen epoch millis per MAC; flushes to disk at most once every 60s. */
class DeviceHistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("device_history", Context.MODE_PRIVATE)
    private val map = HashMap<String, Long>()
    @Volatile private var loaded = false
    @Volatile private var lastFlushAt = 0L

    fun loadAll(): Map<String, Long> {
        ensureLoaded()
        return synchronized(map) { HashMap(map) }
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(map) {
            if (loaded) return
            for ((k, v) in prefs.all) {
                if (v is Long) map[k] = v
            }
            loaded = true
        }
    }

    fun recordOnline(devices: List<Device>, nowMs: Long): Map<String, Long> {
        ensureLoaded()
        var dirty = false
        synchronized(map) {
            for (d in devices) {
                if (!d.active || d.upperMac.isBlank()) continue
                val prev = map[d.upperMac]
                if (prev == null || nowMs - prev >= 60_000L) {
                    map[d.upperMac] = nowMs
                    dirty = true
                }
            }
            if (dirty && nowMs - lastFlushAt >= 60_000L) {
                val ed = prefs.edit()
                for ((k, v) in map) ed.putLong(k, v)
                ed.apply()
                lastFlushAt = nowMs
            }
            return if (dirty) HashMap(map) else emptyMap()
        }
    }

    fun ipSortKey(ip: String): Long {
        val parts = ip.split('.')
        if (parts.size != 4) return Long.MAX_VALUE
        var acc = 0L
        for (p in parts) {
            val v = p.toLongOrNull() ?: return Long.MAX_VALUE
            acc = (acc shl 8) or (v and 0xFFL)
        }
        return acc
    }
}
