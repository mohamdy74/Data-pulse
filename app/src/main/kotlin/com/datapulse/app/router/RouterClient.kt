package com.datapulse.app.router

import android.util.Base64
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

@Immutable
data class Device(
    val name: String,
    val ip: String,
    val mac: String,
    val active: Boolean,
    val iface: String,
    // Confirmed in HAR 2026-12-21 HostInfo: present only for active WLAN hosts, null otherwise.
    val rssiDbm: String = "",
    val linkRate: String = "",
    val phyType: String = "",
    val upperMac: String = mac.uppercase(),
    val stableKey: String = upperMac.ifBlank { "$ip|$name" },
) {
    fun subtitle(customName: String?): String = buildString(64) {
        if (customName != null && name.isNotBlank()) append(name)
        if (ip.isNotBlank()) { if (isNotEmpty()) append(" · "); append(ip) }
        if (mac.isNotBlank()) { if (isNotEmpty()) append(" · "); append(mac) }
        if (iface.isNotBlank()) { if (isNotEmpty()) append(" · "); append(iface) }
        if (linkRate.isNotBlank()) append(" · ").append(linkRate)
        if (rssiDbm.isNotBlank()) append(" · ").append(rssiDbm).append(" dBm")
    }
}

enum class FetchMode { ALL, HOME, DEVICES }

@Immutable
data class Dashboard(
    val dslStatus: String?, val downMbps: Double?, val upMbps: Double?,
    val downMaxMbps: Double?, val upMaxMbps: Double?, val snrDown: String?, val snrUp: String?,
    val devices: List<Device>, val ssid: String?, val channel: String?, val wifiMode: String?,
    val uptimeSec: Long?, val model: String?, val wifi: WifiSettings? = null,
    val wanCounterBytes: Long? = null, val wanRxBytes: Long? = null, val wanTxBytes: Long? = null,
    val attenDown: String? = null, val attenUp: String? = null,
    val crcDown: Long? = null, val crcUp: Long? = null,
    val fecDown: Long? = null, val fecUp: Long? = null,
    val lineType: String? = null,
    val wanDsl: WanDslInfo? = null,
    val parental: ParentalInfo? = null,
    val security: SecurityInfo? = null,
    val forwarding: ForwardingInfo? = null,
    val systemInfo: SystemInfo? = null,
    val logs: RouterLogsInfo? = null,
    val services: ServicesInfo? = null,
    val routing: RoutingInfo? = null,
    val share: ShareInfo? = null,
    val vpn: VpnInfo? = null,
) {
    fun sameDisplayData(other: Dashboard?): Boolean {
        if (other == null) return false
        return dslStatus == other.dslStatus &&
            downMbps == other.downMbps &&
            upMbps == other.upMbps &&
            downMaxMbps == other.downMaxMbps &&
            upMaxMbps == other.upMaxMbps &&
            snrDown == other.snrDown &&
            snrUp == other.snrUp &&
            devices == other.devices &&
            ssid == other.ssid &&
            channel == other.channel &&
            wifiMode == other.wifiMode &&
            uptimeSec == other.uptimeSec &&
            model == other.model &&
            wanCounterBytes == other.wanCounterBytes &&
            wanRxBytes == other.wanRxBytes &&
            wanTxBytes == other.wanTxBytes &&
            attenDown == other.attenDown &&
            attenUp == other.attenUp &&
            crcDown == other.crcDown &&
            crcUp == other.crcUp &&
            fecDown == other.fecDown &&
            fecUp == other.fecUp &&
            lineType == other.lineType &&
            wanDsl == other.wanDsl &&
            parental == other.parental &&
            security == other.security &&
            forwarding == other.forwarding &&
            systemInfo == other.systemInfo &&
            logs == other.logs &&
            services == other.services &&
            routing == other.routing &&
            share == other.share &&
            vpn == other.vpn &&
            ((wifi == null) == (other.wifi == null)) &&
            (wifi == null || other.wifi == null || wifi.sameEditableFields(other.wifi))
    }
}

@Immutable
data class WanDslInfo(
    val alias: String = "", val status: String = "", val accessType: String = "",
    val serviceList: String = "", val natType: Int = -1, val mtu: Int = 0,
    val vlanId: Int = -1, val profile: String = "", val dslMode: String = "",
    val wanCount: Int = 0, val connectedCount: Int = 0,
)

@Immutable
data class ParentalInfo(
    val timeRuleCount: Int = 0, val urlFilterCount: Int = 0,
    val urlEnabledCount: Int = 0, val ipFilterCount: Int = 0,
) { val urlFull: Boolean get() = urlFilterCount >= 32 }

@Immutable
data class SecurityInfo(
    val firewallLevel: String = "", val setLevel: String = "",
    val icmpFlood: Boolean = false, val synFlood: Boolean = false, val arpAttack: Boolean = false,
    val aclCount: Int = 0, val aclSummary: String = "",
    val dmzEnabled: Boolean = false, val dmzHost: String = "",
    val appFilterCount: Int = 0,
)

@Immutable
data class ForwardingRule(
    val kind: String = "", val id: String = "", val name: String = "",
    val enabled: Boolean = false,
)

@Immutable
data class ForwardingInfo(
    val portMappingCount: Int = 0, val portTriggerCount: Int = 0,
    val multiNatCount: Int = 0, val enabledCount: Int = 0,
    val rules: List<ForwardingRule> = emptyList(),
    val pptpAlg: Boolean = false, val h323Alg: Boolean = false,
    val rtspAlg: Boolean = false, val sipAlg: Boolean = false,
    val sipPort: Int = 0, val cgnat: Boolean = false,
)

@Immutable
data class ServicesInfo(
    // ntwk/ddns (HAR 2026-12-21). HostName/Domain/Username/Password are
    // deliberately never read into the model; only state is shown.
    val ddnsEnabled: Boolean = false, val ddnsProvider: String = "",
    val ddnsStatus: String = "", val ddnsConfigured: Boolean = false,
    // ntwk/sntp. LocalTimeZoneName is POSIX-inverted: "GMT-02:00" = UTC+2.
    val sntpEnabled: Boolean = false, val sntpStatus: String = "",
    val ntpServer1: String = "", val ntpServer2: String = "",
    val timeZoneIdx: Int = -1, val localTimeZoneName: String = "",
    val currentLocalTime: String = "",
    // ntwk/mcast. WAN association paths are not stored, only whether set.
    val igmpSnooping: Boolean = false, val mldSnooping: Boolean = false,
    val igmpProxy: Boolean = false, val mldProxy: Boolean = false,
    val igmpWanSet: Boolean = false, val mldWanSet: Boolean = false,
)

@Immutable
data class StaticRoute(
    val id: String = "", val destIp: String = "", val destMask: String = "",
    val gatewayIp: String = "", val srcIp: String = "", val srcMask: String = "",
    val interfaceName: String = "", val status: String = "",
)

@Immutable
data class RipInterface(
    val id: String = "", val ifName: String = "",
    val protocol: String = "Off", val operation: String = "Passive",
) { val enabled: Boolean get() = !protocol.equals("Off", true) }

@Immutable
data class RoutingInfo(
    val staticRoutes: List<StaticRoute> = emptyList(),
    val rip: List<RipInterface> = emptyList(),
    val routeInterfaceCount: Int = 0,
) { val ripEnabledCount: Int get() = rip.count { it.enabled } }

@Immutable
data class UsbShareUser(
    val id: String = "", val username: String = "",
    val enabled: Boolean = false,
    // AllPath 1 = whole USB, 0 = custom folder. Path/Base64Path and
    // Password are deliberately never read into the model.
    val allPath: Boolean = false,
    // ReadOnly field is inverted in file_services.js: 1 = read+write,
    // 0 = read-only. Stored here as the plain meaning.
    val readWrite: Boolean = false,
)

@Immutable
data class ShareInfo(
    // app/fsstatus (HAR 2026-12-21). AccountEnable has no UI binding on
    // the Storage Share page; only FtpEnable is editable there.
    val ftpEnabled: Boolean = false, val accountEnabled: Boolean = false,
    val users: List<UsbShareUser> = emptyList(),
    // app/dms Multimedia Share DLNA (HAR 2026-12-21). Directory paths
    // (dir/dirutf) are deliberately never read into the model, only counts.
    val dmsEnabled: Boolean = false, val dmsShareAll: Boolean = false,
    val dmsDirCount: Int = 0, val dmsActiveDirCount: Int = 0,
    val dmsAutodetect: Boolean = false, val dmsReported: Boolean = false,
) { val enabledUsers: Int get() = users.count { it.enabled } }

@Immutable
data class VpnInfo(
    // ntwk/tunnel (IP tunnel: 6rd/6to4/DSLite/GRE) + ntwk/l2tp, HAR
    // 2026-12-21 VPN page. PeerAddr/DnsServers/LowerLayer and L2TP
    // LNSAddress/HostName/TunnelPassword/PPP credentials are deliberately
    // never read into the model; only state + configured booleans.
    val tunnelEnabled: Boolean = false, val tunnelStatus: String = "",
    val tunnelType: String = "", val tunnelAutoMode: Boolean = false,
    val tunnelPeerSet: Boolean = false,
    val tunnelIpv4: Boolean = false, val tunnelIpv6: Boolean = false,
    val l2tpEnabled: Boolean = false, val l2tpStatus: String = "",
    val l2tpMode: String = "", val l2tpConfigured: Boolean = false,
    val l2tpKeepAliveSec: Int = 0,
) {
    val anyEnabled: Boolean get() = tunnelEnabled || l2tpEnabled
    val l2tpConnected: Boolean get() = l2tpStatus.equals("Connected", true)
}

@Immutable
data class SystemInfo(
    // system/deviceinfo (HAR 2026-12-21). SerialNumber/ManufacturerOUI are
    // deliberately never read, stored, or shown.
    val model: String = "", val hardwareVersion: String = "",
    val softwareVersion: String = "", val uptimeSec: Long = -1,
    // system/diagnose_wlan_basic?type=1. SSID/BSSID deliberately not stored.
    val wlanEnabled: Boolean = false, val wlanBand: String = "",
    val wlanStandard: String = "", val wlanChannel: Int = -1,
    val wlanPower: Int = -1, val wlanBeaconType: String = "",
    val wlanEncryption: String = "", val wlanBandwidth: String = "",
    val regulatoryDomain: String = "", val wlanSignal: Int = -1,
    // ntwk/dslinfo extras beyond the dashboard rates/margins.
    val dslModulation: String = "", val dslDataPath: String = "",
    val dslDownPower: String = "", val dslUpPower: String = "",
    val dslInpDown: String = "", val dslInpUp: String = "",
    val dslInterleaveDown: String = "", val dslInterleaveUp: String = "",
    // ntwk/umtsinfo: no datacard on this unit; shown as status only.
    val umtsHasDatacard: Boolean = false, val umtsSystemMode: String = "",
    val umtsSimStatus: String = "", val umtsSignalQuality: Int = -1,
)

@Immutable
data class RouterLogEntry(
    val date: String = "", val type: String = "", val level: String = "",
    // Content is redacted at parse time (MAC/IP/hostname removed); the raw
    // LogContent string is never stored in the model, UI state, or export.
    val content: String = "",
)

@Immutable
data class RouterLogsInfo(
    val entries: List<RouterLogEntry> = emptyList(),
    val displayLevel: String = "", val displayType: Int = 0,
    val userCount: Int = 0, val systemCount: Int = 0, val securityCount: Int = 0,
    val warningCount: Int = 0,
)

@Immutable
data class RouterPingResult(
    val host: String = "", val state: String = "",
    val success: Int = 0, val failure: Int = 0,
    val minMs: Int = 0, val avgMs: Int = 0, val maxMs: Int = 0,
)

@Immutable
data class RouterTraceHop(
    val id: String = "", val host: String = "", val address: String = "",
    val errorCode: String = "", val rtTimes: String = "",
)

@Immutable
data class RouterTraceResult(
    val host: String = "", val state: String = "", val responseMs: Int = 0,
    val hops: List<RouterTraceHop> = emptyList(),
)

@Immutable
data class NeighborAp(
    // ntwk/wlanenvironmentap item; BSSID deliberately never stored/shown.
    val ssid: String = "", val channel: Int = -1, val rssi: String = "",
)

@Immutable
data class WifiSettings(
    val ssid: String = "", val channel: String = "Auto", val mode: String = "802.11b/g/n",
    val power: String = "100%", val hideSsid: Boolean = false, val maxClients: Int = 32, val rate: String = "Auto",
    val endpoint: String = "", val raw: String = "", val rawAll: String = "", val rawIndex: Int = 0,
) {
    fun sameEditableFields(other: WifiSettings): Boolean =
        ssid == other.ssid &&
            channel == other.channel &&
            mode == other.mode &&
            power == other.power &&
            hideSsid == other.hideSsid &&
            maxClients == other.maxClients &&
            rate == other.rate
}

sealed class RouterResult {
    data class Ok(val dashboard: Dashboard) : RouterResult()
    data class Fail(val kind: Kind, val detail: String = "") : RouterResult()
    enum class Kind { BAD_CREDENTIALS, DUPLICATE_LOGIN, UNREACHABLE, UNKNOWN }
}

/**
 * HG630 V2 (HG family) client, clean-room from the router's own web UI.
 * Uses structured coroutines (zero leaked OS threads), volatile caches,
 * precompiled regexes, and zero redundant JSON re-parsing.
 */
class RouterClient(
    private val ip: String,
    cachedEndpoint: String = "",
    private val onEndpoint: (String) -> Unit = {},
) {
    private val cookies = LinkedHashMap<String, String>()
    private val cookie: String
        get() = synchronized(cookies) {
            if (cookies.isEmpty()) "" else cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    private fun clearCookies() = synchronized(cookies) { cookies.clear() }
    private fun hasCookie() = synchronized(cookies) { cookies.isNotEmpty() }

    @Volatile private var scheme = cachedEndpoint.substringBefore("://", "https")
    @Volatile private var loginPath = cachedEndpoint.substringAfter("://", "").substringAfter("/", "")
        .let { if (it.isBlank()) "" else "/$it" }

    private val lastStatusTl = ThreadLocal.withInitial { 0 }
    private val lastSnippetTl = ThreadLocal.withInitial { "" }
    private var lastStatus: Int
        get() = lastStatusTl.get() ?: 0
        set(v) { lastStatusTl.set(v) }
    private var lastSnippet: String
        get() = lastSnippetTl.get() ?: ""
        set(v) { lastSnippetTl.set(v) }

    private fun request(path: String, body: String? = null): String {
        val currentScheme = scheme
        val builder = Request.Builder()
            .url("$currentScheme://$ip$path")
            .header("Referer", "$currentScheme://$ip/html/advance.html")
            .header("User-Agent", "Mozilla/5.0")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*")
        val c = cookie
        if (c.isNotEmpty()) builder.header("Cookie", c)
        if (body != null) {
            builder.post(body.toRequestBody(JSON_MEDIA))
        } else {
            builder.get()
        }
        sharedOkHttp.newCall(builder.build()).execute().use { resp ->
            resp.headers("Set-Cookie").forEach { sc ->
                val pair = sc.substringBefore(";")
                val name = pair.substringBefore("=").trim()
                val value = pair.substringAfter("=", "")
                if (name.isNotEmpty()) synchronized(cookies) {
                    if (value.isEmpty()) cookies.remove(name) else cookies[name] = value
                }
            }
            val text = resp.body?.string().orEmpty()
            lastStatus = resp.code
            lastSnippet = text.replace(WS, " ")
                .replace(REDACT_REGEX, "\"$1\":\"[redacted]\"")
                .take(120)
            return text.trim().removePrefix("while(1);").removePrefix("while (1)\n    ;")
                .trim().removePrefix("/*").removeSuffix("*/").trim()
        }
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        val WS = Regex("\\s+")
        val REDACT_REGEX = Regex(""""(csrf_param|csrf_token|Password|WpaPreSharedKey|TunnelPassword|PPPPassword|curpwd|newpwd|confirmpwd)"\s*:\s*"[^"]*"""")
        val ERRCODE_REGEX = Regex(""""errcode"\s*:\s*(\d+)""")
        val TRUST_ALL_HOST = HostnameVerifier { host, _ -> RouterParsers.isPrivateIpv4(host) }
        val HEX_CHARS = "0123456789abcdef".toCharArray()

        val CSRF_PARAM = listOf(
            Regex("""name=["']csrf_param["'][^>]*content=["']([^"']+)["']"""),
            Regex("""content=["']([^"']+)["'][^>]*name=["']csrf_param["']"""),
            Regex(""""csrf_param"\s*:\s*"([^"]+)"""")
        )
        val CSRF_TOKEN = listOf(
            Regex("""name=["']csrf_token["'][^>]*content=["']([^"']+)["']"""),
            Regex("""content=["']([^"']+)["'][^>]*name=["']csrf_token["']"""),
            Regex(""""csrf_token"\s*:\s*"([^"]+)"""")
        )

        val WIFI_PATHS = listOf(
            "/api/ntwk/WlanBasic?showpass=false", "/api/ntwk/WlanBasic",
            "/api/ntwk/WlanAdvance", "/api/ntwk/wlan_basic_settings",
            "/api/ntwk/wlan_settings", "/api/system/wizard_wifi",
            "/api/ntwk/wifi_basic_settings", "/api/ntwk/wlan_info",
        )
        val SSID_KEYS = listOf("WifiSsid", "SSID", "Ssid", "WlanSSID", "ssid", "SSIDName", "WifiSSID")
        val CH_KEYS = listOf("WifiChannel", "Channel", "WlanChannel", "channel", "CurrentChannel")
        val AUTOCH_KEYS = listOf("WifiAutoChannel", "AutoChannel", "ChannelAuto", "WifiChannelAuto")
        val MODE_KEYS = listOf("WifiStandard", "Standard", "WlanStandard", "WifiMode", "Mode", "wifimode", "RadioMode", "WlanMode")
        val POWER_KEYS = listOf("WifiTxPower", "TxPower", "TransmitPower", "WifiPower", "Power", "WlanPower", "txpower")
        val HIDE_KEYS = listOf("WifiHideBroadcast", "WifiHide", "HideSSID", "SSIDHide", "Hidden", "HideSsid", "WifiHideSsid", "WifiHidden")
        val BCAST_KEYS = listOf("BroadcastSSID", "WifiBroadcast", "SSIDBroadcast", "Broadcast")
        val RATE_KEYS = listOf("MaxBitRate", "WifiRate", "Rate", "WlanRate", "TxRate", "WifiTxRate", "DataRate", "rate")
        val MAX_KEYS = listOf("X_AssociateDeviceNum", "WifiMaxClients", "MaxClients", "MaxStationNum", "MaxUserNum", "MaxAssoc", "maxclients", "WifiMaxAssoc", "MaxStaNum")
        val PSK_KEYS = listOf("WpaPreSharedKey", "WpaPsk")
        val ENABLE_KEYS = listOf("WifiEnable", "Enable", "SSIDEnable", "EnableSSID")
        val WRITE_PSK_KEYS = listOf("WpaPreSharedKey", "WpaPsk", "WPAPSK", "WifiPassword", "Password", "Key", "Psk")
        val TRUTHY = setOf("1", "true", "True")
        val FALSY = setOf("0", "false", "False")

        @Volatile var counterFailAt: Long = 0
        @Volatile var wifiCache: WifiSettings? = null
        @Volatile var wifiCacheAt: Long = 0
        @Volatile var wifiFailAt: Long = 0
        @Volatile var infoCache: JSONObject? = null
        @Volatile var infoAt: Long = 0

        private val trustAllManager = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
        }
        val cachedFactory: SSLSocketFactory by lazy {
            SSLContext.getInstance("TLS")
                .apply { init(null, arrayOf<TrustManager>(trustAllManager), java.security.SecureRandom()) }
                .socketFactory
        }
        val sharedOkHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .sslSocketFactory(cachedFactory, trustAllManager)
                .hostnameVerifier(TRUST_ALL_HOST)
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .connectionPool(ConnectionPool(5, 2, TimeUnit.MINUTES))
                .build()
        }
    }

    private fun csrf(page: String, name: String): String? =
        (if (name == "csrf_param") CSRF_PARAM else CSRF_TOKEN)
            .firstNotNullOfOrNull { it.find(page)?.groupValues?.get(1) }

    private fun sha256Hex(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    suspend fun fetch(user: String, password: String, mode: FetchMode = FetchMode.ALL, forceWifi: Boolean = false): RouterResult {
        if (hasCookie()) {
            // Keep session alive cleanly without creating a new admin login log entry.
            runCatching { request("/api/system/heartbeat") }
            val cached = runCatching { fetchData(mode, forceWifi) }.getOrNull()
            // Stale fallbacks (lastDsl/lastDevices/wifiCache) must not mask an expired
            // session: accept the cached session only if something was freshly read,
            // and a forced Wi-Fi reload must actually produce Wi-Fi settings.
            if (cached != null && (freshDsl || freshDevices) &&
                (cached.dslStatus != null || cached.devices.isNotEmpty()) &&
                (!forceWifi || freshWifi)) {
                return RouterResult.Ok(cached)
            }
            clearCookies()
        }
        return try {
            var param: String? = null
            var token: String? = null
            var detail = "no reply"
            val attempts = buildList {
                if (loginPath.isNotBlank()) add(scheme to loginPath)
                for (sch in listOf("https", "http")) {
                    for (path in listOf("/", "/html/index.html", "/index.html")) {
                        if ((sch to path) !in this) add(sch to path)
                    }
                }
            }
            for ((sch, path) in attempts) {
                scheme = sch
                clearCookies()
                val page = runCatching { request(path) }.getOrNull() ?: continue
                detail = "$sch$path HTTP $lastStatus: $lastSnippet"
                param = csrf(page, "csrf_param")
                token = csrf(page, "csrf_token")
                if (param != null && token != null) {
                    loginPath = path
                    onEndpoint("$sch://$ip$path")
                    break
                }
            }
            if (param == null || token == null) {
                return RouterResult.Fail(RouterResult.Kind.UNKNOWN, detail)
            }
            val pwdB64 = Base64.encodeToString(sha256Hex(password).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val hash = sha256Hex(user + pwdB64 + param + token)
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", JSONObject().put("UserName", user).put("Password", hash))
            }.toString()
            val login = request("/api/system/user_login", body)
            val loginJson = runCatching { JSONObject(login) }.getOrNull()
            val loginCat = loginJson?.optString("errorCategory").orEmpty()
            if (loginCat.equals("Duplicate_login", ignoreCase = true)) {
                return RouterResult.Fail(RouterResult.Kind.DUPLICATE_LOGIN)
            }
            if (loginCat != "ok") {
                return RouterResult.Fail(RouterResult.Kind.BAD_CREDENTIALS)
            }
            RouterResult.Ok(fetchData(mode, forceWifi))
        } catch (e: Exception) {
            RouterResult.Fail(
                RouterResult.Kind.UNREACHABLE,
                e.javaClass.simpleName + ": " + (e.message ?: "")
            )
        }
    }

    @Volatile private var lastDsl: JSONObject? = null
    @Volatile private var lastDevicesRaw: String? = null
    @Volatile private var lastDevices: List<Device> = emptyList()
    @Volatile private var wanDslCache: WanDslInfo? = null
    @Volatile private var wanDslAt: Long = 0L
    @Volatile private var parentalCache: ParentalInfo? = null
    @Volatile private var parentalAt: Long = 0L
    @Volatile private var securityCache: SecurityInfo? = null
    @Volatile private var securityAt: Long = 0L
    @Volatile private var forwardingCache: ForwardingInfo? = null
    @Volatile private var forwardingAt: Long = 0L
    @Volatile private var systemInfoCache: SystemInfo? = null
    @Volatile private var systemInfoAt: Long = 0L
    @Volatile private var logsCache: RouterLogsInfo? = null
    @Volatile private var logsAt: Long = 0L
    @Volatile private var servicesCache: ServicesInfo? = null
    @Volatile private var servicesAt: Long = 0L
    @Volatile private var routingCache: RoutingInfo? = null
    @Volatile private var routingAt: Long = 0L
    @Volatile private var shareCache: ShareInfo? = null
    @Volatile private var shareAt: Long = 0L
    @Volatile private var vpnCache: VpnInfo? = null
    @Volatile private var vpnAt: Long = 0L

    @Volatile private var freshDsl: Boolean = false
    @Volatile private var freshDevices: Boolean = false
    @Volatile private var freshWifi: Boolean = false

    private suspend fun fetchData(mode: FetchMode = FetchMode.ALL, forceWifi: Boolean = false): Dashboard = coroutineScope {
        val wantDsl = mode == FetchMode.ALL || mode == FetchMode.HOME || lastDsl == null
        val wantDev = mode == FetchMode.ALL || mode == FetchMode.DEVICES || lastDevices.isEmpty()
        val wantWifi = mode == FetchMode.ALL || wifiCache == null || forceWifi

        val fDsl = async(Dispatchers.IO) {
            if (!wantDsl) { freshDsl = false; lastDsl }
            else {
                val fresh = runCatching { JSONObject(request("/api/ntwk/dslinfo")) }.getOrNull()
                    ?.takeIf { it.optString("Status").isNotBlank() }
                freshDsl = fresh != null
                fresh?.also { lastDsl = it } ?: lastDsl
            }
        }
        val fInfo = async(Dispatchers.IO) {
            val cached = infoCache
            if (cached != null && System.currentTimeMillis() - infoAt < 60_000L) cached
            else runCatching { JSONObject(request("/api/system/deviceinfo")) }.getOrNull().also {
                if (it != null) { infoCache = it; infoAt = System.currentTimeMillis() }
            }
        }
        val fDev = async(Dispatchers.IO) {
            if (!wantDev) { freshDevices = false; lastDevices }
            else {
                val raw = runCatching { request("/api/system/HostInfo") }.getOrNull()
                if (!raw.isNullOrBlank() && raw == lastDevicesRaw && lastDevices.isNotEmpty()) {
                    freshDevices = true
                    lastDevices
                } else {
                    val parsed = parseDevices(raw)
                    freshDevices = parsed.isNotEmpty()
                    if (parsed.isNotEmpty()) {
                        lastDevicesRaw = raw
                        lastDevices = parsed
                        parsed
                    } else {
                        lastDevices
                    }
                }
            }
        }
        val fWifi = async(Dispatchers.IO) {
            if (!wantWifi) wifiCache else fetchWifi(forceWifi)
        }
        val fCounter = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) null else fetchCounter()
        }
        val fWanDsl = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) wanDslCache else fetchWanDsl()
        }
        val fParental = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) parentalCache else fetchParental()
        }
        val fSecurity = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) securityCache else fetchSecurity()
        }
        val fForwarding = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) forwardingCache else fetchForwarding()
        }
        val fSystemInfo = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) systemInfoCache else fetchSystemInfo()
        }
        val fLogs = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) logsCache else fetchLogs()
        }
        val fServices = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) servicesCache else fetchServices()
        }
        val fRouting = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) routingCache else fetchRouting()
        }
        val fShare = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) shareCache else fetchShare()
        }
        val fVpn = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) vpnCache else fetchVpn()
        }

        val dsl = fDsl.await()
        val info = fInfo.await()
        val devices = fDev.await()
        val wifi = fWifi.await()
        val counter = fCounter.await()
        val wanDsl = fWanDsl.await()
        val parental = fParental.await()
        val security = fSecurity.await()
        val forwarding = fForwarding.await()
        val systemInfo = fSystemInfo.await()
        val logs = fLogs.await()
        val services = fServices.await()
        val routing = fRouting.await()
        val share = fShare.await()
        val vpn = fVpn.await()

        fun rate(o: JSONObject?, k: String) = o?.optDouble(k, Double.NaN)
            ?.takeIf { !it.isNaN() && it > 0 }?.div(1024.0)
        fun str(o: JSONObject?, vararg keys: String): String? {
            if (o == null) return null
            for (k in keys) o.optString(k).takeIf { it.isNotBlank() && it != "null" }?.let { return it }
            return null
        }
        fun num(o: JSONObject?, vararg keys: String): Long? {
            if (o == null) return null
            for (k in keys) {
                val v = o.optString(k).trim().toLongOrNull()
                if (v != null && v >= 0L) return v
            }
            return null
        }

        Dashboard(
            dslStatus = dsl?.optString("Status")?.ifBlank { null },
            downMbps = rate(dsl, "DownCurrRate"),
            upMbps = rate(dsl, "UpCurrRate"),
            downMaxMbps = rate(dsl, "DownstreamMaxBitRate"),
            upMaxMbps = rate(dsl, "UpstreamMaxBitRate"),
            snrDown = str(dsl, "DownMargin", "DownstreamNoiseMargin", "DownNoiseMargin"),
            snrUp = str(dsl, "UpMargin", "UpstreamNoiseMargin", "UpNoiseMargin"),
            devices = devices,
            ssid = wifi?.ssid?.ifBlank { null },
            channel = wifi?.channel,
            wifiMode = wifi?.mode,
            wifi = wifi,
            uptimeSec = info?.optLong("UpTime", -1)?.takeIf { it >= 0 },
            model = info?.optString("DeviceName")?.ifBlank { null },
            wanCounterBytes = counter?.let { it.first + it.second },
            wanRxBytes = counter?.first,
            wanTxBytes = counter?.second,
            attenDown = str(dsl, "DownstreamAttenuation", "DownAttenuation", "LineAttenDown"),
            attenUp = str(dsl, "UpstreamAttenuation", "UpAttenuation", "LineAttenUp"),
            crcDown = num(dsl, "DownCRC", "CRCErrors", "DownstreamCRCErrors", "ATUCCRC"),
            crcUp = num(dsl, "UpCRC", "UpstreamCRCErrors", "ATURCRC"),
            fecDown = num(dsl, "DownFEC", "FECErrors", "DownstreamFECErrors"),
            fecUp = num(dsl, "UpFEC", "UpstreamFECErrors"),
            lineType = str(dsl, "Modulation", "ModulationType", "LineType", "DSLMode", "StandardUsed"),
            wanDsl = wanDsl,
            parental = parental,
            security = security,
            forwarding = forwarding,
            systemInfo = systemInfo,
            logs = logs,
            services = services,
            routing = routing,
            share = share,
            vpn = vpn,
        )
    }

    private fun parseDevices(raw: String?): List<Device> = RouterParsers.parseDevices(raw)

    /**
     * Whole-home counter from the real Statistics endpoint (HAR 2026-12-21):
     * GET /api/ntwk/wan_st -> array per WAN with receivebytes/sendbytes (uint32, wraps at 4 GiB).
     * Only the active INTERNET WAN counts; summing LAN/WLAN/WAN would double-count the same traffic.
     */
    private fun fetchCounter(): Pair<Long, Long>? {
        if (System.currentTimeMillis() - counterFailAt < 15_000L) return null
        val raw = runCatching { request("/api/ntwk/wan_st") }.getOrNull()
        val counter = if (raw != null && lastStatus in 200..299) parseWanCounter(raw) else null
        if (counter == null) counterFailAt = System.currentTimeMillis()
        return counter
    }

    private fun parseWanCounter(raw: String): Pair<Long, Long>? {
        val entries = objsOf(raw).mapNotNull { o ->
            val rx = o.optLong("receivebytes", -1L)
            val tx = o.optLong("sendbytes", -1L)
            if (rx < 0L || tx < 0L) null else Triple(o.optString("Name"), rx, tx)
        }
        if (entries.isEmpty()) return null
        val chosen = entries.firstOrNull { it.first == "INTERNET_TR069_R_VID" }
            ?: entries.filter { it.first.startsWith("INTERNET") }
                .maxByOrNull { it.second + it.third }
            ?: entries.maxByOrNull { it.second + it.third }
            ?: return null
        return chosen.second to chosen.third
    }

    private fun collectObjects(o: JSONObject, out: MutableList<JSONObject>) {
        out.add(o)
        val ks = o.keys()
        while (ks.hasNext()) {
            val v = o.opt(ks.next())
            if (v is JSONObject) collectObjects(v, out)
            else if (v is JSONArray) {
                for (i in 0 until v.length()) v.optJSONObject(i)?.let { collectObjects(it, out) }
            }
        }
    }

    private fun objsOf(raw: String): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        runCatching { JSONObject(raw) }.getOrNull()?.let { collectObjects(it, out) }
        if (out.isEmpty()) {
            runCatching { JSONArray(raw) }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { collectObjects(it, out) }
            }
        }
        return out
    }

    private fun lowerMap(o: JSONObject): HashMap<String, String> {
        val lower = HashMap<String, String>()
        val ks = o.keys()
        while (ks.hasNext()) {
            val k = ks.next()
            lower[k.lowercase()] = k
        }
        return lower
    }

    private fun pickFrom(o: JSONObject, lower: Map<String, String>, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { k -> lower[k.lowercase()]?.let { o.optString(it).ifBlank { null } } }

    private fun hasIn(lower: Map<String, String>, keys: List<String>): Boolean =
        keys.any { it.lowercase() in lower }

    private fun pickCI(o: JSONObject, keys: List<String>): String? = pickFrom(o, lowerMap(o), keys)

    fun fetchWifi(force: Boolean = false): WifiSettings? {
        val now = System.currentTimeMillis()
        // Manual reload (force) bypasses both caches; otherwise a failed read
        // locked the Network tab on "not reported" for a full minute and
        // tapping reload did literally nothing.
        freshWifi = false
        if (!force) {
            wifiCache?.let { if (now - wifiCacheAt < 30_000L) return it }
            if (wifiCache == null && now - wifiFailAt < 15_000L) return null
        }
        var best: WifiSettings? = null
        var bestScore = -1
        for (path in WIFI_PATHS) {
            val raw = runCatching { request(path) }.getOrNull() ?: continue
            if (lastStatus !in 200..299) continue
            val arr = runCatching { JSONArray(raw) }.getOrNull()
            val objs: List<Pair<Int, JSONObject>> = if (arr != null) {
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { i to it } }
            } else {
                objsOf(raw).mapIndexed { i, o -> i to o }
            }
            for ((idx, o) in objs) {
                val lower = lowerMap(o)
                val ssid = pickFrom(o, lower, SSID_KEYS) ?: continue
                var score = 0
                if (path.contains("WlanBasic", true)) score += 50
                if (hasIn(lower, CH_KEYS)) score += 10
                if (hasIn(lower, MODE_KEYS)) score += 10
                if (hasIn(lower, POWER_KEYS)) score += 5
                if (hasIn(lower, HIDE_KEYS) || hasIn(lower, BCAST_KEYS)) score += 5
                if (hasIn(lower, MAX_KEYS)) score += 5
                if (hasIn(lower, PSK_KEYS)) score += 5
                val en = pickFrom(o, lower, ENABLE_KEYS)
                if (en in TRUTHY) score += 10
                if (idx == 0) score += 3
                if (score <= bestScore) continue
                val chRaw = pickFrom(o, lower, CH_KEYS) ?: "0"
                val autoCh = pickFrom(o, lower, AUTOCH_KEYS) in TRUTHY
                val hideRaw = pickFrom(o, lower, HIDE_KEYS)
                val bcastRaw = pickFrom(o, lower, BCAST_KEYS)
                val powerRaw = pickFrom(o, lower, POWER_KEYS) ?: "100"
                bestScore = score
                best = WifiSettings(
                    ssid = ssid,
                    channel = if (autoCh || chRaw == "0") "Auto" else chRaw.filter { it.isDigit() }.ifBlank { "Auto" },
                    mode = normalizeMode(pickFrom(o, lower, MODE_KEYS) ?: ""),
                    power = powerRaw.filter { it.isDigit() }.ifBlank { "100" } + "%",
                    hideSsid = when {
                        hideRaw != null -> hideRaw in TRUTHY
                        bcastRaw != null -> bcastRaw in FALSY
                        else -> false
                    },
                    maxClients = (pickFrom(o, lower, MAX_KEYS) ?: "32").filter { it.isDigit() }.toIntOrNull() ?: 32,
                    rate = pickFrom(o, lower, RATE_KEYS)?.filter { it.isDigit() || it == '.' }?.takeIf { it.isNotBlank() && it != "0" } ?: "Auto",
                    endpoint = path,
                    raw = o.toString(),
                    rawAll = raw,
                    rawIndex = idx,
                )
            }
            if (bestScore >= 80) break
        }
        if (best != null) { wifiCache = best; wifiCacheAt = now; freshWifi = true; return best }
        wifiFailAt = now
        // Transient failure: keep showing last known settings instead of
        // wiping the screen; only null when Wi-Fi was never read at all.
        return wifiCache
    }

    private fun normalizeMode(m: String): String {
        val s = m.lowercase().replace("802.11", "").trim().replace(" ", "")
        return when (s) {
            "b/g/n", "bgn", "n" -> "802.11b/g/n"
            "b/g", "bg" -> "802.11b/g"
            "g" -> "802.11g"
            "b" -> "802.11b"
            else -> if (m.isBlank()) "802.11b/g/n" else m
        }
    }

    private fun freshCsrf(): Pair<String, String>? {
        for (path in listOf("/html/advance.html", "/", "/html/index.html")) {
            val page = runCatching { request(path) }.getOrNull() ?: continue
            val a = csrf(page, "csrf_param")
            val b = csrf(page, "csrf_token")
            if (a != null && b != null) return a to b
        }
        return null
    }

    suspend fun applyWifi(
        user: String,
        password: String,
        want: WifiSettings,
        newPassword: String,
    ): String? {
        // Exact router-UI protocol, from HAR 2026-12-21 WLAN page + wlan.js
        // createSubmitData/createOneSsidSubmitData (NOT full-object, NOT delta):
        //   POST /api/ntwk/WlanBasic?showpass=false
        //   {csrf:{csrf_param,csrf_token}, action, data:{config2g:{...short keys...}}}
        // Advanced (channel/mode/power/rate) = action "SendSettings";
        // SSID/hide/max/password = action "SsidSettings". Each section is its
        // own POST, then poll wlaneffect, then read-back. No guessed fallbacks:
        // guessed payloads are what produced errcode=9003.
        val probe = fetch(user, password, forceWifi = true)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val current = (probe as RouterResult.Ok).dashboard.wifi
            ?: return "wifi settings not reported by firmware"
        val raw = runCatching { JSONObject(current.raw) }.getOrNull()
            ?: return "wifi settings not reported by firmware"
        val id = raw.optString("ID")
        if (id.isBlank()) return "wifi settings not reported by firmware"

        val advancedChanged = want.channel != current.channel || want.mode != current.mode ||
            want.power != current.power || want.rate != current.rate
        val ssidChanged = want.ssid != current.ssid || want.hideSsid != current.hideSsid ||
            want.maxClients != current.maxClients || newPassword.isNotBlank()
        if (!advancedChanged && !ssidChanged) return null

        val steps = mutableListOf<Pair<String, JSONObject>>()
        if (ssidChanged) {
            // showpass=false masks WpaPreSharedKey as "********"; the UI loads the
            // real key via GET /api/ntwk/WlanBasic (no query) before saving SSID
            // settings. Do the same, in memory only, never logged/shown.
            var wpaKey = newPassword
            val beacon = raw.optString("BeaconType")
            if (wpaKey.isBlank() && beacon in setOf("WPA", "11i", "WPAand11i")) {
                wpaKey = raw.optString("WpaPreSharedKey")
                if (wpaKey.isBlank() || wpaKey.all { it == '*' }) {
                    val full = runCatching { request("/api/ntwk/WlanBasic") }.getOrNull()
                    val arr = full?.let { runCatching { JSONArray(it) }.getOrNull() }
                    var found = ""
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            if (o.optString("ID") == id) found = o.optString("WpaPreSharedKey")
                        }
                    }
                    wpaKey = found
                }
                if (wpaKey.isBlank() || wpaKey.all { it == '*' }) {
                    return "wifi password not readable from firmware; SSID settings not sent"
                }
            }
            val cfg = JSONObject()
                .put("ID", id)
                .put("ssid", want.ssid)
                .put("ssidenable", raw.optBoolean("WifiSsidEnable", true))
                .put("isolate", raw.optBoolean("X_WlanIsolateControl", false))
                .put("X_AssociateDeviceNum", want.maxClients)
                .put("advertisement", if (want.hideSsid) 0 else 1)
            when (beacon) {
                "None", "" -> cfg.put("beacontype", "Basic").put("basicencmode", "None")
                    .put("wpakey", wpaKey)
                "Basic" -> cfg.put("beacontype", "Basic")
                    .put("basicencmode", "WEPEncryption")
                    .put("basicauthmode", raw.optString("BasicAuthMode"))
                    .put("wepkeyLen", raw.optInt("WepKeyLen"))
                    .put("wepkey", raw.optJSONObject("WepKey") ?: JSONObject())
                    .put("wepkeyindex", raw.optInt("WepKeyIndex"))
                    .put("mode", raw.optString("WlanStandard"))
                "WPA" -> cfg.put("beacontype", beacon)
                    .put("wpaencmode", raw.optString("WpaEncryptionMode")).put("wpakey", wpaKey)
                "11i" -> cfg.put("beacontype", beacon)
                    .put("wpaencmode", raw.optString("IEEEiEncryptionMode")).put("wpakey", wpaKey)
                "WPAand11i" -> cfg.put("beacontype", beacon)
                    .put("wpaencmode", raw.optString("MixedEncryptionModes")).put("wpakey", wpaKey)
                else -> return "unsupported security mode: $beacon"
            }
            steps.add("SsidSettings" to cfg)
        }
        if (advancedChanged) {
            val mode = want.mode.removePrefix("802.11")
            val country = raw.optString("RegulatoryDomain").let { if (it == "Other" || it.isBlank()) "GB" else it }
            val cfg = JSONObject()
                .put("ID", id)
                .put("country", country)
                // UI dropdown values are strings ("25".."100"); untouched value stays int.
                .put("power", if (want.power != current.power) want.power.filter { it.isDigit() }
                    else raw.optInt("TransmitPower", 100))
                .put("mode", mode)
                .put("channel", if (want.channel == "Auto") 0 else want.channel.filter { it.isDigit() }.toIntOrNull() ?: 0)
                .put("wmm", raw.optBoolean("WMMEnable", true))
            if (mode in setOf("b/g/n", "g/n", "n")) {
                cfg.put("nmcs", raw.optString("X_Wlan11NHtMcs"))
                    .put("nbw", raw.optString("X_Wlan11NBWControl"))
                    .put("ngi", raw.optString("X_Wlan11NGIControl"))
            } else {
                cfg.put("rate", if (want.rate == "Auto") "0" else want.rate)
            }
            steps.add("SendSettings" to cfg)
        }

        val primaryTarget = "/api/ntwk/WlanBasic"
        val fallbackTarget = "/api/ntwk/WlanBasic?showpass=false"
        var chainedCsrf: Pair<String, String>? = null
        for ((action, cfg) in steps) {
            var reloginTried = false
            var target = primaryTarget
            var droppedRadio = false
            while (true) {
                val (param, token) = chainedCsrf ?: freshCsrf() ?: return "csrf not found"
                chainedCsrf = null
                val body = JSONObject().apply {
                    put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                    put("action", action)
                    put("data", JSONObject().put("config2g", cfg))
                }.toString()
                val reply = runCatching { request(target, body) }.getOrNull()
                if (reply == null) {
                    // HG630 V2 may restart 2.4GHz radio immediately before returning HTTP 200.
                    droppedRadio = true
                    delay(3_000L)
                    break
                }
                val status = lastStatus
                val errCode = RouterParsers.extractErrCode(reply)
                csrf(reply, "csrf_param")?.let { pp -> csrf(reply, "csrf_token")?.let { tt -> chainedCsrf = pp to tt } }
                if (status == 404 && target == primaryTarget) {
                    target = fallbackTarget
                    continue
                }
                if (errCode == "1" && !reloginTried) {
                    reloginTried = true
                    clearCookies(); chainedCsrf = null
                    if (fetch(user, password, forceWifi = true) is RouterResult.Ok) continue
                    return "session expired ($action)"
                }
                if (errCode != null && errCode != "0") {
                    return "errcode=$errCode action=$action via $target"
                }
                if (status !in 200..204) return "HTTP $status action=$action via $target"
                break
            }
            if (droppedRadio) continue
            // Router UI polls wlaneffect every 1s until haseffective==true.
            for (attempt in 0 until 15) {
                delay(1000)
                val eff = runCatching { JSONObject(request("/api/ntwk/wlaneffect")) }.getOrNull()
                if (eff?.optBoolean("haseffective") == true) break
            }
        }
        wifiCache = null
        wifiFailAt = 0
        val back = fetchWifi(force = true) ?: return "applied, read-back unavailable"
        val ok = back.ssid == want.ssid &&
            (want.channel == "Auto" || back.channel == want.channel) &&
            back.mode == want.mode && back.power == want.power &&
            back.hideSsid == want.hideSsid && back.maxClients == want.maxClients &&
            (want.rate == "Auto" || back.rate == want.rate || back.rate == "Auto")
        return if (ok) null else
            "read-back mismatch: ${back.ssid} ch=${back.channel} ${back.mode} ${back.power} hide=${back.hideSsid} max=${back.maxClients} rate=${back.rate}"
    }

    /**
     * Exact router-UI protocol, HAR 2026-12-21 Device Management page +
     * device_mngt.js (Reload only, no POST captured):
     * RebootController.objName = /api/service/reboot.cgi and
     * DeviceMngtController.postData sends {csrf:{csrf_param,csrf_token}} ONLY
     * (no data, no action). Success callback only surfaces errcode != 0; the
     * UI then polls /api/system/heartbeat every 1.5s until it fails (router
     * down) and succeeds again. No guessed fallback paths: POSTing csrf to
     * invented endpoints is how settings get corrupted.
     * Returns null on errcode=0/HTTP 2xx, "SENT_NO_REPLY" when the connection
     * drops after a just-verified session (router likely already rebooting;
     * not proof), otherwise an error detail. errcode=1 = session/CSRF dead:
     * re-login once and retry, same as every other write.
     */
    suspend fun rebootRouter(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.DEVICES)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            }.toString()
            val reply = runCatching { request("/api/service/reboot.cgi", body) }.getOrNull()
                ?: return "SENT_NO_REPLY"
            val status = lastStatus
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.DEVICES) is RouterResult.Ok) continue
                return "session expired (reboot)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via /api/service/reboot.cgi"
            if (status !in 200..204) return "HTTP $status via /api/service/reboot.cgi"
            clearCookies()
            return null
        }
    }

    /** Config backup bytes + router-suggested filename (sanitized, may be blank). */
    class ConfigBackup(val bytes: ByteArray, val filename: String)

    /**
     * Backup download, HAR 2026-12-21 device_mngt.js: download_cfg() simply
     * opens GET /api/system/downloadcfg in the signed-in admin session (the
     * ConfigFile view renders for admin users only; no csrf in the URL).
     * The file contains the full router configuration incl. secrets, so the
     * caller must write it only to a user-chosen destination (SAF), never to
     * app cache/shared storage, and never log or share it.
     * Returns backup to null-error, or null to error detail. Rejects HTML/JSON
     * error pages masquerading as a config file and caps size at 10 MiB.
     */
    suspend fun downloadConfigBackup(user: String, password: String): Pair<ConfigBackup?, String?> {
        val probe = fetch(user, password, FetchMode.DEVICES)
        if (probe is RouterResult.Fail) return null to ("login: " + probe.detail)
        val builder = Request.Builder()
            .url("$scheme://$ip/api/system/downloadcfg")
            .header("Referer", "$scheme://$ip/html/advance.html")
            .header("User-Agent", "Mozilla/5.0")
            .get()
        val c = cookie
        if (c.isNotEmpty()) builder.header("Cookie", c)
        return runCatching {
            sharedOkHttp.newCall(builder.build()).execute().use { resp ->
                if (resp.code !in 200..204) return null to "HTTP ${resp.code} via /api/system/downloadcfg"
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (bytes.isEmpty()) return null to "empty backup reply"
                if (bytes.size > 10 * 1024 * 1024) return null to "backup reply too large"
                val head = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart()
                if (head.startsWith("<") || head.startsWith("while(1)") ||
                    (head.startsWith("{") && head.contains("errcode"))
                ) return null to "router returned an error page, not a config file"
                val disposition = resp.header("Content-Disposition").orEmpty()
                val name = Regex("filename=\"?([^\";]+)\"?").find(disposition)
                    ?.groupValues?.get(1)?.substringAfterLast('/')?.substringAfterLast('\\')
                    ?.filter { it.isLetterOrDigit() || it in "._-" }?.take(80).orEmpty()
                ConfigBackup(bytes, name) to null
            }
        }.getOrElse { null to (it.javaClass.simpleName + ": " + (it.message ?: "")) }
    }

    suspend fun setDeviceBlocked(user: String, password: String, mac: String, block: Boolean): String? {
        // Exact router-UI protocol, HAR 2026-12-21 WLAN Access + wlan_access.js:
        // active view is WlanMacFilterViewCollapseEx -> objName ntwk/wlanfilterone
        // (per-SSID array). Write = POST /api/ntwk/wlanfilterone
        // {csrf, data:{ID,FrequencyBand,MACAddressControlEnabled,MacFilterPolicy,
        // MacFilters:[{MACAddress}]}} (no action, no config2g).
        // Policy semantics from UI labels (names are reversed in JS):
        // MacFilterPolicy=1 -> "Only allow specific computers" (allow-list),
        // MacFilterPolicy=0 -> "Disallow specific computers" (block-list, current).
        // Max 32 MACs (MAX_WIFI_MACFILTER_NUM).
        val cleanMac = mac.trim().uppercase()
        if (!cleanMac.matches(Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}"))) return "invalid MAC"
        val probe = fetch(user, password, FetchMode.DEVICES)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/wlanfilterone") }.getOrNull()
                ?: return "mac filter not reported by firmware"
            if (lastStatus !in 200..299) return "mac filter read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "mac filter not reported by firmware"
            var ssid1: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("Name") == "SSID1" || o.optString("ID").endsWith("WLANConfiguration.1.")) ssid1 = o
            }
            val cur = ssid1 ?: return "mac filter SSID1 not reported"
            val enabled = cur.optBoolean("MACAddressControlEnabled", false)
            val policy = cur.optInt("MacFilterPolicy", 0)
            // In allow-only mode adding/removing means the opposite; refuse rather
            // than silently flipping the whole home network policy.
            if (enabled && policy != 0) return "mac filter is allow-only mode; change it in router UI first"
            val existing = mutableListOf<String>()
            val macs = cur.optJSONArray("MACAddresses")
            if (macs != null) for (i in 0 until macs.length()) {
                macs.optJSONObject(i)?.optString("MACAddress")?.uppercase()
                    ?.takeIf { it.isNotBlank() }?.let { existing.add(it) }
            }
            val updated = existing.toMutableList()
            if (block) {
                if (cleanMac !in updated) {
                    if (updated.size >= 32) return "mac filter full (32)"
                    updated.add(cleanMac)
                }
            } else updated.removeAll { it == cleanMac }
            val data = JSONObject()
                .put("ID", cur.optString("ID"))
                .put("FrequencyBand", cur.optString("FrequencyBand", "2.4GHz"))
                .put("MACAddressControlEnabled", if (block) true else enabled)
                .put("MacFilterPolicy", 0)
                .put("MacFilters", JSONArray().apply {
                    updated.forEach { put(JSONObject().put("MACAddress", it)) }
                })
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", data)
            }.toString()
            val reply = runCatching { request("/api/ntwk/wlanfilterone", body) }.getOrNull()
                ?: return "no write reply (wlanfilterone)"
            val status = lastStatus
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.DEVICES) is RouterResult.Ok) continue
                return "session expired (wlanfilterone)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via /api/ntwk/wlanfilterone"
            if (status !in 200..204) return "HTTP $status via /api/ntwk/wlanfilterone"
            break
        }
        // Read-back: success only if SSID1 list really contains / lacks the MAC.
        val backRaw = runCatching { request("/api/ntwk/wlanfilterone") }.getOrNull()
            ?: return "applied, read-back unavailable"
        val backArr = runCatching { JSONArray(backRaw) }.getOrNull()
            ?: return "applied, read-back unavailable"
        for (i in 0 until backArr.length()) {
            val o = backArr.optJSONObject(i) ?: continue
            if (o.optString("Name") != "SSID1" && !o.optString("ID").endsWith("WLANConfiguration.1.")) continue
            val macs = o.optJSONArray("MACAddresses")
            var present = false
            if (macs != null) for (j in 0 until macs.length()) {
                if (macs.optJSONObject(j)?.optString("MACAddress")?.uppercase() == cleanMac) present = true
            }
            val ok = if (block)
                present && o.optBoolean("MACAddressControlEnabled", false) && o.optInt("MacFilterPolicy", -1) == 0
            else !present
            return if (ok) null else "read-back mismatch: present=$present enabled=${o.optBoolean("MACAddressControlEnabled")} policy=${o.optInt("MacFilterPolicy", -1)}"
        }
        return "applied, read-back unavailable"
    }


    /**
     * WAN/DSL read, HAR 2026-12-21 Internet Settings page (Reload only, no POST):
     * GET /api/ntwk/wan (MultiObj array, Password masked "********", Username
     * present - never stored/shown), GET /api/ntwk/link (VLAN/PVC per link),
     * GET /api/system/dslprofile {VDSLProfile}, GET /api/system/dslmode {dslMode},
     * GET /api/ntwk/wanbackup {Mode,BondingEnable,Idletime}.
     * Cached 60s; active WAN = ConnectionStatus=Connected (fallback IsDefault=1).
     */
    private fun fetchWanDsl(force: Boolean = false): WanDslInfo? {
        val cached = wanDslCache
        if (!force && cached != null && System.currentTimeMillis() - wanDslAt < 60_000L) return cached
        val raw = runCatching { request("/api/ntwk/wan") }.getOrNull() ?: return cached
        if (lastStatus !in 200..299) return cached
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return cached
        var active: JSONObject? = null
        var connected = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("ConnectionStatus") == "Connected") { connected++; active = o }
        }
        if (active == null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("IsDefault") == 1 && o.optBoolean("Enable")) { active = o; break }
        }
        val wan = active ?: return cached
        // VLAN from the link layer matching the active WAN access type.
        var vlan = -1
        runCatching { JSONArray(request("/api/ntwk/link")) }.getOrNull()?.let { links ->
            for (i in 0 until links.length()) {
                val l = links.optJSONObject(i) ?: continue
                if (l.optBoolean("VLANEnable") && l.optString("AccessType") == wan.optString("AccessType")) {
                    vlan = l.optInt("VLANId", -1)
                }
            }
        }
        val profile = runCatching { JSONObject(request("/api/system/dslprofile")) }
            .getOrNull()?.optString("VDSLProfile").orEmpty()
        val mode = runCatching { JSONObject(request("/api/system/dslmode")) }
            .getOrNull()?.optString("dslMode").orEmpty()
        val info = WanDslInfo(
            alias = wan.optString("Alias"), status = wan.optString("ConnectionStatus"),
            accessType = wan.optString("AccessType"), serviceList = wan.optString("ServiceList"),
            natType = wan.optInt("NATType", -1), mtu = wan.optInt("MTU", 0),
            vlanId = vlan, profile = profile, dslMode = mode,
            wanCount = arr.length(), connectedCount = connected,
        )
        wanDslCache = info; wanDslAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe DSL controls only. DSL profile/mode are SingleObj (dsl_settings.js):
     * POST /api/system/dslprofile {csrf, data:{VDSLProfile}} and
     * POST /api/system/dslmode {csrf, data:{dslMode}} (generic SingleObj write,
     * exember.js postData). Allowlisted values from the UI SelectControllers.
     * Changing either resyncs the line (brief disconnect) - UI must confirm.
     * WAN writes are deliberately NOT implemented: ntwk/wan update sends the
     * full object incl. masked PPPoE Password "********" + Username, and
     * Enable/PPPoE/VLAN edits can kill internet/TR-069 - too risky untested.
     */
    suspend fun setDslProfile(user: String, password: String, profile: String): String? =
        setDslSingle(user, password, "/api/system/dslprofile", "VDSLProfile", profile,
            setOf("8a", "8b", "8c", "8d", "12a", "12b", "17a", "30a", "ALL"))

    suspend fun setDslMode(user: String, password: String, mode: String): String? =
        setDslSingle(user, password, "/api/system/dslmode", "dslMode", mode,
            setOf("G.DMT", "T1.413", "G.lite", "ADSL2", "ADSL2+", "ALL"))

    private suspend fun setDslSingle(
        user: String, password: String, path: String, key: String,
        value: String, allowed: Set<String>,
    ): String? {
        if (value !in allowed) return "blocked: value not allowed"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", JSONObject().put(key, value))
            }.toString()
            val reply = runCatching { request(path, body) }.getOrNull()
                ?: return "no write reply ($path)"
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) continue
                return "session expired ($path)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via $path"
            if (lastStatus !in 200..204) return "HTTP $lastStatus via $path"
            break
        }
        wanDslAt = 0L // force re-read on next poll
        val back = runCatching { JSONObject(request(path)) }.getOrNull()
            ?: return "applied, read-back unavailable"
        val got = back.optString(key)
        return if (got == value) null else "read-back mismatch: $key=$got"
    }


    /**
     * Parental read, HAR 2026-12-21 Parental Control page (Reload, no POST):
     * GET /api/ntwk/macfilter (Time Rules, currently []),
     * GET /api/ntwk/urlfilter (32 entries, all Status=2 enabled, DevManual=false),
     * GET /api/ntwk/ipfilter (currently []),
     * GET /api/ntwk/wanlist?type=ipfilterwan (interfaces for IP filter form).
     * All MultiObj: write = POST same path {csrf, action:create|update|delete, data}
     * (exember.js MultiObjController.submitItem/deleteItem; delete data={ID}).
     * Cached 60s. Counts only in UI - blocked domains are not listed.
     */
    private fun fetchParental(force: Boolean = false): ParentalInfo? {
        val cached = parentalCache
        if (!force && cached != null && System.currentTimeMillis() - parentalAt < 60_000L) return cached
        fun arr(path: String): JSONArray? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONArray(raw) }.getOrNull()
        }
        val time = arr("/api/ntwk/macfilter") ?: return cached
        val url = arr("/api/ntwk/urlfilter") ?: return cached
        val ip = arr("/api/ntwk/ipfilter") ?: return cached
        var enabled = 0
        for (i in 0 until url.length()) if (url.optJSONObject(i)?.optInt("Status", 0) == 2) enabled++
        val info = ParentalInfo(time.length(), url.length(), enabled, ip.length())
        parentalCache = info; parentalAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe URL-filter controls only: ADD a blocked domain, or ENABLE disabled
     * entries. No delete/disable path exists in the app, so existing family
     * protection can never be weakened from here. Create payload mirrors
     * parent_control.js UrlFilterController.createDefaultObj + tune_url
     * (host only): {ID:"",URL,Status:2,Devices:[],DevManual:false,inputURL}.
     * Firmware list is full at 32 (current state) - adding then is refused
     * instead of deleting an existing entry to make room.
     */
    suspend fun addUrlFilter(user: String, password: String, input: String): String? {
        val domain = input.trim().lowercase()
            .substringAfter("://").substringBefore("/").substringBefore(":")
            .removePrefix("www.").trimEnd('.')
        val label = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")
        if (domain.length > 255 || !domain.contains('.') ||
            domain.split('.').any { !label.matches(it) }) return "invalid domain"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/urlfilter") }.getOrNull()
                ?: return "url filter not reported by firmware"
            if (lastStatus !in 200..299) return "url filter read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "url filter not reported by firmware"
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("URL")?.lowercase() == domain)
                    return "already blocked"
            }
            if (arr.length() >= 32) return "url filter full (32); free a slot in router UI first"
            val data = JSONObject()
                .put("ID", "").put("URL", domain).put("Status", 2)
                .put("Devices", JSONArray()).put("DevManual", false)
                .put("inputURL", domain)
            val err = postMultiObj(user, password, "/api/ntwk/urlfilter", "create", data)
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        parentalAt = 0L
        val back = fetchParental(force = true) ?: return "applied, read-back unavailable"
        // Domain-level read-back without exposing the list in UI/logs.
        val raw = runCatching { request("/api/ntwk/urlfilter") }.getOrNull()
            ?: return "applied, read-back unavailable"
        val arr = runCatching { JSONArray(raw) }.getOrNull()
            ?: return "applied, read-back unavailable"
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("URL").lowercase() == domain && o.optInt("Status", 0) == 2) return null
        }
        return "read-back mismatch: enabled=${back.urlEnabledCount}/${back.urlFilterCount}"
    }

    /** Enable every disabled URL-filter entry (Status 0 -> 2); never disables. */
    suspend fun enableAllUrlFilters(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/urlfilter") }.getOrNull()
                ?: return "url filter not reported by firmware"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "url filter not reported by firmware"
            var changed = false
            var sessionRetry = false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optInt("Status", 0) == 2) continue
                // Full object as GET returned it, only Status flipped on.
                val data = JSONObject(o.toString()).put("Status", 2)
                    .put("inputURL", o.optString("URL"))
                val err = postMultiObj(user, password, "/api/ntwk/urlfilter", "update", data)
                if (err == "session" && !reloginTried) { sessionRetry = true; break }
                if (err != null) return err
                changed = true
            }
            if (sessionRetry) { reloginTried = true; continue }
            if (!changed) return null
            break
        }
        parentalAt = 0L
        val back = fetchParental(force = true) ?: return "applied, read-back unavailable"
        return if (back.urlEnabledCount == back.urlFilterCount) null
            else "read-back mismatch: enabled=${back.urlEnabledCount}/${back.urlFilterCount}"
    }

    /** Generic MultiObj POST; returns null, "session" (errcode=1, re-login done), or error. */
    private suspend fun postMultiObj(
        user: String, password: String, path: String, action: String, data: JSONObject,
    ): String? {
        val (param, token) = freshCsrf() ?: return "csrf not found"
        val body = JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            put("action", action)
            put("data", data)
        }.toString()
        val reply = runCatching { request(path, body) }.getOrNull()
            ?: return "no write reply ($path)"
        val errCode = RouterParsers.extractErrCode(reply)
        if (errCode == "1") {
            clearCookies()
            return if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) "session"
                else "session expired ($path)"
        }
        if (errCode != null && errCode != "0") return "errcode=$errCode via $path"
        if (lastStatus !in 200..204) return "HTTP $lastStatus via $path"
        return null
    }


    /**
     * Network Security read, HAR 2026-12-21 page #network_security (Reload +
     * ACL/DMZ/Application Filter accordions, no POST):
     * GET /api/ntwk/firewall {CurrentLevel,SetLevel,IcmpFlooding,SynFlooding,ArpAttack}
     * (SingleObj; levels from GET /api/ntwk/filtermode = High|Low|Disable),
     * GET /api/ntwk/acl (MultiObj array: ServiceType/AccessDirection/...),
     * GET /api/ntwk/dmz {Enable,HostIPAddress} (SingleObj),
     * GET /api/ntwk/appfilter (MultiObj array, currently []),
     * GET /api/app/application?type=4 (filterable app catalog, read-only here).
     * Cached 60s.
     */
    private fun fetchSecurity(force: Boolean = false): SecurityInfo? {
        val cached = securityCache
        if (!force && cached != null && System.currentTimeMillis() - securityAt < 60_000L) return cached
        val fwRaw = runCatching { request("/api/ntwk/firewall") }.getOrNull() ?: return cached
        if (lastStatus !in 200..299) return cached
        val fw = runCatching { JSONObject(fwRaw) }.getOrNull() ?: return cached
        fun arr(path: String): JSONArray? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONArray(raw) }.getOrNull()
        }
        val acl = arr("/api/ntwk/acl")
        val aclSummary = acl?.let {
            val parts = LinkedHashSet<String>()
            for (i in 0 until it.length()) {
                val o = it.optJSONObject(i) ?: continue
                val svc = o.optString("ServiceType"); val dir = o.optString("AccessDirection")
                if (svc.isNotBlank()) parts.add(if (dir.isNotBlank()) "$svc/$dir" else svc)
            }
            parts.joinToString(", ")
        }.orEmpty()
        val dmz = runCatching { JSONObject(request("/api/ntwk/dmz")) }.getOrNull()
            ?.takeIf { lastStatus in 200..299 }
        val appFilter = arr("/api/ntwk/appfilter")
        val info = SecurityInfo(
            firewallLevel = fw.optString("CurrentLevel"),
            setLevel = fw.optString("SetLevel"),
            icmpFlood = fw.optBoolean("IcmpFlooding"),
            synFlood = fw.optBoolean("SynFlooding"),
            arpAttack = fw.optBoolean("ArpAttack"),
            aclCount = acl?.length() ?: 0,
            aclSummary = aclSummary,
            dmzEnabled = dmz?.optBoolean("Enable") ?: false,
            dmzHost = dmz?.optString("HostIPAddress").orEmpty(),
            appFilterCount = appFilter?.length() ?: 0,
        )
        securityCache = info; securityAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe firewall controls only: level High|Low (never Disable) and turning
     * flood/ARP protections ON (never off). SingleObj write mirrors security.js
     * + exember.js: POST /api/ntwk/firewall {csrf, data: FULL object as GET
     * returned it} with only SetLevel/protection flags changed, then read-back.
     * ACL/AppFilter writes are deliberately NOT implemented (WAN exposure /
     * lockout / service blocking risk); DMZ can only be disabled, never enabled.
     */
    suspend fun setFirewallLevel(user: String, password: String, level: String): String? {
        if (level !in setOf("High", "Low")) return "blocked: firewall can never be disabled from the app"
        val err = postSingleObj(user, password, "/api/ntwk/firewall",
            mutate = { it.put("SetLevel", level) },
            verify = { it.optString("SetLevel") == level })
        if (err == null) securityAt = 0L
        return err
    }

    suspend fun enableFloodProtection(user: String, password: String, key: String): String? {
        if (key !in setOf("IcmpFlooding", "SynFlooding", "ArpAttack"))
            return "blocked: unknown protection"
        val err = postSingleObj(user, password, "/api/ntwk/firewall",
            mutate = { it.put(key, true) },
            verify = { it.optBoolean(key) })
        if (err == null) securityAt = 0L
        return err
    }

    /** Disable DMZ only (safe direction); enabling DMZ is never offered. */
    suspend fun disableDmz(user: String, password: String): String? {
        val err = postSingleObj(user, password, "/api/ntwk/dmz",
            mutate = { it.put("Enable", false) },
            verify = { !it.optBoolean("Enable") })
        if (err == null) securityAt = 0L
        return err
    }

    /**
     * System Information page (HAR 2026-12-21, read-only): deviceinfo +
     * diagnose_wlan_basic?type=1 + dslinfo + umtsinfo, all SingleObj GETs.
     * SerialNumber/ManufacturerOUI/SSID/BSSID are never read into the model.
     * No CPU/memory fields exist in these replies on this firmware.
     */
    private fun fetchSystemInfo(force: Boolean = false): SystemInfo? {
        val cached = systemInfoCache
        if (!force && cached != null && System.currentTimeMillis() - systemInfoAt < 60_000L) return cached
        fun obj(path: String): JSONObject? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONObject(raw) }.getOrNull()
        }
        val dev = obj("/api/system/deviceinfo") ?: return cached
        val wlan = obj("/api/system/diagnose_wlan_basic?type=1")
        val dsl = obj("/api/ntwk/dslinfo")
        val umts = obj("/api/ntwk/umtsinfo")
        fun ds(o: JSONObject?, k: String): String =
            o?.optString(k)?.takeIf { it.isNotBlank() && it != "null" } ?: ""
        val info = SystemInfo(
            model = ds(dev, "DeviceName"),
            hardwareVersion = ds(dev, "HardwareVersion"),
            softwareVersion = ds(dev, "SoftwareVersion"),
            uptimeSec = dev.optLong("UpTime", -1L),
            wlanEnabled = wlan?.optInt("Enable", 0) == 1,
            wlanBand = ds(wlan, "X_OperatingFrequencyBand"),
            wlanStandard = ds(wlan, "X_WlanStandard"),
            wlanChannel = wlan?.optInt("Channel", -1) ?: -1,
            wlanPower = wlan?.optInt("TransmitPower", -1) ?: -1,
            wlanBeaconType = ds(wlan, "BeaconType"),
            wlanEncryption = ds(wlan, "X_MixedEncryptionModes"),
            wlanBandwidth = ds(wlan, "Bandwidth"),
            regulatoryDomain = ds(wlan, "RegulatoryDomain"),
            wlanSignal = wlan?.optInt("Signal", -1) ?: -1,
            dslModulation = ds(dsl, "Modulation"),
            dslDataPath = ds(dsl, "DataPath"),
            dslDownPower = ds(dsl, "DownPower"),
            dslUpPower = ds(dsl, "UpPower"),
            dslInpDown = ds(dsl, "ImpulsoNoiseProDs"),
            dslInpUp = ds(dsl, "ImpulsoNoiseProUs"),
            dslInterleaveDown = ds(dsl, "InterleaveDelayDs"),
            dslInterleaveUp = ds(dsl, "InterleaveDelayUs"),
            umtsHasDatacard = umts?.optBoolean("HasDatacard") ?: false,
            umtsSystemMode = ds(umts, "SystemMode"),
            umtsSimStatus = ds(umts, "SIMStatus"),
            umtsSignalQuality = umts?.optInt("SignalQuality", -1) ?: -1,
        )
        systemInfoCache = info; systemInfoAt = System.currentTimeMillis()
        return info
    }

    /**
     * System Logs page (HAR 2026-12-21, #log, Reload only, no POST):
     * GET /api/system/loginfo (SingleObj) -> {LogContent, DisplayLevel,
     * DisplayType}. LogContent is one string, newest first, capped at 200
     * lines on this firmware; each line is "date|type|level|content"
     * (type User Level|System|Security). Filter values from log.js:
     * DisplayType 0=All, 2=User Level, 8=System, 16=Security; DisplayLevel
     * Emergency..Debug. Changing a filter POSTs {DisplayType,DisplayLevel}
     * to the same path (createSubmitData in log.js) -- NOT implemented: the
     * app filters client-side instead of writing router display state.
     * Raw export in the UI is GET /api/system/syslog (admin only) and the
     * logcfg object is system/logcfg {LogEnable,LogLevel,LogServerStatus,
     * Primary/SecondServerAddress+Port}; neither is used here: syslog is
     * unredacted (MAC/IP/hostnames) and logcfg writes are not needed.
     * Entries are redacted at parse time; raw content is never stored.
     * Cached 60s.
     */
    private fun fetchLogs(force: Boolean = false): RouterLogsInfo? {
        val cached = logsCache
        if (!force && cached != null && System.currentTimeMillis() - logsAt < 60_000L) return cached
        val raw = runCatching { request("/api/system/loginfo") }.getOrNull() ?: return cached
        if (lastStatus !in 200..299) return cached
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return cached
        val content = obj.optString("LogContent")
        val entries = content.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split("|", limit = 4)
                if (parts.size < 4) null else RouterLogEntry(
                    date = parts[0].trim(), type = parts[1].trim(),
                    level = parts[2].trim(), content = redactLogContent(parts[3]),
                )
            }
            .take(200)
            .toList()
        val info = RouterLogsInfo(
            entries = entries,
            displayLevel = obj.optString("DisplayLevel"),
            displayType = obj.optInt("DisplayType", 0),
            userCount = entries.count { it.type == "User Level" },
            systemCount = entries.count { it.type == "System" },
            securityCount = entries.count { it.type == "Security" },
            warningCount = entries.count {
                it.level in setOf("Warning", "Error", "Critical", "Alert", "Emergency")
            },
        )
        logsCache = info; logsAt = System.currentTimeMillis()
        return info
    }

    private fun redactLogContent(raw: String): String {
        var out = raw.trim()
        // "<hostname>-Wireless <MAC> is connected/disconnected." -> generic.
        out = out.replace(Regex("^\\S+-Wirel\\w*\\b"), "Wireless device")
        out = out.replace(Regex("\\b[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}\\b"), "[MAC]")
        out = out.replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"), "[IP]")
        out = out.replace(Regex("\\b[0-9A-Fa-f]*::[0-9A-Fa-f:]*\\b"), "[IP]")
        out = out.replace(
            Regex("(?i)(password|passwd|token|secret|serial)\\s*[:=]\\s*\\S+"), "$1=[redacted]")
        return out.replace("&gt", ">").replace("&lt", "<").take(300)
    }

    /**
     * Forwarding read, HAR 2026-12-21 page #nat (Reload + Port Trigger/
     * Multi-NAT/ALG accordions, no POST):
     * GET /api/ntwk/portmapping (MultiObj, currently []),
     * GET /api/ntwk/porttrigger (MultiObj, currently []),
     * GET /api/ntwk/multinat (MultiObj, currently []),
     * GET /api/ntwk/alg {PPTPEnable,H323Enable,RTSPEnable,SIPEnable,SIPPort,
     * SIPWan} (SingleObj), GET /api/ntwk/wandetect (WAN status; only the
     * private/CGNAT boolean is kept, never the external IP),
     * GET /api/app/application?type=1|2 (preset catalogs, read-only here),
     * GET /api/ntwk/wanlist?type=multinatwan (Multi-NAT interfaces).
     * Rule shape (nat.js createDefaultObj): portmapping
     * {ID,ApplicationID,Name,Enable,InternalHost=MAC}, porttrigger
     * {ID,ApplicationID,Name,Enable}, multinat {ID,Type,Interface,
     * LocalStartIP,LocalEndIP,PublicStartIP,PublicEndIP,Enable}.
     * InternalHost MACs are never stored/displayed. Cached 60s.
     */
    private fun fetchForwarding(force: Boolean = false): ForwardingInfo? {
        val cached = forwardingCache
        if (!force && cached != null && System.currentTimeMillis() - forwardingAt < 60_000L) return cached
        fun arr(path: String): JSONArray? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONArray(raw) }.getOrNull()
        }
        val mapping = arr("/api/ntwk/portmapping") ?: return cached
        val trigger = arr("/api/ntwk/porttrigger") ?: return cached
        val multiNat = arr("/api/ntwk/multinat") ?: return cached
        val alg = runCatching { JSONObject(request("/api/ntwk/alg")) }.getOrNull()
            ?.takeIf { lastStatus in 200..299 }
        val detect = runCatching { JSONObject(request("/api/ntwk/wandetect")) }.getOrNull()
            ?.takeIf { lastStatus in 200..299 }
        val extIp = detect?.optString("ExternalIPAddress").orEmpty()
        val cgnat = extIp.startsWith("10.") || extIp.startsWith("192.168.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(extIp) ||
            Regex("^100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.").containsMatchIn(extIp)
        val rules = ArrayList<ForwardingRule>()
        fun collect(kind: String, a: JSONArray) {
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val name = o.optString("Name").ifBlank {
                    if (kind == "multinat") "Multi-NAT " + o.optInt("Type", 0) else kind
                }
                rules.add(ForwardingRule(kind, o.optString("ID"), name, o.optBoolean("Enable")))
            }
        }
        collect("portmapping", mapping); collect("porttrigger", trigger); collect("multinat", multiNat)
        val info = ForwardingInfo(
            portMappingCount = mapping.length(), portTriggerCount = trigger.length(),
            multiNatCount = multiNat.length(),
            enabledCount = rules.count { it.enabled }, rules = rules,
            pptpAlg = alg?.optBoolean("PPTPEnable") ?: false,
            h323Alg = alg?.optBoolean("H323Enable") ?: false,
            rtspAlg = alg?.optBoolean("RTSPEnable") ?: false,
            sipAlg = alg?.optBoolean("SIPEnable") ?: false,
            sipPort = alg?.optInt("SIPPort", 0) ?: 0, cgnat = cgnat,
        )
        forwardingCache = info; forwardingAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe forwarding controls only: DISABLE an existing rule, or turn an
     * ALG helper OFF. Creating/enabling rules is deliberately NOT implemented:
     * it exposes LAN devices, and behind CGNAT (current WAN) it cannot work
     * from the internet anyway. MultiObj write mirrors nat.js/multinat.js +
     * exember.js: POST same path {csrf, action:"update", data: FULL object
     * as GET returned it} with only Enable=false, then read-back verify.
     */
    suspend fun disableForwardingRule(user: String, password: String, kind: String, id: String): String? {
        val path = when (kind) {
            "portmapping" -> "/api/ntwk/portmapping"
            "porttrigger" -> "/api/ntwk/porttrigger"
            "multinat" -> "/api/ntwk/multinat"
            else -> return "blocked: unknown forwarding kind"
        }
        if (id.isBlank()) return "blocked: rule id missing"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request(path) }.getOrNull()
                ?: return "forwarding not reported by firmware ($path)"
            if (lastStatus !in 200..299) return "forwarding read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "forwarding not reported by firmware ($path)"
            var target: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("ID") == id) { target = o; break }
            }
            val obj = target ?: return "rule no longer exists"
            if (!obj.optBoolean("Enable")) return null
            val data = JSONObject(obj.toString()).put("Enable", false)
            val err = postMultiObj(user, password, path, "update", data)
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        forwardingAt = 0L
        val back = fetchForwarding(force = true) ?: return "applied, read-back unavailable"
        val still = back.rules.firstOrNull { it.kind == kind && it.id == id }
        return if (still == null || !still.enabled) null
            else "read-back mismatch: rule still enabled"
    }

    /** Turn an ALG helper OFF only (hardening); never on from the app. */
    suspend fun disableAlg(user: String, password: String, key: String): String? {
        if (key !in setOf("PPTPEnable", "H323Enable", "RTSPEnable", "SIPEnable"))
            return "blocked: unknown ALG"
        val err = postSingleObj(user, password, "/api/ntwk/alg",
            mutate = { it.put(key, false) },
            verify = { !it.optBoolean(key) })
        if (err == null) forwardingAt = 0L
        return err
    }

    /**
     * Internet Services page (HAR 2026-12-21, #Network_services, Reload +
     * expand SNTP/Multicast, no POST): three SingleObj GETs.
     * - ntwk/ddns {Enable,Status,Provider,HostName,Domain,Username,Password,
     *   Server,Port,Protocol}; providers in ddns.js: DynDNS.org|No-IP.com|oray.
     *   Host/credentials are never read into the model.
     * - ntwk/sntp {Enable,Status,NTPServer1,NTPServer2,TimeZoneIdx,
     *   LocalTimeZoneName,CurrentLocalTime}; Status Synchronized|Disabled|
     *   Unsynchronized|Error_FailedToSynchronize. TimeZoneIdx is 0-based into
     *   the 76-entry TimeZoneValues/labels in sntp.js (34 = Cairo, +02:00);
     *   LocalTimeZoneName is POSIX-inverted ("GMT-02:00" = UTC+2) and carries
     *   the DST rule as a suffix when DST is on. Reserved NTP servers in JS:
     *   clock.fmt/nyc/sjc.he.net, clock.via.net, ntp1.tummy.com,
     *   ntp1/ntp2.inrim.it, time.cachenetworks.com, time.nist.gov, Other.
     * - ntwk/mcast {IGMPSnoopingEnable,MLDSnoopingEnable,IGMPProxyEnable,
     *   MLDProxyEnable,IGMPWan,MLDWan}; WAN pickers come from
     *   ntwk/wanlist?type=igmpwan|mldwan (TR-069 paths). The mcast.js UI only
     *   exposes the proxy toggles + WAN select; snooping is object-only.
     * Cached 60s.
     */
    private fun fetchServices(force: Boolean = false): ServicesInfo? {
        val cached = servicesCache
        if (!force && cached != null && System.currentTimeMillis() - servicesAt < 60_000L) return cached
        fun obj(path: String): JSONObject? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONObject(raw) }.getOrNull()
        }
        val ddns = obj("/api/ntwk/ddns") ?: return cached
        val sntp = obj("/api/ntwk/sntp")
        val mcast = obj("/api/ntwk/mcast")
        fun ds(o: JSONObject?, k: String): String =
            o?.optString(k)?.takeIf { it.isNotBlank() && it != "null" } ?: ""
        val info = ServicesInfo(
            ddnsEnabled = ddns.optBoolean("Enable"),
            ddnsProvider = ds(ddns, "Provider"),
            ddnsStatus = ds(ddns, "Status"),
            ddnsConfigured = ds(ddns, "HostName").isNotBlank() ||
                ds(ddns, "Domain").isNotBlank() || ds(ddns, "Username").isNotBlank(),
            sntpEnabled = sntp?.optBoolean("Enable") ?: false,
            sntpStatus = ds(sntp, "Status"),
            ntpServer1 = ds(sntp, "NTPServer1"),
            ntpServer2 = ds(sntp, "NTPServer2"),
            timeZoneIdx = sntp?.optInt("TimeZoneIdx", -1) ?: -1,
            localTimeZoneName = ds(sntp, "LocalTimeZoneName"),
            currentLocalTime = ds(sntp, "CurrentLocalTime"),
            igmpSnooping = mcast?.optBoolean("IGMPSnoopingEnable") ?: false,
            mldSnooping = mcast?.optBoolean("MLDSnoopingEnable") ?: false,
            igmpProxy = mcast?.optBoolean("IGMPProxyEnable") ?: false,
            mldProxy = mcast?.optBoolean("MLDProxyEnable") ?: false,
            igmpWanSet = ds(mcast, "IGMPWan").isNotBlank(),
            mldWanSet = ds(mcast, "MLDWan").isNotBlank(),
        )
        servicesCache = info; servicesAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe Internet Services controls only, all SingleObj full-object writes
     * with read-back (postSingleObj):
     * - DDNS: disable only. Enabling sends account credentials to a provider
     *   and is useless behind CGNAT, so it is never offered.
     * - SNTP: enable only (never disable; router clock feeds logs/parental),
     *   and pin timezone to Cairo (idx 34) only when no DST rule is encoded,
     *   so an existing DST suffix is never silently dropped. NTP server
     *   values are never rewritten from the app.
     * - Multicast: proxy disable only. Enabling needs a WAN association
     *   (IPTV) and snooping has no UI in mcast.js, so neither is offered.
     */
    suspend fun disableDdns(user: String, password: String): String? {
        val err = postSingleObj(user, password, "/api/ntwk/ddns",
            mutate = { it.put("Enable", false) },
            verify = { !it.optBoolean("Enable") })
        if (err == null) servicesAt = 0L
        return err
    }

    suspend fun enableSntp(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val cur = fetchServices(force = true)
            ?: return "settings not reported by firmware (/api/ntwk/sntp)"
        if (cur.ntpServer1.isBlank() && cur.ntpServer2.isBlank())
            return "blocked: no NTP server configured"
        val err = postSingleObj(user, password, "/api/ntwk/sntp",
            mutate = { it.put("Enable", true) },
            verify = { it.optBoolean("Enable") })
        if (err == null) servicesAt = 0L
        return err
    }

    suspend fun setSntpCairo(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val cur = fetchServices(force = true)
            ?: return "settings not reported by firmware (/api/ntwk/sntp)"
        if (cur.localTimeZoneName.contains("DST"))
            return "blocked: DST rule present, set timezone from router page"
        val err = postSingleObj(user, password, "/api/ntwk/sntp",
            mutate = {
                it.put("TimeZoneIdx", 34)
                it.put("LocalTimeZoneName", "GMT-02:00")
            },
            verify = { it.optInt("TimeZoneIdx", -1) == 34 })
        if (err == null) servicesAt = 0L
        return err
    }

    suspend fun disableMulticastProxy(user: String, password: String, key: String): String? {
        if (key !in setOf("IGMPProxyEnable", "MLDProxyEnable"))
            return "blocked: unknown multicast proxy"
        val err = postSingleObj(user, password, "/api/ntwk/mcast",
            mutate = { it.put(key, false) },
            verify = { !it.optBoolean(key) })
        if (err == null) servicesAt = 0L
        return err
    }

    /**
     * Routing read, HAR 2026-12-21 page #route (Reload + Dynamic Routing
     * accordion, no POST):
     * GET /api/ntwk/wanlist?type=routewan -> [{ID,Name,IPv4Enable,IPv6Enable}]
     * (interfaces a static route may bind to; only ID->Name mapping is kept),
     * GET /api/ntwk/staticroute (MultiObj, currently []) item shape from
     * route.js createDefaultObj {ID,destip,destsnmask,gatewayip,srcip,
     * srcsnmask,mtu,metric,interface} + status in the table template,
     * GET /api/ntwk/rip (MultiObj) [{ifname,protocol,operation,domain,ID}];
     * currently br0 + two WAN interfaces, all protocol="Off",
     * operation="Passive". Cached 60s.
     */
    private fun fetchRouting(force: Boolean = false): RoutingInfo? {
        val cached = routingCache
        if (!force && cached != null && System.currentTimeMillis() - routingAt < 60_000L) return cached
        fun arr(path: String): JSONArray? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONArray(raw) }.getOrNull()
        }
        val ifaces = arr("/api/ntwk/wanlist?type=routewan")
        val staticArr = arr("/api/ntwk/staticroute") ?: return cached
        val ripArr = arr("/api/ntwk/rip") ?: return cached
        val names = HashMap<String, String>()
        if (ifaces != null) for (i in 0 until ifaces.length()) {
            val o = ifaces.optJSONObject(i) ?: continue
            names[o.optString("ID")] = o.optString("Name")
        }
        val routes = ArrayList<StaticRoute>()
        for (i in 0 until staticArr.length()) {
            val o = staticArr.optJSONObject(i) ?: continue
            val iface = o.optString("interface")
            routes.add(StaticRoute(
                id = o.optString("ID"),
                destIp = o.optString("destip"), destMask = o.optString("destsnmask"),
                gatewayIp = o.optString("gatewayip"),
                srcIp = o.optString("srcip"), srcMask = o.optString("srcsnmask"),
                // Show the WAN name, never the raw TR-069 path.
                interfaceName = names[iface] ?: iface.substringAfterLast('.'),
                status = o.optString("status"),
            ))
        }
        val rip = ArrayList<RipInterface>()
        for (i in 0 until ripArr.length()) {
            val o = ripArr.optJSONObject(i) ?: continue
            rip.add(RipInterface(
                id = o.optString("ID"), ifName = o.optString("ifname"),
                protocol = o.optString("protocol", "Off"),
                operation = o.optString("operation", "Passive"),
            ))
        }
        val info = RoutingInfo(routes, rip, ifaces?.length() ?: 0)
        routingCache = info; routingAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe routing controls only: DELETE an existing static route, or turn
     * RIP OFF on an interface. Creating/editing static routes and enabling
     * RIP (RIPv1/v2, Active) are deliberately NOT implemented: a wrong route
     * can black-hole LAN/WAN traffic, and unauthenticated RIP accepts route
     * injection. Delete mirrors exember.js deleteItem exactly:
     * POST /api/ntwk/staticroute {csrf, action:"delete", data:{ID}}.
     */
    suspend fun deleteStaticRoute(user: String, password: String, id: String): String? {
        if (id.isBlank()) return "blocked: route id missing"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/staticroute") }.getOrNull()
                ?: return "static routes not reported by firmware"
            if (lastStatus !in 200..299) return "static route read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "static routes not reported by firmware"
            var exists = false
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("ID") == id) { exists = true; break }
            }
            if (!exists) return null
            val err = postMultiObj(user, password, "/api/ntwk/staticroute", "delete",
                JSONObject().put("ID", id))
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        routingAt = 0L
        val back = fetchRouting(force = true) ?: return "applied, read-back unavailable"
        return if (back.staticRoutes.none { it.id == id }) null
            else "read-back mismatch: route still present"
    }

    /** Turn RIP OFF (protocol=Off, operation=Passive) only; never enable. */
    suspend fun disableRip(user: String, password: String, id: String): String? {
        if (id.isBlank()) return "blocked: rip id missing"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/rip") }.getOrNull()
                ?: return "rip not reported by firmware"
            if (lastStatus !in 200..299) return "rip read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "rip not reported by firmware"
            var target: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("ID") == id) { target = o; break }
            }
            val obj = target ?: return "rip interface no longer exists"
            if (obj.optString("protocol").equals("Off", true)) return null
            // Full object as GET returned it (utilGetJson), only the two
            // safe-direction fields changed.
            val data = JSONObject(obj.toString())
                .put("protocol", "Off").put("operation", "Passive")
            val err = postMultiObj(user, password, "/api/ntwk/rip", "update", data)
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        routingAt = 0L
        val back = fetchRouting(force = true) ?: return "applied, read-back unavailable"
        val still = back.rip.firstOrNull { it.id == id }
        return if (still == null || !still.enabled) null
            else "read-back mismatch: rip still enabled"
    }

    /**
     * Storage Share page (HAR 2026-12-21, #file_services, Reload + expand
     * User Settings, no POST): two reads only.
     * - GET /api/app/fsstatus (SingleObj) {AccountEnable, FtpEnable};
     *   currently both false. file_services.js binds only FtpEnable
     *   ("Enable FTPS" checkbox); AccountEnable is object-only there.
     * - GET /api/app/usbaccount (MultiObj array, currently []); item
     *   {ID, Enable, Username, Password, AllPath, ReadOnly, Path,
     *   Base64Path}. AllPath 1=all folders, 0=custom; ReadOnly is
     *   inverted (1=read+write, 0=read-only); max 5 accounts in JS.
     *   Password/Path/Base64Path are never read into the model.
     * - Folder picker is GET /api/app/usbdir?path=<base64 path> (usbtree.js);
     *   not used: the app never browses or shares USB folders.
     * Multimedia Share (DLNA/DMS, HAR 2026-12-21, #dlna_sharing, Reload
     * only, no POST): GET /api/app/dms -> {enable, dirs[10]{dirutf, dir,
     * active}, diropt, autodetect}; currently enable=true, diropt=1
     * (share all directories), autodetect=true, all 10 dir slots empty.
     * diropt 1=share all, 0=custom dirs (max 10, dms.js). Paths are
     * counted only, never stored/shown. Cached 60s.
     */
    private fun fetchShare(force: Boolean = false): ShareInfo? {
        val cached = shareCache
        if (!force && cached != null && System.currentTimeMillis() - shareAt < 60_000L) return cached
        val raw = runCatching { request("/api/app/fsstatus") }.getOrNull() ?: return cached
        if (lastStatus !in 200..299) return cached
        val status = runCatching { JSONObject(raw) }.getOrNull() ?: return cached
        val usersRaw = runCatching { request("/api/app/usbaccount") }.getOrNull()
        val usersArr = if (usersRaw != null && lastStatus in 200..299)
            runCatching { JSONArray(usersRaw) }.getOrNull() else null
        val users = mutableListOf<UsbShareUser>()
        if (usersArr != null) {
            for (i in 0 until usersArr.length()) {
                val o = usersArr.optJSONObject(i) ?: continue
                users.add(
                    UsbShareUser(
                        id = o.optString("ID"),
                        username = o.optString("Username"),
                        enabled = o.optBoolean("Enable"),
                        allPath = o.optInt("AllPath", 0) == 1,
                        readWrite = o.optInt("ReadOnly", 0) == 1,
                    )
                )
            }
        }
        val dmsRaw = runCatching { request("/api/app/dms") }.getOrNull()
        val dms = if (dmsRaw != null && lastStatus in 200..299)
            runCatching { JSONObject(dmsRaw) }.getOrNull() else null
        var dmsDirs = 0; var dmsActiveDirs = 0
        val dirsArr = dms?.optJSONArray("dirs")
        if (dirsArr != null) {
            for (i in 0 until dirsArr.length()) {
                val o = dirsArr.optJSONObject(i) ?: continue
                if (o.optString("dir").isNotBlank() || o.optString("dirutf").isNotBlank()) {
                    dmsDirs++
                    if (o.optBoolean("active")) dmsActiveDirs++
                }
            }
        }
        val info = ShareInfo(
            ftpEnabled = status.optBoolean("FtpEnable"),
            accountEnabled = status.optBoolean("AccountEnable"),
            users = users,
            dmsEnabled = dms?.optBoolean("enable") ?: false,
            dmsShareAll = (dms?.optInt("diropt", 1) ?: 1) == 1,
            dmsDirCount = dmsDirs,
            dmsActiveDirCount = dmsActiveDirs,
            dmsAutodetect = dms?.optBoolean("autodetect") ?: false,
            dmsReported = dms != null,
        )
        shareCache = info; shareAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe share controls only: turn FTPS OFF, disable a USB account, and
     * turn DLNA/DMS OFF. Enabling FTPS/DLNA, creating/editing accounts, and
     * choosing folders are deliberately NOT implemented: they expose USB
     * files on the LAN. Writes mirror file_services.js + exember.js: fsstatus is
     * SingleObj (POST {csrf, data: FULL object}), usbaccount is MultiObj
     * (POST {csrf, action:"update", data: FULL object as GET returned it,
     * Password field left exactly as returned and never stored/logged}),
     * errcode=1 re-login once, then read-back verify.
     */
    suspend fun disableFtpShare(user: String, password: String): String? {
        val err = postSingleObj(user, password, "/api/app/fsstatus",
            mutate = { it.put("FtpEnable", false) },
            verify = { !it.optBoolean("FtpEnable") })
        if (err == null) shareAt = 0L
        return err
    }

    suspend fun disableUsbAccount(user: String, password: String, id: String): String? {
        if (id.isBlank()) return "blocked: usb account id missing"
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/app/usbaccount") }.getOrNull()
                ?: return "usb accounts not reported by firmware"
            if (lastStatus !in 200..299) return "usb accounts read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "usb accounts not reported by firmware"
            var target: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("ID") == id) { target = o; break }
            }
            val obj = target ?: return "usb account no longer exists"
            if (!obj.optBoolean("Enable")) return null
            val data = JSONObject(obj.toString()).put("Enable", false)
            val err = postMultiObj(user, password, "/api/app/usbaccount", "update", data)
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        shareAt = 0L
        val back = fetchShare(force = true) ?: return "applied, read-back unavailable"
        val still = back.users.firstOrNull { it.id == id }
        return if (still == null || !still.enabled) null
            else "read-back mismatch: usb account still enabled"
    }

    /**
     * VPN page (HAR 2026-12-21, #vpn, Reload only, no POST): the page
     * shows only the IP Tunnel accordion (TunnelExView); the bundle also
     * carries the L2TP view (vpn.js). This HAR fired only GET ntwk/wan
     * (TunnelExView.customizeLoad chain), so tunnel/l2tp object shapes
     * come from vpn_tunnel.js + vpn.js, not a live GET:
     * - GET /api/ntwk/tunnel (SingleObj) {Enable, ConnStatus
     *   (Connected|Connecting|else Disconnected), TunnelType
     *   (6rd|6to4|DSLite|GRE), AutoMode, PeerAddr, Prefix, PrefixLen,
     *   IPv4MaskLen, DnsServers, LowerLayer, IPv4Enable, IPv6Enable}.
     *   UI radio offers only 6rd/6to4 (+DSLite label when WAN is DSLite);
     *   GRE/IPVersion fields exist in the class. WAN picker:
     *   ntwk/wanlist?type=tunnelwan. Validation: 6rd PeerAddr IPv4 +
     *   IPv4MaskLen 0..32 + PrefixLen 16..(32+mask) + unicast Prefix;
     *   6to4/DSLite/GRE peer/DNS rules in check6to4/checkDslite/checkGre;
     *   tunnel needs INTERNET WAN, single IP stack, MTU >=1300
     *   (6rd/6to4) or >=1320 (DSLite); different tunnel types and
     *   IP-tunnel+VPN cannot be enabled together.
     * - GET /api/ntwk/l2tp (SingleObj) {LACEnable, ConnectionStatus,
     *   ConnectionMode (Auto|Manual), WanInterface, LNSAddress (<=256),
     *   HostName (<=60), TunnelPassword (<=60, no spaces/quotes),
     *   KeepAliveTime (10..3600)}. WAN picker: wanlist?type=l2tpwan.
     *   Manual connect/disconnect: POST /api/ntwk/l2tp_connect
     *   {csrf, data:{Trigger:2 connect|1 disconnect}} (SingleObj postData).
     * - PPTP/IPsec strings exist in vpn_res.js but no controller/view in
     *   this bundle/page, so no endpoint is guessed for them.
     * Peer/server/credential values are never read into the model.
     * Cached 60s.
     */
    private fun fetchVpn(force: Boolean = false): VpnInfo? {
        val cached = vpnCache
        if (!force && cached != null && System.currentTimeMillis() - vpnAt < 60_000L) return cached
        fun obj(path: String): JSONObject? {
            val raw = runCatching { request(path) }.getOrNull() ?: return null
            if (lastStatus !in 200..299) return null
            return runCatching { JSONObject(raw) }.getOrNull()
        }
        val tunnel = obj("/api/ntwk/tunnel") ?: return cached
        val l2tp = obj("/api/ntwk/l2tp")
        fun ds(o: JSONObject?, k: String): String =
            o?.optString(k)?.takeIf { it.isNotBlank() && it != "null" } ?: ""
        val info = VpnInfo(
            tunnelEnabled = tunnel.optBoolean("Enable"),
            tunnelStatus = ds(tunnel, "ConnStatus"),
            tunnelType = ds(tunnel, "TunnelType"),
            tunnelAutoMode = tunnel.optBoolean("AutoMode"),
            tunnelPeerSet = ds(tunnel, "PeerAddr").isNotBlank(),
            tunnelIpv4 = tunnel.optBoolean("IPv4Enable"),
            tunnelIpv6 = tunnel.optBoolean("IPv6Enable"),
            l2tpEnabled = l2tp?.optBoolean("LACEnable") ?: false,
            l2tpStatus = ds(l2tp, "ConnectionStatus"),
            l2tpMode = ds(l2tp, "ConnectionMode"),
            l2tpConfigured = ds(l2tp, "LNSAddress").isNotBlank() ||
                ds(l2tp, "HostName").isNotBlank(),
            l2tpKeepAliveSec = l2tp?.optInt("KeepAliveTime", 0) ?: 0,
        )
        vpnCache = info; vpnAt = System.currentTimeMillis()
        return info
    }

    /**
     * Safe VPN controls only: turn the IP tunnel OFF, turn L2TP LAC OFF,
     * or disconnect a manual L2TP session. Enabling/configuring either
     * (peer/LNS/credentials, WAN binding) is deliberately NOT implemented:
     * a wrong tunnel can black-hole all traffic or leak it to a third
     * party, and behind CGNAT inbound VPN cannot work anyway. Writes are
     * SingleObj full-object with read-back (postSingleObj).
     */
    suspend fun disableIpTunnel(user: String, password: String): String? {
        val err = postSingleObj(user, password, "/api/ntwk/tunnel",
            mutate = { it.put("Enable", false) },
            verify = { !it.optBoolean("Enable") })
        if (err == null) vpnAt = 0L
        return err
    }

    suspend fun disableL2tp(user: String, password: String): String? {
        val err = postSingleObj(user, password, "/api/ntwk/l2tp",
            mutate = { it.put("LACEnable", false) },
            verify = { !it.optBoolean("LACEnable") })
        if (err == null) vpnAt = 0L
        return err
    }

    /** Manual L2TP disconnect only (Trigger=1); connect is never offered. */
    suspend fun disconnectL2tp(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/l2tp_connect") }.getOrNull()
                ?: return "l2tp connect state not reported by firmware"
            if (lastStatus !in 200..299) return "l2tp read HTTP $lastStatus"
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
            obj.put("Trigger", 1)
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", obj)
            }.toString()
            val reply = runCatching { request("/api/ntwk/l2tp_connect", body) }.getOrNull()
                ?: return "no write reply (l2tp_connect)"
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) continue
                return "session expired (l2tp_connect)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via /api/ntwk/l2tp_connect"
            if (lastStatus !in 200..204) return "HTTP $lastStatus via /api/ntwk/l2tp_connect"
            break
        }
        vpnAt = 0L
        val back = fetchVpn(force = true) ?: return "applied, read-back unavailable"
        return if (!back.l2tpConnected) null
            else "read-back mismatch: l2tp still connected"
    }

    /**
     * Turn DLNA/DMS OFF only, mirroring dms.js postData/createSubmitData:
     * POST /api/app/dms {csrf, action:"update", data:{dirs, enable:false,
     * diropt, autodetect}}. dirs are rebuilt exactly as the router UI
     * builds them: diropt=1 -> [{active:true, dir:"/mnt", dirutf:"/"}];
     * diropt=0 -> the non-empty custom dirs as GET returned them. Only
     * enable changes; diropt/autodetect/dirs are preserved so turning it
     * back on from the router page restores the same sharing. Enabling
     * DLNA or editing folders is deliberately NOT implemented.
     * errcode=1 re-login once, then read-back verify enable=false.
     */
    suspend fun disableDlna(user: String, password: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/app/dms") }.getOrNull()
                ?: return "dlna not reported by firmware"
            if (lastStatus !in 200..299) return "dlna read HTTP $lastStatus"
            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return "dlna not reported by firmware"
            if (!obj.optBoolean("enable")) return null
            val diropt = obj.optInt("diropt", 1)
            val dirs = JSONArray()
            if (diropt == 0) {
                val arr = obj.optJSONArray("dirs")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        if (o.optString("dir").isNotBlank()) dirs.put(JSONObject(o.toString()))
                    }
                }
            } else {
                dirs.put(JSONObject().put("active", true).put("dir", "/mnt").put("dirutf", "/"))
            }
            val data = JSONObject()
                .put("dirs", dirs)
                .put("enable", false)
                .put("diropt", diropt)
                .put("autodetect", obj.optBoolean("autodetect"))
            val err = postMultiObj(user, password, "/api/app/dms", "update", data)
            if (err == "session" && !reloginTried) { reloginTried = true; continue }
            if (err != null) return err
            break
        }
        shareAt = 0L
        val back = fetchShare(force = true) ?: return "applied, read-back unavailable"
        return if (!back.dmsReported || !back.dmsEnabled) null
            else "read-back mismatch: dlna still enabled"
    }

    /**
     * Generic SingleObj write: GET full object, mutate, POST {csrf, data:full}
     * to the same path, errcode=1 re-login once, then read-back verify.
     */
    private suspend fun postSingleObj(
        user: String, password: String, path: String,
        mutate: (JSONObject) -> Unit, verify: (JSONObject) -> Boolean,
    ): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request(path) }.getOrNull()
                ?: return "settings not reported by firmware ($path)"
            if (lastStatus !in 200..299) return "read HTTP $lastStatus ($path)"
            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return "settings not reported by firmware ($path)"
            mutate(obj)
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", obj)
            }.toString()
            val reply = runCatching { request(path, body) }.getOrNull()
                ?: return "no write reply ($path)"
            val status = lastStatus
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) continue
                return "session expired ($path)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via $path"
            if (status !in 200..204) return "HTTP $status via $path"
            break
        }
        val backRaw = runCatching { request(path) }.getOrNull()
            ?: return "applied, read-back unavailable"
        val back = runCatching { JSONObject(backRaw) }.getOrNull()
            ?: return "applied, read-back unavailable"
        return if (verify(back)) null else "read-back mismatch ($path)"
    }

    suspend fun setDns(user: String, password: String, primary: String, secondary: String): String? {
        // Hard guard: family-safe DNS only. Reject auto/empty/unfiltered values
        // even if a future UI preset reintroduces them.
        val allowed = setOf("185.228.168.168" to "185.228.169.168")
        if ((primary.trim() to secondary.trim()) !in allowed) {
            return "blocked: family-safe DNS only"
        }
        // Exact router-UI protocol, from HAR 2026-12-21 LAN page + lan_setup.js:
        // DHCP/DNS is SingleObj objName "ntwk/lan_server". Generic SingleObj
        // write = POST /api/ntwk/lan_server {csrf, data: FULL object as GET
        // returned it} (utilGetJson(content), no action, no delta). Manual DNS
        // is dnsmode="false" (string; "true"=auto) + DNSServerone/DNSServertwo.
        // Guessed paths/keys (lan/dhcp/DhcpServer, DNSServers) never existed.
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/ntwk/lan_server") }.getOrNull()
                ?: return "dhcp settings not reported by firmware"
            if (lastStatus !in 200..299) return "dhcp read HTTP $lastStatus"
            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return "dhcp settings not reported by firmware"
            // Preserve every field/type exactly (MinIP/MaxIP/ServerEnable/
            // DHCPLeaseTime/ID/...); change only the DNS trio.
            obj.put("dnsmode", "false")
            obj.put("DNSServerone", primary.trim())
            obj.put("DNSServertwo", secondary.trim())
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", obj)
            }.toString()
            val reply = runCatching { request("/api/ntwk/lan_server", body) }.getOrNull()
                ?: return "no write reply (lan_server)"
            val status = lastStatus
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) continue
                return "session expired (lan_server)"
            }
            if (errCode != null && errCode != "0") return "errcode=$errCode via /api/ntwk/lan_server"
            if (status !in 200..204) return "HTTP $status via /api/ntwk/lan_server"
            break
        }
        // Read-back: never claim success on POST reply alone.
        val backRaw = runCatching { request("/api/ntwk/lan_server") }.getOrNull()
            ?: return "applied, read-back unavailable"
        val back = runCatching { JSONObject(backRaw) }.getOrNull()
            ?: return "applied, read-back unavailable"
        val ok = back.optString("dnsmode") == "false" &&
            back.optString("DNSServerone") == primary.trim() &&
            back.optString("DNSServertwo") == secondary.trim()
        return if (ok) null else
            "read-back mismatch: dnsmode=${back.optString("dnsmode")} " +
                "dns=${back.optString("DNSServerone")}/${back.optString("DNSServertwo")}"
    }

    /**
     * Router-side diagnostics (HAR 2026-12-21 Tools page + diagnose.js).
     * Ping/Traceroute are SingleObj: GET full object, set Host (+ ping
     * repetitions/block size), POST {csrf, data:full} to the same path,
     * then poll GET every 1s while DiagnosticsState == "Requested"
     * (exactly the router UI's refresh loop). Host is validated to a plain
     * hostname/IP: no spaces or shell metacharacters ever reach the router.
     * One Key Diagnostics / diagnose_crash (InfoCollect/FeedBack, downloads
     * a crash bundle) is deliberately NOT implemented.
     */
    private fun validDiagHost(host: String): Boolean {
        val h = host.trim()
        if (h.isEmpty() || h.length > 253) return false
        return h.all { it.isLetterOrDigit() || it in ".-_:" } &&
            !h.startsWith("-") && !h.contains("..")
    }

    private suspend fun runDiagnostic(
        user: String, password: String, path: String,
        mutate: (JSONObject) -> Unit, timeoutSec: Int,
    ): Pair<JSONObject?, String?> {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return null to ("login: " + probe.detail)
        var reloginTried = false
        while (true) {
            val raw = runCatching { request(path) }.getOrNull()
                ?: return null to "diagnostics not reported by firmware ($path)"
            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return null to "diagnostics not reported by firmware ($path)"
            mutate(obj)
            val (param, token) = freshCsrf() ?: return null to "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", obj)
            }.toString()
            val reply = runCatching { request(path, body) }.getOrNull()
                ?: return null to "no write reply ($path)"
            val errCode = RouterParsers.extractErrCode(reply)
            if (errCode == "1" && !reloginTried) {
                reloginTried = true
                clearCookies()
                if (fetch(user, password, FetchMode.HOME) is RouterResult.Ok) continue
                return null to "session expired ($path)"
            }
            if (errCode != null && errCode != "0") return null to "errcode=$errCode via $path"
            break
        }
        var last: JSONObject? = null
        repeat(timeoutSec) {
            delay(1000L)
            val raw = runCatching { request(path) }.getOrNull() ?: return@repeat
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@repeat
            last = obj
            if (obj.optString("DiagnosticsState") != "Requested") return obj to null
        }
        return last to if (last == null) "no diagnostic reply ($path)"
            else "diagnostic still running after ${timeoutSec}s ($path)"
    }

    suspend fun runRouterPing(
        user: String, password: String, host: String,
    ): Pair<RouterPingResult?, String?> {
        if (!validDiagHost(host)) return null to "blocked: invalid host"
        val (obj, err) = runDiagnostic(user, password, "/api/system/diagnose_ping",
            mutate = {
                it.put("Host", host.trim())
                it.put("NumberOfRepetitions", 4)
                it.put("DataBlockSize", 64)
                it.put("DiagnosticsState", "Requested")
            }, timeoutSec = 20)
        if (obj == null) return null to err
        return RouterPingResult(
            host = obj.optString("Host"), state = obj.optString("DiagnosticsState"),
            success = obj.optInt("SuccessCount"), failure = obj.optInt("FailureCount"),
            minMs = obj.optInt("MinimumResponseTime"),
            avgMs = obj.optInt("AverageResponseTime"),
            maxMs = obj.optInt("MaximumResponseTime"),
        ) to err
    }

    suspend fun runRouterTraceroute(
        user: String, password: String, host: String,
    ): Pair<RouterTraceResult?, String?> {
        if (!validDiagHost(host)) return null to "blocked: invalid host"
        val (obj, err) = runDiagnostic(user, password, "/api/system/diagnose_traceroute",
            mutate = {
                it.put("Host", host.trim())
                it.put("DiagnosticsState", "Requested")
            }, timeoutSec = 45)
        if (obj == null) return null to err
        val hopsArr = obj.optJSONArray("RouteHops")
        val hops = if (hopsArr == null) emptyList() else
            (0 until minOf(hopsArr.length(), 30)).mapNotNull { i ->
                hopsArr.optJSONObject(i)?.let { h ->
                    RouterTraceHop(
                        id = h.optString("ID"), host = h.optString("HopHost"),
                        address = h.optString("HopHostAddress"),
                        errorCode = h.optString("HopErrorCode"),
                        rtTimes = h.optString("HopRTTimes"),
                    )
                }
            }
        return RouterTraceResult(
            host = obj.optString("Host"), state = obj.optString("DiagnosticsState"),
            responseMs = obj.optInt("ResponseTime"), hops = hops,
        ) to err
    }

    /** Neighbor AP scan list (read-only MultiObj GET; [] when none seen). */
    suspend fun fetchNeighborAps(
        user: String, password: String,
    ): Pair<List<NeighborAp>?, String?> {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return null to ("login: " + probe.detail)
        val raw = runCatching { request("/api/ntwk/wlanenvironmentap") }.getOrNull()
            ?: return null to "neighbor scan not reported by firmware"
        if (lastStatus !in 200..299) return null to "neighbor scan HTTP $lastStatus"
        val arr = runCatching { JSONArray(raw) }.getOrNull()
            ?: return null to "neighbor scan not reported by firmware"
        val aps = (0 until minOf(arr.length(), 64)).mapNotNull { i ->
            arr.optJSONObject(i)?.let { o ->
                NeighborAp(
                    ssid = o.optString("SSID"),
                    channel = o.optInt("Channel", -1),
                    rssi = o.optString("Rssi"),
                )
            }
        }.sortedByDescending { it.rssi.toIntOrNull() ?: Int.MIN_VALUE }
        return aps to null
    }

    /**
     * Admin password change, HAR 2026-12-21 Account Management page
     * (#user_account, Reload only, no POST) + user_account.js:
     * GET /api/system/useraccount -> MultiObj array; the signed-in admin is
     * userlevel=2 (1 / 1073741825 = User). submitItem() POSTs the same path
     * {csrf, action:"update", data: utilGetJson(activeItem)} = every scalar
     * field GET returned (username/userlevel/promptinfo/DBenableprompt/
     * enableprompt/ID/DBpromptinfo/FirstLogin) plus the model fields
     * curpwd/newpwd/newusername/confirmpwd. checkProc() replaces curpwd with
     * lowercase SHA-256 hex; newpwd/confirmpwd go as typed (HTTPS session).
     * For an admin, needNewUsername=false, so the username is never changed
     * here; CanCreateItem=false, so no account create/delete either.
     * Firmware validation mirrored before any POST: 8..32 chars, at least
     * two of lower/upper/digit/special, not the username or its reverse,
     * different from current, confirm matches.
     * Safety: the typed current password must equal the saved login, and
     * success is claimed ONLY after a fresh login with the NEW password
     * works (the account GET never exposes a password to read back). On an
     * ambiguous reply (errcode=1 / no reply) the new login is tried first,
     * so an already-applied change is never re-POSTed with the old curpwd.
     * Passwords are never logged or returned in error details.
     * Returns null on verified success, otherwise an error detail.
     */
    suspend fun changeAdminPassword(
        user: String, savedPassword: String,
        currentPassword: String, newPassword: String, confirmPassword: String,
    ): String? {
        if (currentPassword != savedPassword) {
            return "current password does not match the saved login"
        }
        if (newPassword.length !in 8..32) return "new password must be 8-32 characters"
        if (newPassword == currentPassword) return "new password is the same as current"
        if (newPassword != confirmPassword) return "new password confirmation does not match"
        if (newPassword == user || newPassword == user.reversed()) {
            return "new password must not be the username"
        }
        val special = setOf(
            ' ', '`', '~', '!', '@', '#', '$', '%', '^', '&', '*', '(', ')',
            '-', '_', '=', '+', '\\', '|', '[', '{', '}', ']', ';', ':',
            '\'', '"', ',', '.', '/', '<', '>', '?',
        )
        val classes = listOf(
            newPassword.any { it in 'a'..'z' },
            newPassword.any { it in 'A'..'Z' },
            newPassword.any { it in '0'..'9' },
            newPassword.any { it in special },
        ).count { it }
        if (classes < 2) return "new password is too simple (use at least two character types)"

        val probe = fetch(user, savedPassword, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail

        var reloginTried = false
        while (true) {
            val raw = runCatching { request("/api/system/useraccount") }.getOrNull()
                ?: return "account not reported by firmware"
            if (lastStatus !in 200..299) return "account read HTTP $lastStatus"
            val arr = runCatching { JSONArray(raw) }.getOrNull()
                ?: return "account not reported by firmware"
            var account: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("username") == user && o.optInt("userlevel", -1) == 2) {
                    if (account != null) return "multiple admin accounts reported; change it in router UI"
                    account = o
                }
            }
            val data = account ?: return "admin account not reported by firmware"
            // Preserve every GET field/type exactly; add only the model fields
            // the router UI itself submits. Username stays untouched.
            data.put("curpwd", sha256Hex(currentPassword))
            data.put("newpwd", newPassword)
            data.put("newusername", "")
            data.put("confirmpwd", confirmPassword)
            val (param, token) = freshCsrf() ?: return "csrf not found"
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("action", "update")
                put("data", data)
            }.toString()
            val reply = runCatching { request("/api/system/useraccount", body) }.getOrNull()
            val status = lastStatus
            val errCode = reply?.let { RouterParsers.extractErrCode(it) }
            when {
                errCode == "0" && status in 200..204 -> break
                errCode == "1" || reply == null -> {
                    // Ambiguous: the change may already be applied and the old
                    // session killed. Prove it with the new password first.
                    clearCookies()
                    if (fetch(user, newPassword, FetchMode.HOME) is RouterResult.Ok) return null
                    if (reloginTried) return "session expired (useraccount); password not verified"
                    reloginTried = true
                    clearCookies()
                    if (fetch(user, savedPassword, FetchMode.HOME) is RouterResult.Ok) continue
                    return "password change outcome unknown; try logging in with the new password"
                }
                errCode != null -> return "errcode=$errCode via /api/system/useraccount"
                else -> return "HTTP $status via /api/system/useraccount"
            }
        }
        // Verified read-back equivalent: the router UI redirects to login
        // after a successful change, so a fresh login with the new password
        // (and the admin account still present) is the proof.
        clearCookies()
        val verify = fetch(user, newPassword, FetchMode.HOME)
        if (verify !is RouterResult.Ok) {
            return "change sent but new-password login not verified; try logging in with the new password"
        }
        val backRaw = runCatching { request("/api/system/useraccount") }.getOrNull()
        val backArr = backRaw?.let { runCatching { JSONArray(it) }.getOrNull() }
        if (backArr != null) {
            var stillAdmin = false
            for (i in 0 until backArr.length()) {
                val o = backArr.optJSONObject(i) ?: continue
                if (o.optString("username") == user && o.optInt("userlevel", -1) == 2) stillAdmin = true
            }
            if (!stillAdmin) return "new-password login works but admin account read-back mismatch"
        }
        return null
    }

    /** Clean HG630 V2 session logout (`POST /api/system/user_logout` with `{csrf}` only). */
    fun logout() {
        if (!hasCookie()) return
        val pair = freshCsrf()
        if (pair != null) {
            val body = JSONObject()
                .put("csrf", JSONObject().put("csrf_param", pair.first).put("csrf_token", pair.second))
                .toString()
            runCatching { request("/api/system/user_logout", body) }
        }
        clearCookies()
    }

    // --- Guest SSID2 & Per-SSID MAC Filter (verified live HAR 2026-12-30) ---

    suspend fun fetchGuestSsid(user: String, password: String): GuestSsidSettings? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return null
        val raw = runCatching { request("/api/ntwk/wlan_ssids?showpass=false") }.getOrNull() ?: return null
        if (lastStatus !in 200..299) return null
        return GuestWifiProtocol.parseGuestSsid(raw)
    }

    suspend fun applyGuestSsid(
        user: String,
        password: String,
        settings: GuestSsidSettings,
        newPassword: String,
    ): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        var (param, token) = freshCsrf() ?: return "csrf not found"
        val body = GuestWifiProtocol.buildWlanSsidPayload(param, token, settings, newPassword)
        val reply = runCatching { request("/api/ntwk/wlan_ssids?showpass=false", body) }.getOrNull()
            ?: return "no write reply (wlan_ssids)"
        val status = lastStatus
        val parsed = GuestWifiProtocol.parseWlanSsidResponse(reply)
        // Rotate CSRF immediately if returned by router.
        if (!parsed.csrfParam.isNullOrBlank() && !parsed.csrfToken.isNullOrBlank()) {
            param = parsed.csrfParam
            token = parsed.csrfToken
        }
        if (!parsed.ok) return "errcode=${parsed.errCode} via /api/ntwk/wlan_ssids"
        if (status !in 200..204) return "HTTP $status via /api/ntwk/wlan_ssids"

        // Poll wlaneffect every 1s until effective (max 15 tries).
        for (attempt in 0 until 15) {
            delay(1000)
            val eff = runCatching { JSONObject(request("/api/ntwk/wlaneffect")) }.getOrNull()
            if (eff?.optBoolean("haseffective") == true) break
        }

        // Read-back verification.
        val backRaw = runCatching { request("/api/ntwk/wlan_ssids?showpass=false") }.getOrNull()
            ?: return "applied, read-back unavailable"
        val back = GuestWifiProtocol.parseGuestSsid(backRaw)
            ?: return "applied, read-back unavailable"
        val ok = back.enable == settings.enable && back.ssid == settings.ssid.trim()
        return if (ok) null else "read-back mismatch (enable=${back.enable}, ssid=${back.ssid})"
    }

    suspend fun fetchSsidMacFilters(user: String, password: String): List<SsidMacFilter> {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return emptyList()
        val raw = runCatching { request("/api/ntwk/wlanfilterone") }.getOrNull() ?: return emptyList()
        if (lastStatus !in 200..299) return emptyList()
        return GuestWifiProtocol.parseSsidMacFilters(raw)
    }

    suspend fun applySsidMacFilter(
        user: String,
        password: String,
        filter: SsidMacFilter,
    ): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val (param, token) = freshCsrf() ?: return "csrf not found"
        val body = GuestWifiProtocol.buildSsidMacFilterPayload(param, token, filter)
        val reply = runCatching { request("/api/ntwk/wlanfilterone", body) }.getOrNull()
            ?: return "no write reply (wlanfilterone)"
        val status = lastStatus
        val parsed = GuestWifiProtocol.parseWlanSsidResponse(reply)
        if (!parsed.ok) return "errcode=${parsed.errCode} via /api/ntwk/wlanfilterone"
        if (status !in 200..204) return "HTTP $status via /api/ntwk/wlanfilterone"

        // Read-back verification.
        val backRaw = runCatching { request("/api/ntwk/wlanfilterone") }.getOrNull()
            ?: return "applied, read-back unavailable"
        val back = GuestWifiProtocol.parseSsidMacFilters(backRaw).firstOrNull { it.id == filter.id }
            ?: return "applied, read-back unavailable"
        val ok = back.enabled == filter.enabled && back.policy == (if (filter.policy == 1) 1 else 0)
        return if (ok) null else "read-back mismatch (enabled=${back.enabled}, policy=${back.policy})"
    }
}
