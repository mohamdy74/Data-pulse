package com.datapulse.app.router

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Router credentials encrypted with an Android Keystore AES-GCM key. Cached in memory to avoid Binder IPC per poll. */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("router_secure", Context.MODE_PRIVATE)
    private val appPrefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    @Volatile private var cachedKey: SecretKey? = null
    @Volatile private var cachedPassword: String? = null
    @Volatile private var passwordLoaded: Boolean = false
    @Volatile private var cachedIp: String? = null
    @Volatile private var cachedUser: String? = null
    @Volatile private var cachedEndpoint: String? = null
    @Volatile private var cachedThemeMode: String? = null
    @Volatile private var cachedDynamicColor: Boolean? = null
    @Volatile private var cachedLanguage: String? = null
    @Volatile private var cachedBgMonitor: Boolean? = null
    @Volatile private var cachedAppLock: Boolean? = null

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        synchronized(this) {
            cachedKey?.let { return it }
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            val resolved = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
                generateKey()
            }
            cachedKey = resolved
            return resolved
        }
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val data = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv:$data"
    }

    private fun decrypt(stored: String?): String? {
        if (stored.isNullOrBlank()) return null
        return try {
            val (iv, data) = stored.split(":", limit = 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) { null }
    }

    fun save(ip: String, user: String, password: String) {
        synchronized(this) {
            cachedIp = ip
            cachedUser = user
            cachedPassword = password
            passwordLoaded = true
        }
        prefs.edit().putString("ip", ip).putString("user", user)
            .putString("pass", encrypt(password)).apply()
    }

    fun ip(): String = cachedIp ?: (prefs.getString("ip", "192.168.1.1") ?: "192.168.1.1").also { cachedIp = it }
    fun user(): String = cachedUser ?: (prefs.getString("user", "admin") ?: "admin").also { cachedUser = it }

    fun password(): String? {
        if (passwordLoaded) return cachedPassword
        synchronized(this) {
            if (passwordLoaded) return cachedPassword
            cachedPassword = decrypt(prefs.getString("pass", null))
            passwordLoaded = true
            return cachedPassword
        }
    }

    fun endpoint(): String = cachedEndpoint ?: (prefs.getString("endpoint", "") ?: "").also { cachedEndpoint = it }
    fun saveEndpoint(e: String) {
        if (cachedEndpoint == e) return
        cachedEndpoint = e
        prefs.edit().putString("endpoint", e).apply()
    }

    fun themeMode(): String = cachedThemeMode ?: (appPrefs.getString("theme_mode", "system") ?: "system").also { cachedThemeMode = it }
    fun saveThemeMode(mode: String) {
        if (cachedThemeMode == mode) return
        cachedThemeMode = mode
        appPrefs.edit().putString("theme_mode", mode).apply()
    }

    fun dynamicColor(): Boolean = cachedDynamicColor ?: appPrefs.getBoolean("dynamic_color", false).also { cachedDynamicColor = it }
    fun saveDynamicColor(enabled: Boolean) {
        if (cachedDynamicColor == enabled) return
        cachedDynamicColor = enabled
        appPrefs.edit().putBoolean("dynamic_color", enabled).apply()
    }

    fun appLanguage(): String = cachedLanguage ?: (appPrefs.getString("app_lang", "system") ?: "system").also { cachedLanguage = it }
    fun saveAppLanguage(lang: String) {
        if (cachedLanguage == lang) return
        cachedLanguage = lang
        appPrefs.edit().putString("app_lang", lang).apply()
    }

    fun bgMonitorEnabled(): Boolean = cachedBgMonitor ?: appPrefs.getBoolean("bg_monitor", false).also { cachedBgMonitor = it }
    fun saveBgMonitorEnabled(enabled: Boolean) {
        if (cachedBgMonitor == enabled) return
        cachedBgMonitor = enabled
        appPrefs.edit().putBoolean("bg_monitor", enabled).apply()
    }


    fun appLockEnabled(): Boolean = cachedAppLock ?: appPrefs.getBoolean("app_lock", false).also { cachedAppLock = it }
    fun saveAppLockEnabled(enabled: Boolean) {
        if (cachedAppLock == enabled) return
        cachedAppLock = enabled
        appPrefs.edit().putBoolean("app_lock", enabled).apply()
    }

    fun saveProfilePassword(profileId: String, password: String) {
        prefs.edit().putString("pass_$profileId", encrypt(password)).apply()
    }

    fun profilePassword(profileId: String): String? =
        decrypt(prefs.getString("pass_$profileId", null))

    fun clear() {
        synchronized(this) {
            cachedPassword = null
            passwordLoaded = true
            cachedIp = null
            cachedUser = null
            cachedEndpoint = null
        }
        prefs.edit().clear().apply()
    }

    private companion object { const val ALIAS = "datapulse_router_key" }
}
