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
import javax.net.ssl.HttpsURLConnection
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
    val upperMac: String = mac.uppercase(),
    val stableKey: String = upperMac.ifBlank { "$ip|$name" },
) {
    fun subtitle(customName: String?): String = buildString(64) {
        if (customName != null && name.isNotBlank()) append(name)
        if (ip.isNotBlank()) { if (isNotEmpty()) append(" · "); append(ip) }
        if (mac.isNotBlank()) { if (isNotEmpty()) append(" · "); append(mac) }
        if (iface.isNotBlank()) { if (isNotEmpty()) append(" · "); append(iface) }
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
            ((wifi == null) == (other.wifi == null)) &&
            (wifi == null || other.wifi == null || wifi.sameEditableFields(other.wifi))
    }
}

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
    enum class Kind { BAD_CREDENTIALS, UNREACHABLE, UNKNOWN }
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
        val REDACT_REGEX = Regex(""""(csrf_param|csrf_token|Password|WpaPreSharedKey)"\s*:\s*"[^"]*"""")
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

        val COUNTER_PATHS = listOf(
            "/api/ntwk/WanStatistics", "/api/ntwk/Statistics",
            "/api/system/Statistics", "/api/ntwk/WlanStatistics",
            "/api/ntwk/LanStatistics", "/api/ntwk/InterfaceStatistics",
            "/api/ntwk/wan_statistics", "/api/ntwk/statistics",
            "/api/system/statistics", "/api/ntwk/wan_info",
            "/api/ntwk/WanInfo", "/api/ntwk/internet_status",
            "/api/ntwk/traffic_statistics", "/api/monitoring/traffic-statistics",
        )
        val COUNTER_KEY_EXACT = setOf(
            "totaldownload", "totalupload", "currentdownload", "currentupload",
            "download", "upload", "rx", "tx", "received", "sent"
        )
        val WIFI_PATHS = listOf(
            "/api/ntwk/WlanBasic", "/api/ntwk/wlanbasic",
            "/api/ntwk/WlanAdvance", "/api/ntwk/wlan_basic_settings",
            "/api/ntwk/wlan_settings", "/api/system/wizard_wifi",
            "/api/ntwk/wifi_basic_settings", "/api/ntwk/wlan_info",
        )
        val SSID_KEYS = listOf("WifiSsid", "SSID", "Ssid", "WlanSSID", "ssid", "SSIDName", "WifiSSID")
        val CH_KEYS = listOf("WifiChannel", "Channel", "WlanChannel", "channel", "CurrentChannel")
        val AUTOCH_KEYS = listOf("WifiAutoChannel", "AutoChannel", "ChannelAuto", "WifiChannelAuto")
        val MODE_KEYS = listOf("WifiStandard", "Standard", "WlanStandard", "WifiMode", "Mode", "wifimode", "RadioMode", "WlanMode")
        val POWER_KEYS = listOf("WifiTxPower", "TxPower", "TransmitPower", "WifiPower", "Power", "WlanPower", "txpower")
        val HIDE_KEYS = listOf("WifiHide", "HideSSID", "SSIDHide", "Hidden", "HideSsid", "WifiHideSsid", "WifiHidden")
        val BCAST_KEYS = listOf("BroadcastSSID", "WifiBroadcast", "SSIDBroadcast", "Broadcast")
        val RATE_KEYS = listOf("WifiRate", "Rate", "WlanRate", "TxRate", "WifiTxRate", "DataRate", "rate")
        val MAX_KEYS = listOf("WifiMaxClients", "MaxClients", "MaxStationNum", "MaxUserNum", "MaxAssoc", "maxclients", "WifiMaxAssoc", "MaxStaNum")
        val PSK_KEYS = listOf("WpaPreSharedKey", "WpaPsk")
        val ENABLE_KEYS = listOf("WifiEnable", "Enable", "SSIDEnable", "EnableSSID")
        val WRITE_PSK_KEYS = listOf("WpaPreSharedKey", "WpaPsk", "WPAPSK", "WifiPassword", "Password", "Key", "Psk")
        val TRUTHY = setOf("1", "true", "True")
        val FALSY = setOf("0", "false", "False")

        @Volatile var counterPath: String = ""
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

    suspend fun fetch(user: String, password: String, mode: FetchMode = FetchMode.ALL): RouterResult {
        if (hasCookie()) {
            val cached = runCatching { fetchData(mode) }.getOrNull()
            if (cached != null && (cached.dslStatus != null || cached.devices.isNotEmpty())) {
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
            if (loginJson?.optString("errorCategory") != "ok") {
                return RouterResult.Fail(
                    RouterResult.Kind.BAD_CREDENTIALS,
                    "login HTTP $lastStatus: $lastSnippet"
                )
            }
            RouterResult.Ok(fetchData(mode))
        } catch (e: Exception) {
            RouterResult.Fail(
                RouterResult.Kind.UNREACHABLE,
                e.javaClass.simpleName + ": " + (e.message ?: "")
            )
        }
    }

    @Volatile private var lastDsl: JSONObject? = null
    @Volatile private var lastDevices: List<Device> = emptyList()

    private suspend fun fetchData(mode: FetchMode = FetchMode.ALL): Dashboard = coroutineScope {
        val wantDsl = mode == FetchMode.ALL || mode == FetchMode.HOME || lastDsl == null
        val wantDev = mode == FetchMode.ALL || mode == FetchMode.DEVICES || lastDevices.isEmpty()
        val wantWifi = mode == FetchMode.ALL || wifiCache == null

        val fDsl = async(Dispatchers.IO) {
            if (!wantDsl) lastDsl
            else runCatching { JSONObject(request("/api/ntwk/dslinfo")) }.getOrNull()?.also { lastDsl = it } ?: lastDsl
        }
        val fInfo = async(Dispatchers.IO) {
            val cached = infoCache
            if (cached != null && System.currentTimeMillis() - infoAt < 60_000L) cached
            else runCatching { JSONObject(request("/api/system/deviceinfo")) }.getOrNull().also {
                if (it != null) { infoCache = it; infoAt = System.currentTimeMillis() }
            }
        }
        val fDev = async(Dispatchers.IO) {
            if (!wantDev) lastDevices
            else {
                val parsed = parseDevices(runCatching { request("/api/system/HostInfo") }.getOrNull())
                if (parsed.isNotEmpty()) {
                    lastDevices = parsed
                    parsed
                } else {
                    lastDevices
                }
            }
        }
        val fWifi = async(Dispatchers.IO) {
            if (!wantWifi) wifiCache else fetchWifi()
        }
        val fCounter = async(Dispatchers.IO) {
            if (mode == FetchMode.DEVICES) null else fetchCounter()
        }

        val dsl = fDsl.await()
        val info = fInfo.await()
        val devices = fDev.await()
        val wifi = fWifi.await()
        val counter = fCounter.await()
        val counterFallback = counter ?: (dsl?.let { findCounter(it) } ?: info?.let { findCounter(it) })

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
            snrDown = str(dsl, "DownstreamNoiseMargin", "DownNoiseMargin"),
            snrUp = str(dsl, "UpstreamNoiseMargin", "UpNoiseMargin"),
            devices = devices,
            ssid = wifi?.ssid?.ifBlank { null },
            channel = wifi?.channel,
            wifiMode = wifi?.mode,
            wifi = wifi,
            uptimeSec = info?.optLong("UpTime", -1)?.takeIf { it >= 0 },
            model = info?.optString("DeviceName")?.ifBlank { null },
            wanCounterBytes = counterFallback?.let { it.first + it.second },
            wanRxBytes = counterFallback?.first,
            wanTxBytes = counterFallback?.second,
            attenDown = str(dsl, "DownstreamAttenuation", "DownAttenuation", "LineAttenDown"),
            attenUp = str(dsl, "UpstreamAttenuation", "UpAttenuation", "LineAttenUp"),
            crcDown = num(dsl, "DownCRC", "CRCErrors", "DownstreamCRCErrors", "ATUCCRC"),
            crcUp = num(dsl, "UpCRC", "UpstreamCRCErrors", "ATURCRC"),
            fecDown = num(dsl, "DownFEC", "FECErrors", "DownstreamFECErrors"),
            fecUp = num(dsl, "UpFEC", "UpstreamFECErrors"),
            lineType = str(dsl, "ModulationType", "LineType", "DSLMode", "StandardUsed"),
        )
    }

    private fun parseDevices(raw: String?): List<Device> = RouterParsers.parseDevices(raw)

    /** WAN byte counter; winner cached so 3s refresh hits one path instead of probing 14. */
    private fun fetchCounter(): Pair<Long, Long>? {
        val currentPath = counterPath
        if (currentPath.isBlank() && System.currentTimeMillis() - counterFailAt < 60_000L) return null
        val ordered = if (currentPath.isNotBlank()) {
            listOf(currentPath) + COUNTER_PATHS.filter { it != currentPath }
        } else COUNTER_PATHS
        for (path in ordered) {
            val raw = runCatching { request(path) }.getOrNull() ?: continue
            if (lastStatus !in 200..299) continue
            findCounter(raw)?.let { counterPath = path; return it }
        }
        counterFailAt = System.currentTimeMillis()
        return null
    }

    private fun findCounter(raw: String): Pair<Long, Long>? = extractCounter(objsOf(raw))

    private fun findCounter(root: JSONObject): Pair<Long, Long>? {
        val out = mutableListOf<JSONObject>()
        collectObjects(root, out)
        return extractCounter(out)
    }

    private fun extractCounter(objs: List<JSONObject>): Pair<Long, Long>? {
        var rx = 0L
        var tx = 0L
        var found = false
        for (o in objs) {
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = o.opt(k)
                if (v is JSONObject || v is JSONArray) continue
                val n = (v as? Number)?.toLong() ?: v?.toString()?.toLongOrNull() ?: continue
                if (n <= 0L) continue
                val lk = k.lowercase()
                if ("rate" in lk || "speed" in lk || "packet" in lk || "error" in lk) continue
                val isCounter = "byte" in lk || "octet" in lk || lk in COUNTER_KEY_EXACT
                if (!isCounter) continue
                if ("receiv" in lk || "download" in lk || "down" in lk || "rx" in lk) {
                    rx += n; found = true
                } else if ("sent" in lk || "upload" in lk || "up" in lk || "tx" in lk) {
                    tx += n; found = true
                }
            }
        }
        return if (found && rx + tx > 0L) rx to tx else null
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

    fun fetchWifi(): WifiSettings? {
        val now = System.currentTimeMillis()
        wifiCache?.let { if (now - wifiCacheAt < 30_000L) return it }
        if (wifiCache == null && now - wifiFailAt < 60_000L) return null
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
        if (best != null) { wifiCache = best; wifiCacheAt = now }
        else wifiFailAt = now
        return best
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
        val probe = fetch(user, password)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val current = (probe as RouterResult.Ok).dashboard.wifi
            ?: return "wifi settings not reported by firmware"
        val data = runCatching { JSONObject(current.raw) }.getOrNull() ?: JSONObject()
        val dataLower = lowerMap(data)
        val touchedKeys = linkedSetOf<String>()
        fun setAll(keys: List<String>, value: Any, fallback: String) {
            val present = keys.mapNotNull { dataLower[it.lowercase()] }
            (present.ifEmpty { if (fallback.isBlank()) emptyList() else listOf(fallback) }).forEach { k ->
                val orig = data.opt(k)
                val typedValue: Any = when {
                    orig is Boolean && value is String -> value in TRUTHY
                    orig is Number && value is String -> value.filter { it.isDigit() }.toLongOrNull() ?: value
                    else -> value
                }
                data.put(k, typedValue)
                touchedKeys.add(k)
            }
        }
        if (want.ssid != current.ssid) setAll(SSID_KEYS, want.ssid, "WifiSsid")
        if (want.channel != current.channel) {
            setAll(CH_KEYS, if (want.channel == "Auto") "0" else want.channel, "WifiChannel")
            setAll(AUTOCH_KEYS, if (want.channel == "Auto") "1" else "0", "")
        }
        if (want.mode != current.mode) {
            val rawMode = pickFrom(data, dataLower, MODE_KEYS) ?: ""
            setAll(MODE_KEYS, if ("802" in rawMode) want.mode else want.mode.removePrefix("802.11"), "WifiStandard")
        }
        if (want.power != current.power) setAll(POWER_KEYS, want.power.filter { it.isDigit() }, "")
        if (want.hideSsid != current.hideSsid) {
            setAll(HIDE_KEYS, if (want.hideSsid) "1" else "0", "")
            setAll(BCAST_KEYS, if (want.hideSsid) "0" else "1", "")
        }
        if (want.maxClients != current.maxClients) setAll(MAX_KEYS, want.maxClients.toString(), "")
        if (want.rate != current.rate) setAll(RATE_KEYS, if (want.rate == "Auto") "0" else want.rate, "")
        if (newPassword.isNotBlank()) setAll(WRITE_PSK_KEYS, newPassword, "WpaPreSharedKey")

        // Strip common read-only / masked keys that trigger errcode=9003 on Huawei/WE firmware.
        val readOnlyKeys = setOf(
            "status", "bssid", "macaddress", "basicrate", "operationalrate",
            "totalassociations", "possiblechannels", "regulatorydomain", "uptime",
            "bytesreceived", "bytessent", "packetsreceived", "packetssent",
            "errorreceived", "errorsent", "discardreceived", "discardsent"
        )
        fun cleanObj(src: JSONObject): JSONObject {
            val out = JSONObject()
            val ks = src.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                val lk = k.lowercase()
                if (lk in readOnlyKeys) continue
                val v = src.opt(k)
                if (v is String && newPassword.isBlank() && ("psk" in lk || "passphrase" in lk || "key" in lk) && ("***" in v || v.isBlank())) {
                    continue
                }
                out.put(k, v)
            }
            return out
        }

        val cleanData = cleanObj(data)
        val payloads = mutableListOf<Any>()

        // 1. Minimal delta payload (ID + only changed keys) — avoids errcode=9003 on strict Huawei/WE firmware.
        if (touchedKeys.isNotEmpty()) {
            val delta = JSONObject()
            val idKey = dataLower["id"] ?: dataLower["domain"]
            if (idKey != null && data.has(idKey)) {
                delta.put(idKey, data.opt(idKey))
            }
            touchedKeys.forEach { k ->
                if (data.has(k)) delta.put(k, data.opt(k))
            }
            payloads.add(delta)
            payloads.add(JSONArray().put(delta))
        }

        // 2. Cleaned full object (array then object)
        runCatching { JSONArray(current.rawAll) }.getOrNull()?.let { arr ->
            if (current.rawIndex in 0 until arr.length()) {
                arr.put(current.rawIndex, cleanData)
                payloads.add(arr)
            }
        }
        payloads.add(cleanData)

        // 3. Fallback: raw edited object
        payloads.add(data)

        // Fallback: if mode changed and firmware rejects '802.11b/g/n', also try short 'b/g/n' and '11bgn'.
        if (want.mode != current.mode) {
            val shortMode = want.mode.removePrefix("802.11")
            val altData = JSONObject(cleanData.toString())
            MODE_KEYS.forEach { k -> if (altData.has(k)) altData.put(k, shortMode) }
            payloads.add(altData)
            val compactMode = "11" + shortMode.replace("/", "")
            val altData2 = JSONObject(cleanData.toString())
            MODE_KEYS.forEach { k -> if (altData2.has(k)) altData2.put(k, compactMode) }
            payloads.add(altData2)
        }

        val targets = listOf(current.endpoint, "/api/ntwk/WlanBasic").filter { it.isNotBlank() }.distinct()
        var detail = "no write reply"
        var bestErr: String? = null
        var chainedCsrf: Pair<String, String>? = null
        for (target in targets) {
            for (payload in payloads) {
                val (param, token) = chainedCsrf ?: freshCsrf() ?: return bestErr ?: "csrf not found"
                chainedCsrf = null
                val body = JSONObject().apply {
                    put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                    put("data", payload)
                }.toString()
                val reply = runCatching { request(target, body) }.getOrNull() ?: continue
                val status = lastStatus
                val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
                val errCode = RouterParsers.extractErrCode(reply)
                csrf(reply, "csrf_param")?.let { p -> csrf(reply, "csrf_token")?.let { t -> chainedCsrf = p to t } }
                val stepDetail = "$target ${if (payload is JSONArray) "array" else "object"} HTTP $status" +
                    (errCode?.let { " errcode=$it" } ?: "") + (err?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
                // Do not let a 404 from a fallback endpoint overwrite a real HTTP 200 errcode reply.
                if (status != 404 || bestErr == null) detail = stepDetail
                // Fail fast on HTTP 200 with errcode=9003 (or any non-zero errcode) instead of sleeping 2.5s!
                if (RouterParsers.isRouterError(err, errCode)) {
                    if (errCode == "9003") {
                        val keysStr = if (payload is JSONObject) touchedKeys.joinToString(",") else "array"
                        val msg = "errcode=9003 keys=[$keysStr] via $target (${reply.replace("\n", " ").take(90)})"
                        if (bestErr == null) bestErr = msg
                        detail = msg
                    } else if (bestErr == null && status != 404) {
                        bestErr = stepDetail
                    }
                    continue
                }
                if (status == 404) break
                if (err == "ok" || status in 200..204) {
                    delay(2500)
                    wifiCache = null
                    wifiFailAt = 0
                    val back = fetchWifi() ?: return "applied, read-back unavailable ($detail)"
                    val ok = back.ssid == want.ssid &&
                        (want.channel == "Auto" || back.channel == want.channel) &&
                        back.mode == want.mode && back.power == want.power &&
                        back.hideSsid == want.hideSsid && back.maxClients == want.maxClients &&
                        (want.rate == "Auto" || back.rate == want.rate || back.rate == "Auto")
                    if (ok) return null
                    detail = "read-back mismatch: ${back.ssid} ch=${back.channel} ${back.mode} ${back.power} hide=${back.hideSsid} max=${back.maxClients} via $detail"
                }
            }
        }
        return bestErr ?: detail
    }

    suspend fun rebootRouter(user: String, password: String): String? {
        val probe = fetch(user, password)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val (param, token) = freshCsrf() ?: return "csrf not found"
        val body = JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            put("data", JSONObject())
        }.toString()
        val paths = listOf("/api/system/reboot", "/api/service/reboot.cgi", "/api/system/device_reboot")
        var lastDetail = "no reply"
        for (p in paths) {
            val reply = runCatching { request(p, body) }.getOrNull() ?: continue
            val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
            lastDetail = "$p HTTP $lastStatus" + (err?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
            if (err == "ok" || lastStatus in 200..204) return null
        }
        return lastDetail
    }

    suspend fun setDeviceBlocked(user: String, password: String, mac: String, block: Boolean): String? {
        val cleanMac = mac.trim().uppercase()
        if (cleanMac.isBlank()) return "invalid MAC"
        val probe = fetch(user, password, FetchMode.DEVICES)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val (param, token) = freshCsrf() ?: return "csrf not found"
        val payload = JSONObject()
            .put("MACAddress", cleanMac)
            .put("Enable", if (block) 1 else 0)
            .put("Mode", if (block) 1 else 0)
        val body = JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            put("data", payload)
        }.toString()
        val paths = listOf("/api/ntwk/WlanMacFilter", "/api/ntwk/macfilter", "/api/security/macfilter")
        var lastDetail = "not supported by firmware"
        for (p in paths) {
            val reply = runCatching { request(p, body) }.getOrNull() ?: continue
            val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
            val errCode = RouterParsers.extractErrCode(reply)
            val failed = RouterParsers.isRouterError(err, errCode)
            if (!failed && (err == "ok" || lastStatus in 200..204)) return null
            lastDetail = "$p HTTP $lastStatus" + (errCode?.let { " errcode=$it" } ?: "")
        }
        return lastDetail
    }

    suspend fun setDns(user: String, password: String, primary: String, secondary: String): String? {
        val probe = fetch(user, password, FetchMode.HOME)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val (param, token) = freshCsrf() ?: return "csrf not found"
        val dnsStr = listOf(primary.trim(), secondary.trim()).filter { it.isNotBlank() }.joinToString(",")
        val payload = JSONObject()
            .put("DNSServers", dnsStr)
            .put("PrimaryDNS", primary.trim())
            .put("SecondaryDNS", secondary.trim())
        val body = JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            put("data", payload)
        }.toString()
        val paths = listOf("/api/ntwk/lan", "/api/ntwk/dhcp", "/api/ntwk/DhcpServer")
        var lastDetail = "not supported by firmware"
        for (p in paths) {
            val reply = runCatching { request(p, body) }.getOrNull() ?: continue
            val status = lastStatus
            val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
            val errCode = RouterParsers.extractErrCode(reply)
            if (status == 404) continue
            if (!RouterParsers.isRouterError(err, errCode) && (err == "ok" || status in 200..204)) return null
            lastDetail = "$p HTTP $status" + (errCode?.let { " errcode=$it" } ?: "")
        }
        return lastDetail
    }
}
