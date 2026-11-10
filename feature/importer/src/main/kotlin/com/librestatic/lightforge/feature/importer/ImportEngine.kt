package com.librestatic.lightforge.feature.importer

import com.librestatic.lightforge.core.mediastore.DestinationSpaceProbe
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Where one item goes. [relativePath] is e.g. "Pictures/Imported/Pixel 8". */
data class ImportTarget(
    val item: SourceItem,
    val relativePath: String,
    val volume: String = PRIMARY_VOLUME,
) {
    companion object {
        const val PRIMARY_VOLUME = "external_primary"
    }
}

/** Raised (wrapped) by the engine's stream when the source fails mid-read, as opposed to the destination. */
class SourceReadException(cause: IOException) : IOException(cause.message, cause)

/** The destination did not end up with exactly the bytes the source reported. */
class ImportSizeMismatchException(expected: Long, actual: Long) :
    IOException("Expected $expected bytes but wrote $actual")

/**
 * Writes the stream unchanged into the media collection and publishes it, preserving the source date.
 * Must leave no pending row behind on failure. Returns the bytes written.
 */
interface ImportSink {
    suspend fun store(target: ImportTarget, input: InputStream): Long
}

data class ImportProgress(
    val done: Int,
    val total: Int,
    val currentName: String,
    val bytesCopied: Long,
    val totalBytes: Long,
)

sealed interface ImportResult {
    data class Completed(
        val imported: Int,
        val failed: List<String>,
        val deletedFromSource: Int,
    ) : ImportResult

    /** The device went away; re-run to resume. [imported] items are already in the ledger. */
    data class SourceLost(val imported: Int, val remaining: Int) : ImportResult

    data class NotEnoughSpace(
        val imported: Int,
        val itemName: String,
        val required: Long,
        val available: Long,
    ) : ImportResult
}

sealed interface ImportEvent {
    data class Progress(val progress: ImportProgress) : ImportEvent

    data class Finished(val result: ImportResult) : ImportEvent
}

/**
 * "Pictures|Movies/<destination>". [destination] is the already sanitized folder the picker produced (for
 * example "Imported/Pixel 8"); null or blank keeps the default Imported/<device>.
 */
fun importRelativePath(kind: SourceKind, deviceLabel: String, destination: String? = null): String {
    val root = if (kind == SourceKind.Video) "Movies" else "Pictures"
    val folder = destination?.takeIf { it.isNotBlank() }
        ?.let { sanitizeDestination(it, deviceLabel) }
        ?: "${ImportOptions.ROOT}/${sanitizeDeviceLabel(deviceLabel)}"
    return "$root/$folder"
}

class ImportEngine(
    private val source: ImportSource,
    private val sink: ImportSink,
    private val ledgers: ImportLedgerStore,
    private val spaceProbe: DestinationSpaceProbe = DestinationSpaceProbe { null },
) {
    /**
     * Imports [items] in order. Finished items are in the ledger, so a re-run resumes. A source is only
     * deleted after its verified publish and only when [deleteAfterImport] is true. [destination] is the
     * folder under Pictures/Movies (see [importRelativePath]); null keeps Imported/<device>.
     */
    fun run(
        items: List<SourceItem>,
        deleteAfterImport: Boolean = false,
        destination: String? = null,
    ): Flow<ImportEvent> = flow {
        var ledger = ledgers.load()
        val pending = items.filter { it.kind != null && !ledger.isImported(source.id, it) }
        val totalBytes = pending.sumOf { it.sizeBytes.coerceAtLeast(0) }
        var bytesDone = 0L
        var imported = 0
        var deleted = 0
        val failed = mutableListOf<String>()
        for ((index, item) in pending.withIndex()) {
            val kind = item.kind ?: continue
            emit(ImportEvent.Progress(ImportProgress(index, pending.size, item.name, bytesDone, totalBytes)))
            val target = ImportTarget(item, importRelativePath(kind, source.label, destination))
            val available = spaceProbe.availableBytes(target.volume)
            if (available != null && item.sizeBytes > available) {
                emit(ImportEvent.Finished(ImportResult.NotEnoughSpace(imported, item.name, item.sizeBytes, available)))
                return@flow
            }
            var counted = 0L
            val outcome = try {
                val stream = source.open(item).guarded { counted += it }
                stream.use { sink.store(target, it) }
            } catch (e: Throwable) {
                if (e is kotlin.coroutines.cancellation.CancellationException) throw e
                if (e.hasCause<SourceReadException>() || e is SourceReadException) {
                    emit(ImportEvent.Finished(ImportResult.SourceLost(imported, pending.size - index)))
                    return@flow
                }
                if (e is IOException && e.isSpace()) {
                    emit(
                        ImportEvent.Finished(
                            ImportResult.NotEnoughSpace(imported, item.name, item.sizeBytes, available ?: 0),
                        ),
                    )
                    return@flow
                }
                failed += item.name
                continue
            }
            if (outcome != counted || (item.sizeBytes > 0 && outcome != item.sizeBytes)) {
                failed += item.name
                continue
            }
            ledger = ledger.markImported(source.id, item)
            ledgers.save(ledger)
            imported++
            bytesDone += outcome
            if (deleteAfterImport && runCatching { source.delete(item) }.getOrDefault(false)) deleted++
        }
        emit(ImportEvent.Progress(ImportProgress(pending.size, pending.size, "", bytesDone, totalBytes)))
        emit(ImportEvent.Finished(ImportResult.Completed(imported, failed, deleted)))
    }

    private fun IOException.isSpace() =
        this is com.librestatic.lightforge.core.mediastore.InsufficientDestinationSpaceException

    private inline fun <reified T : Throwable> Throwable.hasCause(): Boolean {
        var c: Throwable? = this
        var depth = 0
        while (c != null && depth++ < 8) {
            if (c is T) return true
            c = c.cause
        }
        return false
    }

    private fun InputStream.guarded(onRead: (Long) -> Unit): InputStream = object : FilterInputStream(this) {
        override fun read(): Int = try {
            super.read().also { if (it >= 0) onRead(1) }
        } catch (e: IOException) {
            throw SourceReadException(e)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = try {
            super.read(b, off, len).also { if (it > 0) onRead(it.toLong()) }
        } catch (e: IOException) {
            throw SourceReadException(e)
        }
    }
}
