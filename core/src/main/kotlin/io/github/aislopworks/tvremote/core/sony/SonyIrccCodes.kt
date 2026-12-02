package io.github.aislopworks.tvremote.core.sony

import io.github.aislopworks.tvremote.core.RemoteKey

/**
 * IRCC command names for each key, best match first. The TV publishes its own list
 * (getRemoteControllerInfo), so these names are looked up there first. The built-in codes
 * are the standard Bravia IRCC values and are only used when the TV's list can't be read.
 */
internal object SonyIrccCodes {

    val namesByKey: Map<RemoteKey, List<String>> = mapOf(
        RemoteKey.POWER to listOf("TvPower", "Power"),
        RemoteKey.VOLUME_UP to listOf("VolumeUp"),
        RemoteKey.VOLUME_DOWN to listOf("VolumeDown"),
        RemoteKey.MUTE to listOf("Mute"),
        RemoteKey.CHANNEL_UP to listOf("ChannelUp"),
        RemoteKey.CHANNEL_DOWN to listOf("ChannelDown"),
        RemoteKey.UP to listOf("Up"),
        RemoteKey.DOWN to listOf("Down"),
        RemoteKey.LEFT to listOf("Left"),
        RemoteKey.RIGHT to listOf("Right"),
        RemoteKey.OK to listOf("Confirm", "DpadCenter"),
        RemoteKey.BACK to listOf("Return", "Back"),
        RemoteKey.HOME to listOf("Home"),
        RemoteKey.INPUT to listOf("Input"),
        RemoteKey.MENU to listOf("Options", "ActionMenu"),
        RemoteKey.GUIDE to listOf("GGuide", "EPG", "Guide"),
        RemoteKey.INFO to listOf("Display"),
        RemoteKey.EXIT to listOf("Exit"),
        RemoteKey.PLAY to listOf("Play"),
        RemoteKey.PAUSE to listOf("Pause"),
        RemoteKey.STOP to listOf("Stop"),
        RemoteKey.REWIND to listOf("Rewind"),
        RemoteKey.FAST_FORWARD to listOf("Forward"),
    ) + (0..9).associate { RemoteKey.number(it) to listOf("Num$it") }

    const val POWER_OFF = "PowerOff"
    const val WAKE_UP = "WakeUp"

    val builtIn: Map<String, String> = mapOf(
        "Num1" to "AAAAAQAAAAEAAAAAAw==",
        "Num2" to "AAAAAQAAAAEAAAABAw==",
        "Num3" to "AAAAAQAAAAEAAAACAw==",
        "Num4" to "AAAAAQAAAAEAAAADAw==",
        "Num5" to "AAAAAQAAAAEAAAAEAw==",
        "Num6" to "AAAAAQAAAAEAAAAFAw==",
        "Num7" to "AAAAAQAAAAEAAAAGAw==",
        "Num8" to "AAAAAQAAAAEAAAAHAw==",
        "Num9" to "AAAAAQAAAAEAAAAIAw==",
        "Num0" to "AAAAAQAAAAEAAAAJAw==",
        "ChannelUp" to "AAAAAQAAAAEAAAAQAw==",
        "ChannelDown" to "AAAAAQAAAAEAAAARAw==",
        "VolumeUp" to "AAAAAQAAAAEAAAASAw==",
        "VolumeDown" to "AAAAAQAAAAEAAAATAw==",
        "Mute" to "AAAAAQAAAAEAAAAUAw==",
        "TvPower" to "AAAAAQAAAAEAAAAVAw==",
        "Input" to "AAAAAQAAAAEAAAAlAw==",
        "WakeUp" to "AAAAAQAAAAEAAAAuAw==",
        "PowerOff" to "AAAAAQAAAAEAAAAvAw==",
        "Right" to "AAAAAQAAAAEAAAAzAw==",
        "Left" to "AAAAAQAAAAEAAAA0Aw==",
        "Display" to "AAAAAQAAAAEAAAA6Aw==",
        "GGuide" to "AAAAAQAAAAEAAAAOAw==",
        "Home" to "AAAAAQAAAAEAAABgAw==",
        "Exit" to "AAAAAQAAAAEAAABjAw==",
        "Confirm" to "AAAAAQAAAAEAAABlAw==",
        "Up" to "AAAAAQAAAAEAAAB0Aw==",
        "Down" to "AAAAAQAAAAEAAAB1Aw==",
        "Stop" to "AAAAAgAAAJcAAAAYAw==",
        "Pause" to "AAAAAgAAAJcAAAAZAw==",
        "Play" to "AAAAAgAAAJcAAAAaAw==",
        "Rewind" to "AAAAAgAAAJcAAAAbAw==",
        "Forward" to "AAAAAgAAAJcAAAAcAw==",
        "Return" to "AAAAAgAAAJcAAAAjAw==",
        "Options" to "AAAAAgAAAJcAAAA2Aw==",
    )
}
