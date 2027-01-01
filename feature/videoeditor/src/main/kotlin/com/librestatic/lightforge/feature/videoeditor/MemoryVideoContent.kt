package com.librestatic.lightforge.feature.videoeditor

import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.editing.video.MemoryVideoExporter
import com.librestatic.lightforge.core.editing.video.MemoryVideoPhase
import com.librestatic.lightforge.core.editing.video.MemoryVideoProgress
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest
import com.librestatic.lightforge.core.editing.video.MemoryVideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A local, non-destructive video draft. The caller supplies a visibility-checked, ordered snapshot.
 */
@UnstableApi
@Composable
fun MemoryVideoContent(
    title: String,
    sources: List<MemoryVideoSource>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val host = LocalMemoryVideoExportHost.current
    MemoryVideoScreen(
        title, sources, onBack, modifier,
        loadImage = { source, width, height -> decodeMemoryPhoto(context, source, width, height) },
        export = { request, onProgress ->
            host?.export(request, onProgress) ?: MemoryVideoExporter(context).export(request) { onProgress(it) }
        },
        leaveInBackground = host?.let { it::leave },
    )
}

/** Loads a photo of the video to fit the given size in pixels; null when it cannot be read. */
internal typealias MemoryVideoImageLoader = suspend (source: MemoryVideoSource, width: Int, height: Int) -> ImageBitmap?

internal typealias MemoryVideoExport = suspend (request: MemoryVideoRequest, onProgress: (MemoryVideoProgress) -> Unit) -> Uri

private const val TickMillis = 100L

/**
 * [MemoryVideoContent] with its photos and its export coming from outside, so it renders without a
 * library. One screen in three steps: choosing how the video goes, creating it, and having it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun MemoryVideoScreen(
    title: String,
    sources: List<MemoryVideoSource>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    loadImage: MemoryVideoImageLoader,
    export: MemoryVideoExport,
    /** Lets the video go on without this screen; false when it has already ended. */
    leaveInBackground: (() -> Boolean)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val identity = sources.map { "${it.uri}@${it.expectedGeneration}@${it.expectedGenerationAdded}" }
    var order by
        rememberSaveable(identity, stateSaver = listSaver(save = { it }, restore = { it })) {
            mutableStateOf(sources.indices.toList())
        }
    var savedIdentity by
        rememberSaveable(stateSaver = listSaver(save = { it }, restore = { it })) {
            mutableStateOf(identity)
        }
    var seconds by rememberSaveable { mutableIntStateOf(3) }
    var current by rememberSaveable { mutableIntStateOf(0) }
    var music by rememberSaveable { mutableStateOf<String?>(null) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var failure by rememberSaveable { mutableStateOf(false) }
    var openFailure by rememberSaveable { mutableStateOf(false) }
    var cancelled by rememberSaveable { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    // How long the current photo has been on screen.
    var shownMillis by remember { mutableLongStateOf(0L) }
    var progress by remember { mutableStateOf<MemoryVideoProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    val busy = progress != null
    val sameSources = savedIdentity == identity
    val valid = sameSources && order.size in 1..120 && order.toSet() == sources.indices.toSet()
    val index = current.coerceIn(0, (order.size - 1).coerceAtLeast(0))
    val selected = if (sameSources) order.getOrNull(index)?.let(sources::getOrNull) else null
    LaunchedEffect(identity) {
        if (!sameSources) {
            playing = false
            job?.cancelAndJoin()
            order = sources.indices.toList()
            current = 0
            shownMillis = 0L
            music = null
            result = null
            savedIdentity = identity
        }
    }
    fun show(photo: Int) {
        playing = false
        shownMillis = 0L
        current = photo.coerceIn(0, order.lastIndex.coerceAtLeast(0))
    }
    fun back() {
        if (busy) confirmExit = true else onBack()
    }
    fun continueInBackground() {
        // Without a video left to wait for, staying shows how it went.
        if (leaveInBackground?.invoke() == true) onBack()
    }
    BackHandler { back() }
    val audioPicker =
        rememberLauncherForActivityResult(MemoryVideoLocalAudioContract()) { uri ->
            if (uri != null) {
                // Temporary grants suffice for this draft; persist if the provider supports it.
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                music = uri.toString()
                playing = false
            }
        }
    LaunchedEffect(playing, seconds, order) {
        while (playing && order.isNotEmpty()) {
            delay(TickMillis)
            shownMillis += TickMillis
            if (shownMillis >= seconds * 1_000L) {
                shownMillis = 0L
                current = (current + 1) % order.size
            }
        }
    }
    val previewPlayer = remember { arrayOfNulls<MediaPlayer>(1) }
    val previewPosition by rememberUpdatedState(index * seconds * 1_000L + shownMillis)
    LaunchedEffect(index, seconds, playing) {
        if (playing)
            runCatching {
                previewPlayer[0]?.let { player ->
                    if (player.duration > 0)
                        player.seekTo((previewPosition % player.duration).toInt())
                }
            }
    }
    DisposableEffect(playing, music) {
        val focus = PreviewMusicFocus(context) { playing = false }
        // During a call the photos go on without the music.
        val player = if (playing && music != null && focus.take()) MediaPlayer() else null
        if (player != null) {
            try {
                player.setAudioAttributes(focus.attributes)
                player.setDataSource(context, Uri.parse(music))
                player.isLooping = true
                player.setOnPreparedListener {
                    if (it.duration > 0) it.seekTo((previewPosition % it.duration).toInt())
                    it.start()
                }
                player.setOnErrorListener { _, _, _ ->
                    playing = false
                    failure = true
                    true
                }
                player.prepareAsync()
            } catch (_: Exception) {
                playing = false
                failure = true
            }
        }
        previewPlayer[0] = player
        onDispose {
            previewPlayer[0] = null
            player?.release()
            focus.leave()
        }
    }
    fun create() {
        playing = false
        failure = false
        cancelled = false
        result = null
        progress = MemoryVideoProgress(MemoryVideoPhase.Preparing, 0)
        val request = MemoryVideoRequest(order.map { sources[it] }, seconds, music?.let(Uri::parse))
        job =
            scope.launch {
                try {
                    val published =
                        export(request) { update ->
                            scope.launch { if (job?.isActive == true) progress = update }
                        }
                    result = published.toString()
                } catch (_: TimeoutCancellationException) {
                    failure = true
                } catch (cancel: CancellationException) {
                    cancelled = true
                    throw cancel
                } catch (_: Exception) {
                    failure = true
                } finally {
                    progress = null
                    job = null
                }
            }
    }
    val finished = result?.takeIf { sameSources && !busy }
    val summary = stringResource(R.string.memory_video_summary, order.size * seconds)
    Surface(
        modifier.fillMaxSize().testTag("memory-video-screen").semantics {
            testTagsAsResourceId = true
        },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 1_200.dp).fillMaxSize()) {
                GalleryTopAppBar(
                    title = stringResource(if (finished != null) R.string.memory_video_ready else R.string.memory_video_title),
                    onBack = ::back,
                    navigationContentDescription = stringResource(R.string.memory_video_back),
                )
                val state = progress
                when {
                    state != null -> MemoryVideoCreating(title, selected, summary, state, loadImage, Modifier.weight(1f), onCancel = { job?.cancel() },
                        onContinueInBackground = leaveInBackground?.let { { continueInBackground() } })
                    finished != null -> MemoryVideoReady(
                        title, order.firstOrNull()?.let(sources::getOrNull), summary, openFailure, loadImage, Modifier.weight(1f),
                        onOpen = { openFailure = !context.openMemoryVideo(finished) },
                        onShare = { openFailure = !context.shareMemoryVideo(finished) },
                    )
                    else -> MemoryVideoSetup(
                        title = title,
                        photos = if (sameSources) order.mapNotNull(sources::getOrNull) else emptyList(),
                        selected = selected,
                        index = index,
                        seconds = seconds,
                        shownMillis = shownMillis,
                        playing = playing,
                        valid = valid,
                        hasMusic = music != null,
                        failure = failure,
                        cancelled = cancelled,
                        summary = summary,
                        loadImage = loadImage,
                        modifier = Modifier.weight(1f),
                        onShow = ::show,
                        onPlay = { playing = !playing },
                        onMove = { from, to ->
                            if (from in order.indices && to in order.indices && from != to) {
                                val shown = order.getOrNull(index)
                                playing = false
                                order = order.toMutableList().apply { add(to, removeAt(from)) }
                                // The preview stays on the photo it was showing.
                                current = order.indexOf(shown).coerceAtLeast(0)
                                shownMillis = 0L
                            }
                        },
                        reordered = order != sources.indices.toList(),
                        onResetOrder = { order = sources.indices.toList(); show(0) },
                        onSeconds = { seconds = it; shownMillis = 0L },
                        onPickMusic = { playing = false; audioPicker.launch(arrayOf("audio/*")) },
                        onRemoveMusic = { music = null; playing = false },
                        onCreate = ::create,
                    )
                }
            }
        }
    }
    if (confirmExit && busy)
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text(stringResource(if (leaveInBackground != null) R.string.memory_video_leave_title else R.string.memory_video_cancel_title)) },
            text = { Text(stringResource(if (leaveInBackground != null) R.string.memory_video_leaving_background else R.string.memory_video_cancel_hint)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        job?.cancel()
                        onBack()
                    }
                ) {
                    Text(stringResource(R.string.memory_video_cancel))
                }
            },
            dismissButton = {
                if (leaveInBackground != null) TextButton(onClick = { confirmExit = false; continueInBackground() }) {
                    Text(stringResource(R.string.memory_video_background))
                } else TextButton(onClick = { confirmExit = false }) {
                    Text(stringResource(R.string.memory_video_continue))
                }
            },
        )
    // The question goes away with what it asks about.
    LaunchedEffect(busy) { if (!busy) confirmExit = false }
}

private fun Context.openMemoryVideo(video: String): Boolean = runCatching {
    startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(video), "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    )
}.isSuccess

private fun Context.shareMemoryVideo(video: String): Boolean = runCatching {
    startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse(video))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            null,
        )
    )
}.isSuccess

/** Bitmap memory is bounded to the size shown. */
private suspend fun decodeMemoryPhoto(context: Context, source: MemoryVideoSource, width: Int, height: Int): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source.uri)) { decoder, info, _ ->
                    val scale = minOf(width.toFloat() / info.size.width, height.toFloat() / info.size.height, 1f)
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }
            .getOrNull()
            ?.asImageBitmap()
    }

/** Keeps the document picker on providers advertising local content. */
internal class MemoryVideoLocalAudioContract : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
