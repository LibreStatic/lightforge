package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The rows of the media library this app is adding files to. Tests replace it. */
internal interface PublicationRows {
    enum class State { Missing, Pending, Published }

    fun insertPending(spec: MediaWriteSpec): String

    /** A row of this app with exactly that name and folder, hidden ones included. */
    fun findOwn(spec: MediaWriteSpec): String?
    fun state(row: String): State
    fun size(row: String): Long

    /** Writes [write] at [offset], dropping whatever the file held from there on, and syncs it. */
    suspend fun writeFrom(row: String, offset: Long, write: suspend (FileOutputStream) -> Unit)
    fun read(row: String): InputStream
    fun setFileDate(row: String, millis: Long)

    /** Makes the file visible to every app. */
    fun publish(row: String): Boolean
    fun delete(row: String)
}

/**
 * Adds a finished file to the library so that being killed at any moment neither loses it nor adds it twice.
 *
 * [MediaWriteSpec.displayName] must be decided once per job: together with the row noted in [work] it is how a later
 * run recognizes the row that an earlier one had inserted, was filling, or had already published. The row stays hidden
 * until its bytes were read back and match, so nobody ever sees half a file.
 */
class ResumableMediaPublisher internal constructor(
    private val rows: PublicationRows,
    private val work: PartialWork,
    private val ioDispatcher: CoroutineDispatcher,
) {
    constructor(resolver: ContentResolver, work: PartialWork) : this(MediaStoreRows(resolver), work, Dispatchers.IO)

    suspend fun publish(
        source: File,
        spec: MediaWriteSpec,
        modifiedMillis: Long? = null,
        onProgress: suspend (Long) -> Unit = {},
        onVerifying: suspend () -> Unit = {},
        beforePublish: suspend () -> Unit = {},
    ): PublishedCopy = withContext(ioDispatcher) {
        val size = source.length()
        require(source.isFile && size > 0) { "Nothing to publish" }
        val expected = digest(source.inputStream())
        val row = currentRow(spec)
        if (rows.state(row) == PublicationRows.State.Published) {
            // An earlier run got this far and was killed before it could say so.
            return@withContext PublishedCopy(Uri.parse(row), size, expected)
        }
        val present = rows.size(row).coerceIn(0L, size)
        copy(source, row, present, onProgress)
        onVerifying()
        if (digest(rows.read(row)) != expected) {
            // The part written before a power cut can be damaged; it is the only thing that is done again.
            copy(source, row, 0L, onProgress)
            onVerifying()
            check(digest(rows.read(row)) == expected) { "The saved file does not match" }
        }
        coroutineContext.ensureActive()
        beforePublish()
        if (modifiedMillis != null && modifiedMillis > 0) rows.setFileDate(row, modifiedMillis)
        coroutineContext.ensureActive()
        check(rows.publish(row)) { "The saved file could not be shown" }
        PublishedCopy(Uri.parse(row), size, expected)
    }

    /** An earlier run had begun to copy the file into the library. */
    val hasStarted: Boolean get() = work.value(RowKey) != null

    /** Removes what [publish] left hidden. A file that is already visible is the person's and stays. */
    suspend fun discard(spec: MediaWriteSpec? = null) = withContext(ioDispatcher) {
        listOfNotNull(work.value(RowKey), spec?.let(rows::findOwn)).distinct().forEach { row ->
            if (rows.state(row) == PublicationRows.State.Pending) rows.delete(row)
        }
        work.record(RowKey, null)
    }

    private fun currentRow(spec: MediaWriteSpec): String {
        val known = work.value(RowKey)?.takeIf { rows.state(it) != PublicationRows.State.Missing }
        // Killed between the insertion and the note: the row is there, under this job's own name.
        val row = known ?: rows.findOwn(spec) ?: rows.insertPending(spec)
        work.record(RowKey, row)
        return row
    }

    private suspend fun copy(source: File, row: String, from: Long, onProgress: suspend (Long) -> Unit) {
        val job = coroutineContext
        rows.writeFrom(row, from) { output ->
            source.inputStream().use { input ->
                input.channel.position(from)
                val buffer = ByteArray(BufferBytes)
                var total = from
                onProgress(total)
                while (true) {
                    job.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    total += read
                    onProgress(total)
                }
            }
        }
    }

    private suspend fun digest(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        input.use {
            val buffer = ByteArray(BufferBytes)
            while (true) {
                coroutineContext.ensureActive()
                val read = it.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BufferBytes = 256 * 1_024
        const val RowKey = "publication"
    }
}

/**
 * Deletes this app's hidden files in [relativePath] whose name starts with [namePrefix], for jobs that will not go on.
 * Files that are visible are never touched, and neither are those that [keep] names.
 */
fun deleteHiddenRows(
    context: android.content.Context,
    kind: MediaKind,
    relativePath: String,
    namePrefix: String,
    addedBeforeMillis: Long = Long.MAX_VALUE,
    keep: (String) -> Boolean = { false },
) {
    val resolver = context.contentResolver
    val collection = when (kind) {
        MediaKind.Image -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaKind.Video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val hidden = resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED),
        Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?",
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(relativePath.trimEnd('/') + "/", context.packageName),
            )
        },
        null,
    )?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val name = cursor.getString(1).orEmpty()
                val old = cursor.getLong(2) * 1_000 < addedBeforeMillis
                if (old && name.startsWith(namePrefix) && !keep(name)) add(cursor.getLong(0))
            }
        }
    }.orEmpty()
    hidden.forEach { resolver.delete(android.content.ContentUris.withAppendedId(collection, it), null, null) }
}

private class MediaStoreRows(private val resolver: ContentResolver) : PublicationRows {
    override fun insertPending(spec: MediaWriteSpec): String = resolver.insert(collection(spec), ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, spec.displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, spec.mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, spec.relativePath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    })?.toString() ?: throw IOException("MediaStore rejected the new file")

    override fun findOwn(spec: MediaWriteSpec): String? {
        val collection = collection(spec)
        return resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(spec.displayName, spec.relativePath.trimEnd('/') + "/"),
                )
            },
            null,
        )?.use { if (it.moveToFirst()) android.content.ContentUris.withAppendedId(collection, it.getLong(0)).toString() else null }
    }

    override fun state(row: String): PublicationRows.State = resolver.query(
        Uri.parse(row), arrayOf(MediaStore.MediaColumns.IS_PENDING), null, null, null,
    )?.use {
        when {
            !it.moveToFirst() -> PublicationRows.State.Missing
            it.getInt(0) == 1 -> PublicationRows.State.Pending
            else -> PublicationRows.State.Published
        }
    } ?: PublicationRows.State.Missing

    /** A new row has no file behind it until something is written. */
    override fun size(row: String): Long = try {
        resolver.openFileDescriptor(Uri.parse(row), "r")?.use { it.statSize.coerceAtLeast(0L) } ?: 0L
    } catch (_: FileNotFoundException) {
        0L
    }

    override suspend fun writeFrom(row: String, offset: Long, write: suspend (FileOutputStream) -> Unit) {
        val descriptor = resolver.openFileDescriptor(Uri.parse(row), "rw") ?: throw IOException("Could not open the new file")
        descriptor.use {
            FileOutputStream(it.fileDescriptor).use { output ->
                output.channel.truncate(offset)
                output.channel.position(offset)
                write(output)
                output.fd.sync()
            }
        }
    }

    override fun read(row: String): InputStream =
        resolver.openInputStream(Uri.parse(row)) ?: throw IOException("Could not read the new file")

    override fun setFileDate(row: String, millis: Long) {
        // Best effort: a copy with today's date is better than no copy.
        runCatching {
            @Suppress("DEPRECATION")
            val path = resolver.query(Uri.parse(row), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            path?.let { File(it).setLastModified(millis) }
        }
    }

    override fun publish(row: String): Boolean = resolver.update(
        Uri.parse(row), ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null,
    ) == 1 && state(row) == PublicationRows.State.Published

    override fun delete(row: String) {
        resolver.delete(Uri.parse(row), null, null)
    }

    private fun collection(spec: MediaWriteSpec): Uri = when (spec.kind) {
        MediaKind.Image -> MediaStore.Images.Media.getContentUri(spec.destinationVolume)
        MediaKind.Video -> MediaStore.Video.Media.getContentUri(spec.destinationVolume)
    }
}
