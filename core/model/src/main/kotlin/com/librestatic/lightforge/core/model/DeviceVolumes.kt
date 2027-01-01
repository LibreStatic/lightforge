package com.librestatic.lightforge.core.model

/** The volumes of MediaStore that are here now: the storage of the device, and any card or drive that is connected. */
object DeviceVolumes {
    const val Primary = "external_primary"

    private class Known(val names: Set<String>, val atNanos: Long)

    @Volatile private var source: (() -> Set<String>)? = null
    @Volatile private var known: Known? = null

    /** [names] asks Android. Until this is called, only [Primary] is known to be of the device. */
    fun install(names: (() -> Set<String>)?) {
        source = names
        known = null
    }

    /**
     * Whether [volumeName] is a volume Android has now. This is a list of what is allowed, not of what is not: the name of
     * a server, and any kind of place the app may have some day, is refused without having to be listed here.
     */
    operator fun contains(volumeName: String): Boolean {
        if (volumeName == Primary) return true
        val ask = source ?: return false
        val now = System.nanoTime()
        val fresh = known?.takeIf { now - it.atNanos < MaxAgeNanos }
            ?: Known(runCatching(ask).getOrDefault(emptySet()), now).also { known = it }
        return volumeName in fresh.names
    }

    // A long selection asks once for each of its items, and drawing a grid does too.
    private const val MaxAgeNanos = 1_000_000_000L
}

/**
 * Whether Android has this item. Nothing else may get into what Android is asked to trash, delete, move or change: the
 * request goes by the number, which could be the one of another photo. Not the opposite of [isServer], which only names
 * the items of the table of server photos.
 */
val MediaKey.isOnDevice: Boolean
    get() = volumeName in DeviceVolumes
