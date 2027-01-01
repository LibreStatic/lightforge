package com.librestatic.lightforge.core.mediastore

import android.content.Context
import android.provider.MediaStore

data class VolumeGeneration(
    val volumeName: String,
    val providerVersion: String,
    val generation: Long,
)

class MediaStoreGenerationProbe(private val context: Context) {
    fun snapshot(): List<VolumeGeneration> = MediaStore.getExternalVolumeNames(context)
        .sorted()
        .mapNotNull { volume ->
            try {
                VolumeGeneration(
                    volumeName = volume,
                    providerVersion = MediaStore.getVersion(context, volume) + IndexFormatSuffix,
                    generation = MediaStore.getGeneration(context, volume),
                )
            } catch (gone: IllegalArgumentException) {
                // Taken out between the two calls: the same as not being listed. The main storage never is.
                if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) throw gone
                null
            }
        }

    companion object {
        /**
         * Bumped when MediaStoreReader starts filling columns it used to copy verbatim, so the next
         * sync reconciles the whole volume once (v2: duration/size probed for FLV and similar; v3: animated flag sniffed from image headers;
         * v4: capture date read from the file when MediaProvider has none;
         * v5: files named as the other kind, photo or video, are typed by how they begin).
         */
        private const val IndexFormatSuffix = "+lf5"

        val MinimalProjection: Array<String> get() = MediaStoreProjection.Columns.clone()
    }
}
