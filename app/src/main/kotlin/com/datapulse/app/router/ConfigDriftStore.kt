package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable

@Immutable
data class DriftItem(
    val field: String,
    val expected: String,
    val actual: String,
)

/**
 * Local baseline snapshot of critical router settings (Wi-Fi + Security).
 * Detects silent changes made outside DataPulse (config drift) and reports exact diffs.
 */
class ConfigDriftStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_config_baseline", Context.MODE_PRIVATE)

    fun hasBaseline(): Boolean = prefs.getBoolean("saved", false)

    fun saveBaseline(wifi: WifiSettings?, security: SecurityInfo?) {
        val e = prefs.edit().putBoolean("saved", true)
        if (wifi != null) {
            e.putString("ssid", wifi.ssid)
                .putString("channel", wifi.channel)
                .putString("mode", wifi.mode)
                .putString("power", wifi.power)
                .putBoolean("hide_ssid", wifi.hideSsid)
                .putInt("max_clients", wifi.maxClients)
        }
        if (security != null) {
            e.putString("fw_level", security.firewallLevel)
                .putBoolean("dmz_on", security.dmzEnabled)
        }
        e.apply()
    }

    fun detect(wifi: WifiSettings?, security: SecurityInfo?): List<DriftItem> {
        if (!hasBaseline()) {
            if (wifi != null || security != null) saveBaseline(wifi, security)
            return emptyList()
        }
        val diffs = ArrayList<DriftItem>()
        if (wifi != null) {
            val bSsid = prefs.getString("ssid", null)
            if (!bSsid.isNullOrBlank() && wifi.ssid.isNotBlank() && bSsid != wifi.ssid) {
                diffs.add(DriftItem("SSID", bSsid, wifi.ssid))
            }
            val bCh = prefs.getString("channel", null)
            if (!bCh.isNullOrBlank() && wifi.channel.isNotBlank() && bCh != wifi.channel) {
                diffs.add(DriftItem("Channel", bCh, wifi.channel))
            }
            val bMode = prefs.getString("mode", null)
            if (!bMode.isNullOrBlank() && wifi.mode.isNotBlank() && bMode != wifi.mode) {
                diffs.add(DriftItem("Mode", bMode, wifi.mode))
            }
            val bPow = prefs.getString("power", null)
            if (!bPow.isNullOrBlank() && wifi.power.isNotBlank() && bPow != wifi.power) {
                diffs.add(DriftItem("Power", bPow, wifi.power))
            }
            if (prefs.contains("hide_ssid")) {
                val bHide = prefs.getBoolean("hide_ssid", wifi.hideSsid)
                if (bHide != wifi.hideSsid) {
                    diffs.add(DriftItem("Hidden", bHide.toString(), wifi.hideSsid.toString()))
                }
            }
            if (prefs.contains("max_clients")) {
                val bMax = prefs.getInt("max_clients", wifi.maxClients)
                if (bMax != wifi.maxClients) {
                    diffs.add(DriftItem("MaxClients", bMax.toString(), wifi.maxClients.toString()))
                }
            }
        }
        if (security != null) {
            val bFw = prefs.getString("fw_level", null)
            if (!bFw.isNullOrBlank() && security.firewallLevel.isNotBlank() && !bFw.equals(security.firewallLevel, true)) {
                diffs.add(DriftItem("Firewall", bFw, security.firewallLevel))
            }
            if (prefs.contains("dmz_on")) {
                val bDmz = prefs.getBoolean("dmz_on", security.dmzEnabled)
                if (bDmz != security.dmzEnabled) {
                    diffs.add(DriftItem("DMZ", if (bDmz) "ON" else "OFF", if (security.dmzEnabled) "ON" else "OFF"))
                }
            }
        }
        return diffs
    }

    fun baselineWifi(current: WifiSettings): WifiSettings {
        return current.copy(
            ssid = prefs.getString("ssid", null)?.takeIf { it.isNotBlank() } ?: current.ssid,
            channel = prefs.getString("channel", null)?.takeIf { it.isNotBlank() } ?: current.channel,
            mode = prefs.getString("mode", null)?.takeIf { it.isNotBlank() } ?: current.mode,
            power = prefs.getString("power", null)?.takeIf { it.isNotBlank() } ?: current.power,
            hideSsid = if (prefs.contains("hide_ssid")) prefs.getBoolean("hide_ssid", current.hideSsid) else current.hideSsid,
            maxClients = if (prefs.contains("max_clients")) prefs.getInt("max_clients", current.maxClients) else current.maxClients,
        )
    }
}
