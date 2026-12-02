package io.github.aislopworks.tvremote.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Sends Wake-on-LAN "magic packets", which turn on TVs that support it from standby. */
object WakeOnLan {

    /** Parses `AA:BB:CC:DD:EE:FF` or `AA-BB-...` into 6 bytes, or null if it isn't a MAC address. */
    fun parseMac(mac: String): ByteArray? {
        val parts = mac.trim().split(':', '-')
        if (parts.size != 6) return null
        return runCatching { ByteArray(6) { parts[it].toInt(16).toByte() } }
            .getOrNull()
            ?.takeIf { parts.all { p -> p.length == 2 } }
    }

    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6)
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
    }

    /** Best effort: broadcasts the packet a few times. Returns false if [mac] is invalid. */
    suspend fun wake(mac: String, host: String? = null): Boolean = withContext(Dispatchers.IO) {
        val bytes = parseMac(mac) ?: return@withContext false
        val packet = magicPacket(bytes)
        val targets = buildList {
            add(InetAddress.getByName("255.255.255.255"))
            if (host != null) runCatching { add(InetAddress.getByName(host)) }
        }
        DatagramSocket().use { socket ->
            socket.broadcast = true
            repeat(3) {
                for (target in targets) {
                    for (port in intArrayOf(9, 7)) {
                        runCatching { socket.send(DatagramPacket(packet, packet.size, target, port)) }
                    }
                }
            }
        }
        true
    }
}
