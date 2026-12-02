package io.github.aislopworks.tvremote.core.ws

import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.TvException.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.Closeable

/** A small coroutine wrapper around an OkHttp WebSocket that carries text messages. */
internal class TextSocket private constructor() : Closeable {

    private val incoming = Channel<String>(capacity = 64, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    private val opened = CompletableDeferred<Unit>()
    private lateinit var webSocket: WebSocket

    @Volatile
    var isOpen: Boolean = false
        private set

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            isOpen = true
            opened.complete(Unit)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            incoming.trySend(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            isOpen = false
            webSocket.close(NORMAL_CLOSURE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            isOpen = false
            incoming.close()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            isOpen = false
            opened.completeExceptionally(t)
            incoming.close(t)
        }
    }

    fun send(text: String) {
        if (!isOpen || !webSocket.send(text)) throw TvException(Kind.UNREACHABLE, "Lost the connection to the TV.")
    }

    /** Waits for the first message that [match] turns into a non-null value. */
    suspend fun <T : Any> awaitMessage(timeoutMs: Long, match: (String) -> T?): T = try {
        withTimeout(timeoutMs) {
            var result: T? = null
            while (result == null) result = match(incoming.receive())
            result
        }
    } catch (e: TimeoutCancellationException) {
        throw TvException(Kind.UNREACHABLE, "The TV didn't answer in time.", e)
    } catch (e: ClosedReceiveChannelException) {
        throw TvException(Kind.UNREACHABLE, "The TV closed the connection.", e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: TvException) {
        throw e
    } catch (e: Exception) {
        throw TvException(Kind.UNREACHABLE, "Lost the connection to the TV.", e)
    }

    override fun close() {
        isOpen = false
        if (::webSocket.isInitialized) webSocket.close(NORMAL_CLOSURE, null)
        incoming.close()
    }

    companion object {
        private const val NORMAL_CLOSURE = 1000

        suspend fun open(client: OkHttpClient, url: String, timeoutMs: Long = 5_000): TextSocket {
            val socket = TextSocket()
            socket.webSocket = client.newWebSocket(Request.Builder().url(url).build(), socket.listener)
            try {
                withTimeout(timeoutMs) { socket.opened.await() }
            } catch (e: CancellationException) {
                socket.webSocket.cancel()
                if (e is TimeoutCancellationException) throw TvException(Kind.UNREACHABLE, "Couldn't connect to the TV.", e)
                throw e
            } catch (e: Exception) {
                socket.webSocket.cancel()
                throw TvException(Kind.UNREACHABLE, "Couldn't connect to the TV. (${e.message})", e)
            }
            return socket
        }
    }
}
