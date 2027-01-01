package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.designsystem.wholePicturePlace
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import com.librestatic.lightforge.core.designsystem.rememberSmoothPicture
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Where the screens get their pictures from. */
interface RemotePictures {
    fun cached(ref: RemoteMediaRef): Bitmap?

    /** Calls [show] once or twice, the second time with a better picture; false when there is none. */
    suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit): Boolean

    /**
     * For a tile larger than a thumbnail: calls [show] when there is a picture as large as it is, which can be much
     * later, when the complete photo arrives.
     */
    suspend fun sharpen(ref: RemoteMediaRef, edgePx: Int, show: (Bitmap) -> Unit) = Unit

    fun durationMillis(ref: RemoteMediaRef): Long

    /** While there is no room to save anything: what is not here is only not here, and it is tried again afterwards. */
    val paused: StateFlow<Boolean>
        get() = NeverPaused

    /** The videos whose start is being downloaded right now. */
    val arriving: StateFlow<Set<RemoteMediaRef>>
        get() = NoneArriving

    /** Without [mayRead], only from what is saved on the device. A [link] is never looked into. */
    suspend fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean): RemoteMediaRef?

    /** A couple of photos of a folder of the album of [root], under the same rules as [cover]. */
    suspend fun previews(connectionId: String, root: RemotePath, path: RemotePath, mayRead: Boolean, link: Boolean): List<RemoteMediaRef> =
        listOfNotNull(cover(connectionId, path, mayRead, link))

    /** How much a folder has, only from what is saved on the device. */
    suspend fun facts(connectionId: String, path: RemotePath): RemoteFolderFacts? = null
}

private val NeverPaused = MutableStateFlow(false)
private val NoneArriving = MutableStateFlow(emptySet<RemoteMediaRef>())

class EngineRemotePictures(private val engine: RemoteAlbumsEngine) : RemotePictures {
    override val paused = engine.cache.paused

    override val arriving = engine.autoLoader.videosArriving

    override fun cached(ref: RemoteMediaRef) = engine.tiles.cached(ref)

    override suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit) = engine.tiles.load(ref, show)

    override suspend fun sharpen(ref: RemoteMediaRef, edgePx: Int, show: (Bitmap) -> Unit) {
        if (ref.kind != MediaKind.Image || !engine.tiles.isWide(edgePx)) return
        engine.autoLoader.arrived
            .onSubscription { emit(ref) }
            .filter { it == ref }
            .mapNotNull { withContext(engine.io) { engine.tiles.sharp(ref, edgePx) } }
            .first()
            .let(show)
    }

    override fun durationMillis(ref: RemoteMediaRef) = engine.tiles.media(ref).durationMillis

    /** Each one can take several listings. The ones that wait here are given up when their folder leaves the screen. */
    private val readingCovers = Semaphore(2)

    override suspend fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean): RemoteMediaRef? {
        suspend fun cover() = withContext(engine.io) { engine.cover(connectionId, path, mayRead, link) }
        return if (mayRead && !link) readingCovers.withPermit { cover() } else cover()
    }

    override suspend fun previews(
        connectionId: String,
        root: RemotePath,
        path: RemotePath,
        mayRead: Boolean,
        link: Boolean,
    ): List<RemoteMediaRef> {
        suspend fun previews() =
            withContext(engine.io) {
                engine.folders.previews(connectionId, root, path, read = mayRead && engine.network() != null, link)
            }
        return if (mayRead && !link) readingCovers.withPermit { previews() } else previews()
    }

    override suspend fun facts(connectionId: String, path: RemotePath): RemoteFolderFacts? =
        withContext(engine.io) { engine.folders.saved(connectionId, path)?.facts() }
}

internal class RemotePictureState(val ref: RemoteMediaRef?, val bitmap: Bitmap?, val missing: Boolean)

/** [generation] changes when it is worth trying again, for example after the connection came back. */
@Composable
internal fun rememberRemotePicture(ref: RemoteMediaRef?, pictures: RemotePictures, generation: Any?, edgePx: Int = 0): RemotePictureState {
    var bitmap by remember(ref) { mutableStateOf(ref?.let(pictures::cached)) }
    var missing by remember(ref) { mutableStateOf(false) }
    val sharp = remember(ref) { booleanArrayOf(false) }
    val paused by pictures.paused.collectAsState()
    LaunchedEffect(ref, generation, paused) {
        if (ref != null) missing = !pictures.load(ref) { if (!sharp[0]) bitmap = it } && bitmap == null
    }
    LaunchedEffect(ref, edgePx) {
        if (ref != null) pictures.sharpen(ref, edgePx) {
            sharp[0] = true
            bitmap = it
        }
    }
    return RemotePictureState(ref, bitmap, missing && !paused)
}

@Composable
internal fun RemotePictureBox(
    picture: RemotePictureState,
    placeholder: ImageVector,
    modifier: Modifier = Modifier,
    /** From [wholePictureRatio]: the picture is shown whole, with nothing behind it. */
    ratio: Float? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        if (ratio == null) modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest) else modifier,
        contentAlignment = Alignment.Center,
    ) {
        val place = wholePicturePlace(ratio)
        val smooth = rememberSmoothPicture(picture.bitmap, picture.ref)
        val bitmap = smooth.picture
        smooth.behind?.let { Image(it.asImageBitmap(), null, place, contentScale = ContentScale.Crop) }
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(), null,
                place.graphicsLayer { alpha = smooth.alpha() },
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(placeholder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

/** The newest photo of a folder, or the folder icon while there is none. */
@Composable
fun RemoteFolderCover(
    connectionId: String,
    path: RemotePath,
    pictures: RemotePictures,
    modifier: Modifier = Modifier,
    mayRead: Boolean = true,
    generation: Any? = null,
    link: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    // Another folder in the same place must not start with the photo of the one before.
    key(connectionId, path) {
        val ref by produceState<RemoteMediaRef?>(null, connectionId, path, generation) {
            if (value == null && mayRead) value = pictures.cover(connectionId, path, mayRead = false, link)
            value = pictures.cover(connectionId, path, mayRead, link) ?: value
        }
        RemotePictureBox(rememberRemotePicture(ref, pictures, generation), if (link) GalleryIcons.Link else GalleryIcons.Folder, modifier, content = content)
    }
}

internal fun placeholderFor(kind: MediaKind): ImageVector =
    if (kind == MediaKind.Video) GalleryIcons.Video else GalleryIcons.Image
