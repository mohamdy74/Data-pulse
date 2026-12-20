package com.datapulse.app.router

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class RouterProfile(
    val id: String,
    val label: String,
    val ip: String,
    val user: String,
)

/**
 * Stores saved router profiles (label, ip, username) so the user can switch routers quickly.
 * Passwords remain encrypted in SecureStore keyed by profile id.
 */
class RouterProfilesStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_profiles", Context.MODE_PRIVATE)

    fun loadAll(): List<RouterProfile> {
        val raw = prefs.getString(KEY_LIST, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").ifBlank { continue }
                    add(
                        RouterProfile(
                            id = id,
                            label = o.optString("label").ifBlank { o.optString("ip") },
                            ip = o.optString("ip"),
                            user = o.optString("user").ifBlank { "admin" },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun upsert(label: String, ip: String, user: String): RouterProfile {
        val id = "${ip.trim()}|${user.trim()}"
        val clean = RouterProfile(
            id = id,
            label = label.trim().ifBlank { ip.trim() },
            ip = ip.trim(),
            user = user.trim().ifBlank { "admin" },
        )
        val next = loadAll().filterNot { it.id == id }.toMutableList()
        next.add(0, clean)
        save(next.take(6))
        return clean
    }

    fun remove(id: String): List<RouterProfile> {
        val next = loadAll().filterNot { it.id == id }
        save(next)
        return next
    }

    private fun save(list: List<RouterProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("ip", p.ip)
                    .put("user", p.user)
            )
        }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    private companion object {
        const val KEY_LIST = "profiles_json"
    }
}
