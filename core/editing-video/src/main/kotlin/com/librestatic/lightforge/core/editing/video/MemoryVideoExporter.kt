package com.librestatic.lightforge.core.editing.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** URI plus the indexed generation: replacing an original must never silently change a video. */
data class MemoryVideoSource(
    val uri: Uri,
    val expectedGeneration: Long? = null,
    val expectedGenerationAdded: Long? = null,
)

data class MemoryVideoRequest(
    val sources: List<MemoryVideoSource>,
    val secondsPerPhoto: Int = 3,
    val music: Uri? = null,
) {
    init {
        require(sources.size in 1..120)
        require(secondsPerPhoto in SupportedSecondsPerPhoto)
        require(sources.all { it.uri.scheme in setOf("content", "file") })
        require(music == null || music.scheme in setOf("content", "file"))
    }

    companion object {
        val SupportedSecondsPerPhoto: IntRange = 1..5
    }

    val durationMillis: Long
        get() = sources.size * secondsPerPhoto * 1_000L
}

enum class MemoryVideoPhase {
    Preparing,
    Encoding,
    Publishing,
}

data class MemoryVideoProgress(val phase: MemoryVideoPhase, val percent: Int? = null)

/**
 * Bounded 720p still-image snapshots + local Media3 H.264/AAC composition. Originals are read only.
 * A failing/missing/changed source aborts the entire job, never silently dropping a requested
 * frame. [render] keeps every finished step (the snapshot of each photo, stretches of about ten
 * seconds, the sound) in the directory it is given, so that a run that is cut short goes on from
 * them. [export] makes and publishes a video in one run: its temporary files and its pending
 * MediaStore row are rolled back on error.
 */
@UnstableApi
class MemoryVideoExporter(private val context: Context) {
    private val resolver = context.contentResolver

    /** Makes the video in [partial], whose signature must cover the request, and returns the kept file. */
    suspend fun render(
        request: MemoryVideoRequest,
        partial: PartialWork,
        ensureSpace: (Long) -> Unit = {},
        onProgress: (MemoryVideoProgress) -> Unit = {},
    ): File =
        withContext(Dispatchers.IO) {
            val job = currentCoroutineContext()
            partial.finished(ResultPart)?.let { return@withContext it }
            val alreadyWritten = partial.directory.listFiles().orEmpty().sumOf { it.length() }
            val needed = 2 * request.durationMillis * BytesPerMilli + request.sources.size * SnapshotBytes
            ensureSpace((needed - alreadyWritten).coerceAtLeast(0L))
            val frames =
                request.sources.mapIndexed { index, source ->
                    onProgress(MemoryVideoProgress(MemoryVideoPhase.Preparing, index * 100 / request.sources.size))
                    job.ensureActive()
                    // A kept snapshot is the photo as it was when the video was asked for.
                    partial.part("frame-$index.jpg") { file ->
                        verifyGeneration(source)
                        snapshot(source.uri, file)
                        verifyGeneration(source)
                    }
                }
            val music = request.music?.let { uri -> partial.part("music") { file -> copyMusic(uri, file) } }
            val draft = partial.draft(ResultPart)
            try {
                encodeInStretches(request, partial, frames, music, draft, onProgress)
            } catch (differ: Mp4PartsDifferException) {
                Log.w(Tag, "The stretches do not fit together: making the video in one go", differ)
                encode(request.secondsPerPhoto, frames, music, request.durationMillis, partial.draft(ResultPart)) { percent ->
                    onProgress(MemoryVideoProgress(MemoryVideoPhase.Encoding, percent))
                }
            }
            job.ensureActive()
            validate(draft, request.durationMillis, music != null)
            partial.complete(ResultPart, draft)
        }

    private suspend fun encodeInStretches(
        request: MemoryVideoRequest,
        partial: PartialWork,
        frames: List<File>,
        music: File?,
        output: File,
        onProgress: (MemoryVideoProgress) -> Unit,
    ) {
        val perStretch = (StretchSeconds / request.secondsPerPhoto).coerceAtLeast(1)
        val stretches = frames.chunked(perStretch)
        val sound =
            music?.let {
                val name = "sound.mp4"
                val file = partial.finished(name) ?: partial.draft(name).let { draft ->
                    encode(request.secondsPerPhoto, emptyList(), music, request.durationMillis, draft) {}
                    partial.complete(name, draft)
                }
                Mp4Part(file, 0L)
            }
        val pictures =
            stretches.mapIndexed { index, photos ->
                val name = "video-$index.mp4"
                val done = index * perStretch * 100 / frames.size
                onProgress(MemoryVideoProgress(MemoryVideoPhase.Encoding, done))
                val file = partial.finished(name) ?: partial.draft(name).let { draft ->
                    val length = photos.size * request.secondsPerPhoto * 1_000L
                    encode(request.secondsPerPhoto, photos, null, length, draft) { percent ->
                        onProgress(
                            MemoryVideoProgress(MemoryVideoPhase.Encoding, done + (percent ?: 0) * photos.size / frames.size)
                        )
                    }
                    partial.complete(name, draft)
                }
                Mp4Part(file, index * perStretch * request.secondsPerPhoto * 1_000_000L)
            }
        val job = currentCoroutineContext()
        Mp4Joiner.join(pictures, sound, output) { job.ensureActive() }
    }

    private suspend fun copyMusic(uri: Uri, file: File) {
        val job = currentCoroutineContext()
        resolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    job.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    size += read
                    check(size <= 128L * 1024 * 1024) { "Music exceeds local export limit" }
                    output.write(buffer, 0, read)
                }
            }
        } ?: throw FileNotFoundException("Music is no longer accessible")
        check(hasTrack(file, "audio/")) { "Selected file has no audio track" }
    }

    suspend fun export(
        request: MemoryVideoRequest,
        onProgress: (MemoryVideoProgress) -> Unit = {},
    ): Uri =
            withContext(Dispatchers.IO) {
                val job = currentCoroutineContext()
                val dir = File(context.cacheDir, "$ScratchPrefix${UUID.randomUUID()}")
                var pending: Uri? = null
                var committed = false
                try {
                    val output = render(request, PartialWork.open(dir, "one run"), onProgress = onProgress)
                    onProgress(MemoryVideoProgress(MemoryVideoPhase.Publishing))
                    val collection =
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    pending =
                        resolver.insert(
                            collection,
                            ContentValues().apply {
                                put(
                                    MediaStore.MediaColumns.DISPLAY_NAME,
                                    "Lightforge-Memory-${UUID.randomUUID()}.mp4",
                                )
                                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                                put(
                                    MediaStore.MediaColumns.RELATIVE_PATH,
                                    "Movies/Lightforge/Memories",
                                )
                                put(MediaStore.MediaColumns.IS_PENDING, 1)
                            },
                        ) ?: error("Pending publication rejected")
                    val target = checkNotNull(pending)
                    resolver.openOutputStream(target, "w")?.use { stream ->
                        output.inputStream().use { input ->
                            val bytes = ByteArray(64 * 1024)
                            while (true) {
                                job.ensureActive()
                                val count = input.read(bytes)
                                if (count < 0) break
                                stream.write(bytes, 0, count)
                            }
                        }
                    } ?: error("Pending publication is not writable")
                    check(
                        resolver.openFileDescriptor(target, "r")?.use { it.statSize } ==
                            output.length()
                    )
                    // Linearization point: cancellation before commit removes the row; afterwards
                    // it is a result.
                    job.ensureActive()
                    check(
                        resolver.update(
                            target,
                            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                            null,
                            null,
                        ) == 1
                    ) {
                        "Publication commit rejected"
                    }
                    committed = true
                    target
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (!committed) pending?.let { resolver.delete(it, null, null) }
                        dir.deleteRecursively()
                    }
                }
            }

    private fun verifyGeneration(source: MemoryVideoSource) {
        if (source.expectedGeneration == null && source.expectedGenerationAdded == null) return
        resolver.query(
            source.uri,
            arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED, MediaStore.MediaColumns.GENERATION_ADDED),
            null, null, null,
        )?.use {
            if (!it.moveToFirst()) throw FileNotFoundException("Photo was removed")
            check(
                (source.expectedGeneration == null || it.getLong(0) == source.expectedGeneration) &&
                (source.expectedGenerationAdded == null || it.getLong(1) == source.expectedGenerationAdded)
            ) { "Photo changed or access was removed" }
        } ?: throw FileNotFoundException("Photo access was removed")
    }

    private fun snapshot(uri: Uri, destination: File) {
        val bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _
                ->
                val scale = minOf(1280f / info.size.width, 720f / info.size.height, 1f)
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
        try {
            val frame = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(frame)
                canvas.drawColor(Color.BLACK)
                val scale = minOf(1280f / bitmap.width, 720f / bitmap.height)
                val width = (bitmap.width * scale).toInt()
                val height = (bitmap.height * scale).toInt()
                val left = (1280 - width) / 2
                val top = (720 - height) / 2
                canvas.drawBitmap(
                    bitmap,
                    null,
                    Rect(left, top, left + width, top + height),
                    Paint(Paint.FILTER_BITMAP_FLAG),
                )
                destination.outputStream().use {
                    check(frame.compress(Bitmap.CompressFormat.JPEG, 92, it))
                }
            } finally {
                frame.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** [frames] one after the other, [music] repeated for as long as [lengthMillis], or both. */
    private suspend fun encode(
        secondsPerPhoto: Int,
        frames: List<File>,
        music: File?,
        lengthMillis: Long,
        output: File,
        onPercent: (Int?) -> Unit,
    ) =
        withContext(Dispatchers.Main.immediate) {
            val main =
                if (frames.isEmpty()) {
                    EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO)).addGap(lengthMillis * 1_000L)
                } else EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
            frames.forEach { frame ->
                main.addItem(
                    EditedMediaItem.Builder(
                            MediaItem.Builder()
                                .setUri(Uri.fromFile(frame))
                                .setMimeType("image/jpeg")
                                .setImageDurationMs(secondsPerPhoto * 1_000L)
                                .build()
                        )
                        .setFrameRate(30)
                        .setRemoveAudio(true)
                        .build()
                )
            }
            val sequences = mutableListOf(main.build())
            music?.let {
                sequences +=
                    EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                        .addItem(
                            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(it)))
                                .setRemoveVideo(true)
                                .build()
                        )
                        .setIsLooping(true)
                        .build()
            }
            val composition = Composition.Builder(sequences).build()
            val handler = Handler(Looper.getMainLooper())
            var transformer: Transformer? = null
            var poll: Runnable? = null
            try {
                suspendCancellableCoroutine<Unit> { continuation ->
                    val encoder =
                        Transformer.Builder(context.applicationContext)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .addListener(
                                object : Transformer.Listener {
                                    override fun onCompleted(
                                        composition: Composition,
                                        exportResult: ExportResult,
                                    ) {
                                        if (continuation.isActive) continuation.resume(Unit)
                                    }

                                    override fun onError(
                                        composition: Composition,
                                        exportResult: ExportResult,
                                        exportException: ExportException,
                                    ) {
                                        if (continuation.isActive)
                                            continuation.resumeWithException(exportException)
                                    }
                                }
                            )
                            .build()
                    transformer = encoder
                    val holder = ProgressHolder()
                    poll =
                        object : Runnable {
                            override fun run() {
                                if (!continuation.isActive) return
                                val percent =
                                    if (
                                        encoder.getProgress(holder) ==
                                            Transformer.PROGRESS_STATE_AVAILABLE
                                    )
                                        holder.progress
                                    else null
                                onPercent(percent)
                                handler.postDelayed(this, 250)
                            }
                        }
                    encoder.start(composition, output.absolutePath)
                    handler.post(checkNotNull(poll))
                }
            } finally {
                // Await cancellation on the Transformer application looper before deleting
                // input/output files.
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    poll?.let(handler::removeCallbacks)
                    transformer?.cancel()
                }
            }
        }

    private fun hasTrack(file: File, prefix: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) ==
                    true
            }
        } finally {
            extractor.release()
        }
    }

    private fun validate(file: File, expectedMillis: Long, audio: Boolean) {
        check(file.length() > 0 && hasTrack(file, "video/avc")) { "Export has no H.264 video" }
        check(hasTrack(file, "audio/") == audio) { "Unexpected audio tracks" }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val duration =
                retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            check(kotlin.math.abs(duration - expectedMillis) <= 250L) {
                "Unexpected video duration"
            }
            check(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) == "1280"
            )
            check(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) == "720"
            )
            val first = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
            check(first != null) { "First frame is undecodable" }
            first.recycle()
            val last =
                retriever.getFrameAtTime(
                    (expectedMillis - 100) * 1000,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                )
            check(last != null) { "Last frame is undecodable" }
            last.recycle()
        } finally {
            retriever.release()
        }
    }

    companion object {
        /** Start of the names in the cache directory of what [export] leaves if it is killed. */
        const val ScratchPrefix = "memory-video-"

        private const val Tag = "MemoryVideoExporter"
        private const val ResultPart = "result.mp4"

        /** Length of a stretch: what is made again, at worst, after a kill. */
        private const val StretchSeconds = 10

        /** Upper bounds of what 720p video with sound and one snapshot take. */
        private const val BytesPerMilli = 700L
        private const val SnapshotBytes = 500_000L
    }
}
