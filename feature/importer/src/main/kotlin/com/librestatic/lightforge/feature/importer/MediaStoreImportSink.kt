package com.librestatic.lightforge.feature.importer

import com.librestatic.lightforge.core.mediastore.asNamed
import android.content.ContentResolver
import com.librestatic.lightforge.core.mediastore.DestinationSpaceProbe
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.PendingMediaWriter
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Stages the stream in the app cache (so a source that vanishes never creates a pending row), checks the
 * size, then publishes through [PendingMediaWriter]. The destination name is requested as-is and MediaStore
 * uniquifies on collision, so nothing is ever overwritten. Bytes are copied unchanged (EXIF/GPS kept).
 */
class MediaStoreImportSink(
    resolver: ContentResolver,
    private val cacheDir: File,
    spaceProbe: DestinationSpaceProbe = DestinationSpaceProbe { null },
) : ImportSink {
    private val writer = PendingMediaWriter(resolver, spaceProbe)

    override suspend fun store(target: ImportTarget, input: InputStream): Long {
        val item = target.item
        val kind = item.kind ?: error("Not a media item")
        cacheDir.mkdirs()
        val temp = File(cacheDir, "import-${UUID.randomUUID()}.tmp")
        try {
            val copied = temp.outputStream().use { out -> input.copyTo(out) }
            if (item.sizeBytes > 0 && copied != item.sizeBytes) {
                throw ImportSizeMismatchException(item.sizeBytes, copied)
            }
            val spec = MediaWriteSpec(
                destinationVolume = target.volume,
                kind = if (kind == SourceKind.Video) MediaKind.Video else MediaKind.Image,
                displayName = item.name.replace('/', '_').replace('\\', '_'),
                mimeType = item.mimeType,
                relativePath = target.relativePath,
            ).asNamed()
            return writer.publishFile(temp, spec, modifiedMillis = item.dateMillis).bytes
        } finally {
            temp.delete()
        }
    }
}
