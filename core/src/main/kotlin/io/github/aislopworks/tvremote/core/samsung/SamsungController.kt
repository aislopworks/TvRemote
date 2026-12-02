package io.github.aislopworks.tvremote.core.samsung

import io.github.aislopworks.tvremote.core.PairResult
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvController
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.TvException.Kind
import io.github.aislopworks.tvremote.core.WakeOnLan
import io.github.aislopworks.tvremote.core.ws.TextSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.Base64

/**
 * Samsung Tizen TVs (2016 on), using the remote-control WebSocket on port 8002. The TV asks the
 * user to allow the phone once and then hands out a token.
 */
class SamsungController(
    override val device: TvDevice,
    private val tlsHttp: OkHttpClient,
    private val clientName: String,
) : TvController {

    private val mutex = Mutex()

    @Volatile private var socket: TextSocket? = null
    @Volatile private var token: String? = device.authToken

    private val keys: Map<RemoteKey, String> = mapOf(
        RemoteKey.POWER to "KEY_POWER",
        RemoteKey.VOLUME_UP to "KEY_VOLUP",
        RemoteKey.VOLUME_DOWN to "KEY_VOLDOWN",
        RemoteKey.MUTE to "KEY_MUTE",
        RemoteKey.CHANNEL_UP to "KEY_CHUP",
        RemoteKey.CHANNEL_DOWN to "KEY_CHDOWN",
        RemoteKey.UP to "KEY_UP",
        RemoteKey.DOWN to "KEY_DOWN",
        RemoteKey.LEFT to "KEY_LEFT",
        RemoteKey.RIGHT to "KEY_RIGHT",
        RemoteKey.OK to "KEY_ENTER",
        RemoteKey.BACK to "KEY_RETURN",
        RemoteKey.HOME to "KEY_HOME",
        RemoteKey.INPUT to "KEY_SOURCE",
        RemoteKey.MENU to "KEY_MENU",
        RemoteKey.GUIDE to "KEY_GUIDE",
        RemoteKey.INFO to "KEY_INFO",
        RemoteKey.EXIT to "KEY_EXIT",
        RemoteKey.PLAY to "KEY_PLAY",
        RemoteKey.PAUSE to "KEY_PAUSE",
        RemoteKey.STOP to "KEY_STOP",
        RemoteKey.REWIND to "KEY_REWIND",
        RemoteKey.FAST_FORWARD to "KEY_FF",
    ) + (0..9).associate { RemoteKey.number(it) to "KEY_$it" }

    override val supportedKeys: Set<RemoteKey> = keys.keys

    override suspend fun pair(pin: String?): PairResult = try {
        mutex.withLock {
            socket?.close()
            socket = null
            connectLocked(PROMPT_TIMEOUT_MS)
        }
        PairResult.Paired(device.copy(authToken = token))
    } catch (e: CancellationException) {
        throw e
    } catch (e: TvException) {
        PairResult.Failed(
            if (e.kind == Kind.NOT_PAIRED) "The TV didn't allow this phone. Choose Allow on the TV when it asks." else
                "Couldn't connect to the Samsung TV at ${device.host}. Check it's on and on the same Wi-Fi.",
        )
    }

    override suspend fun send(key: RemoteKey) {
        val code = keys[key] ?: throw TvException(Kind.UNSUPPORTED, "Samsung has no $key button")
        val message = buildJsonObject {
            put("method", "ms.remote.control")
            putJsonObject("params") {
                put("Cmd", "Click")
                put("DataOfCmd", code)
                put("Option", "false")
                put("TypeOfRemote", "SendRemoteKey")
            }
        }.toString()
        try {
            sendWithRetry(message)
        } catch (e: TvException) {
            val mac = device.macAddress
            if (key == RemoteKey.POWER && e.kind == Kind.UNREACHABLE && mac != null) {
                WakeOnLan.wake(mac, device.host)
            } else {
                throw e
            }
        }
    }

    private suspend fun sendWithRetry(message: String) {
        try {
            mutex.withLock { connectLocked(REQUEST_TIMEOUT_MS).send(message) }
        } catch (e: TvException) {
            if (e.kind != Kind.UNREACHABLE) throw e
            mutex.withLock {
                socket?.close()
                socket = null
                connectLocked(REQUEST_TIMEOUT_MS).send(message)
            }
        }
    }

    private suspend fun connectLocked(timeoutMs: Long): TextSocket {
        socket?.takeIf { it.isOpen }?.let { return it }
        val url = HttpUrl.Builder()
            .scheme("https") // OkHttp WebSockets take http(s) URLs and upgrade them.
            .host(device.host)
            .port(8002)
            .addPathSegments("api/v2/channels/samsung.remote.control")
            .addQueryParameter("name", Base64.getEncoder().encodeToString(clientName.toByteArray()))
            .apply { token?.let { addQueryParameter("token", it) } }
            .build()
        val opened = TextSocket.open(tlsHttp, url.toString())
        try {
            opened.awaitMessage(timeoutMs) { text ->
                val msg = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@awaitMessage null
                when ((msg["event"] as? JsonPrimitive)?.contentOrNull) {
                    "ms.channel.connect" -> {
                        val data = msg["data"] as? JsonObject
                        (data?.get("token") as? JsonPrimitive)?.contentOrNull?.let { token = it }
                        true
                    }
                    "ms.channel.unauthorized" -> throw TvException(Kind.NOT_PAIRED, "The TV refused this phone.")
                    else -> null
                }
            }
        } catch (e: Throwable) {
            opened.close()
            throw e
        }
        socket = opened
        return opened
    }

    override fun close() {
        socket?.close()
    }

    private companion object {
        const val PROMPT_TIMEOUT_MS = 45_000L
        const val REQUEST_TIMEOUT_MS = 6_000L
    }
}
