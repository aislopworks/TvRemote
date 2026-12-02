package io.github.aislopworks.tvremote.core

import kotlinx.serialization.Serializable

@Serializable
enum class TvBrand(val displayName: String, val isBeta: Boolean) {
    SONY("Sony Bravia", isBeta = false),
    ROKU("Roku", isBeta = true),
    LG("LG webOS", isBeta = true),
    SAMSUNG("Samsung (2016+)", isBeta = true),
}

/**
 * A TV the user has added. Holds everything needed to talk to it again later,
 * including credentials, so it must only ever be stored encrypted.
 */
@Serializable
data class TvDevice(
    val id: String,
    val name: String,
    val host: String,
    val brand: TvBrand,
    /** Used to wake the TV with a Wake-on-LAN packet when it is in standby. */
    val macAddress: String? = null,
    /** Sony only: the pre-shared key typed into the TV's settings. */
    val preSharedKey: String? = null,
    /** Sony auth cookie, LG client key or Samsung token, saved after pairing. */
    val authToken: String? = null,
) {
    override fun toString(): String =
        "TvDevice(id=$id, name=$name, host=$host, brand=$brand, mac=${macAddress != null}, " +
            "psk=${preSharedKey != null}, token=${authToken != null})"
}
