package com.datapulse.app.router

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat

/** Tracks known MACs; first run seeds silently, later new active devices alert. */
class NewDeviceAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("known_devices", Context.MODE_PRIVATE)

    fun check(devices: List<Device>): List<Device> {
        val macs = devices.map { it.mac.uppercase() }.filter { it.isNotBlank() }.toSet()
        if (!prefs.contains("seeded")) {
            prefs.edit().putBoolean("seeded", true)
                .putStringSet("macs", macs).apply()
            return emptyList()
        }
        val known = prefs.getStringSet("macs", emptySet()) ?: emptySet()
        val fresh = devices.filter { it.active && it.mac.uppercase() !in known }
        if (macs != known) prefs.edit().putStringSet("macs", known + macs).apply()
        fresh.forEach { notify(it) }
        return fresh
    }

    private fun notify(dev: Device) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(NotificationChannel(
            "new_device", "New device", NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(context, "new_device")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(context.getString(com.datapulse.app.R.string.new_device))
            .setContentText(dev.name)
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(dev.mac.hashCode(), n) }
    }
}
