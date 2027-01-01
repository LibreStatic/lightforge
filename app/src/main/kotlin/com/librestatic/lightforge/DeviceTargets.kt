package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.selection.SelectionReducer
import com.librestatic.lightforge.core.selection.SelectionSpec

/** What of a selection may be given to Android, to an album of the device, or to anything that needs the file here. */
internal fun Collection<MediaKey>.keysOnThisDevice(): List<MediaKey> = filter { it.isOnDevice }

/** The items the private album may take in: it copies the file, and then asks Android to delete the original. */
internal fun Collection<TimelineMedia>.itemsOnThisDevice(): List<TimelineMedia> = filter { it.key.isOnDevice }

/**
 * What is picked that Android can act on, in the order it was picked. Only what Android is known to have gets in, whoever
 * adds it: any other number could be the one of another photo, on the device.
 */
internal class DeviceTargets {
    private val targets = LinkedHashMap<MediaKey, MediaActionTarget>()

    val values: Collection<MediaActionTarget>
        get() = targets.values

    operator fun get(key: MediaKey): MediaActionTarget? = targets[key]

    operator fun set(key: MediaKey, target: MediaActionTarget) {
        if (key.isOnDevice && target.key.isOnDevice) targets[key] = target
    }

    fun remove(key: MediaKey) {
        targets.remove(key)
    }

    fun clear() = targets.clear()
}

/** How many of the selected items are here, and how many on a server, where trash, moves and changes do not reach. */
internal data class SelectionPlaces(val onDevice: Int = 0, val onServers: Int = 0)

/** Of [count] items, [onServers] are on servers when everything that is shown is selected. */
internal fun SelectionSpec.places(count: Long, onServers: Long = 0): SelectionPlaces = when (this) {
    is SelectionSpec.Explicit -> keys.count { !it.isOnDevice }.let { SelectionPlaces(keys.size - it, it) }
    is SelectionSpec.QueryAll -> SelectionPlaces(count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
    is SelectionSpec.Everywhere ->
        SelectionPlaces((count - onServers).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), onServers.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
}

/** What stays selected once something was done to the items of the device. [shown] are all the ones of servers in the list. */
internal fun SelectionSpec.onServersOnly(shown: List<MediaKey> = emptyList()): SelectionSpec.Explicit =
    SelectionSpec.explicit(
        when (this) {
            is SelectionSpec.Explicit -> keys.filterNot { it.isOnDevice }
            is SelectionSpec.QueryAll -> emptyList()
            is SelectionSpec.Everywhere -> shown.filter { it.isServer && it !in serverExclusions }
        },
    )

/** What Android is asked about for [selected]; null when none of it is here, and then nothing is asked. */
internal fun DeviceTargets.requestFor(selected: SelectionSpec.Explicit): List<MediaActionTarget>? =
    selected.keys.mapNotNull(::get).takeIf { it.isNotEmpty() }
