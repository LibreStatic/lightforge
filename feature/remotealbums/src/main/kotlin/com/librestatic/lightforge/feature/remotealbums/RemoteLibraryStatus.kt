package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryCircularProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlinx.coroutines.delay

/** What an album has to say over its photos. */
enum class RemoteSearchNotice {
    /** Something is under way: connecting, reading or saving thumbnails. */
    Searching,
    /** The server answered. It goes away by itself. */
    News,
    /** It was cut short; what was found until then is on screen. */
    Problem,
    /** It ended, but not everything could be shown. */
    Missing,
}

/** Null when there is nothing to say, or while the whole screen says it because there is no photo yet. */
internal fun RemoteLibraryState.notice(news: RemoteNews? = null): RemoteSearchNotice? =
    when {
        media.isEmpty() && (running || problem != null) -> null
        problem != null -> RemoteSearchNotice.Problem
        running -> RemoteSearchNotice.Searching
        news != null -> RemoteSearchNotice.News
        full || leftOut.isNotEmpty() -> RemoteSearchNotice.Missing
        else -> null
    }

/** How the person left the notice of one album, also while a photo covers it. */
class RemoteSearchNoticeState {
    private val opened = mutableStateMapOf<RemoteSearchNotice, Boolean>()
    private var closedIn by mutableStateOf<Int?>(null)
    private var said by mutableStateOf<Int?>(null)

    /** What the app is busy with is written there until the person makes it small. What is missing can wait. */
    fun isOpen(notice: RemoteSearchNotice) = opened[notice] ?: (notice != RemoteSearchNotice.Missing)

    /** Null once it was said. */
    fun unsaid(news: RemoteNews?): RemoteNews? = news?.takeIf { it.id != said }

    fun said(news: RemoteNews) {
        said = news.id
    }

    fun toggle(notice: RemoteSearchNotice) {
        opened[notice] = !isOpen(notice)
    }

    /** Until another search has something to say. */
    fun close(generation: Int) {
        closedIn = generation
    }

    fun isClosed(notice: RemoteSearchNotice, generation: Int) =
        notice == RemoteSearchNotice.Missing && closedIn == generation
}

/**
 * A small button over the photos that says how the search goes and unfolds to tell more. It never takes room
 * from the filters or the photos, so nothing moves when it appears, opens or leaves.
 */
@Composable
internal fun RemoteSearchStatus(
    state: RemoteLibraryState,
    serverName: String,
    notice: RemoteSearchNoticeState,
    onRetry: () -> Unit,
    onShowLeftOut: () -> Unit,
    smallPhotos: RemoteSmallPhotos? = null,
) {
    val news = notice.unsaid(state.news)
    val now = state.notice(news)?.takeUnless { notice.isClosed(it, state.generation) }
    if (now == RemoteSearchNotice.News && news != null) SayFor(news, notice)
    FloatingNotice(now?.let { it to state }, late = now == RemoteSearchNotice.Searching) { (kind, shown) ->
        if (kind == RemoteSearchNotice.News) shown.news?.let { NewsCard(it, notice) }
        else SearchCard(
            kind, shown, serverName, notice.isOpen(kind),
            onToggle = { notice.toggle(kind) },
            onRetry = onRetry,
            onShowLeftOut = onShowLeftOut,
            onClose = { notice.close(shown.generation) },
        )
    }
    val small = smallPhotos?.takeIf { now == null && it.connectionId == state.connectionId && it.folder == state.root && it.isWorking }
    FloatingNotice(small, late = true) { BusyCard(stringResource(R.string.remote_saving_small, it.done, it.total), notice) }
}

/**
 * The small buttons over the photos, at the start of the bottom, one above another. They are [edge] away from the side.
 * Each one brings the room its shade needs, see [FloatingNotice].
 */
@Composable
internal fun RemoteIndicators(edge: Dp, bottomCover: Dp, modifier: Modifier, content: @Composable () -> Unit) =
    // The end is for the bar that jumps to a date.
    Column(
        modifier.padding(start = (edge - ShadeRoom).coerceAtLeast(0.dp), end = 72.dp - ShadeRoom, bottom = bottomCover),
        verticalArrangement = Arrangement.spacedBy(8.dp - ShadeRoom * 2),
    ) {
        content()
    }

/**
 * That the phone has no room left and nothing more is saved. It stays while that is so; the person can only make it
 * small, which is how it starts.
 */
@Composable
internal fun RemoteSpaceStatus(pictures: RemotePictures) {
    val paused by pictures.paused.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    val still = rememberGalleryReducedMotion()
    FloatingNotice(Unit.takeIf { paused }, late = false) {
        val title = stringResource(R.string.remote_saving_full)
        val detail = stringResource(R.string.remote_saving_full_detail)
        // The strong red of each theme: the other pair is pale.
        val colors = MaterialTheme.colorScheme
        val light = colors.surface.luminance() > 0.5f
        Surface(
            Modifier.widthIn(max = 360.dp).testTag("remote-space-status"),
            shape = if (open) GalleryShapes.Card else GalleryShapes.Pill,
            color = if (light) colors.error else colors.errorContainer,
            contentColor = if (light) colors.onError else colors.onErrorContainer,
            shadowElevation = NoticeElevation,
        ) {
            Row(
                (if (still) Modifier else Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()))
                    .clickable(role = Role.Button) { open = !open }
                    .semantics(mergeDescendants = true) {
                        if (!open) contentDescription = title
                        liveRegion = LiveRegionMode.Polite
                        if (open) collapse { open = false; true } else expand { open = true; true }
                    }
                    .testTag("remote-space-toggle"),
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(GalleryIcons.SdCard, null) }
                if (open) {
                    Column(Modifier.weight(1f, fill = false).padding(top = 12.dp, bottom = 12.dp, end = 16.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private val RemoteSmallPhotos.isWorking: Boolean
    get() = running && done < total

/** What the open folder has to say: one thing at a time, the one that matters most to who is waiting. */
internal sealed interface RemoteFolderNotice {
    data object Connecting : RemoteFolderNotice

    data object Reading : RemoteFolderNotice

    data class News(val news: RemoteNews) : RemoteFolderNotice

    data class Thumbnails(val done: Int, val total: Int) : RemoteFolderNotice

    data class SmallPhotos(val done: Int, val total: Int) : RemoteFolderNotice

    data class NoRoom(val run: Int) : RemoteFolderNotice
}

internal fun remoteFolderNotice(
    folder: RemoteFolderState,
    loadAhead: RemoteLoadAheadState?,
    news: RemoteNews? = folder.news,
    smallPhotos: RemoteSmallPhotos? = null,
): RemoteFolderNotice? {
    val small = smallPhotos?.takeIf { it.connectionId == folder.connectionId && it.folder == folder.path && it.isWorking }
    val ahead = loadAhead?.takeIf { it.connectionId == folder.connectionId && it.folder == folder.path }
    return when {
        folder.loading && folder.connecting -> RemoteFolderNotice.Connecting
        folder.loading -> RemoteFolderNotice.Reading
        news != null -> RemoteFolderNotice.News(news)
        ahead?.status == RemoteLoadAheadState.Status.Full -> RemoteFolderNotice.NoRoom(ahead.run)
        ahead?.status == RemoteLoadAheadState.Status.Running && ahead.done < ahead.total ->
            RemoteFolderNotice.Thumbnails(ahead.done, ahead.total)
        small != null -> RemoteFolderNotice.SmallPhotos(small.done, small.total)
        else -> null
    }
}

/** The same for the open folder. */
@Composable
internal fun RemoteFolderStatus(
    state: RemoteFolderState,
    serverName: String,
    loadAhead: RemoteLoadAheadState?,
    notice: RemoteSearchNoticeState,
    smallPhotos: RemoteSmallPhotos?,
) {
    val now =
        remoteFolderNotice(state, loadAhead, notice.unsaid(state.news), smallPhotos)
            ?.takeUnless { it is RemoteFolderNotice.NoRoom && notice.isClosed(RemoteSearchNotice.Missing, it.run) }
    if (now is RemoteFolderNotice.News) SayFor(now.news, notice)
    // Most folders answer at once: a notice that only flashes says nothing.
    FloatingNotice(now, late = now !is RemoteFolderNotice.News) { shown ->
        when (shown) {
            RemoteFolderNotice.Connecting -> BusyCard(stringResource(R.string.remote_albums_connecting, serverName), notice)
            RemoteFolderNotice.Reading -> BusyCard(stringResource(R.string.remote_view_reading), notice)
            is RemoteFolderNotice.Thumbnails ->
                BusyCard(stringResource(R.string.remote_albums_ahead_progress, shown.done, shown.total), notice)
            is RemoteFolderNotice.SmallPhotos ->
                BusyCard(stringResource(R.string.remote_saving_small, shown.done, shown.total), notice)
            is RemoteFolderNotice.News -> NewsCard(shown.news, notice)
            is RemoteFolderNotice.NoRoom ->
                NoticeCard(
                    RemoteSearchNotice.Missing,
                    title = stringResource(R.string.remote_albums_ahead_full),
                    detail = null,
                    open = notice.isOpen(RemoteSearchNotice.Missing),
                    onToggle = { notice.toggle(RemoteSearchNotice.Missing) },
                    tag = "remote-folder",
                ) {
                    TextButton(onClick = { notice.close(shown.run) }) { Text(stringResource(R.string.remote_albums_close)) }
                }
        }
    }
}

@Composable
private fun BusyCard(title: String, notice: RemoteSearchNoticeState) =
    NoticeCard(
        RemoteSearchNotice.Searching, title, detail = null, open = notice.isOpen(RemoteSearchNotice.Searching),
        onToggle = { notice.toggle(RemoteSearchNotice.Searching) }, tag = "remote-folder",
    ) {}

@Composable
private fun NewsCard(news: RemoteNews, notice: RemoteSearchNoticeState) =
    NoticeCard(
        RemoteSearchNotice.News,
        title =
            if (news.added == 0) stringResource(R.string.remote_view_nothing_new)
            else pluralStringResource(R.plurals.remote_view_new_items, news.added, news.added),
        detail = null,
        open = true,
        onToggle = { notice.said(news) },
        tag = "remote-news",
    ) {}

@Composable
private fun SayFor(news: RemoteNews, notice: RemoteSearchNoticeState) =
    LaunchedEffect(news.id) {
        delay(if (news.added == 0) NothingNewMillis else NewsMillis)
        notice.said(news)
    }

private const val NewsMillis = 6_000L
private const val NothingNewMillis = 2_500L
private const val LateMillis = 400

/** The shade of a notice is drawn outside it, this far at most. */
private val ShadeRoom = 16.dp
private val NoticeElevation = 6.dp

/**
 * With [late] it only comes when there still is something to say after a moment. While it fades everything is drawn
 * on a layer as large as this, so there is room in it for the whole shade: otherwise it is cut in a square around.
 */
@Composable
private fun <T : Any> FloatingNotice(now: T?, late: Boolean, content: @Composable (T) -> Unit) {
    val still = rememberGalleryReducedMotion()
    // What it said last, for the moment it takes to leave.
    val last = remember { arrayOfNulls<Any>(1) }
    SideEffect { if (now != null) last[0] = now }
    AnimatedVisibility(
        visible = now != null,
        enter =
            when {
                still -> EnterTransition.None
                late -> fadeIn(tween(durationMillis = 200, delayMillis = LateMillis))
                else -> fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec())
            },
        exit = if (still) ExitTransition.None else fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
    ) {
        @Suppress("UNCHECKED_CAST")
        (now ?: last[0] as T?)?.let { Box(Modifier.padding(ShadeRoom)) { content(it) } }
    }
}

@Composable
private fun SearchCard(
    kind: RemoteSearchNotice,
    state: RemoteLibraryState,
    serverName: String,
    open: Boolean,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onShowLeftOut: () -> Unit,
    onClose: () -> Unit,
) {
    val title =
        when (kind) {
            RemoteSearchNotice.Searching ->
                if (state.folders == 0) stringResource(R.string.remote_albums_connecting, serverName)
                else stringResource(R.string.remote_albums_all_looking)
            RemoteSearchNotice.Problem -> connectionProblemText(state.problem!!)
            RemoteSearchNotice.Missing, RemoteSearchNotice.News -> missingText(state)
        }
    val detail =
        when (kind) {
            RemoteSearchNotice.Searching ->
                if (state.listed && state.checking > 0)
                    pluralStringResource(R.plurals.remote_albums_all_checking, state.checking, state.checking)
                else if (state.folders > 0) pluralStringResource(R.plurals.remote_albums_all_so_far, state.folders, state.folders)
                else null
            RemoteSearchNotice.Problem -> stringResource(R.string.remote_albums_all_until_here)
            RemoteSearchNotice.Missing, RemoteSearchNotice.News -> null
        }
    NoticeCard(kind, title, detail, open, onToggle, "remote-search") {
        if (kind == RemoteSearchNotice.Problem) {
            TextButton(onClick = onRetry) { Text(stringResource(retryText(state.problem))) }
        } else {
            TextButton(onClick = onClose) { Text(stringResource(R.string.remote_albums_close)) }
            if (state.leftOut.isNotEmpty()) {
                TextButton(onClick = onShowLeftOut, Modifier.testTag("remote-left-out")) {
                    Text(stringResource(R.string.remote_albums_all_which))
                }
            }
        }
    }
}

/** [buttons] are for what asks for an answer; what is under way, or only tells something, is one short line. */
@Composable
private fun NoticeCard(
    kind: RemoteSearchNotice,
    title: String,
    detail: String?,
    open: Boolean,
    onToggle: () -> Unit,
    tag: String,
    buttons: @Composable () -> Unit,
) {
    val still = rememberGalleryReducedMotion()
    val colors = MaterialTheme.colorScheme
    val line = kind == RemoteSearchNotice.Searching || kind == RemoteSearchNotice.News
    Surface(
        Modifier.widthIn(max = 360.dp).testTag("$tag-status"),
        shape = if (open && !line) GalleryShapes.Card else GalleryShapes.Pill,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        shadowElevation = NoticeElevation,
    ) {
        Column(if (still) Modifier else Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
            Row(
                Modifier
                    .then(if (open && !line) Modifier.fillMaxWidth() else Modifier)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics(mergeDescendants = true) {
                        if (!open) contentDescription = title
                        // Not while searching: it changes every second.
                        if (kind != RemoteSearchNotice.Searching) liveRegion = LiveRegionMode.Polite
                        if (open) collapse { onToggle(); true } else expand { onToggle(); true }
                    }
                    .testTag("$tag-toggle"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    when (kind) {
                        RemoteSearchNotice.Searching -> GalleryCircularProgressIndicator(Modifier.size(24.dp))
                        RemoteSearchNotice.News -> Icon(GalleryIcons.Check, null)
                        RemoteSearchNotice.Problem -> Icon(GalleryIcons.CloudOff, null)
                        RemoteSearchNotice.Missing -> Icon(GalleryIcons.Info, null)
                    }
                }
                if (open && line) {
                    Column(Modifier.weight(1f, fill = false).padding(top = 8.dp, bottom = 8.dp, end = 20.dp)) {
                        Text(title, style = MaterialTheme.typography.labelLarge)
                        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                    }
                } else if (open) {
                    Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                    }
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(GalleryIcons.ExpandMore, null) }
                }
            }
            if (open && !line) {
                FlowRow(
                    Modifier.align(Alignment.End).padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    buttons()
                }
            }
        }
    }
}

@Composable
private fun missingText(state: RemoteLibraryState): String {
    if (state.full) {
        val text = if (state.connectionId.startsWith(JoinedMark)) R.string.remote_together_full else R.string.remote_albums_all_full
        return stringResource(text, state.media.size)
    }
    val missing = state.leftOut.count { it.reason != RemoteLeftOut.Reason.System }
    return if (missing > 0) pluralStringResource(R.plurals.remote_albums_all_left_out, missing, missing)
    else stringResource(R.string.remote_albums_all_system)
}
