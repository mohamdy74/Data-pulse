package com.datapulse.app.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterParsersTest {
    @Test
    fun detectsErrCode9003EvenOnHttp200() {
        val reply = """{"errcode":9003,"errorCategory":"ok"}"""
        val code = RouterParsers.extractErrCode(reply)
        assertEquals("9003", code)
        assertTrue(RouterParsers.isRouterError("ok", code))
    }

    @Test
    fun acceptsZeroErrCodeAndOkCategory() {
        val reply = """{"errcode":0,"errorCategory":"ok"}"""
        val code = RouterParsers.extractErrCode(reply)
        assertEquals("0", code)
        assertFalse(RouterParsers.isRouterError("ok", code))
    }

    @Test
    fun privateIpv4ValidationRestrictsExternalHosts() {
        assertTrue(RouterParsers.isPrivateIpv4("192.168.1.1"))
        assertTrue(RouterParsers.isPrivateIpv4("10.0.0.1"))
        assertTrue(RouterParsers.isPrivateIpv4("172.16.5.1"))
        assertTrue(RouterParsers.isPrivateIpv4("localhost"))
        assertFalse(RouterParsers.isPrivateIpv4("8.8.8.8"))
        assertFalse(RouterParsers.isPrivateIpv4("example.com"))
    }

    @Test
    fun parseDevicesSortsActiveFirstAndReadsWlanMetrics() {
        val json = """
            [
              {"ActualName":"OldPhone","IPAddress":"192.168.1.2","MACAddress":"AA:BB:CC:DD:EE:01","Active":false,"Layer2Interface":"SSID1","Rssi":"-70","AssociatedDeviceRate":"54 Mbps","X_PhyType":"802.11g"},
              {"ActualName":"MyLaptop","IPAddress":"192.168.1.3","MACAddress":"AA:BB:CC:DD:EE:02","Active":true,"Layer2Interface":"SSID1","Rssi":"-52","AssociatedDeviceRate":"54 Mbps","X_PhyType":"802.11g"}
            ]
        """.trimIndent()
        val list = RouterParsers.parseDevices(json)
        assertEquals(2, list.size)
        assertEquals("MyLaptop", list[0].name)
        assertTrue(list[0].active)
        assertEquals("-52", list[0].rssiDbm)
        assertEquals("54 Mbps", list[0].linkRate)
        assertEquals("802.11g", list[0].phyType)
        assertEquals("OldPhone", list[1].name)
        assertFalse(list[1].active)
        assertEquals("", list[1].rssiDbm)
    }

    @Test
    fun parseWanCounterPicksActiveInternetTr069() {
        val json = """
            [
              {"Name":"Other_R_VID_102","receivebytes":0,"sendbytes":0},
              {"Name":"INTERNET_TR069_R_VID","receivebytes":1300000,"sendbytes":3350000},
              {"Name":"INTERNET_B_0_60","receivebytes":500,"sendbytes":500}
            ]
        """.trimIndent()
        val pair = RouterParsers.parseWanCounter(json)
        assertEquals(1300000L to 3350000L, pair)
    }

    @Test
    fun counterDeltaHandlesNormalWrapAndReboot() {
        val uint32Max = 1L shl 32
        // Normal increment
        assertEquals(500L, RouterParsers.counterDelta(1000L, 1500L, rebooted = false))
        // uint32 wrap near 4 GiB without reboot
        assertEquals(1100L, RouterParsers.counterDelta(uint32Max - 1000L, 100L, rebooted = false))
        // Router reboot -> current counter is post-boot traffic
        assertEquals(420L, RouterParsers.counterDelta(50000L, 420L, rebooted = true))
    }

    @Test
    fun familyDnsGuardRejectsNonFamilyPairs() {
        assertTrue(RouterParsers.isFamilyDns("185.228.168.168", "185.228.169.168"))
        assertFalse(RouterParsers.isFamilyDns("1.1.1.1", "1.0.0.1"))
        assertFalse(RouterParsers.isFamilyDns("8.8.8.8", "8.8.4.4"))
        assertFalse(RouterParsers.isFamilyDns("", ""))
    }
}
