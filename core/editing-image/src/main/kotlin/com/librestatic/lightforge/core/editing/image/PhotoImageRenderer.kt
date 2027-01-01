package com.librestatic.lightforge.core.editing.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.os.Trace
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Matrix
import android.net.Uri
import com.librestatic.lightforge.core.editing.image.grade.CpuPhotoGrader
import com.librestatic.lightforge.core.editing.image.grade.PhotoGradeParams
import com.librestatic.lightforge.core.editing.image.grade.PhotoGrader
import com.librestatic.lightforge.core.editing.image.grade.PhotoLocalBase
import com.librestatic.lightforge.core.editing.image.grade.PhotoLut
import com.librestatic.lightforge.core.editing.image.grade.PhotoLutBaker
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.PartialPictureProbeDimension
import com.librestatic.lightforge.core.model.pictureShowsNothing
import com.librestatic.lightforge.core.model.work.PartialWork
import com.librestatic.lightforge.core.model.work.WorkFailedException
import com.librestatic.lightforge.core.model.work.WorkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageBounds(val width: Int, val height: Int, val mimeType: String?)

/** A lossy fallback the export applied; the UI maps each one to a localized notice. */
enum class PhotoExportWarning {
    /** The source exceeded the bitmap budget, so the tiled path wrote a PNG. */
    FullResolutionPng,
    /** HEIC/AVIF HDR gain maps and container metadata were not carried into the re-encode. */
    HdrMetadataNotCopied,
}

sealed interface PhotoExportOutcome {
    data class Completed(
        val file: File,
        val width: Int,
        val height: Int,
        val wasDownscaled: Boolean,
        val warnings: List<PhotoExportWarning> = emptyList(),
        val mimeType: String? = null,
        /** Id of a look whose LUT could not be resolved; the export rendered without it. */
        val missingLookId: String? = null,
    ) : PhotoExportOutcome

    /** [reason] is diagnostic English; the UI shows a localized message chosen by [kind]. */
    data class Failure(
        val reason: String,
        val recoverable: Boolean = true,
        val kind: PhotoExportFailureKind = PhotoExportFailureKind.Failed,
        val cause: Throwable? = null,
    ) : PhotoExportOutcome
}

enum class PhotoExportFailureKind { DecodeFailed, Failed }

/**
 * Bounded native image renderer. Preview never decodes a full 200 MP source; identity exports
 * stream original bytes while large transformed sources use the tiled PNG path instead of
 * allocating a full-resolution Android Bitmap.
 */
class PhotoImageRenderer(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxExportPixels: Long = 24_000_000L,
    /** Runs the ADR-045 colour grade on the geometry result. Pass `PhotoGraders.default(context)` for the GPU. */
    private val grader: PhotoGrader = CpuPhotoGrader(),
    /** Resolves a look id to its LUT; null means the look is missing and is skipped. */
    private val lookResolver: (String) -> PhotoLut? = PhotoLutBaker::bake,
    /** Loads the pictures behind Draw image layers; defaults to decoding the layer's uri through [resolver]. */
    private val drawImageLoader: DrawBitmapLoader = ContentResolverDrawBitmapLoader(resolver),
) {
    init { require(maxExportPixels >= 1_000_000L) }

    suspend fun bounds(uri: Uri): ImageBounds = withContext(ioDispatcher) {
        decodeBounds(uri)
    }

    suspend fun renderPreview(uri: Uri, recipe: EditRecipe, maxDimension: Int): Bitmap =
        withContext(ioDispatcher) {
            require(maxDimension in 256..8_192)
            val sourceBounds = decodeBounds(uri)
            requireSomethingToShow(uri, sourceBounds)
            val sample = sampleForDimension(sourceBounds.width, sourceBounds.height, maxDimension)
            val decoded = decode(uri, sample)
                ?: throw IOException("Unable to decode image preview")
            val orientation = orientationFor(uri)
            applyRecipe(decoded, orientation + recipe.operations, orientation = orientation)
        }

    /**
     * Copies [source]'s capture EXIF (date, GPS, camera) into an upright [destination] of
     * [width] x [height] that was encoded outside this renderer. Returns false when not possible.
     */
    suspend fun copyCaptureMetadata(source: Uri, destination: File, width: Int, height: Int): Boolean =
        withContext(ioDispatcher) { PhotoExifMetadata.copy(resolver, source, destination, width, height) }

    /** Applies a recipe to an already decoded bitmap, consuming it when a transform replaces it. */
    suspend fun renderDecoded(source: Bitmap, recipe: EditRecipe): Bitmap = withContext(ioDispatcher) {
        applyRecipe(source, recipe.operations)
    }

    /**
     * Applies only the geometry operations (crop, rotate, flip, straighten, perspective) of
     * [recipe] to [source], in recipe order, consuming it when a transform replaces it. The colour
     * stage is left to [grade], so a live preview can cache the geometry result.
     */
    suspend fun renderGeometry(source: Bitmap, recipe: EditRecipe): Bitmap = withContext(ioDispatcher) {
        applyGeometry(source, recipe.operations)
    }

    /**
     * Paints the Draw layers of [recipe] (if any) onto the geometry-applied, graded [frame], which was rendered from an
     * upright source of [sourceWidth] x [sourceHeight] pixels, and returns the result. Reuses [frame] when it is mutable.
     * For the geometry/grade split used by live previews; [renderDecoded] and [export] do this themselves.
     */
    suspend fun renderDraw(frame: Bitmap, sourceWidth: Int, sourceHeight: Int, recipe: EditRecipe): Bitmap =
        withContext(ioDispatcher) {
            val layers = drawLayersOf(recipe.operations)
            if (layers.isEmpty()) return@withContext frame
            drawLayers(frame, layers, DrawGeometry.forOperations(sourceWidth, sourceHeight, recipe.operations))
        }

    /** The grade parameters [recipe] resolves to, including [PhotoGradeParams.missingLookId]. */
    fun gradeParams(operations: List<EditOperation>): PhotoGradeParams =
        PhotoGradeParams.from(operations, lookResolver)

    /**
     * Colour-grades the geometry-applied [frame] with [params] using this renderer's grader. The
     * local base is built from [frame] when needed, unless the caller passes a [base] from
     * [buildLocalBase]; the base is sampled by frame UV, so one built from a larger frame can grade
     * a downscale of it. Does not recycle [frame]; identity params return [frame] itself.
     */
    suspend fun grade(frame: Bitmap, params: PhotoGradeParams, base: PhotoLocalBase? = null): Bitmap =
        withContext(ioDispatcher) { gradeFrame(frame, params, recycleInput = false, suppliedBase = base) }

    /** The blurred luma base of [frame], for callers that grade the same frame (or its downscales) repeatedly. */
    suspend fun buildLocalBase(frame: Bitmap): PhotoLocalBase = withContext(ioDispatcher) { PhotoLocalBase.from(frame) }

    /**
     * Exports [recipe] applied to the upright source. [preserveMetadata] copies capture EXIF
     * (date, GPS, camera) into re-encoded output; share sanitizing leaves it off to strip EXIF.
     */
    suspend fun export(
        uri: Uri,
        recipe: EditRecipe,
        destination: File,
        onProgress: suspend (Long) -> Unit = {},
        preserveMetadata: Boolean = false,
        /**
         * Exact progress (0..1), reported only on the paths that know their length: a plain copy of the source and
         * the tiled export. The single-bitmap path reports nothing, since it has no honest fraction to give.
         */
        onFraction: suspend (Float) -> Unit = {},
        /**
         * Where the finished bands of a tiled export are kept. With it, an export that is cut short, by a cancellation
         * or by the end of the process, goes on from them the next time. Its files belong to the caller.
         */
        partial: PartialWork? = null,
    ): PhotoExportOutcome = withContext(ioDispatcher) {
        // Async slice: the export suspends and may resume on another IO thread.
        val traceCookie = System.identityHashCode(destination)
        Trace.beginAsyncSection("PhotoExport", traceCookie)
        try {
            coroutineContext.ensureActive()
            val sourceBounds = decodeBounds(uri)
            if (recipe.isIdentity) {
                copyIdentity(uri, destination, onProgress, onFraction)
                return@withContext PhotoExportOutcome.Completed(
                    destination,
                    sourceBounds.width,
                    sourceBounds.height,
                    wasDownscaled = false,
                    mimeType = sourceBounds.mimeType,
                )
            }
            requireSomethingToShow(uri, sourceBounds)
            val orientation = orientationFor(uri)
            val uprightRecipe = if (orientation.isEmpty()) recipe else recipe.copy(operations = orientation + recipe.operations)
            val gradeParams = PhotoGradeParams.from(uprightRecipe.operations, lookResolver)
            val sourcePixels = sourceBounds.width.toLong() * sourceBounds.height.toLong()
            if (sourcePixels > maxExportPixels) {
                // The tiled plan maps output tiles back through the leading orientation ops, so
                // region-decoded tiles are rotated/flipped like the single-bitmap path.
                val tiled = exportTiled(
                    uri, sourceBounds, uprightRecipe, orientation.size, gradeParams, destination, partial, preserveMetadata,
                    onProgress, onFraction,
                )
                return@withContext PhotoExportOutcome.Completed(
                    file = tiled.file,
                    width = tiled.width,
                    height = tiled.height,
                    wasDownscaled = false,
                    warnings = listOf(PhotoExportWarning.FullResolutionPng) +
                        if (sourceBounds.mimeType?.contains("heic", true) == true ||
                            sourceBounds.mimeType?.contains("avif", true) == true
                        ) {
                            listOf(PhotoExportWarning.HdrMetadataNotCopied)
                        } else {
                            emptyList()
                        },
                    mimeType = "image/png",
                    missingLookId = gradeParams.missingLookId,
                )
            }
            // The > maxExportPixels branch above is the tiled path; regular exports stay at
            // source resolution and therefore never silently downsample transformed content.
            val sample = 1
            val decoded = decode(uri, sample)
                ?: return@withContext PhotoExportOutcome.Failure(
                    "Unable to decode source image",
                    kind = PhotoExportFailureKind.DecodeFailed,
                )
            val rendered = try {
                applyRecipe(decoded, uprightRecipe.operations, gradeParams, orientation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (!decoded.isRecycled) decoded.recycle()
                return@withContext PhotoExportOutcome.Failure(failure.message ?: "Image render failed", cause = failure)
            }
            coroutineContext.ensureActive()
            destination.parentFile?.mkdirs()
            val renderedWidth = rendered.width
            val renderedHeight = rendered.height
            if (!destination.outputStream().use { output ->
                    rendered.compress(compressFormat(sourceBounds.mimeType), 95, output)
                }
            ) {
                if (!rendered.isRecycled) rendered.recycle()
                return@withContext PhotoExportOutcome.Failure("Image encoder rejected output")
            }
            if (!rendered.isRecycled) rendered.recycle()
            check(destination.isFile && destination.length() > 0) { "Image export is empty" }
            if (preserveMetadata) {
                PhotoExifMetadata.copy(resolver, uri, destination, renderedWidth, renderedHeight)
            }
            PhotoExportOutcome.Completed(
                file = destination,
                width = renderedWidth,
                height = renderedHeight,
                wasDownscaled = false,
                warnings = buildList {
                    if (sourceBounds.mimeType?.contains("heic", true) == true ||
                        sourceBounds.mimeType?.contains("avif", true) == true
                    ) add(PhotoExportWarning.HdrMetadataNotCopied)
                },
                mimeType = compressMime(sourceBounds.mimeType),
                missingLookId = gradeParams.missingLookId,
            )
        } catch (cancelled: CancellationException) {
            destination.delete()
            throw cancelled
        } catch (failure: Throwable) {
            destination.delete()
            PhotoExportOutcome.Failure(failure.message ?: "Image export failed", cause = failure)
        } finally {
            Trace.endAsyncSection("PhotoExport", traceCookie)
        }
    }

    /** The result is a file of [partial], or [destination] when nobody keeps the bands. */
    private suspend fun exportTiled(
        uri: Uri,
        sourceBounds: ImageBounds,
        recipe: EditRecipe,
        orientationOperations: Int,
        gradeParams: PhotoGradeParams,
        destination: File,
        partial: PartialWork?,
        preserveMetadata: Boolean,
        onProgress: suspend (Long) -> Unit,
        onFraction: suspend (Float) -> Unit,
    ): TiledPngExportResult {
        val bands = partial ?: PartialWork.open(File(destination.path + ".bands"), "single run")
        try {
            val result = TiledPngPhotoExporter(resolver).export(
                uri = uri,
                sourceWidth = sourceBounds.width,
                sourceHeight = sourceBounds.height,
                recipe = recipe,
                onProgress = onProgress,
                onFraction = onFraction,
                grader = grader,
                gradeParams = gradeParams,
                orientationOperations = orientationOperations,
                drawImageLoader = drawImageLoader,
                partial = bands,
                partName = TiledPartName,
                metadataChunks = { width, height ->
                    if (preserveMetadata) PhotoExifMetadata.pngChunks(resolver, uri, bands.directory, width, height)
                    else ByteArray(0)
                },
            )
            if (partial != null) return result
            destination.delete()
            check(result.file.renameTo(destination)) { "Tiled PNG export could not be kept" }
            return result.copy(file = destination)
        } finally {
            if (partial == null) bands.clear()
        }
    }

    /** The EXIF orientation fix, prefixed to the recipe so every operation sees the upright image. */
    private fun orientationFor(uri: Uri): List<EditOperation> =
        orientationOperations(PhotoExifMetadata.readOrientation(resolver, uri))

    private fun decodeBounds(uri: Uri): ImageBounds {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw WorkFailedException(WorkFailure.SourceDamaged, "Invalid image bounds")
        }
        return ImageBounds(options.outWidth, options.outHeight, options.outMimeType)
    }

    private fun decode(uri: Uri, sample: Int): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /**
     * BitmapFactory answers a damaged file with whatever it could read and no error, which for a file that stops
     * near its start is a blank picture. The rule: a photo is refused only when the decoder says part of it is
     * missing (or cannot read it at all) and what it did read shows nothing. A complete file is never refused,
     * whatever follows its end, and a photo that shows stays editable as far as it shows.
     */
    private fun requireSomethingToShow(uri: Uri, bounds: ImageBounds) {
        var partial = false
        val read = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleForDimension(bounds.width, bounds.height, PartialPictureProbeDimension))
                decoder.setOnPartialImageListener {
                    partial = true
                    true
                }
            }
        } catch (failure: ImageDecoder.DecodeException) {
            throw WorkFailedException(WorkFailure.SourceDamaged, "Image cannot be decoded: ${failure.message}")
        }
        try {
            if (partial && showsNothing(read)) {
                throw WorkFailedException(WorkFailure.SourceDamaged, "Image is cut short before anything shows")
            }
        } finally {
            read.recycle()
        }
    }

    private fun showsNothing(picture: Bitmap): Boolean {
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        return pictureShowsNothing(pixels)
    }

    private fun sampleForDimension(width: Int, height: Int, maxDimension: Int): Int =
        ceil(max(width, height).toDouble() / maxDimension.toDouble()).roundToInt().coerceAtLeast(1)

    private suspend fun copyIdentity(
        uri: Uri,
        destination: File,
        onProgress: suspend (Long) -> Unit,
        onFraction: suspend (Float) -> Unit,
    ) {
        destination.parentFile?.mkdirs()
        val length = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        var total = 0L
        resolver.openInputStream(uri)?.use { input ->
            destination.outputStream().use { output ->
                val buffer = ByteArray(256 * 1_024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    output.write(buffer, 0, read)
                    total += read
                    onProgress(total)
                    if (length > 0) onFraction((total.toDouble() / length).toFloat().coerceIn(0f, 1f))
                }
            }
        } ?: throw IOException("Unable to open source image")
        check(total > 0) { "Source image is empty" }
    }

    /**
     * Geometry in recipe order, then the colour grade of the whole final frame, then the Draw layers. The first
     * [orientation].size [operations] are the EXIF fix-up; Draw layers are anchored to the frame after it.
     */
    private fun applyRecipe(
        source: Bitmap,
        operations: List<EditOperation>,
        params: PhotoGradeParams = PhotoGradeParams.from(operations, lookResolver),
        orientation: List<EditOperation> = emptyList(),
    ): Bitmap {
        val layers = drawLayersOf(operations)
        val geometry = if (layers.isEmpty()) null else DrawGeometry.forOrientedSource(
            source.width, source.height, orientation, operations.drop(orientation.size),
        )
        val graded = gradeFrame(applyGeometry(source, operations), params, recycleInput = true)
        return if (geometry == null) graded else drawLayers(graded, layers, geometry)
    }

    private fun drawLayersOf(operations: List<EditOperation>): List<DrawLayer> =
        operations.filterIsInstance<EditOperation.Draw>().lastOrNull()?.layers.orEmpty()

    private fun drawLayers(frame: Bitmap, layers: List<DrawLayer>, geometry: DrawGeometry): Bitmap {
        val target = if (frame.isMutable) frame else frame.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IOException("Unable to allocate the draw layer")
        DrawLayerRasterizer.draw(target, layers, geometry, imageLoader = drawImageLoader)
        if (target !== frame && !frame.isRecycled) frame.recycle()
        return target
    }

    private fun gradeFrame(
        frame: Bitmap,
        params: PhotoGradeParams,
        recycleInput: Boolean,
        suppliedBase: PhotoLocalBase? = null,
    ): Bitmap {
        if (params.isIdentity) return frame
        val base = if (params.needsLocalBase) suppliedBase ?: PhotoLocalBase.from(frame) else null
        val graded = grader.grade(frame, params, base, 0, 0, frame.width, frame.height)
        if (recycleInput && graded !== frame && !frame.isRecycled) frame.recycle()
        return graded
    }

    private fun applyGeometry(source: Bitmap, operations: List<EditOperation>): Bitmap {
        var current = source
        operations.forEach { operation ->
            val next = when (operation) {
                is EditOperation.Crop -> crop(current, operation)
                is EditOperation.Rotate -> transform(current, Matrix().apply { postRotate(operation.degrees.toFloat()) })
                is EditOperation.Flip -> transform(current, Matrix().apply { postScale(if (operation.horizontal) -1f else 1f, if (operation.horizontal) 1f else -1f) })
                is EditOperation.Straighten -> straighten(current, operation.degrees)
                is EditOperation.Perspective -> perspective(current, operation)
                // Colour operations are applied once, after all geometry, by the grader.
                is EditOperation.Tone, is EditOperation.Filter, is EditOperation.RawDevelop,
                is EditOperation.Adjust, is EditOperation.ColorMix, is EditOperation.Look,
                is EditOperation.Draw -> current
            }
            if (next !== current && !current.isRecycled) current.recycle()
            current = next
        }
        return current
    }

    private fun crop(bitmap: Bitmap, operation: EditOperation.Crop): Bitmap {
        val left = (bitmap.width * operation.leftPermille / 1_000f).roundToInt().coerceIn(0, bitmap.width - 1)
        val top = (bitmap.height * operation.topPermille / 1_000f).roundToInt().coerceIn(0, bitmap.height - 1)
        val right = (bitmap.width * operation.rightPermille / 1_000f).roundToInt().coerceIn(left + 1, bitmap.width)
        val bottom = (bitmap.height * operation.bottomPermille / 1_000f).roundToInt().coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    private fun transform(bitmap: Bitmap, matrix: Matrix): Bitmap =
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)

    /** Maps the quad of source corners onto the full frame, keeping the frame size. */
    private fun perspective(bitmap: Bitmap, operation: EditOperation.Perspective): Bitmap {
        if (operation.isIdentity) return bitmap
        val values = PerspectiveGeometry.matrixValues(operation.corners, bitmap.width, bitmap.height)
            ?: return bitmap
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(output).drawBitmap(
            bitmap,
            Matrix().apply { setValues(values) },
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return output
    }

    private fun straighten(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val rotated = transform(bitmap, Matrix().apply { postRotate(degrees) })
        val (width, height) = StraightenGeometry.inscribedSize(bitmap.width, bitmap.height, degrees)
        val cropWidth = width.coerceIn(1, rotated.width)
        val cropHeight = height.coerceIn(1, rotated.height)
        val result = Bitmap.createBitmap(
            rotated,
            (rotated.width - cropWidth) / 2,
            (rotated.height - cropHeight) / 2,
            cropWidth,
            cropHeight,
        )
        if (result !== rotated && !rotated.isRecycled) rotated.recycle()
        return result
    }

    private fun compressFormat(mimeType: String?): Bitmap.CompressFormat = when (mimeType?.lowercase()) {
        "image/png" -> Bitmap.CompressFormat.PNG
        "image/webp", "image/webp-lossless" -> Bitmap.CompressFormat.WEBP_LOSSLESS
        else -> Bitmap.CompressFormat.JPEG
    }

    private fun compressMime(mimeType: String?): String = when (mimeType?.lowercase()) {
        "image/png" -> "image/png"
        "image/webp", "image/webp-lossless" -> "image/webp"
        else -> "image/jpeg"
    }

    private companion object {
        const val TiledPartName = "tiled.png"
    }
}
