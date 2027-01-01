@file:Suppress("UnsafeOptInUsageError")

package com.librestatic.lightforge.core.editing.video

import android.content.Context
import android.media.metrics.LogSessionId
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.SpeedParameters
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Clock
import androidx.media3.container.Mp4TimestampData
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.TransformationRequest
import com.librestatic.lightforge.core.frameinterpolation.FrameInterpolationEngine
import com.librestatic.lightforge.core.model.work.PartialWork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/** The stretches of an export that is not a plain Transformer speed change, and the videos rendered for them. */
internal class SlowMotionExport(val ranges: List<PlannedRange>, val generated: List<GeneratedRange>)

enum class VideoExportPhase { Preparing, GeneratingFrames, Rendering, Publishing, Verifying, Completed }

data class VideoExportProgress(
    val phase: VideoExportPhase,
    val fraction: Float?,
) {
    init { require(fraction == null || fraction in 0f..1f) }
}

data class VideoExportRequest(
    val input: Uri,
    val output: File,
    val recipe: VideoEditRecipe,
    val videoMimeType: String = MimeTypes.VIDEO_H264,
    val audioMimeType: String = MimeTypes.AUDIO_AAC,
    val customLut: CubeLut? = null,
    /**
     * Where the finished stretches are kept, so that an export that is cut short goes on from them. Its signature must
     * cover the video, the recipe and the LUT. The result is then a file in it and [output] stays unused. Null keeps
     * nothing once the export ends, in whatever way.
     */
    val partial: PartialWork? = null,
    /** Asked for the bytes still to be written before work starts; throws when there is no room for them. */
    val ensureSpace: (Long) -> Unit = {},
    val onProgress: (VideoExportProgress) -> Unit = {},
)

internal fun freshExportMetadataProvider(
    nowMillis: () -> Long = System::currentTimeMillis,
) = InAppMp4Muxer.MetadataProvider { entries ->
    val timestamp = Mp4TimestampData.unixTimeToMp4TimeSeconds(nowMillis())
    entries.removeAll { it is Mp4TimestampData }
    entries.add(Mp4TimestampData(timestamp, timestamp))
}

/**
 * Media3 Transformer wrapper with trim, speed and PCM volume processing.
 *
 * A long video is made in stretches of about ten seconds that are kept as they are finished, and put together at the
 * end without encoding anything again; its sound is made once, apart, so it has no joints. These are still made in one
 * go, because joined stretches would not give the same video:
 * - stream copies, which are quick anyway;
 * - an HDR video with synthesized slow motion, whose stretches are not all encoded alike (the synthesized frames, which
 *   are the slow part, are kept all the same);
 * - a video whose pictures cannot be listed, or whose stretches turn out with other pictures than planned.
 */
class Media3VideoExporter(
    private val context: Context,
    private val frameInterpolationEngine: FrameInterpolationEngine = FrameInterpolationEngine.Automatic,
) {
    suspend fun export(request: VideoExportRequest): VideoExportResult {
        if (request.recipe.dynamicRange != VideoDynamicRange.SdrRec709) {
            val capabilities = VideoOutputCapabilities.hdr(context.applicationContext)
            val supported = when (request.recipe.dynamicRange) {
                VideoDynamicRange.SdrRec709 -> true
                VideoDynamicRange.HdrHlg -> capabilities.hlg
                VideoDynamicRange.Hdr10Pq -> capabilities.hdr10
            }
            if (!supported) throw HdrVideoExportUnsupportedException(request.recipe.dynamicRange)
        }
        request.onProgress(VideoExportProgress(VideoExportPhase.Preparing, 0f))
        request.partial?.let { partial ->
            return exportKeeping(request, partial)
                .also { request.onProgress(VideoExportProgress(VideoExportPhase.Completed, 1f)) }
        }
        val scratch = File(context.cacheDir, "$ScratchPrefix${System.nanoTime()}")
        return try {
            val result = exportKeeping(request, PartialWork.open(scratch, "one run"))
            withContext(Dispatchers.IO) {
                request.output.parentFile?.mkdirs()
                request.output.delete()
                if (!result.output.renameTo(request.output)) result.output.copyTo(request.output, overwrite = true)
            }
            result.copy(output = request.output)
                .also { request.onProgress(VideoExportProgress(VideoExportPhase.Completed, 1f)) }
        } finally {
            // NonCancellable: a cancelled export must still drop its intermediate videos.
            withContext(NonCancellable + Dispatchers.IO) { scratch.deleteRecursively() }
        }
    }

    private suspend fun exportKeeping(request: VideoExportRequest, partial: PartialWork): VideoExportResult {
        keptResult(partial)?.let { return it }
        val clipEndMillis = request.recipe.endMillis ?: withContext(Dispatchers.IO) {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context.applicationContext, request.input)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
            }
        } ?: throw IllegalArgumentException("Video duration is unavailable")
        val source = VideoSourceInfoReader.read(context, request.input)
        val plan = source?.let { outputPlan(it, request) }
        val ranges = slowMotionRanges(request.recipe, clipEndMillis)
        val outputMillis = request.recipe.outputDurationMillis(clipEndMillis)

        // Finished stretches only fit together when they were all made to the same plan.
        val planned = "$SegmentFormat $plan $ranges $clipEndMillis ${request.videoMimeType} ${request.audioMimeType}"
            .let(PartialWork::sha256)
        if (partial.value(PlanKey) != planned) {
            partial.reset()
            partial.record(PlanKey, planned)
        }

        // The parts and the video they become exist side by side for a moment, and so do that video and its published copy.
        val finalBytes = plan?.estimatedSizeBytes(outputMillis) ?: 0L
        val interpolated = ranges.filter { it.interpolationFactor != null }
        val interpolatedBytes = if (source == null || interpolated.isEmpty()) 0L else {
            IntermediateVideoWriter.bitrate(source.displayWidth, source.displayHeight, source.frameRate) / 8L *
                interpolated.sumOf { it.sourceMillis * checkNotNull(it.interpolationFactor) } / 1_000L
        }
        val alreadyWritten = partial.directory.listFiles().orEmpty().sumOf { it.length() }
        request.ensureSpace((2 * finalBytes + 2 * interpolatedBytes - alreadyWritten).coerceAtLeast(0L))

        val generated = if (interpolated.isEmpty()) emptyList() else {
            request.onProgress(VideoExportProgress(VideoExportPhase.GeneratingFrames, 0f))
            SlowMotionFrameGenerator(context.applicationContext, frameInterpolationEngine).generate(
                input = request.input,
                ranges = interpolated,
                frameRate = source?.frameRate ?: DefaultSourceFrameRate,
                partial = partial,
                onProgress = { fraction ->
                    request.onProgress(VideoExportProgress(VideoExportPhase.GeneratingFrames, fraction))
                },
            )
        }

        val mixedColors = interpolated.isNotEmpty() && (
            request.recipe.dynamicRange != VideoDynamicRange.SdrRec709 ||
                (source?.isHdr == true && plan?.toneMapToSdr != true)
            )
        if (partial.value(OnePassKey) == null && plan != null && !plan.remuxVideo && !mixedColors) {
            val stretches = stretches(request, ranges, generated, plan)
            if (stretches.size > 1) {
                exportStretches(request, partial, plan, ranges, stretches, clipEndMillis, outputMillis)?.let { return it }
                partial.record(OnePassKey, "yes")
            }
        }
        val draft = partial.draft(ResultPart)
        val slowMotion = SlowMotionExport(ranges, generated)
            .takeIf { request.recipe.slowMotionSegments.isNotEmpty() || interpolated.isNotEmpty() }
        val result = withContext(Dispatchers.Main.immediate) {
            exportInOnePass(request, clipEndMillis, slowMotion, plan, draft)
        }
        return keepResult(partial, result, draft)
    }

    private fun keptResult(partial: PartialWork): VideoExportResult? {
        val note = partial.value(ResultPart)?.split('\t') ?: return null
        val file = partial.finished(ResultPart) ?: return null
        fun text(index: Int) = note.getOrNull(index)?.takeIf { it.isNotEmpty() }
        return VideoExportResult(
            file,
            durationMillis = text(0)?.toLongOrNull() ?: return null,
            videoMimeType = text(1) ?: return null,
            audioMimeType = text(2),
            fallbackWarning = text(3),
            videoEncoderName = text(4),
            videoDecoderName = text(5),
            usedSoftwareCodec = text(6) == "true",
        )
    }

    private suspend fun keepResult(partial: PartialWork, result: VideoExportResult, draft: File): VideoExportResult =
        withContext(Dispatchers.IO) {
            partial.record(
                ResultPart,
                listOf(
                    result.durationMillis, result.videoMimeType, result.audioMimeType.orEmpty(),
                    result.fallbackWarning.orEmpty().replace('\t', ' '), result.videoEncoderName.orEmpty(),
                    result.videoDecoderName.orEmpty(), result.usedSoftwareCodec,
                ).joinToString("\t"),
            )
            result.copy(output = partial.complete(ResultPart, draft))
        }

    /** One stretch of the finished video together with where its pictures come from. */
    private class Stretch(val uri: Uri, val speed: Float, val segment: VideoSegment)

    private suspend fun stretches(
        request: VideoExportRequest,
        ranges: List<PlannedRange>,
        generated: List<GeneratedRange>,
        plan: VideoOutputPlan,
    ): List<Stretch> = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        fun frames(uri: Uri) = SourceFrames.read(context.applicationContext, uri) { job.ensureActive() }
        val source = if (generated.size == ranges.size) null else frames(request.input) ?: return@withContext emptyList()
        var outputUs = 0.0
        ranges.flatMap { range ->
            val made = generated.firstOrNull { it.range == range }
            val uri = made?.let { Uri.fromFile(it.file) } ?: request.input
            val speed = if (made != null) range.videoPlaybackSpeed.takeIf { range.needsVideoSpeedChange() } ?: 1f else range.speed
            val segments = VideoSegmentPlanner.plan(
                source = (if (made != null) frames(uri) else source) ?: return@withContext emptyList(),
                startUs = if (made != null) 0L else range.startMillis * 1_000L,
                endUs = 1_000L * if (made != null) {
                    range.sourceMillis * checkNotNull(range.interpolationFactor)
                } else range.endMillis,
                speed = speed,
                outputOffsetUs = outputUs,
                targetUs = StretchUs,
                frameRateCap = plan.frameRateCap,
            )
            outputUs += range.outputMillis * 1_000.0
            segments.map { Stretch(uri, speed, it) }
        }
    }

    /** Null when the stretches cannot be put together into the right video. */
    private suspend fun exportStretches(
        request: VideoExportRequest,
        partial: PartialWork,
        plan: VideoOutputPlan,
        ranges: List<PlannedRange>,
        stretches: List<Stretch>,
        clipEndMillis: Long,
        outputMillis: Long,
    ): VideoExportResult? {
        val totalFrames = stretches.sumOf { it.segment.frames }.toFloat()
        var doneFrames = 0
        fun report(fraction: Float) =
            request.onProgress(VideoExportProgress(VideoExportPhase.Rendering, (fraction * EncodingShare).coerceIn(0f, 1f)))

        val audio = audioTrack(request, partial, plan, ranges, clipEndMillis, outputMillis)
        val parts = stretches.mapIndexed { index, stretch ->
            val name = "video-$index.mp4"
            val segment = stretch.segment
            val finished = withContext(Dispatchers.IO) { partial.finished(name) }
            val file = finished ?: run {
                val started = System.nanoTime()
                val draft = partial.draft(name)
                val item = EditedMediaItem.Builder(
                    MediaItem.Builder().setUri(stretch.uri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionUs(segment.clipStartUs)
                            .setEndPositionUs(segment.clipEndUs)
                            .build(),
                    ).build(),
                ).setRemoveAudio(true)
                if (stretch.speed != 1f) item.setSpeed(SpeedParameters(ConstantSpeedProvider(stretch.speed), true))
                item.setEffects(
                    androidx.media3.transformer.Effects(emptyList(), videoEffects(request, plan, segment.effectOffsetUs)),
                )
                val encoded = withContext(Dispatchers.Main.immediate) {
                    transform(
                        request, plan, draft, hdrComposition(request, plan, item.build(), setOf(C.TRACK_TYPE_VIDEO)),
                        item.build(), Streams.Video, outputMillis, trimmed = false,
                    ) { fraction ->
                        report((doneFrames + (fraction ?: 0f) * segment.frames) / totalFrames)
                    }
                }
                val frames = withContext(Dispatchers.IO) {
                    Mp4Joiner.countFrames(Mp4Part(draft, segment.outputStartUs, segment.keepUntilUs))
                }
                // Counting how the cap rounds a tie is not worth starting over.
                if (abs(frames - segment.frames) > if (plan.frameRateCap != null) 1 else 0) {
                    Log.w(Tag, "Stretch $index has $frames pictures instead of ${segment.frames}: making the video in one go")
                    return giveUpStretches(partial, stretches.size)
                }
                withContext(Dispatchers.IO) {
                    partial.record(EncoderKey, encoded.videoEncoderName)
                    partial.record(DecoderKey, encoded.videoDecoderName)
                    partial.record(FallbackKey, encoded.fallbackWarning)
                    partial.record(VideoMimeKey, encoded.videoMimeType)
                    partial.complete(name, draft)
                }.also {
                    Log.i(Tag, "Stretch ${index + 1}/${stretches.size} made in ${(System.nanoTime() - started) / 1_000_000} ms")
                }
            }
            if (finished != null) Log.i(Tag, "Stretch ${index + 1}/${stretches.size} was already made")
            doneFrames += segment.frames
            report(doneFrames / totalFrames)
            Mp4Part(file, segment.outputStartUs, segment.keepUntilUs)
        }

        val draft = partial.draft(ResultPart)
        try {
            withContext(Dispatchers.IO) {
                val job = currentCoroutineContext()
                Mp4Joiner.join(parts, audio, draft) { job.ensureActive() }
            }
        } catch (differ: Mp4PartsDifferException) {
            Log.w(Tag, "The stretches do not fit together: making the video in one go", differ)
            return giveUpStretches(partial, stretches.size)
        }
        val encoder = partial.value(EncoderKey)
        val decoder = partial.value(DecoderKey)
        val result = keepResult(
            partial,
            VideoExportResult(
                draft,
                durationMillis = outputMillis,
                videoMimeType = partial.value(VideoMimeKey) ?: plan.videoMimeType,
                audioMimeType = audio?.let { partial.value(AudioMimeKey) ?: request.audioMimeType },
                fallbackWarning = partial.value(FallbackKey),
                videoEncoderName = encoder,
                videoDecoderName = decoder,
                usedSoftwareCodec = HardwareCodecSelectors.isSoftwareCodec(encoder) ||
                    HardwareCodecSelectors.isSoftwareCodec(decoder),
            ),
            draft,
        )
        withContext(Dispatchers.IO) { dropStretches(partial, stretches.size) }
        return result
    }

    private suspend fun giveUpStretches(partial: PartialWork, count: Int): VideoExportResult? {
        withContext(Dispatchers.IO) { dropStretches(partial, count) }
        return null
    }

    private fun dropStretches(partial: PartialWork, count: Int) {
        repeat(count) { partial.discard("video-$it.mp4") }
        partial.discard(AudioPart)
    }

    /** The whole sound of the video, made in one go: it is quick, and a joint in it could be heard. */
    private suspend fun audioTrack(
        request: VideoExportRequest,
        partial: PartialWork,
        plan: VideoOutputPlan,
        ranges: List<PlannedRange>,
        clipEndMillis: Long,
        outputMillis: Long,
    ): Mp4Part? {
        if (plan.audio == VideoAudioPlan.Removed) return null
        val sourceAudio = request.recipe.output.audio != VideoOutputAudio.Remove &&
            withContext(Dispatchers.IO) { sourceHasAudio(request.input) }
        val music = request.recipe.musicUri
        if (!sourceAudio && music == null) return null
        // Copied sound starts at its first whole packet after the trim point.
        val startUs = if (!plan.remuxAudio) 0L else withContext(Dispatchers.IO) {
            firstAudioTimeUs(request.input, request.recipe.startMillis * 1_000L) - request.recipe.startMillis * 1_000L
        }.coerceAtLeast(0L)
        withContext(Dispatchers.IO) { partial.finished(AudioPart) }?.let { return Mp4Part(it, startUs) }
        val sound = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        val copied = plan.remuxAudio && ranges.size == 1 && music == null
        if (!sourceAudio) {
            sound.addGap(outputMillis * 1_000L)
        } else if (!copied) {
            ranges.forEach { range -> addAudio(sound, request, range) }
        }
        val draft = partial.draft(AudioPart)
        val item = EditedMediaItem.Builder(clippedMediaItem(request.input, request.recipe.startMillis, clipEndMillis))
            .setRemoveVideo(true).build()
        val composition = if (copied) null else {
            Composition.Builder(listOfNotNull(sound.build(), music?.let { musicSequence(request, it, outputMillis) })).build()
        }
        val encoded = withContext(Dispatchers.Main.immediate) {
            transform(request, plan, draft, composition, item, Streams.Audio, outputMillis, trimmed = false) {}
        }
        return withContext(Dispatchers.IO) {
            partial.record(AudioMimeKey, encoded.audioMimeType)
            Mp4Part(partial.complete(AudioPart, draft), startUs)
        }
    }

    private fun firstAudioTimeUs(uri: Uri, fromUs: Long): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context.applicationContext, uri, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            extractor.selectTrack(track)
            extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            while (extractor.sampleTrackIndex >= 0 && extractor.sampleTime < fromUs) if (!extractor.advance()) break
            return if (extractor.sampleTrackIndex >= 0) extractor.sampleTime else fromUs
        } finally {
            extractor.release()
        }
    }

    /**
     * Resolves the output settings for this device and source. There is none when the source cannot
     * be probed; the export then keeps the pre-output-settings behaviour (H.264/HEVC by quality,
     * encoder-default bitrate, source size and frame rate, audio re-encoded).
     */
    private suspend fun outputPlan(source: VideoSourceInfo, request: VideoExportRequest): VideoOutputPlan {
        val capabilities = withContext(Dispatchers.IO) { VideoOutputCapabilities.encoders() }
        val plan = VideoOutputPlan.resolve(source, request.recipe, capabilities)
        Log.d(
            Tag,
            "Output plan: ${plan.videoMimeType} ${plan.width}x${plan.height} ${plan.videoBitrate} bps " +
                "${plan.frameRate} fps cap=${plan.frameRateCap} audio=${plan.audio} remuxVideo=${plan.remuxVideo} " +
                "remuxAudio=${plan.remuxAudio} toneMap=${plan.toneMapToSdr} resizes=${plan.resizes} " +
                "adjustments=${plan.adjustments}",
        )
        return plan
    }

    /** Every effect on the pictures. The first picture that arrives is at [startUs] of the finished video. */
    private fun videoEffects(
        request: VideoExportRequest,
        plan: VideoOutputPlan?,
        startUs: Long = 0L,
    ): List<androidx.media3.common.Effect> = if (plan?.remuxVideo == true) emptyList() else buildList {
        // Dropping first spares the rest of the chain the frames that are discarded anyway.
        plan?.frameRateCap?.let { add(FrameDropEffect.createDefaultFrameDropEffect(it.toFloat())) }
        addAll(VideoColorGradeEffects.geometryEffects(request.recipe.geometry))
        if (request.recipe.dynamicRange == VideoDynamicRange.SdrRec709) {
            addAll(VideoColorGradeEffects.create(request.recipe.colorGrade, request.customLut))
        } else {
            add(HdrVideoColorGradeEffect(request.recipe.colorGrade, request.customLut))
        }
        if (request.recipe.annotations.isNotEmpty()) {
            add(VideoAnnotationEffect(request.recipe.annotations, startUs))
        }
        // Output size last: grading and annotations work on the edited frame, and Pad bars stay black.
        plan?.resizes?.forEach { add(it.toPresentation()) }
    }

    private suspend fun exportInOnePass(
        request: VideoExportRequest,
        clipEndMillis: Long,
        slowMotion: SlowMotionExport?,
        plan: VideoOutputPlan?,
        output: File,
    ): VideoExportResult {
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(request.recipe.startMillis)
            .setEndPositionMs(clipEndMillis)
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(request.input)
            .setClippingConfiguration(clipping)
            .build()
        // Removed: the output has no audio track. Remove with added music drops only the source audio.
        val removeAudio = plan?.audio == VideoAudioPlan.Removed
        val removeSourceAudio = removeAudio || request.recipe.output.audio == VideoOutputAudio.Remove
        // A copied stream must see no processor at all, or Media3 decodes and re-encodes it.
        val audioProcessors = if (plan?.remuxAudio == true) {
            emptyList()
        } else listOf<AudioProcessor>(VolumeAudioProcessor(request.recipe.originalAudioVolume))
        val videoEffects = videoEffects(request, plan)
        val editedBuilder = EditedMediaItem.Builder(mediaItem).setRemoveAudio(removeSourceAudio)
        if (request.recipe.speed != 1f) {
            editedBuilder.setSpeed(
                SpeedParameters(
                    ConstantSpeedProvider(request.recipe.speed),
                    /* shouldMaintainPitch = */ true,
                ),
            )
        }
        val edited = editedBuilder.setEffects(
                androidx.media3.transformer.Effects(audioProcessors, videoEffects),
            )
            .build()
        val outputDurationMillis = request.recipe.outputDurationMillis(clipEndMillis)
        val composition = if (slowMotion != null) {
            buildSlowMotionComposition(
                request,
                slowMotion,
                outputDurationMillis,
                videoEffects,
                removeSourceAudio,
            )
        } else request.recipe.musicUri?.takeUnless { removeAudio }?.let { musicUri ->
            Composition.Builder(
                listOf(
                    EditedMediaItemSequence.Builder(
                        if (removeSourceAudio) setOf(C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO),
                    )
                        .addItem(edited)
                        .build(),
                    musicSequence(request, musicUri, outputDurationMillis),
                ),
            )
                .build()
        } ?: hdrComposition(request, plan, edited, setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO))
        return transform(
            request, plan, output, composition, edited,
            if (removeAudio) Streams.Video else Streams.Both,
            outputDurationMillis,
            trimmed = isTrimmed(request.recipe),
        ) { fraction -> request.onProgress(VideoExportProgress(VideoExportPhase.Rendering, fraction)) }
    }

    /** Null when the item alone says everything there is to say about its colors. */
    private fun hdrComposition(
        request: VideoExportRequest,
        plan: VideoOutputPlan?,
        edited: EditedMediaItem,
        tracks: Set<Int>,
    ): Composition? {
        if (request.recipe.dynamicRange == VideoDynamicRange.SdrRec709 && plan?.toneMapToSdr != true) return null
        return Composition.Builder(listOf(EditedMediaItemSequence.Builder(tracks).addItem(edited).build()))
            .setHdrMode(
                // An explicit H.264 choice for an HDR source: tone-map instead of letting
                // Media3 fall back to HEVC to keep the HDR.
                if (plan?.toneMapToSdr == true && request.recipe.dynamicRange == VideoDynamicRange.SdrRec709) {
                    Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                } else Composition.HDR_MODE_KEEP_HDR,
            ).build()
    }

    /** Added music, repeated until the video ends. */
    private fun musicSequence(request: VideoExportRequest, musicUri: Uri, outputDurationMillis: Long): EditedMediaItemSequence =
        EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            .addItem(
                EditedMediaItem.Builder(MediaItem.Builder().setUri(musicUri).build())
                    .setRemoveVideo(true)
                    .setDurationUs(outputDurationMillis * 1_000L)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            listOf(VolumeAudioProcessor(request.recipe.musicVolume)),
                            emptyList(),
                        ),
                    )
                    .build(),
            )
            .setIsLooping(true)
            .build()

    private enum class Streams { Both, Video, Audio }

    /** Runs one Transformer to [output]. [edited] is used when there is no [composition]. Call on the main thread. */
    private suspend fun transform(
        request: VideoExportRequest,
        plan: VideoOutputPlan?,
        output: File,
        composition: Composition?,
        edited: EditedMediaItem,
        streams: Streams,
        outputDurationMillis: Long,
        trimmed: Boolean,
        onFraction: (Float?) -> Unit,
    ): VideoExportResult {
        return suspendCancellableCoroutine { continuation ->
            lateinit var transformer: Transformer
            var fallbackWarning: String? = null
            var decoderName: String? = null
            val mainHandler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var progressPolling = true
            val progressPoll = object : Runnable {
                override fun run() {
                    if (!progressPolling) return
                    val fraction = when (transformer.getProgress(progressHolder)) {
                        Transformer.PROGRESS_STATE_AVAILABLE -> progressHolder.progress / 100f
                        else -> null
                    }
                    onFraction(fraction)
                    mainHandler.postDelayed(this, ProgressPollMillis)
                }
            }
            val transformerBuilder = Transformer.Builder(context.applicationContext)
                .setMuxerFactory(InAppMp4Muxer.Factory(freshExportMetadataProvider()))
            // Leaving a MIME type unset lets Media3 copy that stream when nothing else changes it.
            if (plan?.remuxVideo != true && streams != Streams.Audio) transformerBuilder.setVideoMimeType(requestedVideoMimeType(request, plan))
            if (plan?.remuxAudio != true && streams != Streams.Video) transformerBuilder.setAudioMimeType(request.audioMimeType)
            if (plan?.remuxVideo == true && trimmed) {
                // Keeps a stream-copied trim frame accurate: the copy starts at the previous sync
                // sample and an MP4 edit list hides the frames before the trim point.
                transformerBuilder.experimentalSetMp4EditListTrimEnabled(true)
            }
            val encoderBuilder = DefaultEncoderFactory.Builder(context.applicationContext)
                .setVideoEncoderSelector(HardwareCodecSelectors.encoder)
                .setEnableFallback(true)
            val hevcMain10 = plan?.hevcMain10 ?: (
                request.recipe.outputQuality == VideoOutputQuality.HevcMain10 &&
                    request.recipe.dynamicRange == VideoDynamicRange.SdrRec709
                )
            // Any requested setting makes Media3 re-encode, so a copied stream gets none.
            if (plan?.remuxVideo != true && (hevcMain10 || plan != null)) {
                val videoSettings = VideoEncoderSettings.Builder()
                plan?.let { videoSettings.setBitrate(it.videoBitrate) }
                if (hevcMain10) {
                    videoSettings.setEncodingProfileLevel(
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                        MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5,
                    )
                }
                encoderBuilder.setRequestedVideoEncoderSettings(videoSettings.build())
            }
            (plan?.audio as? VideoAudioPlan.Encode)?.takeIf { it.requested }?.let { audio ->
                encoderBuilder.setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder().setBitrate(audio.bitsPerSecond).build(),
                )
            }
            val encoderFactory = encoderBuilder.build()
            if (request.recipe.dynamicRange == VideoDynamicRange.SdrRec709) {
                transformerBuilder.setEncoderFactory(encoderFactory)
            } else {
                val hdrColorInfo = request.recipe.dynamicRange.toColorInfo()
                transformerBuilder
                    .setVideoFrameProcessorFactory(ForcedColorInfoVideoFrameProcessorFactory(hdrColorInfo))
                    .setEncoderFactory(ForcedColorInfoEncoderFactory(encoderFactory, hdrColorInfo))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val decoderFactory = DefaultDecoderFactory.Builder(context.applicationContext)
                    .setMediaCodecSelector(HardwareCodecSelectors.decoder)
                    .setEnableDecoderFallback(true)
                    .setListener { codecName, _ -> decoderName = codecName }
                    .build()
                val assetLoaderFactory = DefaultAssetLoaderFactory(
                    context.applicationContext,
                    decoderFactory,
                    Clock.DEFAULT,
                    LogSessionId.LOG_SESSION_ID_NONE,
                )
                transformerBuilder.setAssetLoaderFactory(
                    if (request.recipe.dynamicRange == VideoDynamicRange.SdrRec709) {
                        assetLoaderFactory
                    } else {
                        HdrGraphInputAssetLoaderFactory(assetLoaderFactory)
                    },
                )
            }
            transformer = transformerBuilder
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                        progressPolling = false
                        mainHandler.removeCallbacks(progressPoll)
                        if (continuation.isActive) continuation.resume(
                            VideoExportResult(
                                output,
                                durationMillis = outputDurationMillis,
                                // Media3 reports what it actually encoded, which differs from the
                                // request once encoder fallback applies.
                                videoMimeType = exportResult.videoMimeType
                                    ?: plan?.videoMimeType ?: requestedVideoMimeType(request, null),
                                audioMimeType = exportResult.audioMimeType
                                    ?: if (streams == Streams.Video) null else request.audioMimeType,
                                fallbackWarning = fallbackWarning,
                                videoEncoderName = exportResult.videoEncoderName,
                                videoDecoderName = decoderName,
                                usedSoftwareCodec = HardwareCodecSelectors.isSoftwareCodec(exportResult.videoEncoderName) ||
                                    HardwareCodecSelectors.isSoftwareCodec(decoderName),
                            ),
                        )
                    }

                    override fun onFallbackApplied(
                        composition: Composition,
                        originalTransformationRequest: TransformationRequest,
                        fallbackTransformationRequest: TransformationRequest,
                    ) {
                        fallbackWarning = "Encoder fallback: $fallbackTransformationRequest"
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        progressPolling = false
                        mainHandler.removeCallbacks(progressPoll)
                        if (continuation.isActive) continuation.resumeWithException(exportException)
                    }
                })
                .build()
            continuation.invokeOnCancellation {
                progressPolling = false
                mainHandler.post {
                    mainHandler.removeCallbacks(progressPoll)
                    transformer.cancel()
                    output.delete()
                }
            }
            try {
                if (composition != null) {
                    transformer.start(composition, output.absolutePath)
                } else {
                    transformer.start(edited, output.absolutePath)
                }
                progressPoll.run()
            } catch (failure: Throwable) {
                progressPolling = false
                mainHandler.removeCallbacks(progressPoll)
                output.delete()
                if (continuation.isActive) continuation.resumeWithException(failure)
            }
        }
    }

    companion object {
        /** Start of the names in the cache directory of what an export without [VideoExportRequest.partial] leaves if killed. */
        const val ScratchPrefix = "video-parts-"

        private const val ResultPart = "result.mp4"
        private const val AudioPart = "audio.mp4"
        private const val PlanKey = "plan"
        private const val OnePassKey = "one-pass"
        private const val EncoderKey = "encoder"
        private const val DecoderKey = "decoder"
        private const val FallbackKey = "fallback"
        private const val VideoMimeKey = "video-mime"
        private const val AudioMimeKey = "audio-mime"

        /** Change it when stretches made by an older version no longer fit the ones made now. */
        private const val SegmentFormat = 1

        /** Output length of a stretch: what is made again, at worst, after a kill. */
        private const val StretchUs = 10_000_000L

        /** Part of the progress bar for encoding; joining takes the rest. */
        private const val EncodingShare = 0.97f
        private const val ProgressPollMillis = 250L
        private const val Tag = "Media3VideoExporter"
        private const val DefaultSourceFrameRate = 30f
    }

    private fun requestedVideoMimeType(request: VideoExportRequest, plan: VideoOutputPlan?): String =
        plan?.videoMimeType ?: if (request.recipe.outputQuality == VideoOutputQuality.HevcMain10 ||
            request.recipe.dynamicRange != VideoDynamicRange.SdrRec709
        ) {
            MimeTypes.VIDEO_H265
        } else request.videoMimeType

    private fun isTrimmed(recipe: VideoEditRecipe): Boolean =
        recipe.startMillis > 0 || recipe.endMillis != null

    private fun buildSlowMotionComposition(
        request: VideoExportRequest,
        slowMotion: SlowMotionExport,
        outputDurationMillis: Long,
        videoEffects: List<androidx.media3.common.Effect>,
        removeSourceAudio: Boolean,
    ): Composition {
        val video = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        val audio = if (!removeSourceAudio && sourceHasAudio(request.input)) {
            EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        } else null
        slowMotion.ranges.forEach { range ->
            val generated = slowMotion.generated.firstOrNull { it.range == range }
            video.addItem(
                if (generated != null) {
                    interpolatedVideoItem(generated, videoEffects)
                } else {
                    sourceVideoItem(request, range.startMillis, range.endMillis, range.speed, videoEffects)
                },
            )
            audio?.let { addAudio(it, request, range) }
        }
        val sequences = mutableListOf(video.build())
        audio?.let { sequences += it.build() }
        // Added music stays even when the source audio is removed.
        request.recipe.musicUri?.let { musicUri ->
            sequences += musicSequence(request, musicUri, outputDurationMillis)
        }
        return Composition.Builder(sequences)
            .setHdrMode(Composition.HDR_MODE_KEEP_HDR)
            .build()
    }

    private fun addAudio(audio: EditedMediaItemSequence.Builder, request: VideoExportRequest, range: PlannedRange) {
        if (range.audioMode == SlowMotionAudioMode.Muted) {
            audio.addGap((range.outputMillis * 1_000L).toLong())
        } else {
            audio.addItem(
                sourceAudioItem(
                    request, range.startMillis, range.endMillis, range.speed,
                    preservePitch = range.audioMode != SlowMotionAudioMode.Varispeed,
                ),
            )
        }
    }

    /**
     * The intermediate video already holds `factor` times the frames, so it plays at speed 1 (exact
     * power-of-two slow-downs) and is cut to the length the range must have.
     */
    private fun interpolatedVideoItem(
        generated: GeneratedRange,
        videoEffects: List<androidx.media3.common.Effect>,
    ): EditedMediaItem {
        val range = generated.range
        val wantedMillis = range.sourceMillis * checkNotNull(range.interpolationFactor)
        val builder = MediaItem.Builder().setUri(Uri.fromFile(generated.file))
        if (wantedMillis < generated.durationMillis) {
            builder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setEndPositionMs(wantedMillis).build(),
            )
        }
        val item = EditedMediaItem.Builder(builder.build())
            .setRemoveAudio(true)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), videoEffects))
        if (range.needsVideoSpeedChange()) {
            item.setSpeed(SpeedParameters(ConstantSpeedProvider(range.videoPlaybackSpeed), true))
        }
        return item.build()
    }

    private fun sourceVideoItem(
        request: VideoExportRequest,
        startMillis: Long,
        endMillis: Long,
        speed: Float,
        videoEffects: List<androidx.media3.common.Effect>,
    ): EditedMediaItem {
        val item = clippedMediaItem(request.input, startMillis, endMillis)
        return EditedMediaItem.Builder(item)
            .setRemoveAudio(true)
            .setSpeed(SpeedParameters(ConstantSpeedProvider(speed), true))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), videoEffects))
            .build()
    }

    private fun sourceAudioItem(
        request: VideoExportRequest,
        startMillis: Long,
        endMillis: Long,
        speed: Float,
        preservePitch: Boolean,
    ): EditedMediaItem = EditedMediaItem.Builder(clippedMediaItem(request.input, startMillis, endMillis))
        .setRemoveVideo(true)
        .setSpeed(SpeedParameters(ConstantSpeedProvider(speed), preservePitch))
        .setEffects(
            androidx.media3.transformer.Effects(
                listOf(VolumeAudioProcessor(request.recipe.originalAudioVolume)),
                emptyList(),
            ),
        )
        .build()

    private fun clippedMediaItem(uri: Uri, startMillis: Long, endMillis: Long): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMillis)
                    .setEndPositionMs(endMillis)
                    .build(),
            )
            .build()

    private fun sourceHasAudio(uri: Uri): Boolean = runCatching {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(context.applicationContext, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        }
    }.getOrDefault(false)

}

private fun VideoFrameResize.toPresentation(): Presentation = Presentation.createForWidthAndHeight(
    width,
    height,
    when (mode) {
        VideoAspectMode.Stretch -> Presentation.LAYOUT_STRETCH_TO_FIT
        VideoAspectMode.Crop -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        VideoAspectMode.Pad -> Presentation.LAYOUT_SCALE_TO_FIT
    },
)

class HdrVideoExportUnsupportedException(
    val dynamicRange: VideoDynamicRange,
) : IllegalStateException("${dynamicRange.name} hardware export is not supported by this device")

private class ConstantSpeedProvider(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

private class VolumeAudioProcessor(private val volume: Float) : AudioProcessor {
    private var format = AudioProcessor.AudioFormat.NOT_SET
    private var output = ByteBuffer.allocate(0)
    private var ended = false

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        require(inputAudioFormat.encoding == androidx.media3.common.C.ENCODING_PCM_16BIT) {
            "Only PCM16 audio volume adjustment is supported"
        }
        format = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = volume != 1f

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (volume == 1f) {
            output = inputBuffer.slice()
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val bytes = inputBuffer.remaining()
        output = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val source = inputBuffer.order(ByteOrder.nativeOrder())
        while (source.remaining() >= 2) {
            val sample = (source.short.toInt() * volume).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.putShort(sample.toShort())
        }
        output.flip()
        inputBuffer.position(inputBuffer.limit())
    }

    override fun queueEndOfStream() { ended = true }
    override fun getOutput(): ByteBuffer {
        val result = output
        output = ByteBuffer.allocate(0)
        return result
    }
    override fun isEnded(): Boolean = ended && !output.hasRemaining()
    override fun flush() { output = ByteBuffer.allocate(0); ended = false }
    override fun reset() { format = AudioProcessor.AudioFormat.NOT_SET; flush() }
}
