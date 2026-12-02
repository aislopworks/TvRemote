package io.github.aislopworks.tvremote.core

/** Every button the remote screen can show. Each brand maps these to its own command names. */
enum class RemoteKey {
    POWER,
    VOLUME_UP,
    VOLUME_DOWN,
    MUTE,
    CHANNEL_UP,
    CHANNEL_DOWN,
    UP,
    DOWN,
    LEFT,
    RIGHT,
    OK,
    BACK,
    HOME,
    INPUT,
    MENU,
    GUIDE,
    INFO,
    EXIT,
    PLAY,
    PAUSE,
    STOP,
    REWIND,
    FAST_FORWARD,
    NUM_0,
    NUM_1,
    NUM_2,
    NUM_3,
    NUM_4,
    NUM_5,
    NUM_6,
    NUM_7,
    NUM_8,
    NUM_9;

    /** The digit for number keys, or null for every other key. */
    val digit: Int?
        get() = if (ordinal in NUM_0.ordinal..NUM_9.ordinal) ordinal - NUM_0.ordinal else null

    companion object {
        fun number(digit: Int): RemoteKey {
            require(digit in 0..9) { "digit must be 0..9, was $digit" }
            return entries[NUM_0.ordinal + digit]
        }
    }
}
