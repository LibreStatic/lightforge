package com.librestatic.lightforge.core.ml

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.Size
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.LibraryDao
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaQrCodeEntity
import com.librestatic.lightforge.core.database.MediaQrRunEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.QrPayloadParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.FileNotFoundException

/** A decoded code; the bounds are fractions (0..1) of the scanned image, so they survive any resize. */
data class RawQrCode(
    val content: String,
    val format: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

fun interface QrInference { suspend fun infer(bitmap: Bitmap): List<RawQrCode> }

class BundledMlKitBarcodeInference : QrInference, Closeable {
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build(),
    )

    override suspend fun infer(bitmap: Bitmap): List<RawQrCode> = withContext(Dispatchers.IO) {
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        Tasks.await(scanner.process(InputImage.fromBitmap(bitmap, 0))).mapNotNull { barcode ->
            val content = barcode.rawValue?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val box = barcode.boundingBox ?: return@mapNotNull null
            RawQrCode(
                content = content,
                format = formatName(barcode.format),
                left = (box.left / width).coerceIn(0f, 1f),
                top = (box.top / height).coerceIn(0f, 1f),
                right = (box.right / width).coerceIn(0f, 1f),
                bottom = (box.bottom / height).coerceIn(0f, 1f),
            )
        }
    }

    override fun close() = scanner.close()

    internal companion object {
        fun formatName(format: Int): String = when (format) {
            Barcode.FORMAT_QR_CODE -> "QR_CODE"
            Barcode.FORMAT_AZTEC -> "AZTEC"
            Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
            Barcode.FORMAT_PDF417 -> "PDF417"
            Barcode.FORMAT_CODE_128 -> "CODE_128"
            Barcode.FORMAT_CODE_39 -> "CODE_39"
            Barcode.FORMAT_CODE_93 -> "CODE_93"
            Barcode.FORMAT_CODABAR -> "CODABAR"
            Barcode.FORMAT_EAN_13 -> "EAN_13"
            Barcode.FORMAT_EAN_8 -> "EAN_8"
            Barcode.FORMAT_ITF -> "ITF"
            Barcode.FORMAT_UPC_A -> "UPC_A"
            Barcode.FORMAT_UPC_E -> "UPC_E"
            else -> "UNKNOWN"
        }
    }
}

/**
 * Finds the codes in one candidate. Like the OCR path it throws [FileNotFoundException] for a file
 * that is gone or that the provider cannot make a thumbnail of, [SecurityException] when access was lost and ImageDecoder.DecodeException for bytes that
 * cannot be decoded; [QrMlEngine] decides what each means.
 */
fun interface QrImageScanner { suspend fun scan(candidate: MediaItemEntity): List<RawQrCode> }

class ThumbnailQrScanner(
    private val resolver: ContentResolver,
    private val inference: QrInference = BundledMlKitBarcodeInference(),
) : QrImageScanner, Closeable {
    override suspend fun scan(candidate: MediaItemEntity): List<RawQrCode> {
        val uri = ContentUris.withAppendedId((if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo(candidate.volumeName, candidate.mediaStoreId, false)) MediaStore.Video.Media.getContentUri(candidate.volumeName)
            else MediaStore.Images.Media.getContentUri(candidate.volumeName)), candidate.mediaStoreId)
        val bitmap = resolver.loadThumbnail(uri, Size(QrMlEngine.QrThumbnail, QrMlEngine.QrThumbnail), CancellationSignal())
        if (bitmap.width < QrMlEngine.MinimumInputPixels || bitmap.height < QrMlEngine.MinimumInputPixels) return emptyList()
        return inference.infer(bitmap)
    }

    override fun close() { (inference as? Closeable)?.close() }
}

/** The slice of the library index [QrMlEngine] needs, so the engine can be exercised without Room. */
interface QrIndexStore {
    suspend fun pending(modelVersion: String, limit: Int): List<MediaItemEntity>
    suspend fun replace(run: MediaQrRunEntity, codes: List<MediaQrCodeEntity>)
    suspend fun purge()
}

class LibraryDaoQrIndexStore(private val dao: LibraryDao) : QrIndexStore {
    override suspend fun pending(modelVersion: String, limit: Int) = dao.pendingQrCandidates(modelVersion, limit)
    override suspend fun replace(run: MediaQrRunEntity, codes: List<MediaQrCodeEntity>) = dao.replaceQrResult(run, codes)
    override suspend fun purge() = dao.purgeQr()
}

/**
 * Background QR/barcode detection over MediaStore images. The private album is not in scope here: it
 * lives in its own PrivateAlbumDatabase, so none of its items can show up as candidates and nothing
 * about them is ever persisted by this task.
 */
class QrMlEngine(
    private val store: QrIndexStore,
    private val scanner: QrImageScanner,
    private val permission: () -> Boolean,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : MlTaskEngine, Closeable {
    constructor(
        resolver: ContentResolver,
        database: GalleryDatabase,
        permission: () -> Boolean,
    ) : this(LibraryDaoQrIndexStore(database.libraryDao()), ThumbnailQrScanner(resolver), permission)

    override val task = MlTaskType.QrCodes
    override val modelVersion = ModelVersion
    override fun hasCurrentPermission() = permission()

    override suspend fun process(afterExclusive: MediaKey?, limit: Int): MlChunkOutcome = withContext(Dispatchers.IO) {
        val candidates = store.pending(modelVersion, limit)
        if (candidates.isEmpty()) return@withContext MlChunkOutcome.Complete(0)
        for (candidate in candidates) {
            if (!permission()) return@withContext MlChunkOutcome.PermissionLost
            val found = try {
                scanner.scan(candidate)
            } catch (_: FileNotFoundException) {
                // Missing or impossible to preview: never a reason to drop the row (see ImageLabelMlEngine).
                emptyList()
            } catch (_: android.graphics.ImageDecoder.DecodeException) {
                // Undecodable bytes are not transient: persist an empty run for this generation and
                // model version (as OCR does) so the chunk is not retried forever. Editing the file
                // bumps generationModified and re-admits it.
                emptyList()
            } catch (_: SecurityException) {
                return@withContext MlChunkOutcome.PermissionLost
            }
            val codes = codesOf(found, MediaKey(candidate.volumeName, candidate.mediaStoreId))
            // An item without codes still records its run, so it is not scanned again until it changes.
            store.replace(
                MediaQrRunEntity(candidate.volumeName, candidate.mediaStoreId, candidate.generationModified, modelVersion, nowMillis()),
                codes,
            )
        }
        if (candidates.size == limit) MlChunkOutcome.More(MediaKey(candidates.last().volumeName, candidates.last().mediaStoreId), candidates.size)
        else MlChunkOutcome.Complete(candidates.size)
    }

    override suspend fun purgeDerivedData() = store.purge()
    override fun close() { (scanner as? Closeable)?.close() }

    companion object {
        const val ModelVersion = "mlkit-barcode-scanning-17.3.0"
        const val QrThumbnail = 2_048

        internal fun codesOf(found: List<RawQrCode>, key: MediaKey): List<MediaQrCodeEntity> = found.mapIndexed { index, code ->
            val payload = QrPayloadParser.parse(code.content, code.format)
            MediaQrCodeEntity(
                key.volumeName, key.mediaStoreId, index, payload.type, payload.raw,
                code.format, code.left, code.top, code.right, code.bottom,
            )
        }
        const val MinimumInputPixels = 32
    }
}
