package com.librestatic.lightforge.core.thumbnail

import com.librestatic.lightforge.core.mediastore.libraryType
import com.librestatic.lightforge.core.mediastore.mislabelledType
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.jxl.JxlAnimatedDrawable
import com.librestatic.lightforge.core.model.PartialPictureProbeDimension
import com.librestatic.lightforge.core.model.pictureShowsNothing
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max

class NativeImageDecoder private constructor(
    private val resolver: ContentResolver,
    private val videoFallback: VideoThumbnailFallback?,
    thumbnailDiskCache: ThumbnailDiskCache?,
) {
    constructor(resolver: ContentResolver) : this(resolver, null, null)

    /** Also thumbnails videos MediaProvider cannot parse (e.g. FLV) through Media3. */
    constructor(context: Context) : this(
        context.contentResolver,
        VideoThumbnailFallback(context),
        ThumbnailDiskCache(java.io.File(context.cacheDir, "decoded-thumbnails")),
    )

    private val heifFallback = HeifFallbackDecoder(resolver)
    private val jxlFallback = JxlFallbackDecoder(resolver, thumbnailDiskCache)

    /**
     * MediaProvider rejects some valid HEIFs (e.g. iOS HDR gain-map HEICs); those fall back to an
     * in-app container parse + MediaCodec decode.
     */
    @WorkerThread
    fun thumbnail(uri: Uri, size: Size, signal: CancellationSignal): Bitmap {
        val key = uri.toString()
        // MediaProvider would draw a mislabelled file as the kind its name says, and fail.
        resolver.mislabelledType(uri)?.let { type ->
            return if (type.startsWith("video/") && videoFallback != null) videoFallback.decodeThumbnail(uri, size, signal)
            else decodeAsFarAsItGoes(uri, maxOf(size.width, size.height))
        }
        if (key in rawFallbackThumbnailUris) return rawThumbnail(uri, size)
        if (key in jxlFallbackThumbnailUris) return jxlFallback.decodeThumbnail(uri, size, signal)
        if (videoFallback != null && key in videoFallbackThumbnailUris) {
            return videoFallback.decodeThumbnail(uri, size, signal)
        }
        if (key in failedThumbnailUris) {
            try {
                return heifFallback.decodeThumbnail(uri, size, signal)
            } catch (e: OperationCanceledException) {
                throw e
            } catch (_: IOException) {
                // Fall through to the platform path to surface its error.
            } catch (_: RuntimeException) {
            }
        }
        try {
            return orientRawThumbnail(uri, resolver.loadThumbnail(uri, size, signal))
        } catch (original: IOException) {
            val fallback = try {
                if (heifFallback.isHeif(uri)) heifFallback.decodeThumbnail(uri, size, signal) else null
            } catch (e: OperationCanceledException) {
                throw e
            } catch (e: IOException) {
                original.addSuppressed(e)
                null
            } catch (e: RuntimeException) {
                original.addSuppressed(e)
                null
            }
            if (fallback != null) {
                failedThumbnailUris[key] = true
                return fallback
            }
            val jxl = try {
                if (jxlFallback.isJxl(uri)) jxlFallback.decodeThumbnail(uri, size, signal) else null
            } catch (e: OperationCanceledException) {
                throw e
            } catch (e: IOException) {
                original.addSuppressed(e)
                null
            } catch (e: RuntimeException) {
                original.addSuppressed(e)
                null
            }
            if (jxl != null) {
                jxlFallbackThumbnailUris[key] = true
                return jxl
            }
            if (videoFallback != null && videoFallback.isVideo(uri)) {
                val video = try {
                    videoFallback.decodeThumbnail(uri, size, signal)
                } catch (e: IOException) {
                    original.addSuppressed(e)
                    throw original
                }
                videoFallbackThumbnailUris[key] = true
                return video
            }
            if (!isCameraRaw(uri)) {
                return cutShortThumbnail(uri, size, signal, original)
            }
            val raw = try {
                rawThumbnail(uri, size)
            } catch (e: IOException) {
                original.addSuppressed(e)
                throw original
            }
            rawFallbackThumbnailUris[key] = true
            return raw
        }
    }

    /** MediaProvider draws no thumbnail for a picture missing its last bytes, which the viewer shows. */
    private fun cutShortThumbnail(uri: Uri, size: Size, signal: CancellationSignal, original: IOException): Bitmap {
        if (resolver.libraryType(uri)?.startsWith("image/") != true) throw original
        signal.throwIfCanceled()
        return try {
            decodeAsFarAsItGoes(uri, maxOf(size.width, size.height))
        } catch (e: IOException) {
            original.addSuppressed(e)
            throw original
        }
    }

    /**
     * The same rule as the editor: a picture is refused only when it cannot be read at all, or when part of it is
     * missing and what was read shows nothing. A complete picture is never refused.
     */
    private fun decodeAsFarAsItGoes(uri: Uri, maxDimension: Int): Bitmap {
        var partial = false
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize((longest / maxDimension.coerceAtLeast(1)).coerceAtLeast(1))
            decoder.setOnPartialImageListener {
                partial = true
                true
            }
        }
        if (partial && showsNothing(picture)) {
            picture.recycle()
            throw IOException("Image is cut short before anything shows")
        }
        return picture
    }

    private fun showsNothing(picture: Bitmap): Boolean {
        val scale = minOf(1f, PartialPictureProbeDimension.toFloat() / maxOf(picture.width, picture.height))
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                picture,
                (picture.width * scale).toInt().coerceAtLeast(1),
                (picture.height * scale).toInt().coerceAtLeast(1),
                false,
            )
        } else {
            picture
        }
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        if (small !== picture) small.recycle()
        return pictureShowsNothing(pixels)
    }

    /** Sample before decode, then orient/fit the small preview; never materialize the full bitmap. */
    @WorkerThread
    fun screenPreview(uri: Uri, targetWidth: Int, targetHeight: Int): Bitmap =
        screenPreview(uri, targetWidth, targetHeight, preserveGainmap = false)

    /**
     * With [preserveGainmap], Ultra HDR images (API 34+) decode through [ImageDecoder] so the
     * returned bitmap keeps its [android.graphics.Gainmap] (possibly a hardware bitmap); every
     * other image, and every older device, takes the SDR path below.
     */
    @WorkerThread
    internal fun screenPreview(uri: Uri, targetWidth: Int, targetHeight: Int, preserveGainmap: Boolean): Bitmap {
        require(targetWidth > 0 && targetHeight > 0) { "Preview bounds must be positive" }
        if (preserveGainmap && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            gainmapPreview(uri, targetWidth, targetHeight)?.let { return it }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openFileDescriptor(uri, "r")?.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return heifPreview(uri, targetWidth, targetHeight, IOException("Image bounds unavailable"), preserveGainmap)
        }
        val requestedDivisor = max(1, max(bounds.outWidth / targetWidth, bounds.outHeight / targetHeight))
        var sampleSize = 1
        while (sampleSize * 2 <= requestedDivisor) sampleSize *= 2
        val decoded = resolver.openFileDescriptor(uri, "r")?.use {
            BitmapFactory.decodeFileDescriptor(
                it.fileDescriptor,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } ?: return heifPreview(uri, targetWidth, targetHeight, IOException("Image decode failed"), preserveGainmap)
        // BitmapFactory answers a file cut near its start with a blank picture and no error.
        if (showsNothing(decoded)) decodeAsFarAsItGoes(uri, PartialPictureProbeDimension).recycle()
        val oriented = applyExifOrientation(uri, decoded)
        val scale = minOf(
            1.0,
            targetWidth.toDouble() / oriented.width,
            targetHeight.toDouble() / oriented.height,
        )
        if (scale >= 1.0) return oriented
        return Bitmap.createScaledBitmap(
            oriented,
            (oriented.width * scale).toInt().coerceAtLeast(1),
            (oriented.height * scale).toInt().coerceAtLeast(1),
            true,
        ).also { if (it !== oriented) oriented.recycle() }
    }

    /**
     * Decodes a JPEG/HEIC/AVIF that advertises a gain map, with EXIF orientation applied natively
     * and the base and gain map scaled together. Returns null when the file is not Ultra HDR or
     * the platform cannot decode it, so the caller falls back to the SDR path.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun gainmapPreview(uri: Uri, targetWidth: Int, targetHeight: Int): Bitmap? {
        val mimeType = resolver.libraryType(uri).orEmpty().lowercase()
        // A blank type (file: URIs) is let through; the header scan and the decoded bitmap decide.
        if (mimeType.isNotEmpty() && mimeType !in GAINMAP_MIME_TYPES) return null
        if (!mayHaveGainmap(uri)) return null
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                // info.size is already in display orientation, so the fit needs no EXIF handling.
                val scale = minOf(
                    1.0,
                    targetWidth.toDouble() / info.size.width,
                    targetHeight.toDouble() / info.size.height,
                )
                if (scale < 1.0) {
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } catch (e: OperationCanceledException) {
            throw e
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }
        if (bitmap.hasGainmap()) return bitmap
        bitmap.recycle()
        return null
    }

    /** Cheap header scan so plain SDR files skip the extra decode; the decoded bitmap stays the authority. */
    private fun mayHaveGainmap(uri: Uri): Boolean = try {
        resolver.openInputStream(uri)?.use { input ->
            val head = ByteArray(GAINMAP_SCAN_BYTES)
            var read = 0
            while (read < head.size) {
                val n = input.read(head, read, head.size - read)
                if (n <= 0) break
                read += n
            }
            containsAscii(head, read, "hdrgm") || containsAscii(head, read, "gainmap")
        } ?: false
    } catch (_: IOException) {
        false
    }

    /**
     * HEIF and JPEG XL fallbacks for the viewer; their orientation comes from irot/imir and the
     * codestream, so EXIF is not applied.
     */
    private fun heifPreview(
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        original: IOException,
        keepHdr: Boolean = false,
    ): Bitmap {
        try {
            if (heifFallback.isHeif(uri)) return heifFallback.decodePrimary(uri, targetWidth, targetHeight)
            if (jxlFallback.isJxl(uri)) {
                return if (keepHdr) {
                    jxlFallback.decodeViewerPrimary(uri, targetWidth, targetHeight)
                } else {
                    jxlFallback.decodePrimary(uri, targetWidth, targetHeight)
                }
            }
        } catch (e: OperationCanceledException) {
            throw e
        } catch (e: IOException) {
            original.addSuppressed(e)
        } catch (e: RuntimeException) {
            original.addSuppressed(e)
        }
        throw original
    }

    /** Animated GIF/WebP stay animated; static formats use the bounded preview path. */
    @WorkerThread
    fun screenDrawable(uri: Uri, targetWidth: Int, targetHeight: Int): Drawable {
        require(targetWidth > 0 && targetHeight > 0) { "Preview bounds must be positive" }
        val mimeType = resolver.libraryType(uri).orEmpty().lowercase()
        jxlFallback.animatedDrawable(uri, targetWidth, targetHeight)?.let { return it }
        if (mimeType != "image/gif" && mimeType != "image/webp") {
            return BitmapDrawable(null, screenPreview(uri, targetWidth, targetHeight, preserveGainmap = true))
        }
        return ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val divisor = max(
                1,
                ceil(
                    max(
                        info.size.width.toDouble() / targetWidth,
                        info.size.height.toDouble() / targetHeight,
                    ),
                ).toInt(),
            )
            decoder.setTargetSampleSize(divisor)
            decoder.setOnPartialImageListener { false }
        }
    }

    @WorkerThread
    fun openTileSource(uri: Uri): LargeImageTileSource? = LargeImageTileSource.open(resolver, uri)

    @WorkerThread
    fun deepZoomAvailability(uri: Uri): DeepZoomAvailability = LargeImageTileSource.inspect(resolver, uri)

    /** Compatibility entry point; callers that need a session should use [openTileSource]. */
    @WorkerThread
    fun tile(uri: Uri, region: Rect, sampleSize: Int): Bitmap? =
        openTileSource(uri)?.use { it.decode(region, sampleSize) }

    /**
     * MediaProvider builds RAW thumbnails from the embedded preview without applying the DNG/TIFF
     * orientation, so a portrait DNG shows sideways in the grid while the viewer (which reads EXIF)
     * is upright. MediaStore already indexes that orientation; apply it here. Only landscape
     * bitmaps are checked: an unrotated sensor-sized preview is always landscape, and this keeps
     * the extra query off every other thumbnail.
     */
    private fun orientRawThumbnail(uri: Uri, thumbnail: Bitmap): Bitmap {
        if (thumbnail.width <= thumbnail.height) return thumbnail
        val (mimeType, orientation) = try {
            resolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.ORIENTATION),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return thumbnail
                cursor.getString(0).orEmpty().lowercase() to cursor.getInt(1)
            } ?: return thumbnail
        } catch (_: RuntimeException) {
            return thumbnail
        }
        // Camera RAW types are all image/x-*; the other image/x-* formats (BMP, ICO) carry no orientation.
        if (!mimeType.startsWith("image/x-") || orientation % 360 == 0) return thumbnail
        val matrix = Matrix().apply { setRotate(orientation.toFloat()) }
        return Bitmap.createBitmap(thumbnail, 0, 0, thumbnail.width, thumbnail.height, matrix, true)
            .also { if (it !== thumbnail) thumbnail.recycle() }
    }

    /**
     * Skia's DNG codec only scales some DefaultCrop sizes by some ratios ("invalid scale"), which
     * fails MediaProvider's thumbnail; retry the sampled decode with less subsampling until it works.
     */
    private fun rawThumbnail(uri: Uri, size: Size): Bitmap {
        var failure: IOException? = null
        for (factor in intArrayOf(1, 2, 4, 8)) {
            val decoded = try {
                screenPreview(uri, size.width * factor, size.height * factor)
            } catch (e: IOException) {
                failure?.let(e::addSuppressed)
                failure = e
                continue
            }
            val scale = minOf(1.0, size.width.toDouble() / decoded.width, size.height.toDouble() / decoded.height)
            if (scale >= 1.0) return decoded
            return Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            ).also { if (it !== decoded) decoded.recycle() }
        }
        throw failure ?: IOException("RAW thumbnail decode failed")
    }

    private fun isCameraRaw(uri: Uri): Boolean = try {
        // Camera RAW types are all image/x-*; BMP and ICO never reach this fallback in practice.
        resolver.libraryType(uri).orEmpty().lowercase().startsWith("image/x-")
    } catch (_: RuntimeException) {
        false
    }

    private fun applyExifOrientation(uri: Uri, source: Bitmap): Bitmap {
        val orientation = try {
            resolver.openFileDescriptor(uri, "r")?.use {
                ExifInterface(it.fileDescriptor).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setScale(-1f, 1f); postRotate(270f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setScale(-1f, 1f); postRotate(90f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        if (matrix.isIdentity) return source
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            .also { if (it !== source) source.recycle() }
    }
}

/** Ultra HDR metadata (XMP `hdrgm:` namespace, HEIC/AVIF gain map item) sits in the first bytes of the file. */
private const val GAINMAP_SCAN_BYTES = 256 * 1024
private val GAINMAP_MIME_TYPES = setOf("image/jpeg", "image/heic", "image/heif", "image/avif")

internal fun containsAscii(data: ByteArray, length: Int, needle: String): Boolean {
    val pattern = needle.toByteArray(Charsets.US_ASCII)
    if (pattern.isEmpty() || length < pattern.size) return false
    outer@ for (start in 0..length - pattern.size) {
        for (i in pattern.indices) if (data[start + i] != pattern[i]) continue@outer
        return true
    }
    return false
}

/** URIs whose platform thumbnail failed but decoded through the HEIF fallback (skips ~1.5 s of codec churn). */
private val failedThumbnailUris: MutableMap<String, Boolean> = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 256
    },
)

/** Camera RAW URIs whose platform thumbnail fails (Skia "invalid scale"); they go straight to the sampled decode. */
private val rawFallbackThumbnailUris: MutableMap<String, Boolean> = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 256
    },
)

/** JPEG XL URIs the platform cannot thumbnail; they go straight to libjxl. */
private val jxlFallbackThumbnailUris: MutableMap<String, Boolean> = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 256
    },
)

/** Video URIs MediaProvider cannot thumbnail (e.g. FLV); they go straight to the Media3 frame extractor. */
private val videoFallbackThumbnailUris: MutableMap<String, Boolean> = java.util.Collections.synchronizedMap(
    object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 256
    },
)

/** Reuses one seekable descriptor/region decoder and closes both deterministically. */
class LargeImageTileSource private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val decoder: BitmapRegionDecoder,
    val width: Int,
    val height: Int,
) : AutoCloseable {
    @WorkerThread
    fun decode(region: Rect, sampleSize: Int): Bitmap? = synchronized(decoder) {
        if (closed || !Rect(0, 0, width, height).contains(region)) return null
        return try {
            decoder.decodeRegion(
                region,
                BitmapFactory.Options().apply {
                    inSampleSize = boundedTileSample(region, sampleSize)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } catch (_: RuntimeException) {
            null
        }
    }

    override fun close() = synchronized(decoder) {
        if (closed) return
        closed = true
        @Suppress("DEPRECATION")
        decoder.recycle()
        descriptor.close()
    }

    private var closed = false

    companion object {
        @WorkerThread
        internal fun open(resolver: ContentResolver, uri: Uri): LargeImageTileSource? {
            val availability = inspect(resolver, uri) as? DeepZoomAvailability.Available ?: return null
            val descriptor = try {
                resolver.openFileDescriptor(uri, "r") ?: return null
            } catch (_: IOException) {
                return null
            } catch (_: SecurityException) {
                return null
            }
            return try {
                @Suppress("DEPRECATION")
                val decoder = BitmapRegionDecoder.newInstance(descriptor.fileDescriptor, false)
                LargeImageTileSource(descriptor, decoder, availability.width, availability.height)
            } catch (_: IOException) {
                descriptor.close()
                null
            } catch (_: IllegalArgumentException) {
                descriptor.close()
                null
            }
        }

        internal fun inspect(resolver: ContentResolver, uri: Uri): DeepZoomAvailability = try {
            resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, options)
                when {
                    options.outWidth <= 0 || options.outHeight <= 0 ->
                        DeepZoomAvailability.Unavailable(DeepZoomUnavailableReason.UnsupportedOrCorrupt)
                    isKnownFullFrameRegionDecoder(options.outWidth, options.outHeight) ->
                        DeepZoomAvailability.Unavailable(DeepZoomUnavailableReason.DeviceDecoderMemoryRisk)
                    else -> DeepZoomAvailability.Available(options.outWidth, options.outHeight)
                }
            } ?: DeepZoomAvailability.Unavailable(DeepZoomUnavailableReason.ProviderNotSeekable)
        } catch (_: IOException) {
            DeepZoomAvailability.Unavailable(DeepZoomUnavailableReason.ProviderNotSeekable)
        } catch (_: SecurityException) {
            DeepZoomAvailability.Unavailable(DeepZoomUnavailableReason.PermissionLost)
        }

        /** Physical API36 evidence shows this family expands 200MP JPEGs to a full-frame scratch buffer. */
        private fun isKnownFullFrameRegionDecoder(width: Int, height: Int): Boolean =
            width.toLong() * height >= 150_000_000L &&
                Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
                Build.MODEL.startsWith("SM-X91") &&
                Build.VERSION.SDK_INT >= 36
    }
}

sealed interface DeepZoomAvailability {
    data class Available(val width: Int, val height: Int) : DeepZoomAvailability
    data class Unavailable(val reason: DeepZoomUnavailableReason) : DeepZoomAvailability
}

enum class DeepZoomUnavailableReason {
    AnimatedFormat,
    DeviceDecoderMemoryRisk,
    ProviderNotSeekable,
    PermissionLost,
    UnsupportedOrCorrupt,
}

private const val MaxDecodedTileEdge = 1_024

private fun boundedTileSample(region: Rect, requestedSample: Int): Int {
    val minimum = max(
        requestedSample.coerceAtLeast(1),
        ceil(max(region.width(), region.height()).toDouble() / MaxDecodedTileEdge).toInt(),
    )
    var powerOfTwo = 1
    while (powerOfTwo < minimum) powerOfTwo = powerOfTwo shl 1
    return powerOfTwo
}

fun Drawable.setViewerAnimationRunning(running: Boolean) {
    if (this is AnimatedImageDrawable) {
        if (running) start() else stop()
    } else if (this is JxlAnimatedDrawable) {
        if (running) start() else stop()
    }
}

/** True for drawables that play on their own: animated GIF/WebP and animated JPEG XL. */
fun Drawable.isViewerAnimated(): Boolean =
    this is AnimatedImageDrawable || (this is JxlAnimatedDrawable && isAnimated)
