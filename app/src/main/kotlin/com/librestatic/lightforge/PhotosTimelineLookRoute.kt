package com.librestatic.lightforge

import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.data.featuredMedia
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.photos.FirstRowsListener
import com.librestatic.lightforge.feature.photos.LocalPhotosTimelineLook
import com.librestatic.lightforge.feature.photos.PhotosTimelineLook
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What the timeline remembers between launches: the photos shown larger and whether there were photos at all. */
internal data class SavedTimelineLook(val hadPhotos: Boolean, val featured: Map<MediaKey, FeaturedSize>?)

/** Binary form of [SavedTimelineLook]. Bump [Version] when the layout changes: older files are then ignored. */
internal object TimelineLookCodec {
    private const val Version = 1

    fun encode(look: SavedTimelineLook): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(Version)
            out.writeBoolean(look.hadPhotos)
            out.writeInt(look.featured?.size ?: -1)
            // Most libraries have one volume, so its name is written once.
            val volumes = look.featured.orEmpty().entries.groupBy { it.key.volumeName }
            out.writeInt(volumes.size)
            volumes.forEach { (volume, items) ->
                out.writeUTF(volume)
                out.writeInt(items.size)
                items.forEach { (key, size) -> out.writeLong(key.mediaStoreId); out.writeByte(size.ordinal) }
            }
        }
        return bytes.toByteArray()
    }

    /** Null for another version; throws on a damaged file. */
    fun decode(bytes: ByteArray): SavedTimelineLook? = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        if (input.readInt() != Version) return null
        val hadPhotos = input.readBoolean()
        val total = input.readInt()
        val featured = HashMap<MediaKey, FeaturedSize>(total.coerceIn(0, 10_000) * 2)
        repeat(input.readInt()) {
            val volume = input.readUTF()
            repeat(input.readInt()) { featured[MediaKey(volume, input.readLong())] = FeaturedSize.entries[input.readByte().toInt()] }
        }
        SavedTimelineLook(hadPhotos, featured.takeIf { total >= 0 })
    }
}

/**
 * Keeps the choice of larger photos up to date with the library and the analysis. A new choice moves tiles, so it
 * is only shown the next time the app comes to the front; the first one ever is shown as soon as it is ready.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class PhotosTimelineLookStore(directory: File, private val scope: CoroutineScope, databases: Flow<GalleryDatabase?>) {
    private val file = AtomicFile(File(directory, "timeline-look.bin"))
    private val atLaunch: SavedTimelineLook? =
        if (!file.baseFile.exists()) null
        else runCatching { TimelineLookCodec.decode(file.readFully()) }
            .onFailure { Log.w(Tag, "Ignoring the saved timeline look", it) }.getOrNull()

    /** As of this launch; it does not change while the app runs. */
    val hadPhotos: Boolean = atLaunch?.hadPhotos == true

    private val mutableFeatured = MutableStateFlow(atLaunch?.featured)
    val featured: StateFlow<Map<MediaKey, FeaturedSize>?> = mutableFeatured.asStateFlow()
    @Volatile private var latest: Map<MediaKey, FeaturedSize>? = atLaunch?.featured
    @Volatile private var hasPhotos = hadPhotos

    init {
        scope.launch(Dispatchers.IO) {
            databases.filterNotNull().flatMapLatest { database ->
                database.invalidationTracker.createFlow(*Sources).map { database }
            }.debounce(QuietMillis).conflate().collect { database ->
                try {
                    val chosen = featuredMedia(database)
                    if (chosen == latest) return@collect
                    latest = chosen
                    // An empty choice is not a first one: the analysis may not have reached any photo yet.
                    if (mutableFeatured.value.isNullOrEmpty()) mutableFeatured.value = chosen
                    save()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(Tag, "Could not choose the photos to show larger", failure)
                }
            }
        }
    }

    /** The app left the screen: nobody sees the tiles move now. */
    fun onBackground() { mutableFeatured.value = latest }

    fun onLibrarySize(total: Int) {
        if (hasPhotos == total > 0) return
        hasPhotos = total > 0
        scope.launch(Dispatchers.IO) { save() }
    }

    @Synchronized
    private fun save() {
        val output = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            output.write(TimelineLookCodec.encode(SavedTimelineLook(hasPhotos, latest)))
            file.finishWrite(output)
        } catch (failure: java.io.IOException) {
            file.failWrite(output)
            Log.w(Tag, "Could not save the timeline look", failure)
        }
    }

    private companion object {
        const val Tag = "TimelineLook"
        /** Analysis writes every few seconds while it runs; one pass after it pauses is enough. */
        const val QuietMillis = 5_000L
        val Sources = arrayOf("media_items", "media_labels", "similarity_features", "similarity_memberships", "detected_faces", "document_annotations")
    }
}

/** The picture a card above the timeline asks for. */
internal fun com.librestatic.lightforge.core.data.GalleryHighlight.photosCardRequest() =
    com.librestatic.lightforge.feature.photos.highlightRequest(cover)

/** Provides the timeline's look here because ProductionGalleryApp's main composable is at the JVM method-size limit. */
@Composable
internal fun PhotosTimelineLookScope(viewModel: GalleryViewModel, content: @Composable () -> Unit) {
    val featured by viewModel.timelineLook.featured.collectAsState()
    val settings by viewModel.gallerySettings.collectAsState()
    val index by viewModel.timelineIndex.collectAsState()
    val filtered = settings.library.photosFilters().isNotEmpty()
    // Only the whole library says whether there are photos; a filter can match none.
    LaunchedEffect(index, filtered) { index?.let { if (!filtered || it.total > 0) viewModel.timelineLook.onLibrarySize(it.total) } }
    val shown = featured.takeIf { settings.thumbnails.featurePhotos }.orEmpty()
    val firstRows = remember(viewModel) { FirstRowsListener(viewModel::saveLaunchPhotos) }
    val look = remember(shown, firstRows) {
        PhotosTimelineLook(shown, viewModel.timelineLook.hadPhotos, opensReady = viewModel.launchView.photos != null, onFirstRows = firstRows)
    }
    CompositionLocalProvider(LocalPhotosTimelineLook provides look, content = content)
    CollectionsWarmUp(viewModel)
}
