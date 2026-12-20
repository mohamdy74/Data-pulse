package com.datapulse.app.router

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat

/** Tracks known MACs; first run seeds silently, later new active devices alert. */
class NewDeviceAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("known_devices", Context.MODE_PRIVATE)
    @Volatile private var channelCreated = false
    @Volatile private var knownCache: Set<String>? = null
    @Volatile private var seededCache: Boolean? = null

    fun check(devices: List<Device>): List<Device> {
        if (devices.isEmpty()) return emptyList()
        val macs = HashSet<String>(devices.size)
        for (d in devices) {
            if (d.upperMac.isNotBlank()) macs.add(d.upperMac)
        }
        val isSeeded = seededCache ?: prefs.contains("seeded").also { seededCache = it }
        if (!isSeeded) {
            seededCache = true
            knownCache = macs
            prefs.edit().putBoolean("seeded", true)
                .putStringSet("macs", HashSet(macs)).apply()
            return emptyList()
        }
        val known = knownCache ?: (prefs.getStringSet("macs", emptySet())?.toSet() ?: emptySet()).also { knownCache = it }
        val fresh = devices.filter { it.active && it.upperMac.isNotBlank() && it.upperMac !in known }
        if (!known.containsAll(macs)) {
            val merged = HashSet<String>(known.size + macs.size).apply {
                addAll(known)
                addAll(macs)
            }
            knownCache = merged
            prefs.edit().putStringSet("macs", HashSet(merged)).apply()
        }
        if (fresh.isNotEmpty()) {
            fresh.forEach { notify(it) }
        }
        return fresh
    }

    private fun notify(dev: Device) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (!channelCreated) {
            mgr.createNotificationChannel(NotificationChannel(
                "new_device", "New device", NotificationManager.IMPORTANCE_DEFAULT))
            channelCreated = true
        }
        val n = NotificationCompat.Builder(context, "new_device")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(context.getString(com.datapulse.app.R.string.new_device))
            .setContentText(dev.name)
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(dev.upperMac.hashCode(), n) }
    }
}
