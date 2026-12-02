package io.github.aislopworks.tvremote.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LocalNetworkTest {
    @Test fun `normalizes typed addresses`() {
        assertEquals("192.168.1.20", LocalNetwork.normalizeHost(" http://192.168.1.20/ "))
        assertEquals("192.168.1.20", LocalNetwork.normalizeHost("192.168.1.20:80"))
        assertEquals("bravia.local", LocalNetwork.normalizeHost("bravia.local"))
        assertEquals("fe80::1", LocalNetwork.normalizeHost("[fe80::1]"))
        assertNull(LocalNetwork.normalizeHost("192.168.1"))
        assertNull(LocalNetwork.normalizeHost("300.1.1.1"))
        assertNull(LocalNetwork.normalizeHost(""))
        assertNull(LocalNetwork.normalizeHost("bad host"))
    }

    @Test fun `only private addresses count as local`() {
        assertTrue(LocalNetwork.isLocal(InetAddress.getByName("192.168.0.10")))
        assertTrue(LocalNetwork.isLocal(InetAddress.getByName("10.0.0.2")))
        assertTrue(LocalNetwork.isLocal(InetAddress.getByName("fd00::1")))
        assertFalse(LocalNetwork.isLocal(InetAddress.getByName("8.8.8.8")))
        assertFalse(LocalNetwork.isLocal(InetAddress.getByName("2001:4860::8888")))
    }

    @Test fun `builds wake on lan packets`() {
        val mac = WakeOnLan.parseMac("AA:bb:01:02:03:04")!!
        assertArrayEquals(byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 1, 2, 3, 4), mac)
        val packet = WakeOnLan.magicPacket(mac)
        assertEquals(102, packet.size)
        assertEquals(0xAA.toByte(), packet[6])
        assertNull(WakeOnLan.parseMac("AA:BB:CC"))
        assertNull(WakeOnLan.parseMac("GG:BB:CC:DD:EE:FF"))
    }

    @Test fun `number keys round trip`() {
        for (d in 0..9) assertEquals(d, RemoteKey.number(d).digit)
        assertNull(RemoteKey.OK.digit)
    }
}
