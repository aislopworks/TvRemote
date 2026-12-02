package io.github.aislopworks.tvremote.core.discovery

import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.TvBrand
import io.github.aislopworks.tvremote.core.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Works out which kind of TV is at a typed-in address by asking each supported brand's
 * control service at once. Every probe is read-only and times out quickly.
 */
class BrandDetector(http: OkHttpClient) {

    private val http = http.newBuilder()
        .callTimeout(PROBE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        .build()

    /** Returns what was found at [host], or null if no supported TV answered. */
    suspend fun detect(host: String): DiscoveredTv? = coroutineScope {
        val h = LocalNetwork.urlHost(host)
        val sony = async { probe { sony(h) } }
        val roku = async { probe { roku(h) } }
        val samsung = async { probe { samsung(h) } }
        val lg = async { probe { lg(host) } }
        // Answers that name the brand win over a merely open port.
        val brand = sony.await() ?: roku.await() ?: samsung.await() ?: lg.await()
        brand?.let { DiscoveredTv(host = host, brand = it.first, name = it.second ?: "${it.first.displayName} TV") }
    }

    private suspend fun probe(block: suspend () -> Pair<TvBrand, String?>?): Pair<TvBrand, String?>? = try {
        withTimeoutOrNull(PROBE_TIMEOUT_MS + 500) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun sony(h: String): Pair<TvBrand, String?>? {
        val body = """{"method":"getInterfaceInformation","id":1,"version":"1.0","params":[]}"""
        val request = Request.Builder()
            .url("http://$h/sony/system")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).await().use { response ->
            val text = response.peekBody(MAX_BYTES).string()
            if (!text.contains("\"result\"") && !text.contains("\"error\"")) return null
            val model = Regex("\"modelName\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            TvBrand.SONY to model?.let { "Sony $it" }
        }
    }

    private suspend fun roku(h: String): Pair<TvBrand, String?>? {
        val request = Request.Builder().url("http://$h:8060/query/device-info").get().build()
        return http.newCall(request).await().use { response ->
            val text = response.peekBody(MAX_BYTES).string()
            when {
                text.contains("<device-info") -> {
                    val name = Regex("<user-device-name>([^<]+)</user-device-name>").find(text)?.groupValues?.get(1)
                        ?: Regex("<friendly-device-name>([^<]+)</friendly-device-name>").find(text)?.groupValues?.get(1)
                    TvBrand.ROKU to name
                }
                response.code == 403 -> TvBrand.ROKU to null // ECP is there but locked down
                else -> null
            }
        }
    }

    private suspend fun samsung(h: String): Pair<TvBrand, String?>? {
        val request = Request.Builder().url("http://$h:8001/api/v2/").get().build()
        return http.newCall(request).await().use { response ->
            val text = response.peekBody(MAX_BYTES).string()
            if (!text.contains("Samsung", ignoreCase = true)) return null
            val name = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            TvBrand.SAMSUNG to name
        }
    }

    private suspend fun lg(host: String): Pair<TvBrand, String?>? = withContext(Dispatchers.IO) {
        val open = intArrayOf(3000, 3001).any { port ->
            runCatching { Socket().use { it.connect(InetSocketAddress(host, port), PROBE_TIMEOUT_MS.toInt()) } }.isSuccess
        }
        if (open) TvBrand.LG to null else null
    }

    private companion object {
        const val PROBE_TIMEOUT_MS = 2_500L
        const val MAX_BYTES = 64L * 1024
    }
}
