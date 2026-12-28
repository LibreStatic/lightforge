package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.draw.scale
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import kotlinx.coroutines.delay

private const val PhotoMillis = 4_000
private const val TickMillis = 50L
/** With more photos than this the marks would be too thin to count, so one bar is drawn instead. */
private const val MaxMarks = 40

/** Which photo of the memory is on screen. It follows the photo, not its place, when the memory changes. */
@Stable
internal class MomentStoryState(open: Boolean = false, volume: String? = null, id: Long? = null, playing: Boolean = false) {
    var open by mutableStateOf(open)
        private set
    var playing by mutableStateOf(playing)
    internal var volume by mutableStateOf(volume)
        private set
    internal var id by mutableStateOf(id)
        private set

    /** Plays from the photo [from], or from the first one. */
    fun play(from: MediaKey?) { select(from); playing = true; open = true }

    /** Shows one photo without moving on by itself. */
    fun show(photo: MediaKey) { select(photo); playing = false; open = true }

    fun select(photo: MediaKey?) { volume = photo?.volumeName; id = photo?.mediaStoreId }

    fun close() { open = false; playing = false }

    fun index(photos: List<MomentMemberUi>): Int =
        photos.indexOfFirst { it.key.volumeName == volume && it.key.mediaStoreId == id }.coerceAtLeast(0)
}

@Composable
internal fun rememberMomentStoryState(momentId: String): MomentStoryState = rememberSaveable(momentId, saver = listSaver(
    save = { listOf(it.open, it.volume, it.id, it.playing) },
    restore = { MomentStoryState(it[0] as Boolean, it[1] as String?, it[2] as Long?, it[3] as Boolean) },
)) { MomentStoryState() }

/** The story over the whole window, dark whatever the theme, like the photo viewer. */
@Composable
internal fun MomentStoryDialog(state: MomentStoryState, title: String, photos: List<MomentMemberUi>, loader: ThumbnailLoader?) {
    Dialog(onDismissRequest = state::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            onDispose { }
        }
        MomentStory(state, title, photos, loader)
    }
}

/** Photos one after the other: a tap goes to the next, holding pauses, and it stops on the last one. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MomentStory(state: MomentStoryState, title: String, photos: List<MomentMemberUi>, loader: ThumbnailLoader?) {
    if (photos.isEmpty()) return
    val index = state.index(photos)
    val current = photos[index]
    // Commit a fallback after a removal, so a later reappearance does not jump playback backwards.
    LaunchedEffect(current.key) { state.select(current.key) }
    val context = LocalContext.current
    val view = LocalView.current
    val last by rememberUpdatedState(index == photos.lastIndex)
    var held by remember { mutableStateOf(false) }
    var elapsed by remember(current.key) { mutableFloatStateOf(0f) }
    fun go(to: Int) { photos.getOrNull(to)?.let { state.select(it.key) } }
    val next by rememberUpdatedState { if (index < photos.lastIndex) go(index + 1) else state.close() }
    // A screen reader needs its own time for each photo.
    LaunchedEffect(Unit) {
        val reader = context.getSystemService(AccessibilityManager::class.java)
        if (reader?.isTouchExplorationEnabled == true) state.playing = false
    }
    DisposableEffect(state.playing) {
        view.keepScreenOn = state.playing
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(current.key, state.playing, held) {
        while (state.playing && !held) {
            delay(TickMillis)
            elapsed = (elapsed + TickMillis.toFloat() / PhotoMillis).coerceAtMost(1f)
            if (elapsed >= 1f) {
                if (last) state.playing = false else next()
                break
            }
        }
    }
    val finished = last && elapsed >= 1f
    val position = stringResource(R.string.moment_story_position, index + 1, photos.size)
    val hint = stringResource(R.string.memories_story_hint)
    Surface(Modifier.fillMaxSize().testTag("moment-story").semantics { testTagsAsResourceId = true },
        color = Color.Black, contentColor = GalleryOverlayTokens.Content) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            StoryProgress(index, photos.size, if (state.playing || elapsed > 0f) elapsed else 1f)
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(position, Modifier.testTag("moment-position").semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = state::close, modifier = Modifier.testTag("moment-story-close")) {
                    Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.memories_close))
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
                val description = listOfNotNull(position, current.displayName).joinToString(", ")
                Crossfade(current,
                    Modifier.fillMaxSize().testTag("moment-slide")
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    held = true
                                    tryAwaitRelease()
                                    held = false
                                },
                                // Holding a photo to look at it is not asking for the next one.
                                onLongPress = { },
                                onTap = { next() },
                            )
                        }
                        .semantics {
                            contentDescription = description
                            role = Role.Button
                            onClick(hint) { next(); true }
                        },
                    label = "story-photo") { photo ->
                    MemoryImage(photo, loader, Modifier.fillMaxSize(), ContentScale.Fit, pixels = MemoryLargePixels)
                }
                if (index > 0) StoryButton(GalleryIcons.ChevronForward, stringResource(R.string.memory_previous), "moment-previous",
                    Modifier.align(Alignment.CenterStart).padding(start = 8.dp), flipped = true) { go(index - 1) }
                if (index < photos.lastIndex) StoryButton(GalleryIcons.ChevronForward, stringResource(R.string.memory_next), "moment-next",
                    Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) { go(index + 1) }
            }
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = stringResource(when {
                    state.playing -> R.string.memories_pause
                    finished -> R.string.memories_play_again
                    else -> R.string.memories_play
                })
                StoryButton(if (state.playing) GalleryIcons.Pause else if (finished) GalleryIcons.Repeat else GalleryIcons.Play,
                    label, "moment-story-play") {
                    if (state.playing) state.playing = false
                    else {
                        if (finished) { elapsed = 0f; go(0) }
                        state.playing = true
                    }
                }
                Text(hint, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StoryButton(icon: ImageVector, label: String, tag: String, modifier: Modifier = Modifier, flipped: Boolean = false, onClick: () -> Unit) {
    // A light veil as well as the dark one: the buttons also sit on the black around the photo.
    IconButton(onClick = onClick, modifier = modifier.size(56.dp).testTag(tag),
        colors = IconButtonDefaults.iconButtonColors(containerColor = GalleryOverlayTokens.ControlSurface, contentColor = GalleryOverlayTokens.Content)) {
        Box(Modifier.fillMaxSize().background(GalleryOverlayTokens.Content.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, if (flipped) Modifier.scale(-1f, 1f) else Modifier)
        }
    }
}

@Composable
private fun StoryProgress(index: Int, count: Int, fraction: Float) {
    val marks = if (count <= MaxMarks) count else 1
    val done = if (marks == 1) (index + fraction) / count else 0f
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(if (marks > 20) 2.dp else 4.dp)) {
        repeat(marks) { mark ->
            val filled = when {
                marks == 1 -> done
                mark < index -> 1f
                mark == index -> fraction
                else -> 0f
            }
            Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(GalleryOverlayTokens.Border)) {
                if (filled > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(filled.coerceIn(0f, 1f)).background(GalleryOverlayTokens.Content))
            }
        }
    }
}
