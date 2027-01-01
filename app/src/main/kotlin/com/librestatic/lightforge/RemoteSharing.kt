package com.librestatic.lightforge

import com.librestatic.lightforge.feature.remotealbums.isAudio
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef

/** What another app receives of one file. */
internal data class SharedCopy<Address>(val address: Address, val mimeType: String)

/**
 * Photos and videos of servers for other apps, as the ones of the device: without the place where they were taken
 * when the setting of the app says so, or when the person asks for it. One that cannot be cleaned is not shared.
 * Audio goes as it is, as the one of the device does.
 */
internal class RemoteSharing<Address>(
    private val withoutLocation: suspend () -> Boolean,
    private val original: (RemoteMediaRef) -> SharedCopy<Address>,
    private val clean: suspend (RemoteMediaRef) -> SharedCopy<Address>,
) {
    suspend fun copies(refs: List<RemoteMediaRef>, askedWithout: Boolean): List<SharedCopy<Address>> {
        val without = askedWithout || withoutLocation()
        return refs.map { if (without && !it.isAudio) clean(it) else original(it) }
    }
}
