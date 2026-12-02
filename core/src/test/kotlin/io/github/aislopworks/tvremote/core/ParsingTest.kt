package io.github.aislopworks.tvremote.core

import io.github.aislopworks.tvremote.core.discovery.SsdpDiscovery
import io.github.aislopworks.tvremote.core.update.AppVersion
import io.github.aislopworks.tvremote.core.update.GitHubReleases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsingTest {
    @Test fun `recognises a Sony SSDP reply`() {
        val reply = SsdpDiscovery.parseReply(
            "HTTP/1.1 200 OK\r\nST: urn:schemas-sony-com:service:ScalarWebAPI:1\r\n" +
                "LOCATION: http://192.168.1.5:52323/dmr.xml\r\nUSN: uuid:x::urn:schemas-sony-com:service:ScalarWebAPI:1\r\n\r\n",
            "192.168.1.5",
        )!!
        assertEquals("http://192.168.1.5:52323/dmr.xml", reply.location)
        assertEquals(TvBrand.SONY, SsdpDiscovery.brandFromHeaders(reply))
        assertNull(SsdpDiscovery.parseReply("NOTIFY * HTTP/1.1\r\n\r\n", "1.2.3.4"))
    }

    @Test fun `reads device descriptions`() {
        val d = SsdpDiscovery.parseDescription(
            "<root><device><friendlyName>KDL-50W805C &amp; co</friendlyName><manufacturer>Sony Corporation</manufacturer></device></root>",
        )
        assertEquals("KDL-50W805C & co", d.friendlyName)
        assertEquals(TvBrand.SONY, SsdpDiscovery.brandFromManufacturer(d.manufacturer))
    }

    @Test fun `version codes are ordered`() {
        assertEquals(1_000_042, AppVersion.codeOf("1.0.42"))
        assertEquals(2_010_000, AppVersion.codeOf("2.1.0"))
        assertNull(AppVersion.codeOf("1.0"))
        assertNull(AppVersion.codeOf("latest"))
    }

    @Test fun `parses a GitHub release`() {
        val release = GitHubReleases(LocalNetwork.defaultClient(), "o", "r").parse(
            """{"tag_name":"v1.0.7","html_url":"https://x","body":"Fixes","draft":false,"assets":[
              {"name":"tvremote-1.0.7.apk","url":"https://api.github.com/a/1","size":100},
              {"name":"tvremote-1.0.7.apk.sha256","url":"https://api.github.com/a/2","size":64}],"extra":1}""",
        )!!
        assertEquals(1_000_007, release.versionCode)
        assertEquals("https://api.github.com/a/2", release.checksumAsset?.apiUrl)
    }
}
