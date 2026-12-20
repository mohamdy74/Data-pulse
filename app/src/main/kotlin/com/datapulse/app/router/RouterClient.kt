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
    val power: String = "100%", val hideSsid: Boolean = false, val maxClients: Int = 32, val rate: String = "Auto",
    val endpoint: String = "", val raw: String = "", val rawAll: String = "", val rawIndex: Int = 0,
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
    // Cookie jar keyed by name: appending Set-Cookie values sent stale
    // SessionID first and the router rejected writes with errcode 900.
    private val cookies = LinkedHashMap<String, String>()
    private val cookie: String get() = synchronized(cookies) {
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" } }
    private fun clearCookies() = synchronized(cookies) { cookies.clear() }
    private fun hasCookie() = synchronized(cookies) { cookies.isNotEmpty() }
    private var scheme = cachedEndpoint.substringBefore("://", "https")
    private var loginPath = cachedEndpoint.substringAfter("://", "").substringAfter("/", "")
        .let { if (it.isBlank()) "" else "/$it" }
    private val lastStatusTl = ThreadLocal.withInitial { 0 }
    private val lastSnippetTl = ThreadLocal.withInitial { "" }
    private var lastStatus: Int get() = lastStatusTl.get(); set(v) { lastStatusTl.set(v) }
    private var lastSnippet: String get() = lastSnippetTl.get(); set(v) { lastSnippetTl.set(v) }

    private fun request(path: String, body: String? = null): String {
        val conn = (URL("$scheme://$ip$path").openConnection() as HttpURLConnection).apply {
            if (this is HttpsURLConnection) {
                sslSocketFactory = trustAllFactory()
                hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            connectTimeout = 1500; readTimeout = 1500
            instanceFollowRedirects = true
            setRequestProperty("Referer", "$scheme://$ip/html/advance.html")
            setRequestProperty("User-Agent", "Mozilla/5.0")
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            setRequestProperty("Accept", "application/json, text/javascript, */*")
            setRequestProperty("Connection", "keep-alive")
            if (cookie.isNotEmpty()) setRequestProperty("Cookie", cookie)
            if (body != null) {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        conn.headerFields["Set-Cookie"]?.forEach { sc ->
            val pair = sc.substringBefore(";")
            val name = pair.substringBefore("=").trim()
            val value = pair.substringAfter("=", "")
            if (name.isNotEmpty()) synchronized(cookies) {
                if (value.isEmpty()) cookies.remove(name) else cookies[name] = value }
        }
        val text = try { conn.inputStream.bufferedReader().readText() }
        catch (e: Exception) { conn.errorStream?.bufferedReader()?.readText() ?: throw e }
        lastStatus = conn.responseCode
        // Never surface CSRF tokens or passwords in error UI.
        lastSnippet = text.replace(WS, " ")
            .replace(Regex(""""(csrf_param|csrf_token|Password|WpaPreSharedKey)"\s*:\s*"[^"]*""""), "\"$1\":\"[redacted]\"")
            .take(120)
        // No disconnect(): keep-alive socket reuse avoids a TLS handshake per request (main lag).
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
        var counterPath: String = ""
        var counterFailAt: Long = 0
        var wifiCache: WifiSettings? = null
        var wifiCacheAt: Long = 0
        var wifiFailAt: Long = 0
        var infoCache: JSONObject? = null
        var infoAt: Long = 0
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
        if (hasCookie()) {
            val cached = runCatching { fetchData() }.getOrNull()
            if (cached != null && (cached.dslStatus != null || cached.devices.isNotEmpty()))
                return RouterResult.Ok(cached)
            clearCookies()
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
                scheme = sch; clearCookies()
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
        val fInfo = pool.submit<JSONObject?> { if (System.currentTimeMillis()-infoAt<60_000) infoCache else runCatching { JSONObject(request("/api/system/deviceinfo")) }.getOrNull().also{ if(it!=null){infoCache=it;infoAt=System.currentTimeMillis()} } }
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

    /** WAN byte counter; HG-style PascalCase endpoints first, winner cached
     *  so 3s refresh hits one path instead of probing twenty. */
    private fun fetchCounter(): Pair<Long, Long>? {
        // All candidates failed recently: don't re-probe 14 paths every 3s
        // refresh (that was the main lag). Retry at most once a minute.
        if (counterPath.isBlank() &&
            System.currentTimeMillis() - counterFailAt < 60_000) return null
        val paths = listOf(
            "/api/ntwk/WanStatistics", "/api/ntwk/Statistics",
            "/api/system/Statistics", "/api/ntwk/WlanStatistics",
            "/api/ntwk/LanStatistics", "/api/ntwk/InterfaceStatistics",
            "/api/ntwk/wan_statistics", "/api/ntwk/statistics",
            "/api/system/statistics", "/api/ntwk/wan_info",
            "/api/ntwk/WanInfo", "/api/ntwk/internet_status",
            "/api/ntwk/traffic_statistics", "/api/monitoring/traffic-statistics",
        )
        val ordered = if (counterPath.isNotBlank())
            listOf(counterPath) + paths.filter { it != counterPath } else paths
        for (path in ordered) {
            val raw = runCatching { request(path) }.getOrNull() ?: continue
            if (lastStatus !in 200..299) continue
            findCounter(raw)?.let { counterPath = path; return it }
        }
        counterFailAt = System.currentTimeMillis()
        return null
    }

    private fun findCounter(raw: String): Pair<Long, Long>? {
        val objs = objsOf(raw)
        var rx = 0L; var tx = 0L; var found = false
        for (o in objs) {
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next(); val v = o.opt(k)
                if (v is JSONObject || v is JSONArray) continue
                val n = (v as? Number)?.toLong()
                    ?: v?.toString()?.toLongOrNull() ?: continue
                if (n <= 0) continue
                val lk = k.lowercase()
                if ("rate" in lk || "speed" in lk || "packet" in lk || "error" in lk) continue
                val isCounter = "byte" in lk || "octet" in lk ||
                    lk in listOf("totaldownload","totalupload","currentdownload","currentupload",
                                 "download","upload","rx","tx","received","sent")
                if (!isCounter) continue
                if ("receiv" in lk || "download" in lk || "down" in lk || lk == "rx" || "rx" in lk) { rx += n; found = true }
                else if ("sent" in lk || "upload" in lk || "up" in lk || lk == "tx" || "tx" in lk) { tx += n; found = true }
            }
        }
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

    // Case-insensitive field lookup: firmware mixes WifiSsid/SSID/ssid styles.
    private fun pickCI(o: JSONObject, keys: List<String>): String? {
        val lower = HashMap<String, String>()
        val ks = o.keys(); while (ks.hasNext()) { val k = ks.next(); lower[k.lowercase()] = k }
        return keys.firstNotNullOfOrNull { k -> lower[k.lowercase()]?.let { o.optString(it).ifBlank { null } } }
    }
    private fun hasCI(o: JSONObject, keys: List<String>): Boolean {
        val lower = HashSet<String>(); val ks = o.keys()
        while (ks.hasNext()) lower.add(ks.next().lowercase())
        return keys.any { it.lowercase() in lower }
    }
    private val SSID_KEYS = listOf("WifiSsid","SSID","Ssid","WlanSSID","ssid","SSIDName","WifiSSID")
    private val CH_KEYS = listOf("WifiChannel","Channel","WlanChannel","channel","CurrentChannel")
    private val AUTOCH_KEYS = listOf("WifiAutoChannel","AutoChannel","ChannelAuto","WifiChannelAuto")
    private val MODE_KEYS = listOf("WifiStandard","Standard","WlanStandard","WifiMode","Mode","wifimode","RadioMode","WlanMode")
    private val POWER_KEYS = listOf("WifiTxPower","TxPower","TransmitPower","WifiPower","Power","WlanPower","txpower")
    private val HIDE_KEYS = listOf("WifiHide","HideSSID","SSIDHide","Hidden","HideSsid","WifiHideSsid","WifiHidden")
    private val BCAST_KEYS = listOf("BroadcastSSID","WifiBroadcast","SSIDBroadcast","Broadcast")
    private val RATE_KEYS = listOf("WifiRate","Rate","WlanRate","TxRate","WifiTxRate","DataRate","rate")
    private val MAX_KEYS = listOf("WifiMaxClients","MaxClients","MaxStationNum","MaxUserNum","MaxAssoc","maxclients","WifiMaxAssoc","MaxStaNum")

    /**
     * Full Wi-Fi settings. HG family real endpoint is /api/ntwk/WlanBasic
     * (array of SSIDs, WifiSsid/WpaPreSharedKey fields). The old code never
     * tried it and fell through to wizard defaults (Auto/b/g/n/not hidden),
     * so writes went to a dead endpoint and read-back never changed.
     * Now: try WlanBasic first, score every candidate object, best wins.
     */
    fun fetchWifi(): WifiSettings? {
        val now = System.currentTimeMillis()
        wifiCache?.let { if (now - wifiCacheAt < 30_000) return it }
        if (wifiCache == null && now - wifiFailAt < 60_000) return null
        val paths = listOf(
            "/api/ntwk/WlanBasic", "/api/ntwk/wlanbasic",
            "/api/ntwk/WlanAdvance", "/api/ntwk/wlan_basic_settings",
            "/api/ntwk/wlan_settings", "/api/system/wizard_wifi",
            "/api/ntwk/wifi_basic_settings", "/api/ntwk/wlan_info",
        )
        var best: WifiSettings? = null; var bestScore = -1
        for (path in paths) {
            val raw = runCatching { request(path) }.getOrNull() ?: continue
            if (lastStatus !in 200..299) continue
            val arr = runCatching { JSONArray(raw) }.getOrNull()
            val objs: List<Pair<Int, JSONObject>> = if (arr != null)
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { i to it } }
            else objsOf(raw).mapIndexed { i, o -> i to o }
            for ((idx, o) in objs) {
                val ssid = pickCI(o, SSID_KEYS) ?: continue
                var score = 0
                if (path.contains("WlanBasic", true)) score += 50
                if (hasCI(o, CH_KEYS)) score += 10
                if (hasCI(o, MODE_KEYS)) score += 10
                if (hasCI(o, POWER_KEYS)) score += 5
                if (hasCI(o, HIDE_KEYS) || hasCI(o, BCAST_KEYS)) score += 5
                if (hasCI(o, MAX_KEYS)) score += 5
                if (hasCI(o, listOf("WpaPreSharedKey","WpaPsk"))) score += 5
                val en = pickCI(o, listOf("WifiEnable","Enable","SSIDEnable","EnableSSID"))
                if (en in listOf("1","true","True")) score += 10
                if (idx == 0) score += 3
                if (score <= bestScore) continue
                val chRaw = pickCI(o, CH_KEYS) ?: "0"
                val autoCh = pickCI(o, AUTOCH_KEYS) in listOf("1","true","True")
                val hideRaw = pickCI(o, HIDE_KEYS)
                val bcastRaw = pickCI(o, BCAST_KEYS)
                val powerRaw = pickCI(o, POWER_KEYS) ?: "100"
                bestScore = score
                best = WifiSettings(
                    ssid = ssid,
                    channel = if (autoCh || chRaw == "0") "Auto" else chRaw.filter { it.isDigit() }.ifBlank { "Auto" },
                    mode = normalizeMode(pickCI(o, MODE_KEYS) ?: ""),
                    power = powerRaw.filter { it.isDigit() }.ifBlank { "100" } + "%",
                    hideSsid = when {
                        hideRaw != null -> hideRaw in listOf("1","true","True")
                        bcastRaw != null -> bcastRaw in listOf("0","false","False")
                        else -> false
                    },
                    maxClients = (pickCI(o, MAX_KEYS) ?: "32").filter { it.isDigit() }.toIntOrNull() ?: 32,
                    rate = (pickCI(o, RATE_KEYS)?.filter { it.isDigit() || it=='.' }?.takeIf { it.isNotBlank() && it != "0" } ?: "Auto"),
                    endpoint = path, raw = o.toString(), rawAll = raw, rawIndex = idx,
                )
            }
            if (bestScore >= 80) break // WlanBasic with full fields: stop probing
        }
        if (best != null) { wifiCache = best; wifiCacheAt = now }
        else wifiFailAt = now
        return best
    }
    private fun normalizeMode(m: String): String {
        val s = m.lowercase().replace("802.11", "").trim().replace(" ", "")
        return when (s) { "b/g/n","bgn","n" -> "802.11b/g/n"; "b/g","bg" -> "802.11b/g"
            "g" -> "802.11g"; "b" -> "802.11b"; else -> if (m.isBlank()) "802.11b/g/n" else m }
    }

    private fun freshCsrf(): Pair<String, String>? {
        // advance.html carries the session CSRF (same trick the web UI uses).
        for (path in listOf("/html/advance.html", "/", "/html/index.html")) {
            val page = runCatching { request(path) }.getOrNull() ?: continue
            val a = csrf(page, "csrf_param"); val b = csrf(page, "csrf_token")
            if (a != null && b != null) return a to b
        }
        return null
    }

    /**
     * Real router write; UI confirms first, read-back verifies here.
     * Preserves the router's raw object/array and every key, changes only
     * known fields (all alias spellings present), fresh CSRF per attempt,
     * tries array-then-object payloads on the real WlanBasic endpoint.
     * Returns null on verified success, else exact detail (no password).
     */
    fun applyWifi(user: String, password: String, want: WifiSettings,
                  newPassword: String): String? {
        val probe = fetch(user, password)
        if (probe is RouterResult.Fail) return "login: " + probe.detail
        val current = (probe as RouterResult.Ok).dashboard.wifi
            ?: return "wifi settings not reported by firmware"
        val data = runCatching { JSONObject(current.raw) }.getOrNull() ?: JSONObject()
        fun setAll(keys: List<String>, value: Any, fallback: String) {
            val lower = HashMap<String, String>()
            val ks = data.keys(); while (ks.hasNext()) { val k = ks.next(); lower[k.lowercase()] = k }
            val present = keys.mapNotNull { lower[it.lowercase()] }
            (present.ifEmpty { if (fallback.isBlank()) emptyList() else listOf(fallback) }).forEach { k ->
                val orig = data.opt(k)
                data.put(k, when {
                    orig is Boolean && value is String -> value in listOf("1", "true", "True")
                    orig is Number && value is String ->
                        value.filter { it.isDigit() }.toLongOrNull() ?: value
                    else -> value
                })
            }
        }
        // Diff-only write: touching unchanged fields (power/max/hide aliases
        // with guessed formats) made the router reject the whole POST (900).
        if (want.ssid != current.ssid) setAll(SSID_KEYS, want.ssid, "WifiSsid")
        if (want.channel != current.channel) {
            setAll(CH_KEYS, if (want.channel == "Auto") "0" else want.channel, "WifiChannel")
            setAll(AUTOCH_KEYS, if (want.channel == "Auto") "1" else "0", "")
        }
        if (want.mode != current.mode) {
            val rawMode = pickCI(data, MODE_KEYS) ?: ""
            setAll(MODE_KEYS, if ("802" in rawMode) want.mode else want.mode.removePrefix("802.11"), "WifiStandard")
        }
        if (want.power != current.power) setAll(POWER_KEYS, want.power.filter { it.isDigit() }, "")
        if (want.hideSsid != current.hideSsid) {
            setAll(HIDE_KEYS, if (want.hideSsid) "1" else "0", "")
            setAll(BCAST_KEYS, if (want.hideSsid) "0" else "1", "")
        }
        if (want.maxClients != current.maxClients) setAll(MAX_KEYS, want.maxClients.toString(), "")
        if (want.rate != current.rate) setAll(RATE_KEYS, if (want.rate=="Auto") "0" else want.rate, "")
        if (newPassword.isNotBlank())
            setAll(listOf("WpaPreSharedKey","WpaPsk","WPAPSK","WifiPassword","Password","Key","Psk"),
                newPassword, "WpaPreSharedKey")
        // Payload variants: WlanBasic GET returns an array, so POST the full
        // array back first; object form second.
        val payloads = mutableListOf<Any>()
        runCatching { JSONArray(current.rawAll) }.getOrNull()?.let { arr ->
            if (current.rawIndex in 0 until arr.length()) {
                arr.put(current.rawIndex, data); payloads.add(arr)
            }
        }
        payloads.add(data)
        val targets = listOf(current.endpoint, "/api/ntwk/WlanBasic")
            .filter { it.isNotBlank() }.distinct()
        var detail = "no write reply"
        var chainedCsrf: Pair<String, String>? = null
        for (target in targets) for (payload in payloads) {
            // Router rotates CSRF in every POST reply; chain that pair into
            // the next attempt instead of reusing a stale page token.
            val (param, token) = chainedCsrf ?: freshCsrf() ?: return "csrf not found"
            chainedCsrf = null
            val body = JSONObject().apply {
                put("csrf", JSONObject().put("csrf_param", param).put("csrf_token", token))
                put("data", payload)
            }.toString()
            val reply = runCatching { request(target, body) }.getOrNull() ?: continue
            val err = runCatching { JSONObject(reply).optString("errorCategory") }.getOrNull()
            val errCode = Regex(""""errcode"\s*:\s*(\d+)""").find(reply)?.groupValues?.get(1)
            csrf(reply, "csrf_param")?.let { p -> csrf(reply, "csrf_token")?.let { t -> chainedCsrf = p to t } }
            detail = "$target ${if (payload is JSONArray) "array" else "object"} HTTP $lastStatus" +
                (errCode?.let { " errcode=$it" } ?: "") + (err?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
            if (err == "ok" || lastStatus in 200..204) {
                Thread.sleep(2500); wifiCache = null; wifiFailAt = 0
                val back = fetchWifi() ?: return "applied, read-back unavailable ($detail)"
                val ok = back.ssid == want.ssid &&
                    (want.channel == "Auto" || back.channel == want.channel) &&
                    back.mode == want.mode && back.power == want.power &&
                    back.hideSsid == want.hideSsid && back.maxClients == want.maxClients && (want.rate=="Auto" || back.rate==want.rate || back.rate=="Auto")
                if (ok) return null
                detail = "read-back mismatch: ${back.ssid} ch=${back.channel} ${back.mode} ${back.power} hide=${back.hideSsid} max=${back.maxClients} via $detail"
            }
        }
        return detail
    }

}
