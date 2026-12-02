package io.github.aislopworks.tvremote.core.sony

import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.PairResult
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvController
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.TvException.Kind
import io.github.aislopworks.tvremote.core.WakeOnLan
import io.github.aislopworks.tvremote.core.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/**
 * Sony Bravia TVs from about 2013 on: the JSON "Scalar Web API" for pairing and power,
 * and IRCC-IP (infrared codes sent over HTTP) for every button.
 *
 * Authentication is either a pre-shared key set on the TV (sent as `X-Auth-PSK`), or a
 * cookie the TV hands out after the user types the PIN it shows on screen.
 */
class SonyBraviaController(
    override val device: TvDevice,
    private val http: OkHttpClient,
    private val clientId: String,
    private val clientName: String,
    /** Overridable so tests can point at a local fake TV. */
    private val baseUrl: String = "http://${LocalNetwork.urlHost(device.host)}/sony",
) : TvController {
    private val codesMutex = Mutex()

    @Volatile
    private var tvCodes: Map<String, String>? = null

    override val supportedKeys: Set<RemoteKey> = RemoteKey.entries.toSet()

    override suspend fun pair(pin: String?): PairResult {
        return try {
            if (device.preSharedKey != null) verifyPreSharedKey() else register(pin)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            PairResult.Failed("Couldn't reach the TV at ${device.host}. Check that it's on and on the same Wi-Fi. (${e.message})")
        }
    }

    private suspend fun verifyPreSharedKey(): PairResult {
        val response = rpc("system", "getSystemInformation")
        return when {
            response.isAuthError -> PairResult.Failed(
                "The TV didn't accept that pre-shared key. Check it matches the one in the TV's Network settings.",
            )
            response.httpCode == 404 -> PairResult.Failed(REMOTE_OFF_HINT)
            else -> PairResult.Paired(device.copy(macAddress = response.macAddress() ?: device.macAddress))
        }
    }

    /**
     * The PIN login cookie expires after a couple of weeks. Registering again while it is still
     * valid returns a fresh one without a new PIN.
     */
    override suspend fun refreshCredentials(): TvDevice? {
        if (device.preSharedKey != null || device.authToken == null) return null
        return try {
            val response = rpc("accessControl", "actRegister", registerParams())
            response.authCookie?.takeIf { response.isOk && it != device.authToken }?.let { device.copy(authToken = it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            null
        }
    }

    private fun registerParams() = buildJsonArray {
        add(
            buildJsonObject {
                put("clientid", clientId)
                put("nickname", clientName)
                put("level", "private")
            },
        )
        add(buildJsonArray { add(buildJsonObject { put("value", "yes"); put("function", "WOL") }) })
    }

    private suspend fun register(pin: String?): PairResult {
        val params = registerParams()
        val auth = pin?.let { "Basic " + Base64.getEncoder().encodeToString(":${it.trim()}".toByteArray()) }
        val response = rpc("accessControl", "actRegister", params, authorization = auth, sendSavedAuth = false)

        if (response.isAuthError) {
            return if (pin == null) PairResult.PinRequired else PairResult.Failed("That PIN didn't work. Try again with the PIN on the TV.")
        }
        if (response.httpCode == 404 || response.httpCode == 403) return PairResult.Failed(REMOTE_OFF_HINT)
        response.error?.let { return PairResult.Failed("The TV refused to pair (error $it). $REMOTE_OFF_HINT") }

        val cookie = response.authCookie ?: return if (pin == null) {
            PairResult.PinRequired
        } else {
            PairResult.Failed("The TV accepted the PIN but didn't send a login. Try setting a pre-shared key instead.")
        }
        val paired = device.copy(authToken = cookie)
        val mac = runCatching {
            SonyBraviaController(paired, http, clientId, clientName, baseUrl).rpc("system", "getSystemInformation").macAddress()
        }.getOrNull()
        return PairResult.Paired(paired.copy(macAddress = mac ?: device.macAddress))
    }

    override suspend fun send(key: RemoteKey) {
        if (key == RemoteKey.POWER) {
            togglePower()
            return
        }
        val names = SonyIrccCodes.namesByKey[key] ?: throw TvException(Kind.UNSUPPORTED, "No command for $key")
        val code = findCode(names) ?: throw TvException(Kind.UNSUPPORTED, "This TV has no ${names.first()} button")
        sendIrcc(code)
    }

    private suspend fun togglePower() {
        val status = try {
            rpc("system", "getPowerStatus").result?.firstOrNull()?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull
        } catch (e: IOException) {
            null // Fully asleep TVs don't answer at all. Try to wake them below.
        }

        if (status == "active") {
            val off = rpc("system", "setPowerStatus", buildJsonArray { add(buildJsonObject { put("status", false) }) })
            if (off.isOk) return
            sendIrcc(findCode(listOf(SonyIrccCodes.POWER_OFF)) ?: SonyIrccCodes.builtIn.getValue(SonyIrccCodes.POWER_OFF))
            return
        }

        device.macAddress?.let { WakeOnLan.wake(it, device.host) }
        if (status == null) {
            // Give a TV woken by Wake-on-LAN a moment to bring up its network.
            delay(WAKE_DELAY_MS)
        }
        val on = runCatching {
            rpc("system", "setPowerStatus", buildJsonArray { add(buildJsonObject { put("status", true) }) })
        }.getOrNull()
        if (on?.isOk == true) return
        if (on?.isAuthError == true) throw TvException(Kind.NOT_PAIRED, "The TV needs pairing again.")
        try {
            sendIrcc(findCode(listOf(SonyIrccCodes.WAKE_UP, "TvPower")) ?: SonyIrccCodes.builtIn.getValue(SonyIrccCodes.WAKE_UP))
        } catch (e: TvException) {
            if (e.kind == Kind.UNREACHABLE && device.macAddress == null) {
                throw TvException(
                    Kind.UNREACHABLE,
                    "The TV is asleep. Turn on \"Remote start\" in the TV's Network settings so the phone can wake it.",
                    e,
                )
            }
            throw e
        }
    }

    private suspend fun findCode(names: List<String>): String? {
        val codes = loadCodes()
        return names.firstNotNullOfOrNull { codes[it] }
            ?: names.firstNotNullOfOrNull { SonyIrccCodes.builtIn[it] }
    }

    /** Reads the TV's own list of IRCC codes once, falling back to the built-in table. */
    private suspend fun loadCodes(): Map<String, String> {
        tvCodes?.let { return it }
        return codesMutex.withLock {
            tvCodes ?: run {
                val loaded = try {
                    rpc("system", "getRemoteControllerInfo").result
                        ?.getOrNull(1)
                        ?.jsonArray
                        ?.mapNotNull { entry ->
                            val obj = entry as? JsonObject ?: return@mapNotNull null
                            val name = obj["name"]?.jsonPrimitive?.contentOrNull
                            val value = obj["value"]?.jsonPrimitive?.contentOrNull
                            if (name != null && value != null) name to value else null
                        }
                        ?.toMap()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                // Only cache a real answer, so a TV that was briefly offline gets asked again.
                if (!loaded.isNullOrEmpty()) tvCodes = loaded
                loaded ?: emptyMap()
            }
        }
    }

    private suspend fun sendIrcc(code: String) {
        val body = """<?xml version="1.0"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:X_SendIRCC xmlns:u="urn:schemas-sony-com:service:IRCC:1"><IRCCCode>${escapeXml(code)}</IRCCCode></u:X_SendIRCC></s:Body></s:Envelope>"""
        val request = Request.Builder()
            .url("$baseUrl/IRCC")
            .header("SOAPACTION", "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"")
            .withSavedAuth()
            .post(body.toRequestBody(XML))
            .build()
        val code = try {
            http.newCall(request).await().use { it.code }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw TvException(Kind.UNREACHABLE, "Couldn't reach the TV. Is it on and on the same Wi-Fi?", e)
        }
        when (code) {
            in 200..299 -> Unit
            401, 403 -> throw TvException(Kind.NOT_PAIRED, "The TV needs pairing again.")
            404 -> throw TvException(Kind.REJECTED, REMOTE_OFF_HINT)
            else -> throw TvException(Kind.REJECTED, "The TV refused the command (HTTP $code).")
        }
    }

    private fun Request.Builder.withSavedAuth(): Request.Builder = apply {
        device.preSharedKey?.let { header("X-Auth-PSK", it) }
        device.authToken?.let { header("Cookie", "auth=$it") }
    }

    internal suspend fun rpc(
        service: String,
        method: String,
        params: JsonArray = JsonArray(emptyList()),
        version: String = "1.0",
        authorization: String? = null,
        sendSavedAuth: Boolean = true,
    ): RpcResponse {
        val payload = buildJsonObject {
            put("method", method)
            put("id", nextId())
            put("version", version)
            put("params", params)
        }
        val request = Request.Builder()
            .url("$baseUrl/$service")
            .apply { if (sendSavedAuth) withSavedAuth() }
            .apply { authorization?.let { header("Authorization", it) } }
            .post(payload.toString().toRequestBody(JSON_TYPE))
            .build()
        return http.newCall(request).await().use { response ->
            val text = response.peekBody(MAX_BODY_BYTES).string()
            val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            RpcResponse(
                httpCode = response.code,
                body = json,
                setCookies = response.headers("Set-Cookie"),
            )
        }
    }

    internal data class RpcResponse(val httpCode: Int, val body: JsonObject?, val setCookies: List<String>) {
        val result: JsonArray? get() = body?.get("result") as? JsonArray
        val error: Int? get() = (body?.get("error") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.intOrNull
        val isAuthError: Boolean get() = httpCode == 401 || error == 401 || error == 403 || (httpCode == 403 && body != null)
        val isOk: Boolean get() = httpCode in 200..299 && error == null
        val authCookie: String?
            get() = setCookies.firstNotNullOfOrNull { header ->
                header.split(';').map { it.trim() }.firstOrNull { it.startsWith("auth=") }?.removePrefix("auth=")
            }?.takeIf { it.isNotEmpty() }

        fun macAddress(): String? = (result?.firstOrNull() as? JsonObject)?.get("macAddr")
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { WakeOnLan.parseMac(it) != null }
    }

    private companion object {
        val JSON_TYPE = "application/json; charset=UTF-8".toMediaType()
        val XML = "text/xml; charset=UTF-8".toMediaType()
        const val MAX_BODY_BYTES = 512L * 1024
        const val WAKE_DELAY_MS = 2_500L
        const val REMOTE_OFF_HINT =
            "On the TV, open Settings > Network > Home Network Setup and turn on Remote device control (Renderer and IP control)."

        private var id = 1
        @Synchronized
        fun nextId(): Int = id++.also { if (id > 100_000) id = 1 }

        fun escapeXml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}
