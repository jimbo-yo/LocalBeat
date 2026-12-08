package com.jimboyo.localbeat

import com.jimboyo.localbeat.server.EmbeddedTunnelConfig
import com.jimboyo.localbeat.ui.configuredEndpointsLine
import com.jimboyo.localbeat.ui.formatTunnelEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelConfigTest {
    @Test
    fun roundTripFullAndLanOnly() {
        val full = EmbeddedTunnelConfig(
            privateKey = "PRIV==",
            address = "10.8.0.12/32",
            serverKey = "SRV==",
            presharedKey = "PSK==",
            endpointPublic = "vpn.example.com:51820",
            endpointLan = "192.168.1.10:51820",
            allowedIps = "10.8.0.1/32",
        )
        assertTrue(full.hasEndpoint())
        assertEquals(full, EmbeddedTunnelConfig.fromJson(full.toJson()))

        val lanOnly = full.copy(endpointPublic = null)
        assertTrue(lanOnly.hasEndpoint())
        val parsed = EmbeddedTunnelConfig.fromJson(lanOnly.toJson())
        assertEquals(lanOnly, parsed)
        assertNull(parsed?.endpointPublic)

        val noEp = full.copy(endpointPublic = null, endpointLan = null)
        assertFalse(noEp.hasEndpoint())
        assertNull(EmbeddedTunnelConfig.fromJson(noEp.toJson()))
    }

    @Test
    fun formatTunnelEndpointShowsDnsAndResolvedIp() {
        assertEquals("192.168.50.143:51820", formatTunnelEndpoint("192.168.50.143:51820", "192.168.50.143:51820"))
        assertEquals(
            "ccl-dtown.asuscomm.com:51820 (96.227.224.7:51820)",
            formatTunnelEndpoint("ccl-dtown.asuscomm.com:51820", "96.227.224.7:51820"),
        )
        assertEquals(
            "ccl-dtown.asuscomm.com:51820 ([2607:7700:0:11:0:2:60e3:e007]:51820)",
            formatTunnelEndpoint("ccl-dtown.asuscomm.com:51820", "[2607:7700:0:11:0:2:60e3:e007]:51820"),
        )
        assertEquals("ccl-dtown.asuscomm.com:51820", formatTunnelEndpoint("ccl-dtown.asuscomm.com:51820", null))
        assertEquals("96.227.224.7:51820", formatTunnelEndpoint(null, "96.227.224.7:51820"))
        assertNull(formatTunnelEndpoint(" ", null))
    }

    @Test
    fun configuredEndpointsLineFormatsHomeAndAway() {
        assertEquals(
            "Endpoints: home 192.168.50.143:51820 · away ccl-dtown.asuscomm.com:51820",
            configuredEndpointsLine("192.168.50.143:51820", "ccl-dtown.asuscomm.com:51820"),
        )
        assertEquals("Endpoint: ccl-dtown.asuscomm.com:51820", configuredEndpointsLine(null, "ccl-dtown.asuscomm.com:51820"))
        assertEquals("Endpoint: 192.168.50.143:51820", configuredEndpointsLine("192.168.50.143:51820", " "))
        assertNull(configuredEndpointsLine(null, ""))
    }
}
