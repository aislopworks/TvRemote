package io.github.aislopworks.tvremote.core

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resumeWithException

object LocalNetwork {

    private val HOSTNAME = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?)*$")
    private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")

    /**
     * Cleans up what a person typed into the "TV address" box, such as `http://192.168.1.20/`,
     * and returns a bare host, or null when it isn't a usable address.
     */
    fun normalizeHost(input: String): String? {
        var host = input.trim()
        host = host.substringAfter("://")
        host = host.substringBefore('/')
        if (host.startsWith("[") && host.contains("]")) {
            host = host.substring(1, host.indexOf(']'))
            return host.takeIf { it.contains(':') && it.all { c -> c.isLetterOrDigit() || c == ':' || c == '.' || c == '%' } }
        }
        if (host.count { it == ':' } == 1) host = host.substringBefore(':')
        if (host.isEmpty() || host.length > 253) return null
        if (IPV4.matches(host)) return host
        if (host.all { it.isDigit() || it == '.' }) return null // looks like a broken IPv4 address
        return host.takeIf { HOSTNAME.matches(it) }
    }

    /** Formats a host for use inside a URL, adding brackets around IPv6 addresses. */
    fun urlHost(host: String): String = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    /** True for addresses that can only be on the user's own network. */
    fun isLocal(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        if (address is Inet6Address) {
            // Unique local addresses (fc00::/7) are the IPv6 version of 192.168.x.x.
            return (address.address[0].toInt() and 0xFE) == 0xFC
        }
        if (address is Inet4Address) {
            // Carrier-grade NAT range 100.64.0.0/10 is used by some home routers and VPNs.
            val b = address.address
            return (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
        }
        return false
    }

    /** DNS that refuses to resolve anything outside the local network. */
    val localOnlyDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname).filter(::isLocal)
            if (addresses.isEmpty()) throw UnknownHostException("$hostname is not on the local network")
            return addresses
        }
    }

    /** The shared client for plain-HTTP requests to TVs. */
    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * A client for TVs that use self-signed TLS certificates (LG on port 3001, Samsung on 8002).
     * Certificates can't be checked against a public authority here, so to keep this safe the
     * client is locked to local-network addresses and can never reach the internet.
     */
    fun selfSignedClient(base: OkHttpClient): OkHttpClient {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) throw java.security.cert.CertificateException("No certificate")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), SecureRandom()) }
        return base.newBuilder()
            .dns(localOnlyDns)
            .sslSocketFactory(ssl.socketFactory, trustManager)
            .hostnameVerifier { hostname, _ -> runCatching { InetAddress.getAllByName(hostname).all(::isLocal) }.getOrDefault(false) }
            .build()
    }
}

/** Runs an OkHttp call without blocking a thread, and cancels it if the coroutine is cancelled. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) {
                cont.resume(response) { _, _, _ -> response.close() }
            } else {
                response.close()
            }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    })
}
