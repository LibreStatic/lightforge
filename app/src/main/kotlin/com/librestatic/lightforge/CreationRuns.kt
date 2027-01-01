package com.librestatic.lightforge

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.librestatic.lightforge.core.database.PendingOperationEntity
import com.librestatic.lightforge.core.database.PendingOperationsDatabase
import com.librestatic.lightforge.core.editing.video.MemoryVideoExporter
import com.librestatic.lightforge.core.editing.video.MemoryVideoProgress
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.ResumableMediaPublisher
import com.librestatic.lightforge.core.mediastore.deleteHiddenRows
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.work.WorkFailure
import com.librestatic.lightforge.core.model.work.workFailureOf
import com.librestatic.lightforge.feature.collage.CreationCollageExporter
import com.librestatic.lightforge.feature.collage.CreationCollageOrder
import com.librestatic.lightforge.feature.collage.CreationExport
import com.librestatic.lightforge.feature.collage.CreationExportHost
import com.librestatic.lightforge.feature.collage.CreationGifExporter
import com.librestatic.lightforge.feature.collage.CreationGifOrder
import com.librestatic.lightforge.feature.collage.CreationOrder
import com.librestatic.lightforge.feature.collage.CreationWork
import com.librestatic.lightforge.feature.collage.discardUnfinished
import com.librestatic.lightforge.feature.collage.makeAgain
import com.librestatic.lightforge.feature.videoeditor.MemoryVideoExportHost
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class CreationKind(val work: PendingWorkKind) {
    Gif(PendingWorkKind.Gif),
    Collage(PendingWorkKind.Collage),
    MemoryVideo(PendingWorkKind.MemoryVideo),
}

/** A photo a creation is made of, and the version of it that was picked. */
private class Photo(val uri: Uri, val modified: Long?)

private fun CreationOrder.sources(): List<Photo> = when (this) {
    is CreationGifOrder -> request.sources.map { Photo(it.uri, it.expectedGeneration) }
    is CreationCollageOrder -> sources.map { Photo(it.uri, it.expectedGeneration) }
}

private fun MemoryVideoRequest.photos(): List<Photo> = sources.map { Photo(it.uri, it.expectedGeneration) }

private fun CreationOrder.withPhotosAsTheyAre(): CreationOrder = when (this) {
    is CreationGifOrder -> copy(
        request = request.copy(sources = request.sources.map { it.copy(expectedGeneration = null, expectedGenerationAdded = null) }),
    )
    is CreationCollageOrder -> copy(sources = sources.map { it.copy(expectedGeneration = null, expectedGenerationAdded = null) })
}

private fun MemoryVideoRequest.withPhotosAsTheyAre(): MemoryVideoRequest =
    copy(sources = sources.map { it.copy(expectedGeneration = null, expectedGenerationAdded = null) })

/** One creation being made. It shows outside its screen only once [inBackground]. */
internal data class CreationRun(
    val id: Long,
    val kind: CreationKind,
    val percent: Int? = null,
    val inBackground: Boolean = false,
    val uri: Uri? = null,
) {
    val ended: Boolean get() = uri != null
}

/**
 * The GIFs, collages and memory videos being made. It belongs to the process and not to a screen, so leaving the
 * screen does not stop them, and each one is written down so the next launch goes on with it if the app is closed first.
 * One that cannot be made for a real reason stays written down and waits in [PendingWork.stopped].
 */
internal class CreationRuns private constructor(private val context: Context) : CreationExportHost, MemoryVideoExportHost {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dao by lazy { PendingOperationsDatabase.open(context).operations() }
    private val mutableRuns = MutableStateFlow<List<CreationRun>>(emptyList())
    val runs = mutableRuns.asStateFlow()
    private val mutableLeft = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Someone left the screen of a creation that goes on; what was picked for it is no longer needed. */
    val left = mutableLeft.asSharedFlow()
    private val recovered = AtomicBoolean()
    private var memoryVideoId: Long? = null
    private val pendingWork = PendingWork.of(context)

    override fun started(export: CreationExport) {
        val order = export.order
        val id = idOf(order.sessionId)
        val kind = if (order is CreationGifOrder) CreationKind.Gif else CreationKind.Collage
        mutableRuns.update { runs -> runs.filterNot { it.id == id } + CreationRun(id, kind) }
        val key = keyOf(kind, id)
        scope.launch {
            // The person asked for it on its screen, whatever happened to an earlier try.
            pendingWork.retry(key)
            var cancelled = false
            val made = attempt("make") {
                pendingWork.run(key, progressOf(order)) {
                    note(id, kind, CreationOrderCodec.encode(order), CreationOrderCodec.firstSource(order))
                    val watching = launch { export.percent.collect { percent -> change(id) { it.copy(percent = percent) } } }
                    val end = export.end()
                    watching.cancel()
                    cancelled = end.cancelled
                    // While its screen is there, that is where it says how it went.
                    if (!isInBackground(id)) return@run null
                    if (end.uri != null || end.cancelled) attempt("close") { export.close() }
                    // The screen that was making it can go away with the whole activity; then it is made from here.
                    end.uri ?: if (end.cancelled) null else makeAgain(order)
                }
            }
            val uri = made.getOrNull()
            when {
                uri != null -> finish(id, uri)
                made.isSuccess -> {
                    forget(id)
                    if (cancelled) withContext(Dispatchers.IO) { CreationWork.forget(context, order.sessionId) }
                }
                else -> stop(id, kind, order.sources(), checkNotNull(made.exceptionOrNull()))
            }
        }
    }

    override fun leave(sessionId: String): Boolean = moveToBackground(idOf(sessionId))

    override fun leave(): Boolean = memoryVideoId?.let(::moveToBackground) == true

    override suspend fun export(request: MemoryVideoRequest, onProgress: (MemoryVideoProgress) -> Unit): Uri {
        val id = idOf(UUID.randomUUID().toString())
        val progress = MutableStateFlow<MemoryVideoProgress?>(null)
        mutableRuns.update { it + CreationRun(id, CreationKind.MemoryVideo) }
        memoryVideoId = id
        val key = keyOf(CreationKind.MemoryVideo, id)
        val work = scope.async {
            pendingWork.run(key) {
                note(id, CreationKind.MemoryVideo, CreationOrderCodec.encode(request), request.sources.first().uri)
                makeMemoryVideo(id, request) { update ->
                    progress.value = update
                    change(id) { it.copy(percent = update.percent) }
                }
            }
        }
        scope.launch {
            val made = attempt("create") { work.await() }
            val uri = made.getOrNull()
            when {
                !isInBackground(id) || work.isCancelled && made.exceptionOrNull() is CancellationException -> {
                    forget(id)
                    if (uri == null) deleteHiddenVideo(id)
                }
                uri != null -> finish(id, uri)
                else -> stop(id, CreationKind.MemoryVideo, request.photos(), checkNotNull(made.exceptionOrNull()))
            }
        }
        return try {
            coroutineScope {
                val watching = launch { progress.filterNotNull().collect { onProgress(it) } }
                try { work.await() } finally { watching.cancel() }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw timeout
        } catch (cancelled: CancellationException) {
            if (!isInBackground(id)) work.cancel()
            throw cancelled
        }
    }

    /**
     * Goes on with what was cut short when the app was closed, once per process. [onTaken] hears the draft of each one,
     * so the screen that was making it does not offer to do it as well.
     */
    suspend fun recover(onTaken: (kind: CreationKind, sessionId: String) -> Unit) {
        if (!recovered.compareAndSet(false, true)) return
        val rows = attempt("read") { withContext(Dispatchers.IO) { dao.all() } }.getOrNull() ?: return
        val unfinished = rows.mapNotNull { row -> CreationKind.entries.firstOrNull { it.name == row.kind }?.let { row to it } }
        val sessions = unfinished.mapNotNull { (row, kind) -> orderOf(row, kind)?.let { kind to it.sessionId } }
        withContext(Dispatchers.IO) {
            pendingWork.sweep(CreationKind.entries.mapTo(HashSet()) { it.work }, unfinished.mapTo(HashSet()) { (row, kind) -> keyOf(kind, row.id) })
            CreationWork.sweep(context, sessions.map { it.second })
        }
        sessions.forEach { (kind, session) -> onTaken(kind, session) }
        unfinished.forEach { (row, kind) ->
            if (mutableRuns.value.any { it.id == row.id } || pendingWork.isStopped(keyOf(kind, row.id))) return@forEach
            // In the process scope: closing the screen that asked must not stop it. One at a time, to spare memory.
            scope.launch { goOn(row, kind) }.join()
        }
    }

    /** Another try for one that could not be made, with its photos as they are now. */
    fun retry(id: Long) {
        scope.launch {
            val row = attempt("read") { withContext(Dispatchers.IO) { dao.all().firstOrNull { it.id == id } } }.getOrNull() ?: return@launch
            val kind = CreationKind.entries.firstOrNull { it.name == row.kind } ?: return@launch
            val payload = runCatching {
                if (kind == CreationKind.MemoryVideo) CreationOrderCodec.encode(CreationOrderCodec.decodeMemoryVideo(row.payload).withPhotosAsTheyAre())
                else CreationOrderCodec.encode(CreationOrderCodec.decode(row.payload).withPhotosAsTheyAre())
            }.getOrDefault(row.payload)
            val renewed = row.copy(payload = payload)
            attempt("write down") { withContext(Dispatchers.IO) { dao.put(renewed) } }
            pendingWork.retry(keyOf(kind, id))
            goOn(renewed, kind)
        }
    }

    /** The person does not want it any more. */
    fun discard(id: Long) {
        scope.launch {
            val row = attempt("read") { withContext(Dispatchers.IO) { dao.all().firstOrNull { it.id == id } } }.getOrNull()
            val kind = CreationKind.entries.firstOrNull { it.name == row?.kind }
            withContext(Dispatchers.IO) {
                if (row != null && kind != null) orderOf(row, kind)?.let { order ->
                    attempt("clear") { discardUnfinished(order) }
                    CreationWork.forget(context, order.sessionId)
                }
            }
            if (kind == CreationKind.MemoryVideo) deleteHiddenVideo(id)
            forget(id)
            kind?.let { pendingWork.forget(keyOf(it, id)) }
        }
    }

    private suspend fun goOn(row: PendingOperationEntity, kind: CreationKind) {
        val key = keyOf(kind, row.id)
        mutableRuns.update { runs -> runs.filterNot { it.id == row.id } + CreationRun(row.id, kind, inBackground = true) }
        var photos = emptyList<Photo>()
        val made = attempt("finish") {
            if (kind == CreationKind.MemoryVideo) {
                val request = CreationOrderCodec.decodeMemoryVideo(row.payload)
                photos = request.photos()
                pendingWork.run(key) {
                    makeMemoryVideo(row.id, request) { update -> change(row.id) { it.copy(percent = update.percent) } }
                }
            } else {
                val order = CreationOrderCodec.decode(row.payload)
                photos = order.sources()
                pendingWork.run(key, progressOf(order)) { makeAgain(order) }
            }
        }
        val uri = made.getOrNull()
        if (uri != null) finish(row.id, uri) else stop(row.id, kind, photos, checkNotNull(made.exceptionOrNull()))
    }

    /** Makes the video from the parts that are already there, and adds it to the library once. */
    private suspend fun makeMemoryVideo(
        id: Long,
        request: MemoryVideoRequest,
        onProgress: (MemoryVideoProgress) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val sources = request.sources.map { it.uri } + listOfNotNull(request.music)
        val parts = pendingWork.partial(
            keyOf(CreationKind.MemoryVideo, id),
            CreationOrderCodec.encode(request) + sources.joinToString("") { "\n" + sourceSignature(context, it) },
        )
        val video = MemoryVideoExporter(context).render(request, parts, pendingWork::ensureSpace, onProgress)
        val publisher = ResumableMediaPublisher(context.contentResolver, parts)
        if (!publisher.hasStarted) pendingWork.ensureSpace(video.length())
        publisher.publish(
            video,
            MediaWriteSpec(MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Video, videoName(id) + "mp4", "video/mp4", VideoFolder),
        ).uri
    }

    private suspend fun deleteHiddenVideo(id: Long) = withContext(Dispatchers.IO) {
        attempt("clear") { deleteHiddenRows(context, MediaKind.Video, VideoFolder, videoName(id)) }
    }

    private fun orderOf(row: PendingOperationEntity, kind: CreationKind): CreationOrder? =
        if (kind == CreationKind.MemoryVideo) null else runCatching { CreationOrderCodec.decode(row.payload) }.getOrNull()

    private fun progressOf(order: CreationOrder): () -> Long = { CreationWork.progress(context, order.sessionId) }

    private suspend fun discardUnfinished(order: CreationOrder) = when (order) {
        is CreationGifOrder -> CreationGifExporter(context).discardUnfinished(order.sessionId)
        is CreationCollageOrder -> CreationCollageExporter(context).discardUnfinished(order.sessionId)
    }

    /** It could not be made for a real reason: its parts go, and it waits for the person. */
    private suspend fun stop(id: Long, kind: CreationKind, photos: List<Photo>, failure: Throwable) {
        val reason = withContext(Dispatchers.IO) {
            if (kind == CreationKind.MemoryVideo) deleteHiddenVideo(id)
            photoProblem(photos, failure)
        }
        dismiss(id)
        pendingWork.stop(keyOf(kind, id), kind.work, reason)
    }

    private fun photoProblem(photos: List<Photo>, failure: Throwable): Throwable {
        photos.forEach { photo ->
            val found = withSourceProblem(context, photo.uri, failure)
            if (found !== failure) return found
        }
        val changed = workFailureOf(failure) == WorkFailure.Unknown && photos.any(::hasChanged)
        return if (changed) ExplainedFailure(context.getString(R.string.pending_work_photo_changed), WorkFailure.Unknown, failure) else failure
    }

    private fun hasChanged(photo: Photo): Boolean {
        if (photo.modified == null) return false
        return runCatching {
            context.contentResolver.query(photo.uri, arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED), null, null, null)
                ?.use { it.moveToFirst() && it.getLong(0) != photo.modified }
        }.getOrNull() == true
    }

    fun dismiss(id: Long) = mutableRuns.update { runs -> runs.filterNot { it.id == id } }

    private suspend fun makeAgain(order: CreationOrder): Uri = when (order) {
        is CreationGifOrder -> CreationGifExporter(context).makeAgain(order)
        is CreationCollageOrder -> CreationCollageExporter(context).makeAgain(order)
    }

    private fun moveToBackground(id: Long): Boolean {
        change(id) { it.copy(inBackground = true) }
        return isInBackground(id).also { if (it) mutableLeft.tryEmit(Unit) }
    }

    private fun isInBackground(id: Long) = mutableRuns.value.any { it.id == id && it.inBackground }

    private fun change(id: Long, change: (CreationRun) -> CreationRun) =
        mutableRuns.update { runs -> runs.map { if (it.id == id) change(it) else it } }

    private suspend fun finish(id: Long, uri: Uri) {
        clear(id)
        change(id) { it.copy(uri = uri) }
    }

    private suspend fun forget(id: Long) {
        clear(id)
        dismiss(id)
    }

    private suspend fun clear(id: Long) {
        attempt("clear") { withContext(Dispatchers.IO) { dao.remove(id) } }
        mutableRuns.value.firstOrNull { it.id == id }?.let { pendingWork.forget(keyOf(it.kind, id)) }
    }

    private suspend fun note(id: Long, kind: CreationKind, payload: String, source: Uri) = attempt("write down") {
        withContext(Dispatchers.IO) {
            dao.put(
                PendingOperationEntity(
                    id = id, kind = kind.name, sourceUri = source.toString(), sourceVolume = "", sourceMediaId = 0,
                    payload = payload, createdAtMillis = System.currentTimeMillis(), attempts = 1,
                ),
            )
        }
    }

    /** The reason of a failure also goes to the log. */
    private suspend fun <T> attempt(what: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        // The work was cancelled, not the one waiting for it, unless that one is no longer active either.
        kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.let { if (!it.isActive) throw cancelled }
        Result.failure(cancelled)
    } catch (failure: Throwable) {
        Log.w(Tag, "Could not $what a creation", failure)
        Result.failure(failure)
    }

    companion object {
        private const val Tag = "LightforgeCreations"
        private const val VideoFolder = "Movies/Lightforge/Memories"

        @Volatile private var instance: CreationRuns? = null

        fun of(context: Context): CreationRuns = instance ?: synchronized(this) {
            instance ?: CreationRuns(context.applicationContext).also { instance = it }
        }

        private fun keyOf(kind: CreationKind, id: Long) = kind.work.key(id)

        /** The same name in every run: it is how a file that an earlier one had begun to add is found again. */
        private fun videoName(id: Long) = "Lightforge-memories-${java.lang.Long.toHexString(id)}."

        private fun idOf(sessionId: String): Long =
            UUID.nameUUIDFromBytes(sessionId.toByteArray()).mostSignificantBits
    }
}
