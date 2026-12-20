package com.datapulse.app.router

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure, stateless parsing helpers for router JSON responses.
 * Separated from RouterClient so they can be unit-tested with JUnit on the JVM.
 */
object RouterParsers {
    private const val UINT32_MOD = 1L shl 32
    const val FAMILY_DNS_PRIMARY = "185.228.168.168"
    const val FAMILY_DNS_SECONDARY = "185.228.169.168"

    fun isFamilyDns(primary: String, secondary: String): Boolean =
        primary.trim() == FAMILY_DNS_PRIMARY && secondary.trim() == FAMILY_DNS_SECONDARY

    private fun cleanOpt(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optString(key).trim()
        return if (v.isBlank() || v.equals("null", ignoreCase = true)) null else v
    }

    /** wan_st: pick INTERNET_TR069_R_VID, else largest non-zero INTERNET WAN. Never sum. */
    fun parseWanCounter(raw: String?): Pair<Long, Long>? {
        if (raw.isNullOrBlank()) return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        var fallback: Pair<Long, Long>? = null
        var fallbackTotal = 0L
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = cleanOpt(o, "Name").orEmpty()
            val rx = o.optLong("receivebytes", -1L).takeIf { it >= 0L } ?: continue
            val tx = o.optLong("sendbytes", -1L).takeIf { it >= 0L } ?: continue
            if (name.equals("INTERNET_TR069_R_VID", ignoreCase = true) && rx + tx > 0L) return rx to tx
            if (name.contains("INTERNET", ignoreCase = true) && rx + tx > fallbackTotal) {
                fallback = rx to tx; fallbackTotal = rx + tx
            }
        }
        return fallback
    }

    /** uint32 counter delta; rebooted = current is post-boot traffic. */
    fun counterDelta(prev: Long, curr: Long, rebooted: Boolean): Long {
        if (curr < 0L) return 0L
        if (rebooted) return curr
        if (curr >= prev) return curr - prev
        val wrapped = (UINT32_MOD - prev) + curr
        return if (prev in 0L until UINT32_MOD && wrapped in 0L until (UINT32_MOD / 2)) wrapped else curr
    }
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
                    name = cleanOpt(o, "ActualName") ?: cleanOpt(o, "HostName") ?: "—",
                    ip = cleanOpt(o, "IPAddress").orEmpty(),
                    mac = cleanOpt(o, "MACAddress").orEmpty(),
                    active = o.optBoolean("Active"),
                    iface = cleanOpt(o, "Layer2Interface").orEmpty(),
                    rssiDbm = if (o.optBoolean("Active")) cleanOpt(o, "Rssi") ?: "" else "",
                    linkRate = if (o.optBoolean("Active")) cleanOpt(o, "AssociatedDeviceRate") ?: "" else "",
                    phyType = if (o.optBoolean("Active")) cleanOpt(o, "X_PhyType") ?: "" else "",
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
