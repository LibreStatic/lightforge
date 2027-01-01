package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.AudioCheckpointEntity
import com.librestatic.lightforge.core.database.AudioDao
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.undatedPlaceMillis
import com.librestatic.lightforge.core.mediastore.AudioStoreRecord
import com.librestatic.lightforge.core.mediastore.AudioStoreSource
import com.librestatic.lightforge.core.mediastore.VolumeGeneration
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface AudioSyncResult {
    /** [failures] holds the volumes that could not be read; the others are up to date. */
    data class Complete(val changedItems: Int, val failures: Map<String, Exception> = emptyMap()) : AudioSyncResult

    /** The audio permission is off: what was indexed is hidden until it is given again. */
    data object NoAccess : AudioSyncResult
}

/**
 * Keeps audio_items equal to what MediaStore lists, apart from photos and videos: its own permission, its own
 * checkpoint and its own lock, so a library whose photos are not allowed can still list its audio.
 *
 * Nothing the person decided lives in the index, so a file MediaStore no longer lists is dropped. That is only
 * trusted while the permission is on: without it MediaStore answers with this app's own files instead of failing.
 */
class AudioSynchronizer(
    private val source: AudioStoreSource,
    private val dao: AudioDao,
    private val canReadAudio: () -> Boolean,
    private val volumes: () -> List<VolumeGeneration>,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val pageSize: Int = 500,
) {
    init { require(pageSize in 1..1_000) }

    private val mutex = Mutex()

    suspend fun sync(): AudioSyncResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                requireAccess()
                val connected = volumes()
                var changed = hideDisconnected(connected.mapTo(HashSet()) { it.volumeName })
                val failures = LinkedHashMap<String, Exception>()
                for (volume in connected) try {
                    changed += syncVolume(volume)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (lost: AccessLost) {
                    throw lost
                } catch (failure: Exception) {
                    // A refusal while the permission is off is the permission, not the volume.
                    requireAccess()
                    failures[volume.volumeName] = failure
                }
                AudioSyncResult.Complete(changed, failures)
            } catch (_: AccessLost) {
                dao.checkpoints().forEach { dao.hideVolume(it.volumeName, ScanState.PausedPermission.name) }
                AudioSyncResult.NoAccess
            }
        }
    }

    private suspend fun hideDisconnected(connected: Set<String>): Int {
        // An empty answer means storage as a whole is not ready, not that every volume was taken out.
        if (connected.isEmpty()) return 0
        return dao.checkpoints().filter { it.volumeName !in connected }
            .sumOf { dao.hideVolume(it.volumeName, ScanState.Disconnected.name) }
    }

    private suspend fun syncVolume(volume: VolumeGeneration): Int {
        val version = volume.providerVersion + IndexVersion
        val checkpoint = dao.checkpoint(volume.volumeName)
        if (checkpoint == null || checkpoint.scanState != ScanState.Complete.name ||
            checkpoint.providerVersion != version || volume.generation < checkpoint.generation
        ) return scan(volume, version, checkpoint)

        var changed = 0
        if (volume.generation != checkpoint.generation) {
            changed += readChanges(volume, checkpoint)
            dao.upsertCheckpoint(checkpoint.copy(generation = volume.generation, lastSuccessfulSyncMillis = nowMillis()))
        }
        // Deletions leave no trace in the generations, and comparing the ids costs next to nothing.
        val listed = listIds(volume.volumeName)
        val indexed = dao.ids(volume.volumeName)
        val listedSet = listed.toHashSet()
        val gone = indexed.filterNot { it in listedSet }
        gone.chunked(DeleteBatch).forEach { changed += dao.deleteIds(volume.volumeName, it) }
        val indexedSet = indexed.toHashSet()
        return if (listed.all { it in indexedSet }) changed else changed + scan(volume, version, null)
    }

    /** Everything after the checkpoint, without an upper bound: a row that changes meanwhile is read once more. */
    private suspend fun readChanges(volume: VolumeGeneration, checkpoint: AudioCheckpointEntity): Int {
        var generation = checkpoint.generation
        // Rows of the checkpoint's own generation are in the index already.
        var id = Long.MAX_VALUE
        var changed = 0
        while (true) {
            val page = read { source.readGenerationPage(volume.volumeName, generation, id, pageSize) }
            val last = page.lastOrNull() ?: return changed
            check(last.generationModified > generation || last.generationModified == generation && last.key.mediaStoreId > id) {
                "MediaStore audio generation page did not advance"
            }
            generation = last.generationModified
            id = last.key.mediaStoreId
            dao.upsertItems(page.map { it.toEntity(scanId = 0) })
            changed += page.size
        }
    }

    private suspend fun scan(volume: VolumeGeneration, version: String, existing: AudioCheckpointEntity?): Int {
        // A resumed scan keeps its first generation, so what changed since is read by the next delta.
        var checkpoint = existing?.takeIf {
            it.scanState == ScanState.Running.name && it.activeScanId != null && it.providerVersion == version &&
                it.generation <= volume.generation
        } ?: AudioCheckpointEntity(
            volumeName = volume.volumeName,
            providerVersion = version,
            generation = volume.generation,
            lastScannedId = -1,
            activeScanId = nowMillis(),
            scanState = ScanState.Running.name,
            lastSuccessfulSyncMillis = null,
        )
        val scanId = requireNotNull(checkpoint.activeScanId)
        var changed = 0
        while (true) {
            val page = read { source.readIdPage(volume.volumeName, checkpoint.lastScannedId, pageSize) }
            val last = page.lastOrNull() ?: break
            check(last.key.mediaStoreId > checkpoint.lastScannedId) { "MediaStore audio page did not advance" }
            checkpoint = checkpoint.copy(lastScannedId = last.key.mediaStoreId)
            dao.commitPage(page.map { it.toEntity(scanId) }, checkpoint)
            changed += page.size
        }
        return changed + dao.completeScan(
            checkpoint.copy(
                scanState = ScanState.Complete.name,
                activeScanId = null,
                lastSuccessfulSyncMillis = nowMillis(),
            ),
            scanId,
        )
    }

    private suspend fun listIds(volumeName: String): List<Long> = buildList {
        var after = -1L
        while (true) {
            val ids = read { source.readIdsOnly(volumeName, after, IdPageSize) }
            if (ids.isEmpty()) break
            check(ids.last() > after) { "MediaStore audio id page did not advance" }
            after = ids.last()
            ids.forEach(::add)
        }
    }

    /** One read with the permission checked before and after it, so that its answer can be trusted. */
    private suspend fun <T> read(block: () -> T): T {
        coroutineContext.ensureActive()
        requireAccess()
        return block().also { requireAccess() }
    }

    private fun requireAccess() { if (!canReadAudio()) throw AccessLost() }

    private class AccessLost : Exception()

    private companion object {
        /** Raise it when a new column or kind rule has to reach the files already indexed. */
        const val IndexVersion = "+audio1"
        const val IdPageSize = 5_000
        const val DeleteBatch = 500
    }
}

private fun AudioStoreRecord.toEntity(scanId: Long) = AudioItemEntity(
    volumeName = key.volumeName,
    mediaStoreId = key.mediaStoreId,
    kind = kind.key,
    mimeType = mimeType,
    displayName = displayName,
    title = title,
    artist = artist,
    album = album,
    albumId = albumId,
    trackNumber = trackNumber,
    sizeBytes = sizeBytes,
    durationMillis = durationMillis,
    dateTakenMillis = dateTakenMillis,
    dateAddedSeconds = dateAddedSeconds,
    dateModifiedSeconds = dateModifiedSeconds,
    timelineSortMillis = dateTakenMillis ?: undatedPlaceMillis(dateAddedSeconds, dateModifiedSeconds),
    generationAdded = generationAdded,
    generationModified = generationModified,
    bucketId = bucketId,
    bucketDisplayName = bucketDisplayName,
    relativePath = relativePath,
    isFavorite = isFavorite,
    isTrashed = isTrashed,
    dateExpiresSeconds = dateExpiresSeconds,
    isAccessible = true,
    lastSeenScanId = scanId,
)
