package com.datapulse.app.router

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestWifiProtocolTest {

    @Test
    fun parseWlanSsidResponse_unwrapsHuaweiCommentAndRotatesCsrf() {
        val raw = """while(1); /*{"csrf_token":"tok_new","csrf_param":"par_new","errcode":0}*/"""
        val res = GuestWifiProtocol.parseWlanSsidResponse(raw)
        assertTrue(res.ok)
        assertEquals(0, res.errCode)
        assertEquals("par_new", res.csrfParam)
        assertEquals("tok_new", res.csrfToken)
    }

    @Test
    fun parseWlanSsidResponse_detectsNonZeroError() {
        val raw = """while(1); /*{"csrf_token":"t2","csrf_param":"p2","errcode":9003}*/"""
        val res = GuestWifiProtocol.parseWlanSsidResponse(raw)
        assertFalse(res.ok)
        assertEquals(9003, res.errCode)
        assertEquals("p2", res.csrfParam)
        assertEquals("t2", res.csrfToken)
    }

    @Test
    fun buildWlanSsidPayload_containsAllExactFields() {
        val settings = GuestSsidSettings(
            ssid = "Home-Guest",
            enable = true,
            maxClients = 6,
            isolateControl = true,
            hideBroadcast = false,
        )
        val json = JSONObject(GuestWifiProtocol.buildWlanSsidPayload("p1", "t1", settings, "SecretPass123"))
        assertEquals("p1", json.getJSONObject("csrf").getString("csrf_param"))
        assertEquals("t1", json.getJSONObject("csrf").getString("csrf_token"))

        val data = json.getJSONObject("data")
        assertEquals(GuestSsidSettings.GUEST_SSID2_ID, data.getString("ID"))
        assertEquals("SSID2", data.getString("Name"))
        assertEquals("Home-Guest", data.getString("Ssid"))
        assertTrue(data.getBoolean("Enable"))
        assertEquals(6, data.getInt("X_AssociateDeviceNum"))
        assertEquals("WPAand11i", data.getString("SecMode"))
        assertEquals("TKIPEncryption", data.getString("WpaEncModes"))
        assertEquals("AESEncryption", data.getString("WpaIEEEEncModes"))
        assertEquals("TKIPandAESEncryption", data.getString("WpaMixEncModes"))
        assertEquals("SecretPass123", data.getString("WpaPreSharedKey"))
        assertEquals("None", data.getString("BasicAuthMode"))
        assertEquals("104-bit", data.getString("WepEncLevel"))
        assertEquals(1, data.getInt("WepKeyIndex"))
        assertTrue(data.getBoolean("IsolateControl"))
        assertFalse(data.getBoolean("HideBroadcast"))
        assertEquals("2.4GHz", data.getString("Frequency"))
        assertTrue(data.getBoolean("isActiveItem"))
    }

    @Test
    fun parseGuestSsid_extractsSsid2Only() {
        val raw = """[
            {"ID":"InternetGatewayDevice.LANDevice.1.WLANConfiguration.1.","Name":"SSID1","Ssid":"Main","Enable":true,"X_AssociateDeviceNum":32},
            {"ID":"InternetGatewayDevice.LANDevice.1.WLANConfiguration.2.","Name":"SSID2","Ssid":"Guest","Enable":false,"X_AssociateDeviceNum":5,"IsolateControl":true,"HideBroadcast":true}
        ]"""
        val guest = GuestWifiProtocol.parseGuestSsid(raw)
        assertNotNull(guest)
        assertEquals("SSID2", guest!!.name)
        assertEquals("Guest", guest.ssid)
        assertFalse(guest.enable)
        assertEquals(5, guest.maxClients)
        assertTrue(guest.isolateControl)
        assertTrue(guest.hideBroadcast)
    }

    @Test
    fun buildWlanSsidPayload_omitsPasswordWhenBlank() {
        val settings = GuestSsidSettings(ssid = "GuestNet", enable = false)
        val json = JSONObject(GuestWifiProtocol.buildWlanSsidPayload("p1", "t1", settings, ""))
        assertFalse(json.getJSONObject("data").has("WpaPreSharedKey"))
    }

    @Test
    fun macFilter_parsesAndCapsAt32ValidMacs() {
        val raw = """[
            {"ID":"InternetGatewayDevice.LANDevice.1.WLANConfiguration.1.","FrequencyBand":"2.4GHz","MACAddressControlEnabled":true,"MacFilterPolicy":0,"MacFilters":[{"MACAddress":"aa:bb:cc:dd:ee:01"}]}
        ]"""
        val list = GuestWifiProtocol.parseSsidMacFilters(raw)
        assertEquals(1, list.size)
        assertEquals("SSID1", list[0].ssidLabel)
        assertEquals(listOf("AA:BB:CC:DD:EE:01"), list[0].macs)

        val many = (0..40).map { String.format("AA:BB:CC:DD:EE:%02X", it) } + "BAD-MAC"
        val payload = JSONObject(
            GuestWifiProtocol.buildSsidMacFilterPayload(
                "p1", "t1", list[0].copy(policy = 1, macs = many)
            )
        )
        val data = payload.getJSONObject("data")
        assertEquals(1, data.getInt("MacFilterPolicy"))
        assertEquals(32, data.getJSONArray("MacFilters").length())
    }
}
