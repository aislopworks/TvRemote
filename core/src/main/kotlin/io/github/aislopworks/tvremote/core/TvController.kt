package io.github.aislopworks.tvremote.core

import java.io.Closeable
import java.io.IOException

/**
 * Talks to one TV. Implementations are safe to call from any coroutine and hold network
 * resources (sockets), so callers must [close] them when the remote screen goes away.
 */
interface TvController : Closeable {
    val device: TvDevice

    /** Keys this TV understands. The remote screen hides or disables the others. */
    val supportedKeys: Set<RemoteKey>

    /**
     * Pairs with the TV, or checks that saved credentials still work.
     * Pass [pin] only after a previous call returned [PairResult.PinRequired].
     */
    suspend fun pair(pin: String? = null): PairResult

    /** Sends one key press. Throws [TvException] when the TV can't be reached or refuses it. */
    suspend fun send(key: RemoteKey)

    /**
     * Renews expiring credentials while they still work, so the user doesn't have to pair again.
     * Returns the device with new credentials to save, or null if nothing changed.
     */
    suspend fun refreshCredentials(): TvDevice? = null

    /** Releases sockets. Safe to call more than once. */
    override fun close() {}
}

sealed interface PairResult {
    /** Pairing worked. [device] holds the updated credentials and must be saved. */
    data class Paired(val device: TvDevice) : PairResult

    /** The TV is showing a PIN on screen. Call [TvController.pair] again with it. */
    data object PinRequired : PairResult

    data class Failed(val reason: String) : PairResult
}

class TvException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    enum class Kind {
        /** The TV is off, asleep or on another network. */
        UNREACHABLE,

        /** Credentials are missing, wrong or expired. Pair again. */
        NOT_PAIRED,

        /** This TV has no such button. */
        UNSUPPORTED,

        /** The TV answered but refused the command. */
        REJECTED,
    }
}
