package com.datapulse.app.router

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure, stateless parsing helpers for router JSON responses.
 * Separated from RouterClient so they can be unit-tested with JUnit on the JVM.
 */
object RouterParsers {
    private val ERRCODE_REGEX = Regex(""""errcode"\s*:\s*"?(\d+)"?""", RegexOption.IGNORE_CASE)

    fun extractErrCode(reply: String): String? =
        ERRCODE_REGEX.find(reply)?.groupValues?.get(1)

    fun isRouterError(errCategory: String?, errCode: String?): Boolean {
        val badCode = !errCode.isNullOrBlank() && errCode != "0"
        val badCat = !errCategory.isNullOrBlank() && errCategory != "ok"
        return badCode || badCat
    }

    fun isPrivateIpv4(host: String): Boolean {
        val h = host.trim()
        if (h == "localhost" || h.startsWith("127.")) return true
        val parts = h.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        return nums[0] == 10 ||
            (nums[0] == 192 && nums[1] == 168) ||
            (nums[0] == 172 && nums[1] in 16..31)
    }

    fun parseDevices(raw: String?): List<Device> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = ArrayList<Device>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                Device(
                    name = o.optString("ActualName").ifBlank { o.optString("HostName") }.ifBlank { "—" },
                    ip = o.optString("IPAddress"),
                    mac = o.optString("MACAddress"),
                    active = o.optBoolean("Active"),
                    iface = o.optString("Layer2Interface"),
                    rssiDbm = o.optString("Rssi").takeIf { it.isNotBlank() && it != "null" } ?: "",
                    linkRate = o.optString("AssociatedDeviceRate").takeIf { it.isNotBlank() && it != "null" } ?: "",
                    phyType = o.optString("X_PhyType").takeIf { it.isNotBlank() && it != "null" } ?: "",
                )
            )
        }
        list.sortByDescending { it.active }
        return list
    }

    fun firstNonBlank(o: JSONObject?, vararg keys: String): String? {
        if (o == null) return null
        for (k in keys) {
            o.optString(k).takeIf { it.isNotBlank() && it != "null" }?.let { return it }
        }
        return null
    }

    fun firstNonNegativeLong(o: JSONObject?, vararg keys: String): Long? {
        if (o == null) return null
        for (k in keys) {
            val v = o.optString(k).trim().toLongOrNull()
            if (v != null && v >= 0L) return v
        }
        return null
    }
}
