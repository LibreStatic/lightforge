package com.librestatic.lightforge

import android.os.SystemClock
import com.librestatic.lightforge.feature.importer.ImportCurrent
import com.librestatic.lightforge.feature.importer.ImportProgress
import com.librestatic.lightforge.feature.importer.ImportProgressUiState
import com.librestatic.lightforge.feature.importer.ImportRun
import com.librestatic.lightforge.feature.importer.ImportSource
import com.librestatic.lightforge.feature.importer.ImportedMedia
import com.librestatic.lightforge.feature.importer.SourceKind
import com.librestatic.lightforge.feature.importer.importMillisLeft

/**
 * What the import screen shows while [GalleryImportWorker] runs. Counts change with every file; pictures and the time
 * left at most once a second, so that small files do not flicker or slow the copy.
 */
internal class ImportRunStatus(run: ImportRun) {
    var state = ImportProgressUiState.Running(run, ImportProgress(0, run.total - run.before, "", 0, 0))
        private set
    private var startedAt = 0L
    private var picturesAt = 0L
    private var bytesAt = 0L

    fun publish() = ImportRunStore.publish(state)

    /** The next file starts (or the last one ended). Called between files, when nothing else reads [source]. */
    fun file(progress: ImportProgress, source: ImportSource, recent: () -> List<ImportedMedia>) {
        val now = SystemClock.elapsedRealtime()
        if (startedAt == 0L) startedAt = now
        state = state.copy(progress = progress)
        val item = progress.item
        if (item != null && (picturesAt == 0L || now - picturesAt >= PictureMillis)) {
            picturesAt = now
            state = state.copy(
                run = state.run.copy(recent = recent()),
                current = ImportCurrent(
                    item.name,
                    item.kind == SourceKind.Video,
                    runCatching { source.thumbnail(item, PicturePx) }.getOrNull()?.let { ImportThumbnails.decode(it, PicturePx) },
                ),
                millisLeft = importMillisLeft(now - startedAt, progress.bytesCopied, progress.totalBytes),
            )
        }
        publish()
    }

    /** Bytes of the file being read, so that a long video moves too. */
    fun bytes(copied: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - bytesAt < BytesMillis) return
        bytesAt = now
        state = state.copy(progress = state.progress.copy(bytesCopied = copied))
        publish()
    }

    private companion object {
        const val PictureMillis = 1_000L
        const val BytesMillis = 250L
        const val PicturePx = 256
    }
}
