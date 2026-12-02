package io.github.aislopworks.tvremote.core.roku

import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.PairResult
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvController
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.TvException.Kind
import io.github.aislopworks.tvremote.core.await
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Roku players and Roku TVs, using Roku's External Control Protocol on port 8060. No pairing needed. */
class RokuController(
    override val device: TvDevice,
    private val http: OkHttpClient,
) : TvController {

    private val baseUrl = "http://${LocalNetwork.urlHost(device.host)}:8060"

    private val keys: Map<RemoteKey, String> = mapOf(
        RemoteKey.POWER to "Power",
        RemoteKey.VOLUME_UP to "VolumeUp",
        RemoteKey.VOLUME_DOWN to "VolumeDown",
        RemoteKey.MUTE to "VolumeMute",
        RemoteKey.CHANNEL_UP to "ChannelUp",
        RemoteKey.CHANNEL_DOWN to "ChannelDown",
        RemoteKey.UP to "Up",
        RemoteKey.DOWN to "Down",
        RemoteKey.LEFT to "Left",
        RemoteKey.RIGHT to "Right",
        RemoteKey.OK to "Select",
        RemoteKey.BACK to "Back",
        RemoteKey.HOME to "Home",
        RemoteKey.MENU to "Info",
        RemoteKey.INFO to "Info",
        RemoteKey.PLAY to "Play",
        RemoteKey.PAUSE to "Play",
        RemoteKey.REWIND to "Rev",
        RemoteKey.FAST_FORWARD to "Fwd",
    ) + (0..9).associate { RemoteKey.number(it) to "Lit_$it" }

    override val supportedKeys: Set<RemoteKey> = keys.keys

    override suspend fun pair(pin: String?): PairResult {
        val request = Request.Builder().url("$baseUrl/query/device-info").get().build()
        return try {
            http.newCall(request).await().use { response ->
                when {
                    response.isSuccessful -> PairResult.Paired(device)
                    response.code == 403 -> PairResult.Failed(MOBILE_CONTROL_HINT)
                    else -> PairResult.Failed("The Roku answered with an error (HTTP ${response.code}).")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            PairResult.Failed("Couldn't reach a Roku at ${device.host}. (${e.message})")
        }
    }

    override suspend fun send(key: RemoteKey) {
        val name = keys[key] ?: throw TvException(Kind.UNSUPPORTED, "Roku has no $key button")
        val request = Request.Builder().url("$baseUrl/keypress/$name").post(ByteArray(0).toRequestBody()).build()
        val code = try {
            http.newCall(request).await().use { it.code }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw TvException(Kind.UNREACHABLE, "Couldn't reach the Roku.", e)
        }
        when (code) {
            in 200..299 -> Unit
            403 -> throw TvException(Kind.REJECTED, MOBILE_CONTROL_HINT)
            else -> throw TvException(Kind.REJECTED, "The Roku refused the command (HTTP $code).")
        }
    }

    private companion object {
        const val MOBILE_CONTROL_HINT =
            "On the Roku, open Settings > System > Advanced system settings > Control by mobile apps and allow network access."
    }
}
