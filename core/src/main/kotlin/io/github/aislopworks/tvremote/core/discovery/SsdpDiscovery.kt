package io.github.aislopworks.tvremote.core.discovery

import io.github.aislopworks.tvremote.core.TvBrand
import io.github.aislopworks.tvremote.core.UnsupportedBrand
import io.github.aislopworks.tvremote.core.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

data class DiscoveredTv(val host: String, val brand: TvBrand, val name: String)

/** A TV that was found but that this app can't control, with the reason to show the user. */
data class UnsupportedTv(val host: String, val brand: UnsupportedBrand, val name: String)

/**
 * Something that answered an SSDP search. [brand] and [unsupported] are hints from its
 * description; either may be null for routers, speakers and TVs that don't say who made them.
 */
data class SsdpDevice(val host: String, val name: String?, val brand: TvBrand?, val unsupported: UnsupportedBrand?)

/**
 * Finds TVs on the local network with SSDP (the discovery part of UPnP). On Android the caller
 * must hold a Wi-Fi multicast lock while this runs, or replies may be filtered out.
 */
class SsdpDiscovery(private val http: OkHttpClient) {

    /** Every device that answered, one entry per address. */
    suspend fun discover(durationMs: Long = 4_000): List<SsdpDevice> {
        val replies = collectReplies(durationMs)
        return coroutineScope {
            replies
                .groupBy { it.host }
                .map { (host, fromHost) -> async { identify(host, fromHost) } }
                .awaitAll()
        }
    }

    private suspend fun collectReplies(durationMs: Long): List<SsdpReply> = withContext(Dispatchers.IO) {
        val replies = mutableListOf<SsdpReply>()
        DatagramSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(0))
            socket.soTimeout = RECEIVE_SLICE_MS
            val group = InetAddress.getByName(SSDP_ADDRESS)
            repeat(2) {
                for (target in SEARCH_TARGETS) {
                    val bytes = searchRequest(target).toByteArray(Charsets.US_ASCII)
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, SSDP_PORT)) }
                }
            }
            val buffer = ByteArray(8 * 1024)
            val deadline = System.currentTimeMillis() + durationMs
            while (System.currentTimeMillis() < deadline) {
                ensureActive()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (e: SocketTimeoutException) {
                    continue
                }
                val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                parseReply(text, packet.address.hostAddress)?.let(replies::add)
            }
        }
        replies
    }

    private suspend fun identify(host: String, replies: List<SsdpReply>): SsdpDevice {
        val hint = replies.firstNotNullOfOrNull { brandFromHeaders(it) }
        val description = replies.firstNotNullOfOrNull { it.location }?.let { fetchDescription(it, host) }
        val brand = hint ?: description?.let { brandFromManufacturer(it.manufacturer) }
        val unsupported = if (brand == null) unsupportedFromManufacturer(description?.manufacturer) else null
        val name = description?.friendlyName?.takeIf { it.isNotBlank() }
        return SsdpDevice(host = host, name = name, brand = brand, unsupported = unsupported)
    }

    private suspend fun fetchDescription(location: String, host: String): DeviceDescription? {
        // Only follow a description link back to the device that sent it.
        val url = location.toHttpUrlOrNull()?.takeIf { it.scheme == "http" && it.host == host } ?: return null
        return try {
            withTimeoutOrNull(DESCRIPTION_TIMEOUT_MS) {
                http.newCall(Request.Builder().url(url).get().build()).await().use { response ->
                    if (!response.isSuccessful) return@use null
                    parseDescription(response.peekBody(MAX_DESCRIPTION_BYTES).string())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    internal data class SsdpReply(val host: String, val headers: Map<String, String>) {
        val location: String? get() = headers["location"]
    }

    internal data class DeviceDescription(val friendlyName: String?, val manufacturer: String?)

    internal companion object {
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val RECEIVE_SLICE_MS = 250
        const val DESCRIPTION_TIMEOUT_MS = 2_500L
        const val MAX_DESCRIPTION_BYTES = 64L * 1024

        val SEARCH_TARGETS = listOf(
            "urn:schemas-sony-com:service:ScalarWebAPI:1",
            "urn:schemas-sony-com:service:IRCC:1",
            "roku:ecp",
            "urn:lge-com:service:webos-second-screen:1",
            "urn:samsung.com:device:RemoteControlReceiver:1",
            "urn:dial-multiscreen-org:service:dial:1",
        )

        fun searchRequest(target: String) = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: $target\r\n")
            append("\r\n")
        }

        fun parseReply(text: String, host: String?): SsdpReply? {
            if (host == null) return null
            val lines = text.split("\r\n", "\n")
            if (lines.firstOrNull()?.startsWith("HTTP/1.1 200", ignoreCase = true) != true) return null
            val headers = lines.drop(1)
                .mapNotNull { line ->
                    val i = line.indexOf(':')
                    if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
                }
                .toMap()
            return SsdpReply(host, headers)
        }

        fun brandFromHeaders(reply: SsdpReply): TvBrand? {
            val text = listOfNotNull(reply.headers["st"], reply.headers["usn"], reply.headers["server"])
                .joinToString(" ")
                .lowercase()
            return when {
                "sony" in text -> TvBrand.SONY
                "roku" in text -> TvBrand.ROKU
                "webos" in text || "lge" in text -> TvBrand.LG
                "samsung" in text -> TvBrand.SAMSUNG
                else -> null
            }
        }

        fun brandFromManufacturer(manufacturer: String?): TvBrand? {
            val m = manufacturer?.lowercase() ?: return null
            return when {
                "sony" in m -> TvBrand.SONY
                "roku" in m -> TvBrand.ROKU
                "lg" in m -> TvBrand.LG
                "samsung" in m -> TvBrand.SAMSUNG
                else -> null
            }
        }

        fun unsupportedFromManufacturer(manufacturer: String?): UnsupportedBrand? {
            val m = manufacturer?.lowercase() ?: return null
            return when {
                "hisense" in m -> UnsupportedBrand.HISENSE_VIDAA
                "vizio" in m -> UnsupportedBrand.VIZIO
                "panasonic" in m -> UnsupportedBrand.PANASONIC
                else -> null
            }
        }

        fun parseDescription(xml: String): DeviceDescription = DeviceDescription(
            friendlyName = xmlTag(xml, "friendlyName"),
            manufacturer = xmlTag(xml, "manufacturer"),
        )

        private fun xmlTag(xml: String, tag: String): String? =
            Regex("<(?:\\w+:)?$tag>([^<]*)</(?:\\w+:)?$tag>").find(xml)?.groupValues?.get(1)?.trim()?.let(::unescapeXml)

        private fun unescapeXml(s: String) = s
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
