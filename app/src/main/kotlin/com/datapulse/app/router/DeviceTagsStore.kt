package com.datapulse.app.router

import android.content.Context

/**
 * Stores lightweight device tags ("family", "work", "guest", "iot") per uppercase MAC.
 */
class DeviceTagsStore(context: Context) {
    private val prefs = context.getSharedPreferences("device_tags", Context.MODE_PRIVATE)

    fun all(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun set(mac: String, tag: String) {
        val key = mac.trim().uppercase()
        if (key.isBlank()) return
        if (tag.isBlank()) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, tag).apply()
    }
}
