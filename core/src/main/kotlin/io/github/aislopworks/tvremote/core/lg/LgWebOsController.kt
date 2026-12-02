package io.github.aislopworks.tvremote.core.lg

import io.github.aislopworks.tvremote.core.LocalNetwork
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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicInteger

/**
 * LG webOS TVs (2014 on). Commands go over a WebSocket on port 3000 (or 3001 with TLS on newer
 * firmware). The TV asks the user to accept the phone once and then gives out a client key.
 */
class LgWebOsController(
    override val device: TvDevice,
    private val http: OkHttpClient,
    private val tlsHttp: OkHttpClient,
) : TvController {

    private val mutex = Mutex()
    private val ids = AtomicInteger(1)
    @Volatile private var main: TextSocket? = null
    @Volatile private var pointer: TextSocket? = null
    @Volatile private var clientKey: String? = device.authToken

    private val buttons: Map<RemoteKey, String> = mapOf(
        RemoteKey.VOLUME_UP to "VOLUMEUP",
        RemoteKey.VOLUME_DOWN to "VOLUMEDOWN",
        RemoteKey.MUTE to "MUTE",
        RemoteKey.CHANNEL_UP to "CHANNELUP",
        RemoteKey.CHANNEL_DOWN to "CHANNELDOWN",
        RemoteKey.UP to "UP",
        RemoteKey.DOWN to "DOWN",
        RemoteKey.LEFT to "LEFT",
        RemoteKey.RIGHT to "RIGHT",
        RemoteKey.OK to "ENTER",
        RemoteKey.BACK to "BACK",
        RemoteKey.HOME to "HOME",
        RemoteKey.MENU to "MENU",
        RemoteKey.GUIDE to "GUIDE",
        RemoteKey.INFO to "INFO",
        RemoteKey.EXIT to "EXIT",
        RemoteKey.PLAY to "PLAY",
        RemoteKey.PAUSE to "PAUSE",
        RemoteKey.STOP to "STOP",
        RemoteKey.REWIND to "REWIND",
        RemoteKey.FAST_FORWARD to "FASTFORWARD",
    ) + (0..9).associate { RemoteKey.number(it) to "$it" }

    override val supportedKeys: Set<RemoteKey> = buttons.keys + RemoteKey.POWER + RemoteKey.INPUT

    override suspend fun pair(pin: String?): PairResult = try {
        mutex.withLock {
            resetLocked()
            connectLocked(promptTimeoutMs = PROMPT_TIMEOUT_MS)
        }
        PairResult.Paired(device.copy(authToken = clientKey))
    } catch (e: CancellationException) {
        throw e
    } catch (e: TvException) {
        PairResult.Failed(
            if (e.kind == Kind.NOT_PAIRED) "The TV didn't accept this phone. Press Accept on the TV when it asks." else
                "Couldn't connect to the LG TV at ${device.host}. Check it's on and \"LG Connect Apps\" is enabled.",
        )
    }

    override suspend fun send(key: RemoteKey) {
        when (key) {
            RemoteKey.POWER -> power()
            RemoteKey.INPUT -> request("ssap://system.launcher/launch", buildJsonObject { put("id", "com.webos.app.inputpicker") })
            else -> {
                val name = buttons[key] ?: throw TvException(Kind.UNSUPPORTED, "LG has no $key button")
                withRetry {
                    mutex.withLock { pointerLocked().send("type:button\nname:$name\n\n") }
                }
            }
        }
    }

    private suspend fun power() {
        try {
            request("ssap://system/turnOff", null)
        } catch (e: TvException) {
            if (e.kind != Kind.UNREACHABLE) throw e
            val mac = device.macAddress ?: throw TvException(
                Kind.UNREACHABLE,
                "The TV is off. LG TVs can only be turned on from the phone if \"Mobile TV On\" is enabled and the TV's MAC address is known.",
                e,
            )
            WakeOnLan.wake(mac, device.host)
        }
    }

    private suspend fun request(uri: String, payload: JsonObject?) = withRetry {
        mutex.withLock { requestLocked(uri, payload) }
    }

    private suspend fun requestLocked(uri: String, payload: JsonObject?): JsonObject {
        val socket = connectLocked(promptTimeoutMs = REQUEST_TIMEOUT_MS)
        val id = "req_${ids.getAndIncrement()}"
        socket.send(
            buildJsonObject {
                put("type", "request")
                put("id", id)
                put("uri", uri)
                payload?.let { put("payload", it) }
            }.toString(),
        )
        return socket.awaitMessage(REQUEST_TIMEOUT_MS) { text ->
            val msg = parse(text) ?: return@awaitMessage null
            if (msg.str("id") != id) return@awaitMessage null
            if (msg.str("type") == "error") throw TvException(Kind.REJECTED, msg.str("error") ?: "The TV refused the command.")
            msg
        }
    }

    /** Opens and registers the main socket if needed. Caller must hold [mutex]. */
    private suspend fun connectLocked(promptTimeoutMs: Long): TextSocket {
        main?.takeIf { it.isOpen }?.let { return it }
        val socket = try {
            TextSocket.open(http, "ws://${LocalNetwork.urlHost(device.host)}:3000")
        } catch (e: TvException) {
            TextSocket.open(tlsHttp, "wss://${LocalNetwork.urlHost(device.host)}:3001")
        }
        try {
            socket.send(registerMessage(clientKey).toString())
            val key = socket.awaitMessage(promptTimeoutMs) { text ->
                val msg = parse(text) ?: return@awaitMessage null
                when (msg.str("type")) {
                    "registered" -> msg["payload"]?.jsonObject?.get("client-key")?.jsonPrimitive?.contentOrNull ?: ""
                    "error" -> throw TvException(Kind.NOT_PAIRED, msg.str("error") ?: "Registration refused")
                    else -> null // "response" while the TV shows its prompt
                }
            }
            if (key.isNotEmpty()) clientKey = key
        } catch (e: Throwable) {
            socket.close()
            throw e
        }
        main = socket
        return socket
    }

    private suspend fun pointerLocked(): TextSocket {
        pointer?.takeIf { it.isOpen }?.let { return it }
        val socket = connectLocked(promptTimeoutMs = REQUEST_TIMEOUT_MS)
        val id = "pointer_${ids.getAndIncrement()}"
        socket.send(
            buildJsonObject {
                put("type", "request")
                put("id", id)
                put("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket")
            }.toString(),
        )
        val path = socket.awaitMessage(REQUEST_TIMEOUT_MS) { text ->
            val msg = parse(text)?.takeIf { it.str("id") == id } ?: return@awaitMessage null
            msg["payload"]?.jsonObject?.get("socketPath")?.jsonPrimitive?.contentOrNull
                ?: throw TvException(Kind.REJECTED, "The TV didn't allow button presses.")
        }
        val client = if (path.startsWith("wss:")) tlsHttp else http
        return TextSocket.open(client, path).also { pointer = it }
    }

    private suspend fun <T> withRetry(block: suspend () -> T): T = try {
        block()
    } catch (e: TvException) {
        if (e.kind != Kind.UNREACHABLE) throw e
        mutex.withLock { resetLocked() }
        block()
    }

    private fun resetLocked() {
        pointer?.close()
        main?.close()
        pointer = null
        main = null
    }

    override fun close() {
        // Closing sockets is non-blocking, so this is safe without the lock.
        pointer?.close()
        main?.close()
    }

    private fun parse(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
    private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    private fun registerMessage(key: String?) = buildJsonObject {
        put("type", "register")
        put("id", "register_0")
        putJsonObject("payload") {
            put("forcePairing", false)
            put("pairingType", "PROMPT")
            key?.let { put("client-key", it) }
            putJsonObject("manifest") {
                put("manifestVersion", 1)
                put("appVersion", "1.0")
                put(
                    "permissions",
                    buildJsonArray {
                        PERMISSIONS.forEach { add(JsonPrimitive(it)) }
                    },
                )
            }
        }
    }

    private companion object {
        const val PROMPT_TIMEOUT_MS = 60_000L
        const val REQUEST_TIMEOUT_MS = 6_000L
        val PERMISSIONS = listOf(
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CONTROL_AUDIO", "CONTROL_DISPLAY",
            "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
            "CONTROL_MOUSE_AND_KEYBOARD", "CONTROL_POWER", "READ_INPUT_DEVICE_LIST",
            "READ_INSTALLED_APPS", "READ_POWER_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
        )
    }
}
