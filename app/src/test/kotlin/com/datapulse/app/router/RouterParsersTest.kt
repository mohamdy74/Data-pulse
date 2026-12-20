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
    fun parseDevicesSortsActiveFirst() {
        val json = """
            [
              {"ActualName":"OldPhone","IPAddress":"192.168.1.2","MACAddress":"AA:BB:CC:DD:EE:01","Active":false,"Layer2Interface":"SSID1"},
              {"ActualName":"MyLaptop","IPAddress":"192.168.1.3","MACAddress":"AA:BB:CC:DD:EE:02","Active":true,"Layer2Interface":"SSID1"}
            ]
        """.trimIndent()
        val list = RouterParsers.parseDevices(json)
        assertEquals(2, list.size)
        assertEquals("MyLaptop", list[0].name)
        assertTrue(list[0].active)
        assertEquals("OldPhone", list[1].name)
        assertFalse(list[1].active)
    }
}
