package com.datapulse.app.router

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure, JVM-testable protocol helpers for verified Huawei HG630 V2 endpoints:
 * - Guest SSID2: GET/POST /api/ntwk/wlan_ssids?showpass=false
 * - Per-SSID MAC filter: GET/POST /api/ntwk/wlanfilterone
 *
 * NOTE: WpaPreSharedKey is deliberately excluded from [GuestSsidSettings] so it is
 * never cached, logged, or persisted; pass it directly to [buildWlanSsidPayload] in memory only.
 */
data class GuestSsidSettings(
    val id: String = GUEST_SSID2_ID,
    val name: String = "SSID2",
    val ssid: String = "",
    val enable: Boolean = false,
    val maxClients: Int = 8,
    val secMode: String = "WPAand11i",
    val wpaEncModes: String = "TKIPEncryption",
    val wpaIeeeEncModes: String = "AESEncryption",
    val wpaMixEncModes: String = "TKIPandAESEncryption",
    val basicAuthMode: String = "None",
    val wepEncLevel: String = "104-bit",
    val wepKeyIndex: Int = 1,
    val isolateControl: Boolean = true,
    val hideBroadcast: Boolean = false,
    val frequency: String = "2.4GHz",
    val isActiveItem: Boolean = true,
) {
    companion object {
        const val GUEST_SSID2_ID = "InternetGatewayDevice.LANDevice.1.WLANConfiguration.2."
    }
}

data class SsidMacFilter(
    val id: String,
    val ssidLabel: String,
    val frequencyBand: String = "2.4GHz",
    val enabled: Boolean = false,
    /** 1 = allow-list ("Only allow specific computers"), 0 = block-list ("Disallow specific computers"). */
    val policy: Int = 0,
    val macs: List<String> = emptyList(),
) {
    val isAllowList: Boolean get() = policy == 1
}

data class WlanSsidResponse(
    val errCode: Int?,
    val csrfParam: String?,
    val csrfToken: String?,
) {
    val ok: Boolean get() = errCode == null || errCode == 0
}

object GuestWifiProtocol {
    const val MAX_MAC_FILTERS = 32
    private val MAC_REGEX = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
    private val CSRF_PARAM_RE = Regex(""""csrf_param"\s*:\s*"([^"]+)"""")
    private val CSRF_TOKEN_RE = Regex(""""csrf_token"\s*:\s*"([^"]+)"""")

    /** Strips Huawei's `while(1); /* ... */` JSON wrapper. */
    fun unwrapHuaweiJson(raw: String): String =
        raw.trim()
            .removePrefix("while(1);")
            .removePrefix("while (1)\n    ;")
            .trim()
            .removePrefix("/*")
            .removeSuffix("*/")
            .trim()

    fun parseWlanSsidResponse(raw: String): WlanSsidResponse {
        val clean = unwrapHuaweiJson(raw)
        val obj = runCatching { JSONObject(clean) }.getOrNull()
        val errCode = if (obj != null && obj.has("errcode") && !obj.isNull("errcode")) {
            obj.optString("errcode").trim().toIntOrNull()
        } else {
            null
        }
        val param = obj?.optString("csrf_param")?.takeIf { it.isNotBlank() }
            ?: CSRF_PARAM_RE.find(clean)?.groupValues?.get(1)
        val token = obj?.optString("csrf_token")?.takeIf { it.isNotBlank() }
            ?: CSRF_TOKEN_RE.find(clean)?.groupValues?.get(1)
        return WlanSsidResponse(errCode = errCode, csrfParam = param, csrfToken = token)
    }

    /** Parses `GET /api/ntwk/wlan_ssids?showpass=false` and extracts SSID2. */
    fun parseGuestSsid(raw: String): GuestSsidSettings? {
        val clean = unwrapHuaweiJson(raw)
        val arr = runCatching { JSONArray(clean) }.getOrNull() ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("ID").trim()
            val name = o.optString("Name").trim()
            if (name.equals("SSID2", ignoreCase = true) || id.endsWith("WLANConfiguration.2.")) {
                return GuestSsidSettings(
                    id = id.ifBlank { GuestSsidSettings.GUEST_SSID2_ID },
                    name = name.ifBlank { "SSID2" },
                    ssid = o.optString("Ssid").trim(),
                    enable = o.optBoolean("Enable", false),
                    maxClients = o.optInt("X_AssociateDeviceNum", 8).coerceIn(1, 32),
                    secMode = o.optString("SecMode").ifBlank { "WPAand11i" },
                    wpaEncModes = o.optString("WpaEncModes").ifBlank { "TKIPEncryption" },
                    wpaIeeeEncModes = o.optString("WpaIEEEEncModes").ifBlank { "AESEncryption" },
                    wpaMixEncModes = o.optString("WpaMixEncModes").ifBlank { "TKIPandAESEncryption" },
                    basicAuthMode = o.optString("BasicAuthMode").ifBlank { "None" },
                    wepEncLevel = o.optString("WepEncLevel").ifBlank { "104-bit" },
                    wepKeyIndex = o.optInt("WepKeyIndex", 1).coerceIn(1, 4),
                    isolateControl = o.optBoolean("IsolateControl", false),
                    hideBroadcast = o.optBoolean("HideBroadcast", false),
                    frequency = o.optString("Frequency").ifBlank { "2.4GHz" },
                    isActiveItem = true,
                )
            }
        }
        return null
    }

    /**
     * Builds the exact verified `POST /api/ntwk/wlan_ssids?showpass=false` JSON body.
     * Only includes `WpaPreSharedKey` when [newPsk] is non-blank (memory-only).
     */
    fun buildWlanSsidPayload(
        csrfParam: String,
        csrfToken: String,
        settings: GuestSsidSettings,
        newPsk: String = "",
    ): String {
        val data = JSONObject().apply {
            put("ID", settings.id)
            put("Name", settings.name)
            put("Ssid", settings.ssid.trim())
            put("Enable", settings.enable)
            put("X_AssociateDeviceNum", settings.maxClients.coerceIn(1, 32))
            put("SecMode", settings.secMode)
            put("WpaEncModes", settings.wpaEncModes)
            put("WpaIEEEEncModes", settings.wpaIeeeEncModes)
            put("WpaMixEncModes", settings.wpaMixEncModes)
            if (newPsk.isNotBlank()) {
                put("WpaPreSharedKey", newPsk)
            }
            put("BasicAuthMode", settings.basicAuthMode)
            put("WepEncLevel", settings.wepEncLevel)
            put("WepKeyIndex", settings.wepKeyIndex)
            put("IsolateControl", settings.isolateControl)
            put("HideBroadcast", settings.hideBroadcast)
            put("Frequency", settings.frequency)
            put("isActiveItem", settings.isActiveItem)
        }
        return JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", csrfParam).put("csrf_token", csrfToken))
            put("data", data)
        }.toString()
    }

    fun isValidMac(mac: String): Boolean =
        MAC_REGEX.matches(mac.trim().uppercase())

    /** Parses `GET /api/ntwk/wlanfilterone` array (SSID1 + SSID2). */
    fun parseSsidMacFilters(raw: String): List<SsidMacFilter> {
        val clean = unwrapHuaweiJson(raw)
        val arr = runCatching { JSONArray(clean) }.getOrNull() ?: return emptyList()
        val out = ArrayList<SsidMacFilter>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("ID").trim()
            if (id.isBlank()) continue
            val label = when {
                id.endsWith(".1.") || id.endsWith(".1") -> "SSID1"
                id.endsWith(".2.") || id.endsWith(".2") -> "SSID2"
                else -> "SSID${i + 1}"
            }
            val macArr = o.optJSONArray("MacFilters")
            val macs = ArrayList<String>()
            if (macArr != null) {
                for (j in 0 until macArr.length()) {
                    val m = macArr.optJSONObject(j)?.optString("MACAddress")?.trim()?.uppercase()
                    if (!m.isNullOrBlank() && isValidMac(m)) macs.add(m)
                }
            }
            out.add(
                SsidMacFilter(
                    id = id,
                    ssidLabel = label,
                    frequencyBand = o.optString("FrequencyBand").ifBlank { "2.4GHz" },
                    enabled = o.optBoolean("MACAddressControlEnabled", false),
                    policy = if (o.optInt("MacFilterPolicy", 0) == 1) 1 else 0,
                    macs = macs.distinct().take(MAX_MAC_FILTERS),
                )
            )
        }
        return out
    }

    /** Builds the exact verified `POST /api/ntwk/wlanfilterone` JSON body. */
    fun buildSsidMacFilterPayload(
        csrfParam: String,
        csrfToken: String,
        filter: SsidMacFilter,
    ): String {
        val cleanMacs = filter.macs
            .map { it.trim().uppercase() }
            .filter { isValidMac(it) }
            .distinct()
            .take(MAX_MAC_FILTERS)
        val macArr = JSONArray()
        for (m in cleanMacs) {
            macArr.put(JSONObject().put("MACAddress", m))
        }
        val data = JSONObject().apply {
            put("ID", filter.id)
            put("FrequencyBand", filter.frequencyBand)
            put("MACAddressControlEnabled", filter.enabled)
            put("MacFilterPolicy", if (filter.policy == 1) 1 else 0)
            put("MacFilters", macArr)
        }
        return JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", csrfParam).put("csrf_token", csrfToken))
            put("data", data)
        }.toString()
    }
}
