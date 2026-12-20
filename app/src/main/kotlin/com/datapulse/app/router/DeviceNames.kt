package com.datapulse.app.router

import android.content.Context

/** Local custom device names keyed by MAC. Display priority over router name. */
class DeviceNames(context: Context) {
    private val prefs = context.getSharedPreferences("device_names", Context.MODE_PRIVATE)
    @Volatile private var cache: Map<String, String>? = null

    fun all(): Map<String, String> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val loaded = prefs.all.mapNotNull { (k, v) ->
                (v as? String)?.takeIf { it.isNotBlank() }?.let { k to it }
            }.toMap()
            cache = loaded
            return loaded
        }
    }

    fun set(mac: String, name: String) {
        val key = mac.uppercase()
        val trimmed = name.trim()
        synchronized(this) {
            val current = cache?.toMutableMap() ?: all().toMutableMap()
            if (trimmed.isBlank()) {
                current.remove(key)
                prefs.edit().remove(key).apply()
            } else {
                current[key] = trimmed
                prefs.edit().putString(key, trimmed).apply()
            }
            cache = current
        }
    }
}
