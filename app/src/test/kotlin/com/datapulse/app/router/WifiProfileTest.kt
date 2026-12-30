package com.datapulse.app.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiProfileTest {

    @Test
    fun applyTo_preservesSsidChannelAndRawMetadata() {
        val base = WifiSettings(
            ssid = "MyHome",
            channel = "6",
            mode = "802.11b/g/n",
            power = "100%",
            hideSsid = false,
            maxClients = 32,
            rate = "Auto",
            endpoint = "/api/ntwk/WlanBasic",
            raw = "{}",
        )
        val guestMode = WifiProfile(
            id = "guest_mode",
            name = "Guest Mode",
            mode = "802.11b",
            power = "25%",
            rate = "5.5",
            maxClients = 6,
            hideSsid = true,
        )
        val updated = guestMode.applyTo(base)
        assertEquals("MyHome", updated.ssid)
        assertEquals("6", updated.channel)
        assertEquals("/api/ntwk/WlanBasic", updated.endpoint)
        assertEquals("802.11b", updated.mode)
        assertEquals("25%", updated.power)
        assertEquals("5.5", updated.rate)
        assertEquals(6, updated.maxClients)
        assertTrue(updated.hideSsid)
    }

    @Test
    fun jsonRoundTrip_clampsMaxClients() {
        val p = WifiProfile(
            id = "slow",
            name = "Slow Mode",
            mode = "802.11b",
            power = "25%",
            rate = "1",
            maxClients = 99,
            hideSsid = false,
            isBuiltIn = false,
        )
        val back = WifiProfile.fromJson(p.toJson())
        assertNotNull(back)
        assertEquals("slow", back!!.id)
        assertEquals("Slow Mode", back.name)
        assertEquals(32, back.maxClients)
        assertFalse(back.isBuiltIn)
    }

    @Test
    fun defaultProfiles_includesNormalGuestModeAndNight() {
        val defaults = WifiProfile.defaultProfiles()
        assertEquals(3, defaults.size)
        val guest = defaults.first { it.id == "guest_mode" }
        assertEquals("802.11b", guest.mode)
        assertEquals("25%", guest.power)
    }
}
