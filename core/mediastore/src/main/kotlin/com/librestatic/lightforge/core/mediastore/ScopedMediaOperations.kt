package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

object ScopedMediaOperations {
    fun viewIntent(uri: Uri, mimeType: String): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun viewIntent(target: MediaActionTarget, mimeType: String): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(target.mediaUri(), mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun setAsIntent(target: MediaActionTarget, mimeType: String): Intent = Intent(Intent.ACTION_ATTACH_DATA).apply {
        setDataAndType(target.mediaUri(), mimeType)
        putExtra("mimeType", mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun setAsIntent(uri: Uri, mimeType: String): Intent = Intent(Intent.ACTION_ATTACH_DATA).apply {
        setDataAndType(uri, mimeType)
        putExtra("mimeType", mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    suspend fun copyToTree(
        resolver: ContentResolver,
        target: MediaActionTarget,
        treeUri: Uri,
        displayName: String,
        mimeType: String,
        lastModifiedMillis: Long? = null,
    ): Uri = withContext(Dispatchers.IO) {
        copyUriToTree(resolver, target.mediaUri(), treeUri, displayName, mimeType, lastModifiedMillis).uri
    }

    suspend fun copyToTree(
        resolver: ContentResolver,
        sourceUri: Uri,
        treeUri: Uri,
        displayName: String,
        mimeType: String,
        lastModifiedMillis: Long? = null,
    ): Uri = withContext(Dispatchers.IO) {
        copyUriToTree(resolver, sourceUri, treeUri, displayName, mimeType, lastModifiedMillis).uri
    }

    suspend fun copyToTreeVerified(
        resolver: ContentResolver, target: MediaActionTarget, treeUri: Uri,
        displayName: String, mimeType: String, lastModifiedMillis: Long? = null,
    ): VerifiedTreeCopy = withContext(Dispatchers.IO) {
        copyUriToTree(resolver, target.mediaUri(), treeUri, displayName, mimeType, lastModifiedMillis)
    }

    private suspend fun copyUriToTree(
        resolver: ContentResolver,
        sourceUri: Uri,
        treeUri: Uri,
        displayName: String,
        mimeType: String,
        lastModifiedMillis: Long?,
    ): VerifiedTreeCopy {
        val safeName = validateDisplayName(displayName)
        val directory = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val resolvedMimeType = resolver.getType(sourceUri)
            ?: mimeType.takeUnless { it.endsWith("/*") }
            ?: "application/octet-stream"
        val destination = DocumentsContract.createDocument(resolver, directory, resolvedMimeType, safeName)
            ?: error("The selected folder did not create the copy")
        // A provider must never make the newly created destination alias the original.
        check(destination != sourceUri && !(destination.authority == sourceUri.authority &&
            runCatching { DocumentsContract.getDocumentId(destination) == DocumentsContract.getDocumentId(sourceUri) }.getOrDefault(false))) {
            "The selected folder returned the original document"
        }
        val context = coroutineContext
        return try {
            context.ensureActive()
            val fingerprint = resolver.openInputStream(sourceUri).use { input ->
                requireNotNull(input) { "Could not open the source media" }
                resolver.openOutputStream(destination, "w").use { output ->
                    requireNotNull(output) { "Could not open the destination folder" }
                    VerifiedStreamCopy.copy(input, output) { context.ensureActive() }
                }
            }
            lastModifiedMillis?.takeIf { it > 0L }?.let { timestamp ->
                runCatching {
                    resolver.update(
                        destination,
                        ContentValues().apply { put(DocumentsContract.Document.COLUMN_LAST_MODIFIED, timestamp) },
                        null,
                        null,
                    )
                }
            }
            // Verify after close and metadata changes; never trust provider-reported size.
            resolver.openInputStream(destination).use { input ->
                VerifiedStreamCopy.verify(requireNotNull(input) { "Could not reopen the copy" }, fingerprint) { context.ensureActive() }
            }
            resolver.openInputStream(sourceUri).use { input ->
                VerifiedStreamCopy.verify(requireNotNull(input) { "Could not recheck the original" }, fingerprint) { context.ensureActive() }
            }
            coroutineContext.ensureActive()
            VerifiedTreeCopy(destination, fingerprint.bytes, fingerprint.sha256)
        } catch (failure: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, destination) }
            throw failure
        }
    }

    /**
     * Throws [java.nio.file.FileAlreadyExistsException] where another file of the folder has [displayName]. For a rename
     * the person typed: [rename] itself lets the media store add a number, as a batch of renames expects.
     */
    fun requireFreeName(resolver: ContentResolver, target: MediaActionTarget, displayName: String) {
        val uri = target.mediaUri()
        val name = validateDisplayName(displayName)
        @Suppress("DEPRECATION")
        val columns = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
        val (path, current, folder) = resolver.query(uri, columns, null, null, null)?.use {
            if (it.moveToFirst()) Triple(it.getString(0), it.getString(1), it.getString(2)) else null
        } ?: return
        if (current == null) return
        val taken = asksForTakenName(current, name) { wanted ->
            path?.let { java.io.File(it).resolveSibling(wanted).exists() } == true ||
                folder != null &&
                resolver.query(
                    MediaStore.Files.getContentUri(target.key.volumeName),
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ? COLLATE NOCASE",
                    arrayOf(folder, wanted),
                    null,
                )?.use { it.count > 0 } == true
        }
        if (taken) throw java.nio.file.FileAlreadyExistsException(name)
    }

    fun rename(resolver: ContentResolver, target: MediaActionTarget, displayName: String) {
        val uri = target.mediaUri()
        val name = validateDisplayName(displayName)
        if (givesItsRightEnding(resolver, target, uri, name)) return renameFile(resolver, uri, name)
        val updated = resolver.update(
            uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null,
        )
        check(updated == 1) { "The media could not be renamed" }
    }

    /** Whether [name] moves a mislabelled file to an ending of the kind it really is. */
    private fun givesItsRightEnding(resolver: ContentResolver, target: MediaActionTarget, uri: Uri, name: String): Boolean {
        val key = target.key
        if (com.librestatic.lightforge.core.model.MislabelledMedia.find(key.volumeName, key.mediaStoreId) == null) return false
        val listed = resolver.getType(uri) ?: return false
        val named = typeForName(name, listed)
        return named != listed && named.startsWith("video/") == (target.kind == MediaKind.Video)
    }

    /**
     * Android's index cannot take that change: its collections refuse the other kind's type and keep the old ending
     * behind the new one. The file itself is renamed instead, which the same permission allows, and Android then
     * reads the type from the name. The item keeps its id.
     */
    private fun renameFile(resolver: ContentResolver, uri: Uri, name: String) {
        @Suppress("DEPRECATION")
        val path = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val from = java.io.File(requireNotNull(path) { "The media could not be renamed" })
        // Never over another file: this throws where one has the name.
        renameWithoutReplacing(from.toPath(), from.resolveSibling(name).toPath())
    }

    /**
     * Records a corrected capture date. MediaProvider ignores third-party writes to
     * [MediaStore.MediaColumns.DATE_TAKEN] (it derives the value from the file), so for images the
     * date is embedded as EXIF through the already-granted write access; the provider then rescans
     * the file. Returns whether the date was embedded in the file. Callers still keep a local
     * override so the library reflects the change at once and for formats that cannot carry it.
     */
    fun repairDateTaken(resolver: ContentResolver, target: MediaActionTarget, dateTakenMillis: Long): Boolean {
        require(dateTakenMillis > 0L) { "The capture date must be valid" }
        val uri = target.mediaUri()
        // Some providers honour the column; this one logs and drops it, so the result is advisory.
        runCatching {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DATE_TAKEN, dateTakenMillis) }, null, null)
        }
        if (target.kind != MediaKind.Image) return false
        return runCatching {
            resolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                val modified = PreservedModifiedTime.of(descriptor, queryMediaPath(resolver, uri))
                val exif = ExifInterface(descriptor.fileDescriptor)
                val zone = TimeZone.getDefault()
                val local = exifDateTime(dateTakenMillis, zone)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, local)
                exif.setAttribute(ExifInterface.TAG_DATETIME, local)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, local)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, exifOffset(dateTakenMillis, zone))
                exif.saveAttributes()
                modified.restore(descriptor, descriptor.statSize)
                true
            } ?: false
        }.getOrDefault(false)
    }

    internal fun exifDateTime(millis: Long, zone: TimeZone): String =
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { timeZone = zone }.format(Date(millis))

    internal fun exifOffset(millis: Long, zone: TimeZone): String {
        val minutes = zone.getOffset(millis) / 60_000
        val sign = if (minutes < 0) '-' else '+'
        val absolute = kotlin.math.abs(minutes)
        return "%c%02d:%02d".format(Locale.US, sign, absolute / 60, absolute % 60)
    }

    fun printImage(context: Context, target: MediaActionTarget, title: String) {
        require(target.kind == MediaKind.Image) { "Only images can be printed" }
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(title, ImagePrintAdapter(context.contentResolver, target.mediaUri(), title), null)
    }

    fun printImage(context: Context, uri: Uri, title: String) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(title, ImagePrintAdapter(context.contentResolver, uri, title), null)
    }

    fun validateDisplayName(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "The file name cannot be empty" }
        require(name != "." && name != ".." && '/' !in name && '\\' !in name && '\u0000' !in name) {
            "The file name contains unsupported characters"
        }
        return name.take(255)
    }
}

fun MediaActionTarget.mediaUri(): Uri = ContentUris.withAppendedId(
    when (com.librestatic.lightforge.core.model.MislabelledMedia.indexKind(key.volumeName, key.mediaStoreId, kind)) {
        MediaKind.Image -> MediaStore.Images.Media.getContentUri(key.volumeName)
        MediaKind.Video -> MediaStore.Video.Media.getContentUri(key.volumeName)
    },
    key.mediaStoreId,
)

private class ImagePrintAdapter(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val title: String,
) : PrintDocumentAdapter() {
    private var attributes = PrintAttributes.Builder().build()

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal.isCanceled) return callback.onLayoutCancelled()
        attributes = newAttributes
        callback.onLayoutFinished(
            PrintDocumentInfo.Builder("$title.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                .setPageCount(1)
                .build(),
            oldAttributes != newAttributes,
        )
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        if (cancellationSignal.isCanceled) return callback.onWriteCancelled()
        runCatching {
            val bitmap = decodeSampledBitmap(resolver, uri)
            try {
                val document = PdfDocument()
                try {
                    val width = attributes.mediaSize?.widthMils?.let { it * 72 / 1000 } ?: 612
                    val height = attributes.mediaSize?.heightMils?.let { it * 72 / 1000 } ?: 792
                    val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, 1).create())
                    val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                    val left = (width - bitmap.width * scale) / 2f
                    val top = (height - bitmap.height * scale) / 2f
                    page.canvas.save()
                    page.canvas.translate(left, top)
                    page.canvas.scale(scale, scale)
                    page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    page.canvas.restore()
                    document.finishPage(page)
                    FileOutputStream(destination.fileDescriptor).use(document::writeTo)
                } finally {
                    document.close()
                }
            } finally {
                bitmap.recycle()
            }
        }.onSuccess {
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        }.onFailure { callback.onWriteFailed(it.message ?: "Could not print image") }
    }
}

private fun decodeSampledBitmap(resolver: ContentResolver, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // decodeFileDescriptor returns null with inJustDecodeBounds, so it cannot signal a failed open.
    val opened = resolver.openFileDescriptor(uri, "r")?.use {
        BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, bounds)
        true
    } ?: false
    check(opened) { "Could not open image" }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
    return resolver.openFileDescriptor(uri, "r")?.use {
        BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Could not decode image")
}
