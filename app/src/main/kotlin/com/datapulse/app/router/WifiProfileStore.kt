package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class WifiProfile(
    val id: String,
    val name: String,
    val mode: String = "802.11b/g/n",
    val power: String = "100%",
    val rate: String = "Auto",
    val maxClients: Int = 32,
    val hideSsid: Boolean = false,
    val isBuiltIn: Boolean = false,
) {
    fun shortSummary(): String = "$mode · $power · $maxClients"

    fun applyTo(current: WifiSettings): WifiSettings = current.copy(
        mode = mode,
        power = power,
        rate = rate,
        maxClients = maxClients.coerceIn(1, 32),
        hideSsid = hideSsid,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("mode", mode)
        .put("power", power)
        .put("rate", rate)
        .put("max", maxClients.coerceIn(1, 32))
        .put("hide", hideSsid)
        .put("builtIn", isBuiltIn)

    companion object {
        val AVAILABLE_MODES = listOf("802.11b/g/n", "802.11b/g", "802.11g", "802.11b")
        val AVAILABLE_POWERS = listOf("100%", "75%", "50%", "25%")
        val AVAILABLE_RATES = listOf("Auto", "1", "2", "5.5", "11", "54")

        fun fromJson(o: JSONObject): WifiProfile? {
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isBlank() || name.isBlank()) return null
            return WifiProfile(
                id = id,
                name = name,
                mode = o.optString("mode").ifBlank { "802.11b/g/n" },
                power = o.optString("power").ifBlank { "100%" },
                rate = o.optString("rate").ifBlank { "Auto" },
                maxClients = o.optInt("max", 32).coerceIn(1, 32),
                hideSsid = o.optBoolean("hide", false),
                isBuiltIn = o.optBoolean("builtIn", false),
            )
        }

        fun defaultProfiles(): List<WifiProfile> = listOf(
            WifiProfile(
                id = "normal",
                name = "Normal",
                mode = "802.11b/g/n",
                power = "100%",
                rate = "Auto",
                maxClients = 32,
                hideSsid = false,
                isBuiltIn = true,
            ),
            WifiProfile(
                id = "guest_mode",
                name = "Guest Mode",
                mode = "802.11b",
                power = "25%",
                rate = "Auto",
                maxClients = 8,
                hideSsid = false,
                isBuiltIn = true,
            ),
            WifiProfile(
                id = "night",
                name = "Night",
                mode = "802.11b/g/n",
                power = "25%",
                rate = "Auto",
                maxClients = 6,
                hideSsid = false,
                isBuiltIn = true,
            ),
        )
    }
}

/**
 * Local SharedPreferences store for customizable Wi-Fi Radio Profiles (Normal, Guest Mode, Night, + custom).
 * Works directly with existing POST /api/ntwk/WlanBasic via MainViewModel.applyWifi().
 */
class WifiProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("wifi_radio_profiles", Context.MODE_PRIVATE)

    fun loadAll(): List<WifiProfile> {
        val raw = prefs.getString(KEY_LIST, null) ?: return WifiProfile.defaultProfiles()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return WifiProfile.defaultProfiles()
        val out = ArrayList<WifiProfile>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            WifiProfile.fromJson(o)?.let { out.add(it) }
        }
        return if (out.isEmpty()) WifiProfile.defaultProfiles() else out
    }

    fun save(profile: WifiProfile): List<WifiProfile> {
        val current = loadAll().toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        val clean = profile.copy(
            name = profile.name.trim(),
            maxClients = profile.maxClients.coerceIn(1, 32),
        )
        if (idx >= 0) current[idx] = clean else current.add(clean)
        persist(current)
        return current
    }

    fun delete(id: String): List<WifiProfile> {
        val updated = loadAll().filterNot { it.id == id && !it.isBuiltIn }
        persist(updated)
        if (activeId() == id) setActiveId("normal")
        return updated
    }

    fun activeId(): String = prefs.getString(KEY_ACTIVE, "normal") ?: "normal"

    fun setActiveId(id: String) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
    }

    private fun persist(list: List<WifiProfile>) {
        val arr = JSONArray()
        for (p in list) arr.put(p.toJson())
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    companion object {
        private const val KEY_LIST = "profiles_json"
        private const val KEY_ACTIVE = "active_id"
    }
}
