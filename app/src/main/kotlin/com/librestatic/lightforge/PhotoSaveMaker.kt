package com.librestatic.lightforge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.librestatic.lightforge.core.editing.image.PhotoExportFailureKind
import com.librestatic.lightforge.core.editing.image.PhotoExportOutcome
import com.librestatic.lightforge.core.editing.image.PhotoImageRenderer
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.PublishedCopy
import com.librestatic.lightforge.core.mediastore.ResumableMediaPublisher
import com.librestatic.lightforge.core.mediastore.deleteHiddenRows
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RawDevelopmentSettings
import com.librestatic.lightforge.core.model.RawOutputFormat
import com.librestatic.lightforge.core.model.work.NotEnoughSpaceException
import com.librestatic.lightforge.core.model.work.PartialWork
import com.librestatic.lightforge.core.model.work.WorkFailedException
import com.librestatic.lightforge.core.model.work.WorkFailure
import com.librestatic.lightforge.core.raw.RawDeveloper
import com.librestatic.lightforge.core.raw.RawExportFailureKind
import com.librestatic.lightforge.core.raw.RawExportOutcome
import com.librestatic.lightforge.feature.objecteraser.InpaintingSession
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage
import com.librestatic.lightforge.feature.photoeditor.PhotoPoint
import com.librestatic.lightforge.feature.photoeditor.R as EditorR
import com.librestatic.lightforge.feature.photoeditor.eraseRegionsFor
import com.librestatic.lightforge.core.model.exactSaveFraction
import com.librestatic.lightforge.feature.photoeditor.photoGeometryOperations
import com.librestatic.lightforge.feature.photoeditor.projectToEdited
import com.librestatic.lightforge.feature.subjectclip.SubjectClipper
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** One edited copy to make from [uri]. */
internal class PhotoSaveJob(
    val id: Long,
    val uri: Uri,
    val order: PhotoSaveOrder,
    /** [order] as it was written down; kept parts are only used again for the very same one. */
    val orderText: String,
    /** The format the copy is saved in unless the edit needs another one. */
    val mimeType: String,
    val pixels: Long,
    /** The eraser of the editor, which has its model open already. */
    val inpainting: InpaintingSession?,
)

internal class SavedPhoto(val copy: PublishedCopy, val made: FinishedPhoto)

/**
 * Makes an edited copy and adds it to the library. With the parts of a [PendingWork] job a later run goes on from what
 * an earlier one had finished, and the copy is added once however often the app is closed on the way.
 */
internal class PhotoSaveMaker(
    private val context: Context,
    private val renderer: () -> PhotoImageRenderer,
    private val ensureSpace: (Long) -> Unit,
) {
    private val resolver = context.contentResolver

    /** [keptParts] opens the parts of this job for a signature; null when nobody could go on with it later. */
    suspend fun make(
        job: PhotoSaveJob,
        keptParts: ((signature: String) -> PartialWork)?,
        report: (EditorSaveProgress) -> Unit,
    ): SavedPhoto = withContext(Dispatchers.IO) {
        val oneRun = File(context.cacheDir, "$ScratchPrefix${job.id}")
        var spec: MediaWriteSpec? = null
        var publisher: ResumableMediaPublisher? = null
        try {
            val parts = keptParts?.invoke("${sourceSignature(context, job.uri)}\n${job.orderText}")
                ?: PartialWork.open(oneRun, "one run")
            val made = draw(job, parts, report)
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(made.mimeType) ?: made.extension
            val target = MediaWriteSpec(
                MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Image, "$NamePrefix${job.id}.$extension", made.mimeType, Folder,
            ).also { spec = it }
            val publishing = ResumableMediaPublisher(resolver, parts).also { publisher = it }
            val size = made.file.length()
            if (!publishing.hasStarted) ensureSpace(size)
            report(EditorSaveProgress(EditorSaveStage.Saving, 0f))
            val copy = publishing.publish(
                made.file, target,
                onProgress = { copied -> exactSaveFraction(copied, size)?.let { report(EditorSaveProgress(EditorSaveStage.Saving, it)) } },
                onVerifying = { report(EditorSaveProgress(EditorSaveStage.AddingToLibrary)) },
            )
            report(EditorSaveProgress(EditorSaveStage.AddingToLibrary))
            SavedPhoto(copy, made)
        } catch (cancelled: CancellationException) {
            // The next run goes on from here, unless there will not be one.
            if (keptParts == null) withContext(NonCancellable) { runCatching { publisher?.discard(spec) } }
            throw cancelled
        } catch (failure: Throwable) {
            withContext(NonCancellable) { runCatching { publisher?.discard(spec) } }
            throw withSourceProblem(context, job.uri, failure)
        } finally {
            oneRun.deleteRecursively()
        }
    }

    /** Removes what a copy that will not be finished left hidden in the library. */
    suspend fun deleteHidden(id: Long) = withContext(Dispatchers.IO) {
        runCatching { deleteHiddenRows(context, MediaKind.Image, Folder, "$NamePrefix$id.") }
    }

    /** Removes the hidden files of copies that nobody will go on with, such as edits made for another app. */
    suspend fun sweepHidden(jobs: Set<Long>, before: Long) = withContext(Dispatchers.IO) {
        runCatching {
            deleteHiddenRows(context, MediaKind.Image, Folder, NamePrefix, addedBeforeMillis = before) { name ->
                jobs.any { name.startsWith("$NamePrefix$it.") }
            }
        }
    }

    private suspend fun draw(job: PhotoSaveJob, parts: PartialWork, report: (EditorSaveProgress) -> Unit): FinishedPhoto {
        val order = job.order
        val isTiff = order.isRaw && order.rawFormat == RawOutputFormat.Tiff16Srgb
        val afterRaw = order.recipe.copy(operations = order.recipe.operations.filterNot { it is EditOperation.RawDevelop })
        val wantsBitmap = order.clipSeed != null || order.eraseMarks.isNotEmpty()
        if (isTiff && !afterRaw.isIdentity) throw refused(EditorR.string.photo_editor_tiff_geometry_unsupported)
        if (wantsBitmap && !order.isRaw) {
            val bounds = renderer().bounds(job.uri)
            if (bounds.width.toLong() * bounds.height > MaxBitmapPixels) throw refused(EditorR.string.photo_editor_experimental_too_large)
        }
        val needed = photoSaveBytes(job.pixels, order.isRaw, isTiff, inBands = !order.recipe.isIdentity && job.pixels > MaxBitmapPixels)
        val scratch = File(parts.directory, "raw-scratch").also { it.deleteRecursively() }
        val present = parts.directory.walkBottomUp().filter(File::isFile).sumOf(File::length)
        ensureSpace((needed - present).coerceAtLeast(0))
        val outputMime = when {
            isTiff -> "image/tiff"
            order.isRaw -> "image/jpeg"
            else -> job.mimeType
        }
        val extension = if (isTiff) "tif" else MimeTypeMap.getSingleton().getExtensionFromMimeType(outputMime) ?: "jpg"
        val ownInpainting = lazy { InpaintingSession(context) }
        try {
            return PhotoSaveSteps(parts, Tools(job, outputMime, scratch, { job.inpainting ?: ownInpainting.value }) {
                report(EditorSaveProgress(EditorSaveStage.Preparing, it))
            }).make(
                isRaw = order.isRaw,
                geometryAfterRaw = !afterRaw.isIdentity,
                hasEraseMarks = order.eraseMarks.isNotEmpty(),
                isCutOut = order.clipSeed != null,
                mimeType = outputMime,
                extension = extension,
            )
        } finally {
            if (ownInpainting.isInitialized()) ownInpainting.value.close()
            scratch.deleteRecursively()
        }
    }

    private fun refused(message: Int) = ExplainedFailure(context.getString(message))

    private inner class Tools(
        private val job: PhotoSaveJob,
        private val outputMime: String,
        private val scratch: File,
        private val inpainting: () -> InpaintingSession,
        private val onFraction: (Float) -> Unit,
    ) : PhotoSaveTools {
        private val order = job.order

        override suspend fun develop(to: File): DrawnPhoto {
            val settings = order.recipe.operations.asReversed().filterIsInstance<EditOperation.RawDevelop>()
                .firstOrNull()?.settings ?: RawDevelopmentSettings()
            // Developing a RAW file has no honest progress to show.
            return when (val result = RawDeveloper(resolver, scratch).export(job.uri, settings, order.rawFormat, to)) {
                is RawExportOutcome.Completed -> {
                    // The developer writes pixels only: without this the copy has no date, camera or location.
                    if (result.mimeType == "image/jpeg") {
                        renderer().copyCaptureMetadata(job.uri, result.file, result.width, result.height)
                    }
                    DrawnPhoto(result.file, result.width, result.height, result.mimeType)
                }
                is RawExportOutcome.Failure -> throw rawFailure(result)
            }
        }

        override suspend fun render(from: File?, to: File, bands: PartialWork): DrawnPhoto {
            val recipe = order.recipe.copy(operations = order.recipe.operations.filterNot { it is EditOperation.RawDevelop })
            val source = from?.let(Uri::fromFile) ?: job.uri
            val result = completed(
                renderer().export(
                    source, recipe, to, preserveMetadata = true, onFraction = { onFraction(it) }, partial = bands,
                ),
            )
            // Bands get their details while they are made, from the developed file. This is for the other pictures.
            if (from != null && result.file == to) renderer().copyCaptureMetadata(job.uri, to, result.width, result.height)
            return DrawnPhoto(result.file, result.width, result.height, result.mimeType, result.warnings, result.missingLookId)
        }

        override suspend fun renderWhole(to: File) {
            // A full-frame crop forces a decoded, upright render even for an unedited photo.
            val recipe = order.recipe.let {
                if (it.isIdentity) it.copy(operations = listOf(EditOperation.Crop(0, 0, 1_000, 1_000))) else it
            }
            completed(renderer().export(job.uri, recipe, to))
        }

        override suspend fun erase(from: File, to: File, lossless: Boolean): DrawnPhoto {
            val whole = decode(from)
            val erased = try {
                inpainting().erase(whole, eraseRegionsFor(marks(), whole.width, whole.height)).bitmap
            } finally {
                whole.recycle()
            }
            val width = erased.width
            val height = erased.height
            val format = when {
                lossless || outputMime == "image/png" -> Bitmap.CompressFormat.PNG
                outputMime == "image/webp" -> Bitmap.CompressFormat.WEBP_LOSSY
                else -> Bitmap.CompressFormat.JPEG
            }
            write(erased, format, 95, to)
            // The same capture details as a normal copy; the pixels are already upright.
            if (!lossless) renderer().copyCaptureMetadata(job.uri, to, width, height)
            return DrawnPhoto(to, width, height, if (lossless) "image/png" else outputMime)
        }

        override suspend fun cutOut(from: File, to: File) {
            val seed = requireNotNull(order.clipSeed)
            val whole = decode(from)
            val clip = try {
                withContext(Dispatchers.Default) {
                    val clipper = SubjectClipper()
                    val full = clipper.clipSubject(whole, (seed.x * whole.width).toInt(), (seed.y * whole.height).toInt())
                    if (full.isEmpty) full else clipper.cropToSubject(full)
                }
            } finally {
                whole.recycle()
            }
            if (clip.isEmpty) {
                clip.bitmap.recycle()
                throw refused(EditorR.string.photo_editor_clip_no_subject)
            }
            write(clip.bitmap, Bitmap.CompressFormat.PNG, 100, to)
        }

        /** The marks in the coordinates of the edited picture. */
        private fun marks(): List<PhotoPoint> {
            if (order.eraseGeometry != null) return order.eraseMarks
            val geometry = photoGeometryOperations(order.recipe.operations)
            return order.eraseMarks.mapNotNull { projectToEdited(it, geometry) }
        }

        private fun decode(file: File): Bitmap =
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
                ?: throw WorkFailedException(WorkFailure.Unknown, "The rendered photo could not be read")

        private fun write(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int, to: File) = try {
            to.outputStream().use { check(bitmap.compress(format, quality, it)) { "The photo could not be written" } }
        } finally {
            bitmap.recycle()
        }

        private fun completed(outcome: PhotoExportOutcome): PhotoExportOutcome.Completed = when (outcome) {
            is PhotoExportOutcome.Completed -> outcome
            is PhotoExportOutcome.Failure -> throw when (outcome.kind) {
                PhotoExportFailureKind.DecodeFailed -> WorkFailedException(WorkFailure.SourceDamaged, outcome.reason, outcome.cause)
                PhotoExportFailureKind.Failed -> outcome.cause ?: IllegalStateException(outcome.reason)
            }
        }

        private fun rawFailure(failure: RawExportOutcome.Failure): Throwable = when (failure.kind) {
            RawExportFailureKind.InsufficientStorage -> NotEnoughSpaceException(
                (failure.requiredMegabytes * 1_024 * 1_024 - scratch.usableSpace).coerceAtLeast(1),
            )
            RawExportFailureKind.TooLargeForJpeg -> refused(EditorR.string.photo_editor_error_raw_too_large)
            RawExportFailureKind.RenderFailed ->
                ExplainedFailure(context.getString(EditorR.string.photo_editor_error_raw_render), WorkFailure.Unknown)
        }
    }

    companion object {
        const val ScratchPrefix = "photo-edit-"
        private const val NamePrefix = "Lightforge-edited-"
        private const val Folder = "Pictures/Lightforge"

        /** The largest photo that is worked on as one picture in memory. */
        private const val MaxBitmapPixels = 24_000_000L
    }
}
