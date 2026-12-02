package io.github.aislopworks.tvremote.core.androidtv

import io.github.aislopworks.tvremote.core.LocalNetwork
import io.github.aislopworks.tvremote.core.PairResult
import io.github.aislopworks.tvremote.core.RemoteKey
import io.github.aislopworks.tvremote.core.TvController
import io.github.aislopworks.tvremote.core.TvDevice
import io.github.aislopworks.tvremote.core.TvException
import io.github.aislopworks.tvremote.core.TvException.Kind
import io.github.aislopworks.tvremote.core.WakeOnLan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/**
 * This phone's TLS identity for Android TV. The TV remembers the certificate when pairing, so it
 * must stay the same across launches. On Android the private key lives in the Android Keystore.
 */
class TlsIdentity(val keyManager: X509KeyManager, val certificate: X509Certificate)

/**
 * Android TV and Google TV (Sony 2015+ Android models, Philips, TCL, Xiaomi, Sharp, Hisense
 * Google TV, Chromecast with Google TV, and others), using the "Android TV Remote v2" protocol
 * that Google's own remote app uses: pairing on port 6467 with a 6-character code shown on the
 * TV, then key presses on port 6466. Both are TLS with a client certificate.
 */
class AndroidTvController(
    override val device: TvDevice,
    private val identity: () -> TlsIdentity,
    private val clientName: String,
) : TvController {

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var remote: RemoteConnection? = null
    @Volatile private var pairing: PairingSession? = null

    private val keyCodes: Map<RemoteKey, Int> = mapOf(
        RemoteKey.POWER to 26,
        RemoteKey.VOLUME_UP to 24,
        RemoteKey.VOLUME_DOWN to 25,
        RemoteKey.MUTE to 164,
        RemoteKey.CHANNEL_UP to 166,
        RemoteKey.CHANNEL_DOWN to 167,
        RemoteKey.UP to 19,
        RemoteKey.DOWN to 20,
        RemoteKey.LEFT to 21,
        RemoteKey.RIGHT to 22,
        RemoteKey.OK to 23,
        RemoteKey.BACK to 4,
        RemoteKey.HOME to 3,
        RemoteKey.INPUT to 178,
        RemoteKey.MENU to 82,
        RemoteKey.GUIDE to 172,
        RemoteKey.INFO to 165,
        RemoteKey.EXIT to 4,
        RemoteKey.PLAY to 126,
        RemoteKey.PAUSE to 127,
        RemoteKey.STOP to 86,
        RemoteKey.REWIND to 89,
        RemoteKey.FAST_FORWARD to 90,
    ) + (0..9).associate { RemoteKey.number(it) to 7 + it }

    override val supportedKeys: Set<RemoteKey> = keyCodes.keys

    override suspend fun pair(pin: String?): PairResult = try {
        if (pin == null) {
            // A saved pairing that still works needs no new code.
            if (device.authToken != null && runCatching { connectRemote() }.isSuccess) {
                PairResult.Paired(device)
            } else {
                startPairing()
                PairResult.PinRequired
            }
        } else {
            val session = pairing ?: run { startPairing(); return PairResult.Failed("The code expired. A new one is on the TV.") }
            if (session.finish(pin)) {
                pairing = null
                session.close()
                PairResult.Paired(device.copy(authToken = "paired"))
            } else {
                PairResult.Failed("That code didn't match. Check the 6 characters on the TV and try again.")
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        pairing?.close()
        pairing = null
        PairResult.Failed("Couldn't pair with the TV at ${device.host}. Check it's on and on the same Wi-Fi. (${e.message})")
    }

    private suspend fun startPairing() {
        pairing?.close()
        pairing = PairingSession(openTls(PAIRING_PORT), identity().certificate, clientName).also { it.start() }
    }

    override suspend fun send(key: RemoteKey) {
        val code = keyCodes[key] ?: throw TvException(Kind.UNSUPPORTED, "Android TV has no $key button")
        try {
            connectRemote().sendKey(code)
        } catch (e: TvException) {
            if (e.kind != Kind.UNREACHABLE) throw e
            mutex.withLock { remote?.close(); remote = null }
            if (key == RemoteKey.POWER) device.macAddress?.let { WakeOnLan.wake(it, device.host) }
            connectRemote().sendKey(code)
        }
    }

    private suspend fun connectRemote(): RemoteConnection = mutex.withLock {
        remote?.takeIf { it.isOpen }?.let { return it }
        val socket = try {
            openTls(REMOTE_PORT)
        } catch (e: javax.net.ssl.SSLException) {
            throw TvException(Kind.NOT_PAIRED, "The TV needs pairing again.", e)
        }
        val connection = RemoteConnection(socket, scope)
        try {
            connection.handshake()
        } catch (e: Throwable) {
            connection.close()
            throw e
        }
        remote = connection
        connection
    }

    private suspend fun openTls(port: Int): SSLSocket = withContext(Dispatchers.IO) {
        val address = InetAddress.getByName(device.host)
        if (!LocalNetwork.isLocal(address)) throw TvException(Kind.UNREACHABLE, "${device.host} is not on your home network.")
        val trustAny = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance("TLS").apply { init(arrayOf(identity().keyManager), arrayOf(trustAny), SecureRandom()) }
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            runInterruptible {
                socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS
                socket.startHandshake()
            }
        } catch (e: javax.net.ssl.SSLException) {
            runCatching { socket.close() }
            throw e
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw TvException(Kind.UNREACHABLE, "Couldn't reach the TV. Is it on and on the same Wi-Fi?", e)
        }
        socket
    }

    override fun close() {
        pairing?.close()
        remote?.close()
        scope.cancel()
    }

    private companion object {
        const val PAIRING_PORT = 6467
        const val REMOTE_PORT = 6466
        const val CONNECT_TIMEOUT_MS = 4_000
        const val READ_TIMEOUT_MS = 0 // the reader blocks until messages arrive; closing the socket unblocks it
    }
}

/** The pairing exchange on port 6467. */
private class PairingSession(
    private val socket: SSLSocket,
    private val clientCert: X509Certificate,
    private val clientName: String,
) {
    private val input = socket.inputStream
    private val output = socket.outputStream

    suspend fun start() = withContext(Dispatchers.IO) {
        withTimeout(STEP_TIMEOUT_MS) {
            runInterruptible {
                send { message(10) { string(1, "io.github.aislopworks.tvremote"); string(2, clientName) } }
                expect(11)
                send {
                    message(20) {
                        message(1) { int(1, ENCODING_HEX); int(2, CODE_LENGTH) }
                        int(3, ROLE_INPUT)
                    }
                }
                expect(20)
                send { message(30) { message(1) { int(1, ENCODING_HEX); int(2, CODE_LENGTH) }; int(2, ROLE_INPUT) } }
                expect(31)
            }
        }
    }

    /** Sends the hash of both certificates and the code. Returns false if the code is wrong. */
    suspend fun finish(code: String): Boolean = withContext(Dispatchers.IO) {
        val clean = code.trim().uppercase()
        require(clean.length == CODE_LENGTH && clean.all { it in "0123456789ABCDEF" }) { "The code is 6 characters, 0-9 and A-F." }
        val server = socket.session.peerCertificates.first() as X509Certificate
        val clientKey = clientCert.publicKey as RSAPublicKey
        val serverKey = server.publicKey as RSAPublicKey
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(hexBytes(clientKey.modulus))
        digest.update(hexBytes(clientKey.publicExponent))
        digest.update(hexBytes(serverKey.modulus))
        digest.update(hexBytes(serverKey.publicExponent))
        digest.update(BigInteger(clean.substring(2), 16).toByteArray().takeLast(2).toByteArray().let { pad(it, 2) })
        val hash = digest.digest()
        if ((hash[0].toInt() and 0xFF) != clean.substring(0, 2).toInt(16)) return@withContext false
        withTimeout(STEP_TIMEOUT_MS) {
            runInterruptible {
                send { message(40) { bytes(1, hash) } }
                expect(41)
            }
        }
        true
    }

    fun close() {
        runCatching { socket.close() }
    }

    private fun send(build: ProtoWriter.() -> Unit) {
        val message = ProtoWriter().int(1, 2).int(2, STATUS_OK).apply(build).toByteArray()
        output.write(ProtoWriter.frame(message))
        output.flush()
    }

    private fun expect(field: Int): ProtoMessage {
        val reply = ProtoMessage.readFramed(input)
        val status = reply.long(2) ?: STATUS_OK.toLong()
        if (status != STATUS_OK.toLong()) throw IOException("The TV refused pairing (status $status).")
        if (!reply.has(field)) throw IOException("Unexpected reply from the TV.")
        return reply
    }

    private companion object {
        const val STATUS_OK = 200
        const val ENCODING_HEX = 3
        const val CODE_LENGTH = 6
        const val ROLE_INPUT = 1
        const val STEP_TIMEOUT_MS = 10_000L

        /** Unsigned big-endian bytes of the number's hex form, as the TV computes them. */
        fun hexBytes(n: BigInteger): ByteArray {
            var hex = n.toString(16)
            if (hex.length % 2 == 1) hex = "0$hex"
            return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        fun pad(b: ByteArray, size: Int): ByteArray = if (b.size >= size) b else ByteArray(size - b.size) + b
    }
}

/** The remote-control connection on port 6466. Answers the TV's keep-alive pings in the background. */
private class RemoteConnection(private val socket: SSLSocket, private val scope: CoroutineScope) {
    private val input = socket.inputStream
    private val output = socket.outputStream
    private val ready = CompletableDeferred<Unit>()
    private val writeLock = Any()

    @Volatile var isOpen = true
        private set

    suspend fun handshake() {
        scope.launch { readLoop() }
        try {
            withTimeout(HANDSHAKE_TIMEOUT_MS) { ready.await() }
        } catch (e: CancellationException) {
            close()
            if (e is kotlinx.coroutines.TimeoutCancellationException) {
                throw TvException(Kind.NOT_PAIRED, "The TV didn't accept this phone. Pair again.", e)
            }
            throw e
        } catch (e: Exception) {
            close()
            throw TvException(Kind.NOT_PAIRED, "The TV didn't accept this phone. Pair again.", e)
        }
    }

    fun sendKey(code: Int) {
        write { message(10) { int(1, code); int(2, DIRECTION_SHORT) } }
    }

    private fun readLoop() {
        try {
            while (isOpen) {
                val msg = ProtoMessage.readFramed(input)
                when {
                    msg.has(1) -> write {
                        message(1) {
                            int(1, FEATURES)
                            message(2) {
                                string(1, "Couch Remote")
                                string(2, "aislopworks")
                                int(3, 1)
                                string(4, "1")
                                string(5, "io.github.aislopworks.tvremote")
                                string(6, "1.0")
                            }
                        }
                    }
                    msg.has(2) -> {
                        write { message(2) { int(1, FEATURES) } }
                        ready.complete(Unit)
                    }
                    msg.has(8) -> {
                        val value = msg.message(8)?.long(1) ?: 0
                        write { message(9) { int(1, value) } }
                    }
                    msg.has(3) -> throw IOException("The TV reported an error.")
                }
            }
        } catch (e: Exception) {
            ready.completeExceptionally(e)
        } finally {
            close()
        }
    }

    private fun write(build: ProtoWriter.() -> Unit) {
        try {
            synchronized(writeLock) {
                output.write(ProtoWriter.frame(ProtoWriter().apply(build).toByteArray()))
                output.flush()
            }
        } catch (e: IOException) {
            close()
            throw TvException(Kind.UNREACHABLE, "Lost the connection to the TV.", e)
        }
    }

    fun close() {
        isOpen = false
        runCatching { socket.close() }
    }

    private companion object {
        const val FEATURES = 622
        const val DIRECTION_SHORT = 3
        const val HANDSHAKE_TIMEOUT_MS = 6_000L
    }
}
