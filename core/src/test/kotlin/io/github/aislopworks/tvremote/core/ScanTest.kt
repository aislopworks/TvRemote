package io.github.aislopworks.tvremote.core

import io.github.aislopworks.tvremote.core.discovery.SsdpDiscovery
import io.github.aislopworks.tvremote.core.discovery.TvScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class ScanTest {
    private fun v4(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test fun `subnet sweep covers the home network except this phone`() {
        val hosts = TvScanner.subnetHosts(v4("192.168.1.37"), 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertFalse("192.168.1.37" in hosts)
    }

    @Test fun `big networks are capped to the addresses around the phone`() {
        val hosts = TvScanner.subnetHosts(v4("10.0.5.9"), 16)
        assertEquals("10.0.5.1", hosts.first())
        assertEquals(253, hosts.size)
    }

    @Test fun `recognises TVs that can't be controlled`() {
        assertEquals(UnsupportedBrand.HISENSE_VIDAA, SsdpDiscovery.unsupportedFromManufacturer("Hisense Co., Ltd."))
        assertNull(SsdpDiscovery.unsupportedFromManufacturer("Sony Corporation"))
    }
}
