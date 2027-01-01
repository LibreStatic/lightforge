package com.librestatic.lightforge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.librestatic.lightforge.core.data.IncrementalMediaSynchronizer
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.feature.collections.SavedCollections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** The storage volumes that are connected now; empty when the system cannot tell. */
internal fun connectedVolumeNames(context: Context): Set<String> =
    runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())

/** Hides what is on cards and drives that are not connected; the next library check repeats it if this fails. */
internal suspend fun IncrementalMediaSynchronizer.hideDisconnectedVolumes(context: Context) {
    try {
        hideDisconnectedVolumes(connectedVolumeNames(context))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w("ConnectedVolumes", "Could not check the connected storage", failure)
    }
}

/** Emits each time a card or drive is connected or taken out. MediaStore does not always announce it. */
internal fun volumeChanges(context: Context): Flow<Unit> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(Unit)
        }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_MEDIA_MOUNTED)
        addAction(Intent.ACTION_MEDIA_UNMOUNTED)
        addAction(Intent.ACTION_MEDIA_EJECT)
        addAction(Intent.ACTION_MEDIA_REMOVED)
        addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
        addDataScheme("file")
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    awaitClose { context.unregisterReceiver(receiver) }
}.conflate()

/** The saved top of Photos without the items of a card or drive that is not connected now. */
internal fun SavedPhotos.onConnected(connectedVolumes: () -> Set<String>): SavedPhotos {
    val shown = volumeFilter(
        rows.mapNotNull { (it as? TimelineEntry.Media)?.value?.key?.volumeName } + highlights.map { it.cover.key.volumeName },
        connectedVolumes,
    ) ?: return this
    val kept = ArrayList<TimelineEntry>(rows.size)
    var header: TimelineEntry? = null
    var dropped = false
    for (row in rows) {
        if (row !is TimelineEntry.Media) {
            header = row
        } else if (shown(row.value.key.volumeName)) {
            // A day keeps its header only while something of that day is left.
            header?.let(kept::add)
            header = null
            kept += row
        } else {
            dropped = true
        }
    }
    return copy(
        rows = if (dropped) kept else rows,
        // The saved counts include the missing items and cannot be split; the library counts again right away.
        days = if (dropped) null else days,
        highlights = highlights.filter { shown(it.cover.key.volumeName) },
    )
}

/** The saved Collections page with the folders of a drive that is not connected marked as unavailable. */
internal fun SavedCollections.onConnected(connectedVolumes: () -> Set<String>): SavedCollections {
    val shown = volumeFilter(physicalAlbums.mapNotNull { it.volumeName() }, connectedVolumes) ?: return this
    return copy(
        physicalAlbums = physicalAlbums.map { album ->
            val volume = album.volumeName()
            if (volume == null || shown(volume)) album else album.copy(availability = AlbumAvailability.VolumeUnavailable)
        },
    )
}

private fun AlbumSummary.volumeName(): String? = (key as? AlbumKey.Physical)?.volumeName

/** Null when nothing can be missing, so the system is only asked when something is on a card or drive. */
private fun volumeFilter(volumes: List<String>, connectedVolumes: () -> Set<String>): ((String) -> Boolean)? {
    if (volumes.all { it == MediaStore.VOLUME_EXTERNAL_PRIMARY || it == ServerVolume }) return null
    val connected = connectedVolumes()
    if (connected.isEmpty()) return null
    return { it in connected || it == ServerVolume }
}
