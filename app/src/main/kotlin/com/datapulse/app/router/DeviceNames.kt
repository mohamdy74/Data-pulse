package com.datapulse.app.router

import android.content.Context

/** Local custom device names keyed by MAC. Display priority over router name. */
class DeviceNames(context: Context) {
    private val prefs = context.getSharedPreferences("device_names", Context.MODE_PRIVATE)

    fun all(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()

    fun set(mac: String, name: String) {
        val key = mac.uppercase()
        if (name.isBlank()) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, name.trim()).apply()
    }
}
