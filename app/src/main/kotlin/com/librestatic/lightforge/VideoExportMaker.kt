package com.librestatic.lightforge

import android.content.Context
import android.provider.MediaStore
import androidx.core.net.toUri
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.editing.video.HdrVideoExportUnsupportedException
import com.librestatic.lightforge.core.editing.video.Media3VideoExporter
import com.librestatic.lightforge.core.editing.video.VideoEditRecipe
import com.librestatic.lightforge.core.editing.video.VideoEditRecipeCodec
import com.librestatic.lightforge.core.editing.video.VideoExportProgress
import com.librestatic.lightforge.core.editing.video.VideoExportRequest
import com.librestatic.lightforge.core.editing.video.VideoExportResult
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.ResumableMediaPublisher
import com.librestatic.lightforge.core.mediastore.deleteHiddenRows
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.work.WorkFailure
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal class MadeVideo(val uri: String, val result: VideoExportResult)

/**
 * Exports one video and adds it to the library, going on from the stretches, the sound and the copied bytes an earlier
 * run had finished. The caller runs it inside [PendingWork.run] and forgets the job once it has noted the result.
 */
internal class VideoExportMaker(private val context: Context, private val pendingWork: PendingWork) {
    suspend fun make(
        job: VideoExportJob,
        onProgress: (VideoExportProgress) -> Unit,
        onRendered: suspend (File) -> Unit = {},
        beforePublish: suspend () -> Unit = {},
        onPublishing: suspend (copied: Long, total: Long) -> Unit = { _, _ -> },
        onVerifying: suspend () -> Unit = {},
    ): MadeVideo {
        val recipe = VideoEditRecipeCodec.decode(job.encodedRecipe)
        try {
            val input = job.inputUri.toUri()
            sourceProblem(context, input)?.let { throw com.librestatic.lightforge.core.model.work.WorkFailedException(it, "The video cannot be opened") }
            recipe.musicUri?.let { music ->
                if (sourceProblem(context, music) != null) {
                    throw ExplainedFailure(context.getString(R.string.pending_work_music_missing), WorkFailure.SourceMissing)
                }
            }
            val lut = customLut(recipe)
            // Read when the export starts, so a changed setting applies to the next export. Parts made with another one are not mixed in.
            val interpolation = GallerySettingsRepository(context).settings.first().playback.frameInterpolationEngine.toInterpolationEngine()
            val signature = listOfNotNull(
                sourceSignature(context, input), job.encodedRecipe, interpolation.name, lut?.second,
                recipe.musicUri?.let { sourceSignature(context, it) },
            ).joinToString("\n")
            val parts = withContext(Dispatchers.IO) { pendingWork.partial(PendingWorkKind.Video.key(job.id), signature) }
            val result = Media3VideoExporter(context, interpolation).export(
                VideoExportRequest(
                    input, File(parts.directory, "unused.mp4"), recipe, customLut = lut?.first,
                    partial = parts, ensureSpace = pendingWork::ensureSpace, onProgress = onProgress,
                ),
            )
            onRendered(result.output)
            beforePublish()
            val publisher = ResumableMediaPublisher(context.contentResolver, parts)
            val size = result.output.length().coerceAtLeast(1L)
            if (!publisher.hasStarted) pendingWork.ensureSpace(size)
            val published = publisher.publish(
                result.output,
                MediaWriteSpec(MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Video, job.displayName, "video/mp4", Folder),
                onProgress = { onPublishing(it, size) },
                onVerifying = onVerifying,
                beforePublish = beforePublish,
            )
            return MadeVideo(published.uri.toString(), result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            deleteHidden(job)
            throw explained(job, failure)
        }
    }

    /** Removes what an export that will not be finished left hidden in the library. */
    suspend fun deleteHidden(job: VideoExportJob) = withContext(NonCancellable + Dispatchers.IO) {
        runCatching { deleteHiddenRows(context, MediaKind.Video, Folder, job.displayName) }
        Unit
    }

    /** The same for every export that is not in [jobs], such as clips made for a video of another app. */
    suspend fun sweepHidden(jobs: Collection<VideoExportJob>) = withContext(Dispatchers.IO) {
        val names = jobs.mapTo(HashSet()) { it.displayName }
        listOf(EditedName, SlowMotionName).forEach { prefix ->
            runCatching { deleteHiddenRows(context, MediaKind.Video, Folder, prefix, processStartMillis()) { it in names } }
        }
    }

    private suspend fun customLut(recipe: VideoEditRecipe) = recipe.colorGrade.lut.customId?.let { id ->
        val database = GalleryDatabaseFactory.open(context)
        val repository = LutRepository(context.contentResolver, database.colorEditDao(), File(context.filesDir, "luts"))
        val lut = runCatching { repository.load(id) }.getOrNull() ?: throw ExplainedFailure(
            context.getString(com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_lut_unavailable),
        )
        lut to database.colorEditDao().customLut(id)?.sha256.orEmpty()
    }

    private fun explained(job: VideoExportJob, failure: Throwable): Throwable {
        if (generateSequence(failure) { it.cause }.take(16).any { it is HdrVideoExportUnsupportedException }) {
            return ExplainedFailure(context.getString(R.string.video_export_hdr_unsupported), WorkFailure.Unsupported, failure)
        }
        return withSourceProblem(context, job.inputUri.toUri(), failure)
    }

    companion object {
        const val EditedName = "Lightforge-edited"
        const val SlowMotionName = "Lightforge-slow-motion"
        private const val Folder = "Movies/Lightforge"
    }
}
