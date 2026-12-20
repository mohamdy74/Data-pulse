package com.datapulse.app.router

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class Device(val name: String, val ip: String, val mac: String, val active: Boolean, val iface: String)
data class Dashboard(
    val dslStatus: String?, val downMbps: Double?, val upMbps: Double?,
    val downMaxMbps: Double?, val upMaxMbps: Double?, val snrDown: String?, val snrUp: String?,
    val devices: List<Device>, val ssid: String?, val channel: String?, val wifiMode: String?,
    val uptimeSec: Long?, val model: String?, val wifi: WifiSettings? = null, val wanCounterBytes: Long? = null, val wanRxBytes: Long? = null, val wanTxBytes: Long? = null,
)
data class WifiSettings(
    val ssid: String = "", val channel: String = "Auto", val mode: String = "802.11b/g/n",
    val power: String = "100%", val hideSsid: Boolean = false, val maxClients: Int = 32,
    val endpoint: String = "", val raw: String = "",
)
sealed class RouterResult {
    data class Ok(val dashboard: Dashboard) : RouterResult()
    data class Fail(val kind: Kind, val detail: String = "") : RouterResult()
    enum class Kind { BAD_CREDENTIALS, UNREACHABLE, UNKNOWN }
}

/**
 * Read-only HG630 V2 (HG family) client, clean-room from the router's own web UI.
 * Endpoints: GET /html/index.html (csrf meta + cookie), POST /api/system/user_login,
 * GET /api/ntwk/dslinfo, /api/system/HostInfo, /api/system/deviceinfo,
 * Wi-Fi candidates below (firmware varies; first parseable wins).
 * JSON may be wrapped in while(1);/* ... */ — stripped before parsing.
 */
class RouterClient(private val ip: String, cachedEndpoint: String = "",
                   private val onEndpoint: (String) -> Unit = {}) {
    private var cookie: String = ""
    private var scheme = cachedEndpoint.substringBefore("://", "https")
    private var loginPath = cachedEndpoint.substringAfter("://", "").substringAfter("/", "")
        .let { if (it.isBlank()) "" else "/$it" }
    private var lastStatus = 0
    private var lastSnippet = ""

    private fun request(path: String, body: String? = null): String {
        val conn = (URL("$scheme://$ip$path").openConnection() as HttpURLConnection).apply {
            if (this is HttpsURLConnection) {
                sslSocketFactory = trustAllFactory()
                hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            connectTimeout = 2500; readTimeout = 2500
            instanceFollowRedirects = true
            setRequestProperty("Referer", "$scheme://$ip/")
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (cookie.isNotEmpty()) setRequestProperty("Cookie", cookie)
            if (body != null) {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        conn.headerFields["Set-Cookie"]?.forEach { sc ->
            val pair = sc.substringBefore(";")
            if (pair.contains("=")) cookie = if (cookie.isEmpty()) pair else "$cookie; $pair"
        }
        val text = try { conn.inputStream.bufferedReader().readText() }
        catch (e: Exception) { conn.errorStream?.bufferedReader()?.readText() ?: throw e }
        lastStatus = conn.responseCode
        lastSnippet = text.replace(WS, " ").take(120)
        conn.disconnect()
        return text.trim().removePrefix("while(1);").removePrefix("while (1)\n    ;")
            .trim().removePrefix("/*").removeSuffix("*/").trim()
    }

    private fun trustAllFactory(): SSLSocketFactory = cachedFactory
    private companion object {
        // Built once: SecureRandom/SSLContext init per request froze the UI feel.
        val WS = Regex("\\s+")
        val CSRF_PARAM = listOf(
            Regex("""name=["']csrf_param["'][^>]*content=["']([^"']+)["']"""),
            Regex("""content=["']([^"']+)["'][^>]*name=["']csrf_param["']"""),
            Regex(""""csrf_param"\s*:\s*"([^"]+)""""))
        val CSRF_TOKEN = listOf(
            Regex("""name=["']csrf_token["'][^>]*content=["']([^"']+)["']"""),
            Regex("""content=["']([^"']+)["'][^>]*name=["']csrf_token["']"""),
            Regex(""""csrf_token"\s*:\s*"([^"]+)""""))
        // One shared pool: creating threads every 3s refresh caused jank.
        val pool: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newFixedThreadPool(5)
        val cachedFactory: SSLSocketFactory by lazy {
            val tm = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
                override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
                override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
            })
            SSLContext.getInstance("TLS")
                .apply { init(null, tm, java.security.SecureRandom()) }.socketFactory
        }
    }

    private fun csrf(page: String, name: String): String? =
        (if (name == "csrf_param") CSRF_PARAM else CSRF_TOKEN)
            .firstNotNullOfOrNull { it.find(page)?.groupValues?.get(1) }

    private fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun fetch(user: String, password: String): RouterResult {
        // Reuse session for 3s auto-refresh; full login only when it expires.
        if (cookie.isNotEmpty()) {
            val cached = runCatching { fetchData() }.getOrNull()
            if (cached != null && (cached.dslStatus != null || cached.devices.isNotEmpty()))
                return RouterResult.Ok(cached)
            cookie = ""
        }
        return try {
            var param: String? = null; var token: String? = null; var detail = "no reply"
            val attempts = buildList {
                if (loginPath.isNotBlank()) add(scheme to loginPath)
                for (sch in listOf("https", "http"))
                    for (path in listOf("/", "/html/index.html", "/index.html"))
                        if ((sch to path) !in this) add(sch to path)
            }
            for ((sch, path) in attempts) {
                scheme = sch; cookie = ""
                val page = runCatching { request(path) }.getOrNull() ?: continue
                detail = "$sch$path HTTP $lastStatus: $lastSnippet"
                param = csrf(page, "csrf_param"); token = csrf(page, "csrf_token")
                if (param != null && token != null) {
                    loginPath = path; onEndpoint("$sch://$ip$path"); break
                }
            }
            if (param == null || token == null)
                return RouterResult.Fail(RouterResult.Kind.UNKNOWN, detail)
            val pwdB64 = Base64.encodeToString(sha256Hex(password).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val hash = sha256Hex(user + pwdB64 + param + token)
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", JSONObject().put("UserName", user).put("Password", hash))
            }.toString()
            val login = request("/api/system/user_login", body)
            val loginJson = runCatching { JSONObject(login) }.getOrNull()
            if (loginJson?.optString("errorCategory") != "ok")
                return RouterResult.Fail(RouterResult.Kind.BAD_CREDENTIALS,
                    "login HTTP $lastStatus: $lastSnippet")

            RouterResult.Ok(fetchData())
        } catch (e: Exception) {
            RouterResult.Fail(RouterResult.Kind.UNREACHABLE,
                e.javaClass.simpleName + ": " + (e.message ?: ""))
        }
    }


    private fun fetchData(): Dashboard {
        // Parallel reads: sequential round-trips made login feel hung.
        val fDsl = pool.submit<JSONObject?> { runCatching { JSONObject(request("/api/ntwk/dslinfo")) }.getOrNull() }
        val fInfo = pool.submit<JSONObject?> { runCatching { JSONObject(request("/api/system/deviceinfo")) }.getOrNull() }
        val fDev = pool.submit<List<Device>> { parseDevices(runCatching { request("/api/system/HostInfo") }.getOrNull()) }
        val fWifi = pool.submit<WifiSettings?> { fetchWifi() }
        val fCounter = pool.submit<Pair<Long, Long>?> { fetchCounter() }
        val dsl = fDsl.get(); val info = fInfo.get()
        val counterFallback = listOfNotNull(dsl, info).firstNotNullOfOrNull { findCounter(it.toString()) }
        val devices = fDev.get(); val wifi = fWifi.get(); val counter = fCounter.get()
        fun rate(o: JSONObject?, k: String) = o?.optDouble(k, Double.NaN)
            ?.takeIf { !it.isNaN() && it > 0 }?.div(1024.0)
        return Dashboard(
            dslStatus = dsl?.optString("Status")?.ifBlank { null },
            downMbps = rate(dsl, "DownCurrRate"), upMbps = rate(dsl, "UpCurrRate"),
            downMaxMbps = rate(dsl, "DownstreamMaxBitRate"), upMaxMbps = rate(dsl, "UpstreamMaxBitRate"),
            snrDown = dsl?.optString("DownstreamNoiseMargin")?.ifBlank { null }
                ?: dsl?.optString("DownNoiseMargin")?.ifBlank { null },
            snrUp = dsl?.optString("UpstreamNoiseMargin")?.ifBlank { null }
                ?: dsl?.optString("UpNoiseMargin")?.ifBlank { null },
            devices = devices,
            ssid = wifi?.ssid?.ifBlank { null }, channel = wifi?.channel,
            wifiMode = wifi?.mode, wifi = wifi,
            uptimeSec = info?.optLong("UpTime", -1)?.takeIf { it >= 0 },
            model = info?.optString("DeviceName")?.ifBlank { null },
            wanCounterBytes = (counter ?: counterFallback)?.let { it.first + it.second },
            wanRxBytes = (counter ?: counterFallback)?.first,
            wanTxBytes = (counter ?: counterFallback)?.second,
        )
    }

    private fun parseDevices(raw: String?): List<Device> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Device(
                name = o.optString("ActualName").ifBlank { o.optString("HostName") }.ifBlank { "—" },
                ip = o.optString("IPAddress"), mac = o.optString("MACAddress"),
                active = o.optBoolean("Active"), iface = o.optString("Layer2Interface"),
            )
        }.sortedByDescending { it.active }
    }

    /** WAN byte counter from statistics candidates; first parseable wins. */
    private fun fetchCounter(): Pair<Long, Long>? {
        val paths = listOf(
            "/api/ntwk/wan_statistics", "/api/ntwk/statistics", "/api/system/statistics",
            "/api/ntwk/WanStatistics", "/api/ntwk/wan_info", "/api/ntwk/wan",
            "/api/ntwk/statistics_info", "/api/system/statistics_info",
            "/api/ntwk/interface_statistics", "/api/ntwk/lan_statistics",
            "/api/ntwk/wlan_statistics", "/api/ntwk/dsl_statistics",
            "/api/ntwk/waninfo", "/api/ntwk/WanInfo", "/api/ntwk/internet_status",
            "/api/system/internet_status", "/api/ntwk/pppoe_info",
            "/api/ntwk/wan_status", "/api/system/wan_status",
            "/api/ntwk/traffic_statistics", "/api/system/traffic_statistics",
        )
        for (p in paths) {
            val raw = runCatching { request(p) }.getOrNull() ?: continue
            findCounter(raw)?.let { return it }
        }
        return null
    }

    private fun findCounter(raw: String): Pair<Long, Long>? {
        val objs = mutableListOf<JSONObject>()
        runCatching { JSONObject(raw) }.getOrNull()?.let { objs.add(it) }
        runCatching { JSONArray(raw) }.getOrNull()?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { objs.add(it) }
        }
        var rx = 0L; var tx = 0L; var found = false
        fun scan(o: JSONObject) {
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next(); val v = o.opt(k)
                if (v is JSONObject) scan(v)
                else if (v is JSONArray) for (i in 0 until v.length())
                    v.optJSONObject(i)?.let { scan(it) }
                else {
                    val n = (v as? Number)?.toLong()
                        ?: v?.toString()?.toLongOrNull() ?: continue
                    val lk = k.lowercase()
                    val isBytes = "byte" in lk || "octet" in lk
                    if (isBytes && ("receiv" in lk || "down" in lk || "rx" in lk || "in" == lk.takeLast(2))) { rx += n; found = true }
                    if (isBytes && ("sent" in lk || "up" in lk || "tx" in lk)) { tx += n; found = true }
                }
            }
        }
        objs.forEach { scan(it) }
        return if (found && rx + tx > 0) rx to tx else null
    }


    private fun objsOf(raw: String): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        fun add(o: JSONObject) {
            out.add(o); val ks = o.keys()
            while (ks.hasNext()) { val v = o.opt(ks.next())
                if (v is JSONObject) add(v)
                else if (v is JSONArray) for (i in 0 until v.length())
                    v.optJSONObject(i)?.let { add(it) } }
        }
        runCatching { JSONObject(raw) }.getOrNull()?.let { add(it) }
        runCatching { JSONArray(raw) }.getOrNull()?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it) } }
        return out
    }
    private fun pick(o: JSONObject, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { o.optString(it).ifBlank { null } }

    /** Full Wi-Fi settings; tries known HG-family endpoints, nested scan. */
    fun fetchWifi(): WifiSettings? {
        val paths = listOf(
            "/api/ntwk/wlan_basic_settings", "/api/ntwk/wlan_settings",
            "/api/ntwk/WlanBasicSettings", "/api/system/wizard_wifi",
            "/api/ntwk/wifi_basic_settings", "/api/ntwk/wlan_info",
            "/api/ntwk/wireless_settings", "/api/system/wlan_settings",
        )
        for (p in paths) {
            val raw = runCatching { request(p) }.getOrNull() ?: continue
            for (o in objsOf(raw)) {
                val ssid = pick(o, listOf("SSID","Ssid","WifiSsid","WlanSSID","ssid","SSIDName")) ?: continue
                val chRaw = pick(o, listOf("Channel","WlanChannel","channel","CurrentChannel")) ?: "Auto"
                val modeRaw = pick(o, listOf("Standard","WlanStandard","Mode","WifiMode","wifimode","RadioMode")) ?: ""
                val powerRaw = pick(o, listOf("TxPower","TransmitPower","Power","WlanPower","txpower")) ?: "100"
                val hideRaw = pick(o, listOf("HideSSID","SSIDHide","Hidden","HideSsid","BroadcastSSID")) ?: "0"
                val maxRaw = pick(o, listOf("MaxClients","MaxStationNum","MaxUserNum","MaxAssoc","maxclients")) ?: "32"
                return WifiSettings(
                    ssid = ssid,
                    channel = if (chRaw == "0") "Auto" else chRaw,
                    mode = normalizeMode(modeRaw),
                    power = powerRaw.filter { it.isDigit() }.ifBlank { "100" } + "%",
                    hideSsid = hideRaw in listOf("1","true","True"),
                    maxClients = maxRaw.filter { it.isDigit() }.toIntOrNull() ?: 32,
                    endpoint = p, raw = o.toString(),
                )
            }
        }
        return null
    }
    private fun normalizeMode(m: String): String {
        val s = m.lowercase().replace("802.11", "").trim()
        return when (s) { "b/g/n","bgn" -> "802.11b/g/n"; "b/g","bg" -> "802.11b/g"
            "g" -> "802.11g"; "b" -> "802.11b"; else -> if (m.isBlank()) "802.11b/g/n" else m }
    }

    /**
     * Real router write with confirm handled by UI; read-back verification here.
     * Preserves the router's own raw object/keys, changes only known fields.
     * Returns null on verified success, else a detail string (no password).
     */
    fun applyWifi(user: String, password: String, want: WifiSettings,
                  newPassword: String): String? {
        // Ensure a live session.
        val probe = fetch(user, password)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val current = (probe as RouterResult.Ok).dashboard.wifi
            ?: return "wifi settings not reported by firmware"
        // Fresh CSRF from an authenticated page.
        var param: String? = null; var token: String? = null
        for (path in listOf("/html/advance.html", "/", "/html/index.html")) {
            val page = runCatching { request(path) }.getOrNull() ?: continue
            param = csrf(page, "csrf_param"); token = csrf(page, "csrf_token")
            if (param != null && token != null) break
        }
        if (param == null || token == null) return "csrf not found"
        val data = runCatching { JSONObject(current.raw) }.getOrNull() ?: JSONObject()
        fun setAny(keys: List<String>, value: Any, fallback: String) {
            val k = keys.firstOrNull { data.has(it) } ?: fallback
            // Keep original JSON type where numeric.
            val orig = data.opt(k)
            data.put(k, if (orig is Number && value is String)
                value.filter { it.isDigit() }.toLongOrNull() ?: value else value)
        }
        setAny(listOf("SSID","Ssid","WifiSsid","WlanSSID","ssid"), want.ssid, "SSID")
        setAny(listOf("Channel","WlanChannel","channel"),
            if (want.channel == "Auto") "0" else want.channel, "Channel")
        val rawMode = pick(data, listOf("Standard","Mode","WifiMode")) ?: ""
        setAny(listOf("Standard","WlanStandard","Mode","WifiMode","RadioMode"),
            if ("802" in rawMode) want.mode else want.mode.removePrefix("802.11"), "Standard")
        setAny(listOf("TxPower","TransmitPower","Power","WlanPower"),
            want.power.filter { it.isDigit() }, "TxPower")
        setAny(listOf("HideSSID","SSIDHide","Hidden","HideSsid"),
            if (want.hideSsid) "1" else "0", "HideSSID")
        setAny(listOf("MaxClients","MaxStationNum","MaxUserNum","MaxAssoc"),
            want.maxClients.toString(), "MaxClients")
        if (newPassword.isNotBlank())
            setAny(listOf("WpaPsk","WPAPSK","WifiPassword","Password","Key","Psk"),
                newPassword, "WpaPsk")
        val body = JSONObject().apply {
            put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
            put("data", data)
        }.toString()
        val targets = listOf(current.endpoint,
            "/api/ntwk/wlan_basic_settings", "/api/ntwk/wlan_settings",
            "/api/ntwk/set_wlan_basic_settings").filter { it.isNotBlank() }.distinct()
        var detail = "no write reply"
        for (target in targets) {
            val reply = runCatching { request(target, body) }.getOrNull() ?: continue
            detail = "$target HTTP $lastStatus: $lastSnippet"
            val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
            if (err == "ok" || lastStatus in 200..204) {
                Thread.sleep(1500)
                val back = fetchWifi() ?: return "applied, read-back unavailable"
                val ok = back.ssid == want.ssid &&
                    (want.channel == "Auto" || back.channel == want.channel) &&
                    back.mode == want.mode && back.power == want.power &&
                    back.hideSsid == want.hideSsid && back.maxClients == want.maxClients
                return if (ok) null else
                    "read-back mismatch: ${back.ssid} ch=${back.channel} ${back.mode} ${back.power} hide=${back.hideSsid} max=${back.maxClients}"
            }
        }
        return detail
    }
}
