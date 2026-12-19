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
    val uptimeSec: Long?, val model: String?, val wanCounterBytes: Long? = null, val wanRxBytes: Long? = null, val wanTxBytes: Long? = null,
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
class RouterClient(private val ip: String) {
    private var cookie: String = ""
    private var scheme = "https"
    private var lastStatus = 0
    private var lastSnippet = ""

    private fun request(path: String, body: String? = null): String {
        val conn = (URL("$scheme://$ip$path").openConnection() as HttpURLConnection).apply {
            if (this is HttpsURLConnection) {
                sslSocketFactory = trustAllFactory()
                hostnameVerifier = HostnameVerifier { _, _ -> true }
            }
            connectTimeout = 4000; readTimeout = 4000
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
        lastSnippet = text.replace(Regex("\\s+"), " ").take(120)
        conn.disconnect()
        return text.trim().removePrefix("while(1);").removePrefix("while (1)\n    ;")
            .trim().removePrefix("/*").removeSuffix("*/").trim()
    }

    private fun trustAllFactory(): SSLSocketFactory = cachedFactory
    private companion object {
        // Built once: SecureRandom/SSLContext init per request froze the UI feel.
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
        Regex("""name=["']$name["'][^>]*content=["']([^"']+)["']""").find(page)?.groupValues?.get(1)
            ?: Regex("""content=["']([^"']+)["'][^>]*name=["']$name["']""").find(page)?.groupValues?.get(1)
            ?: Regex(""""$name"\s*:\s*"([^"]+)"""").find(page)?.groupValues?.get(1)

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
            outer@ for (sch in listOf("https", "http")) {
                scheme = sch; cookie = ""
                for (path in listOf("/", "/html/index.html", "/index.html")) {
                    val page = runCatching { request(path) }.getOrNull() ?: continue
                    detail = "$sch$path HTTP $lastStatus: $lastSnippet"
                    param = csrf(page, "csrf_param"); token = csrf(page, "csrf_token")
                    if (param != null && token != null) break@outer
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
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val fDsl = pool.submit<JSONObject?> { runCatching { JSONObject(request("/api/ntwk/dslinfo")) }.getOrNull() }
        val fInfo = pool.submit<JSONObject?> { runCatching { JSONObject(request("/api/system/deviceinfo")) }.getOrNull() }
        val fDev = pool.submit<List<Device>> { parseDevices(runCatching { request("/api/system/HostInfo") }.getOrNull()) }
        val fWifi = pool.submit<Triple<String?, String?, String?>?> { fetchWifi() }
        val fCounter = pool.submit<Pair<Long, Long>?> { fetchCounter() }
        val dsl = fDsl.get(); val info = fInfo.get()
        val devices = fDev.get(); val wifi = fWifi.get(); val counter = fCounter.get()
        pool.shutdown()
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
            ssid = wifi?.first, channel = wifi?.second, wifiMode = wifi?.third,
            uptimeSec = info?.optLong("UpTime", -1)?.takeIf { it >= 0 },
            model = info?.optString("DeviceName")?.ifBlank { null },
            wanCounterBytes = counter?.let { it.first + it.second },
            wanRxBytes = counter?.first, wanTxBytes = counter?.second,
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
                    if ("byte" in lk && ("receiv" in lk || "down" in lk || lk.contains("rx"))) { rx += n; found = true }
                    if ("byte" in lk && ("sent" in lk || "up" in lk || lk.contains("tx"))) { tx += n; found = true }
                }
            }
        }
        objs.forEach { scan(it) }
        return if (found && rx + tx > 0) rx to tx else null
    }

    /** Returns (ssid, channel, mode); tries known HG-family Wi-Fi endpoints. */
    private fun fetchWifi(): Triple<String?, String?, String?>? {
        val paths = listOf(
            "/api/ntwk/wlan_basic_settings", "/api/ntwk/wlan_settings",
            "/api/ntwk/WlanBasicSettings", "/api/system/wizard_wifi",
        )
        for (p in paths) {
            val raw = runCatching { request(p) }.getOrNull() ?: continue
            val objs = mutableListOf<JSONObject>()
            runCatching { JSONObject(raw) }.getOrNull()?.let { objs.add(it) }
            runCatching { JSONArray(raw) }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { objs.add(it) }
            }
            for (o in objs) {
                val ssid = listOf("SSID", "Ssid", "WifiSsid", "WlanSSID", "ssid")
                    .firstNotNullOfOrNull { o.optString(it).ifBlank { null } }
                if (ssid != null) {
                    val ch = listOf("Channel", "WlanChannel", "channel")
                        .firstNotNullOfOrNull { o.optString(it).ifBlank { null } }
                    val mode = listOf("Standard", "WlanStandard", "Mode", "WifiMode", "wifimode")
                        .firstNotNullOfOrNull { o.optString(it).ifBlank { null } }
                    return Triple(ssid, ch, mode)
                }
            }
        }
        return null
    }
}
