package io.github.aislopworks.tvremote.core.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

data class ScanResult(val supported: List<DiscoveredTv>, val unsupported: List<UnsupportedTv>)

/**
 * Finds every TV on the Wi-Fi: listens for SSDP answers and, at the same time, knocks on the
 * TV control ports of every address in the phone's subnet, so TVs that ignore SSDP are found
 * too. Each address that answers is then identified by [BrandDetector].
 */
class TvScanner(private val ssdp: SsdpDiscovery, private val detector: BrandDetector) {

    suspend fun scan(subnet: List<String>): ScanResult = coroutineScope {
        val fromSsdp = async { runCatching { ssdp.discover() }.getOrDefault(emptyList()) }
        val fromSweep = async { sweep(subnet) }
        val ssdpByHost = fromSsdp.await().associateBy { it.host }
        val candidates = (ssdpByHost.keys + fromSweep.await()).distinct()

        val limit = Semaphore(IDENTIFY_PARALLELISM)
        val identified = candidates.map { host ->
            async { limit.withPermit { identify(host, ssdpByHost[host]) } }
        }.awaitAll()

        ScanResult(
            supported = identified.mapNotNull { it as? DiscoveredTv }.sortedWith(compareBy({ it.brand.ordinal }, { it.name })),
            unsupported = identified.mapNotNull { it as? UnsupportedTv }.sortedBy { it.name },
        )
    }

    private suspend fun identify(host: String, hint: SsdpDevice?): Any? {
        val probed = detector.detect(host)
        if (probed != null) {
            // Sony answers its own API, so a description from a generic UPnP renderer on the
            // same TV mustn't relabel it. Otherwise the SSDP name is nicer than "Brand TV".
            return probed.copy(name = hint?.name ?: probed.name)
        }
        hint?.brand?.let { brand -> return DiscoveredTv(host, brand, hint.name ?: "${brand.displayName} TV") }
        hint?.unsupported?.let { brand -> return UnsupportedTv(host, brand, hint.name ?: "${brand.displayName} TV") }
        return detector.detectUnsupported(host)?.let { it.copy(name = hint?.name ?: it.name) }
    }

    /** Returns the addresses where any TV control port accepted a connection. */
    private suspend fun sweep(hosts: List<String>): List<String> = withContext(SWEEP_DISPATCHER) {
        hosts.map { host -> async { host.takeIf { SWEEP_PORTS.any { port -> isOpen(host, port) } } } }
            .awaitAll()
            .filterNotNull()
    }

    private fun isOpen(host: String, port: Int): Boolean =
        runCatching { Socket().use { it.connect(InetSocketAddress(host, port), SWEEP_TIMEOUT_MS) } }.isSuccess

    companion object {
        private const val IDENTIFY_PARALLELISM = 16
        private const val SWEEP_TIMEOUT_MS = 300
        private const val MAX_HOSTS = 254

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        private val SWEEP_DISPATCHER = Dispatchers.IO.limitedParallelism(128)

        /** One port each TV family is known to keep open, most common first. */
        private val SWEEP_PORTS = listOf(
            80, // Sony
            8060, // Roku
            8001, // Samsung
            6466, // Android TV / Google TV
            3000, // LG
        ) + BrandDetector.UNSUPPORTED_PORTS.values

        /**
         * The other addresses in the phone's own network, capped to the 254 around it so a big
         * office network doesn't turn into thousands of connections.
         */
        fun subnetHosts(own: Inet4Address, prefixLength: Int): List<String> {
            val prefix = prefixLength.coerceIn(24, 30)
            val ip = own.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
            val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val network = ip and mask
            val size = 1L shl (32 - prefix)
            return (1 until size - 1)
                .asSequence()
                .map { network + it }
                .filter { it != ip }
                .take(MAX_HOSTS)
                .map { n -> InetAddress.getByAddress(ByteArray(4) { i -> (n shr (24 - 8 * i)).toByte() }).hostAddress }
                .toList()
        }
    }
}
