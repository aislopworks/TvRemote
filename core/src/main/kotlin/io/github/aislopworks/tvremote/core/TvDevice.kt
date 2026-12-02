package io.github.aislopworks.tvremote.core

import kotlinx.serialization.Serializable

@Serializable
enum class TvBrand(val displayName: String, val isBeta: Boolean) {
    SONY("Sony Bravia", isBeta = false),
    ANDROID_TV("Android TV / Google TV", isBeta = true),
    ROKU("Roku", isBeta = true),
    LG("LG webOS", isBeta = true),
    SAMSUNG("Samsung (2016+)", isBeta = true),
}

/**
 * A TV that was found on the network but that this app can't control, so the user isn't left
 * wondering why it won't connect.
 */
enum class UnsupportedBrand(val displayName: String, val reason: String) {
    HISENSE_VIDAA(
        "Hisense (VIDAA)",
        "Hisense's VIDAA TVs only accept Hisense's own RemoteNOW app. A Google TV streaming stick plugged into it would work with this app.",
    ),
    VIZIO(
        "Vizio",
        "Vizio's SmartCast TVs need a code from the TV that only Vizio's own app can complete. A Google TV streaming stick would work with this app.",
    ),
    PANASONIC("Panasonic", "Panasonic's My Home Screen TVs aren't supported yet."),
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
