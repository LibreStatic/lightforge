package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.clearOfNavigationPanel
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.fadingHorizontalScroll
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.core.designsystem.reservedLinesHeight
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.photos.ReturningHeader
import kotlinx.coroutines.delay

/** What is above the photos of an album. Every way to see it fills the same places; what does not apply is off or empty. */
internal class RemoteAlbumHeader(
    val title: String,
    val subtitle: String,
    val onBack: () -> Unit,
    val refreshing: Boolean,
    val onRefresh: () -> Unit,
    /** The ways to see this folder; not for several albums as one. */
    val mode: RemoteAlbumMode?,
    val onMode: ((RemoteAlbumMode) -> Unit)?,
    /** From the folder of the album to this one, which is the way back up. */
    val trail: List<RemotePath>,
    val onGoToFolder: (RemotePath) -> Unit,
    val filters: Set<PhotosFilter>,
    /** The ones that can be pressed. */
    val usable: Set<PhotosFilter>,
    val onFilter: (PhotosFilter) -> Unit,
    /** Empty while nothing is known. */
    val count: String,
    val updatedAtMillis: Long,
    val sort: SortLabel,
    val sorts: List<SortLabel>,
    val onSort: (Int) -> Unit,
    val menu: @Composable () -> Unit,
)

/** The list of folders beside the photos, on wide screens. */
internal class RemoteAlbumFolders(
    val tree: RemoteTreeState,
    val rootName: String,
    val list: RemoteFolderList,
    val state: LazyListState,
    val actions: RemoteFolderActions,
)

/** One way to see an album or one folder of it, for a [RemoteAlbumFrame]. */
class RemoteAlbumView internal constructor(
    /** Another one is another list. */
    internal val key: Any,
    internal val header: RemoteAlbumHeader,
    /** There is something to show in place of what was there. */
    internal val ready: Boolean,
    /** Null while it is not on screen. */
    internal val grid: LazyGridState?,
    internal val folders: RemoteAlbumFolders?,
    /** Several albums as one have no list of folders. */
    internal val hasFolders: Boolean,
    internal val pulls: Boolean,
    /** What is over the photos: what can be done with the ones selected, and the notices. */
    internal val overlay: @Composable BoxScope.(edge: Dp) -> Unit,
    /**
     * The photos, with room for the header at [top]. Made inside a `key` of its place: Compose keeps one lambda for each
     * line of code and changes what it holds, so the page that is leaving would draw the next one, with the same grid.
     */
    internal val body: @Composable (top: Dp) -> Unit,
)

/**
 * The screen of an album. Its bar, the ways to see it, the filters and the order are always the same ones and stay
 * still; only what is under them changes with [view]. What was there stays until the next one has something to show.
 */
@Composable
fun RemoteAlbumFrame(view: RemoteAlbumView, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val roomForList = maxWidth >= 840.dp && view.hasFolders
        Column(Modifier.fillMaxSize()) {
            val header = view.header
            GalleryTopAppBar(
                title = header.title,
                // An empty line would keep its place and push the title up.
                subtitle = header.subtitle.ifBlank { null },
                onBack = header.onBack,
                navigationContentDescription = stringResource(R.string.remote_albums_back),
                actions = {
                    if (roomForList) FolderListMenu(view.folders?.list, view.folders?.actions?.onFolderList ?: {})
                    RemoteRefreshButton(header.refreshing, header.onRefresh)
                    header.menu()
                },
            )
            Row(Modifier.fillMaxSize()) {
                val listed = view.folders?.takeIf { roomForList && it.list != RemoteFolderList.Hidden }
                if (listed != null) {
                    RemoteFolderPane(listed.tree, listed.rootName, listed.list == RemoteFolderList.Compact, listed.state, listed.actions)
                }
                Page(view, listed != null, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun Page(view: RemoteAlbumView, listed: Boolean, modifier: Modifier) {
    val page = MaterialTheme.colorScheme.background
    val still = rememberGalleryReducedMotion()
    var shown by remember { mutableStateOf(view.key) }
    if (view.key != shown && view.ready) shown = view.key
    LaunchedEffect(view.key) {
        if (view.key != shown) {
            // With the button pressed and the arrow turning, what was there can wait for what comes; not for ever.
            delay(HeldMillis)
            shown = view.key
        }
    }
    BoxWithConstraints(modifier) {
        val edge = GallerySpacing.Lg
        RemotePullToRefresh(view.header.refreshing, view.header.onRefresh, enabled = view.pulls, Modifier.fillMaxSize()) {
            ReturningHeader(
                view.grid,
                view.key,
                header = { Header(view.header, listed, Modifier.fillMaxWidth().background(page).padding(horizontal = edge)) },
            ) { top ->
                AnimatedContent(
                    shown,
                    Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (still) EnterTransition.None togetherWith ExitTransition.None
                        else fadeIn(tween(ChangeMillis)) togetherWith ExitTransition.KeepUntilTransitionsFinished
                    },
                    label = "album",
                ) { key ->
                    // The one that is leaving stays as it was: [view] is already the next one.
                    val held = remember { arrayOf(view) }
                    if (key == view.key) held[0] = view
                    Box(Modifier.fillMaxSize().background(page)) { held[0].body(top) }
                }
            }
        }
        view.overlay(this, edge)
    }
}

@Composable
private fun Header(header: RemoteAlbumHeader, listed: Boolean, modifier: Modifier) {
    Column(modifier) {
        // The list of folders beside the photos already says where this is.
        if (header.trail.size > 1 && !listed) Trail(header.trail, header.onGoToFolder, Modifier.fillMaxWidth())
        // The space seen above each row is the same: what is pressed is taller than what is drawn.
        if (header.mode != null && header.onMode != null) {
            AlbumModeSwitch(header.mode, header.onMode, Modifier.fillMaxWidth().padding(top = ViewRowTop, bottom = FilterRowTop))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Row(
                // In the middle while they all fit; from the start, and scrolling, when they do not.
                Modifier.fadingHorizontalScroll().widthIn(min = maxWidth).testTag("remote-filters"),
                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm, Alignment.CenterHorizontally),
            ) {
                AlbumFilters.forEach { option ->
                    val selected = if (option == PhotosFilter.All) header.filters.isEmpty() else option in header.filters
                    FilterChip(
                        selected = selected,
                        onClick = { header.onFilter(option) },
                        enabled = option in header.usable,
                        label = { Text(stringResource(option.label()), maxLines = 1) },
                        leadingIcon = if (selected) ({ Icon(GalleryIcons.Check, null, Modifier.size(18.dp)) }) else null,
                        modifier = Modifier.testTag("remote-filter-${option.name.lowercase()}"),
                    )
                }
            }
        }
        // With large text the order goes under the number instead of leaving it no room.
        // The number is in line with it, and stays there when the line below it has something to say or not.
        val line = reservedLinesHeight(MaterialTheme.typography.bodyMedium, 1)
        FlowRow(Modifier.fillMaxWidth().clearOfNavigationPanel().padding(bottom = GallerySpacing.Xs), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.padding(top = ((OrderHeight - line) / 2).coerceAtLeast(0.dp))) {
                Text(
                    header.count, Modifier.testTag("remote-count"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                RemoteUpdatedText(header.updatedAtMillis, header.refreshing)
            }
            SortMenu(header.sort, header.sorts, header.onSort)
        }
    }
}

/** The same chips in every way to see an album. */
internal val AlbumFilters =
    listOf(PhotosFilter.All, PhotosFilter.Photos, PhotosFilter.Videos, PhotosFilter.Audio, PhotosFilter.Animated, PhotosFilter.Raw)

private fun PhotosFilter.label() =
    when (this) {
        PhotosFilter.All -> PhotosR.string.photos_filter_all
        PhotosFilter.Photos -> R.string.remote_albums_filter_photos
        PhotosFilter.Videos -> R.string.remote_albums_filter_videos
        PhotosFilter.Audio -> PhotosR.string.photos_filter_audio
        PhotosFilter.Animated -> PhotosR.string.photos_filter_animated
        PhotosFilter.Raw -> PhotosR.string.photos_filter_raw
    }

/** As the entrance of a screen in GalleryAnimatedContent. */
private const val ChangeMillis = 210
private const val HeldMillis = 2_500L

/** The least height of something to press, which the button of the order has. */
private val OrderHeight = 48.dp

private val ViewRowTop = 4.dp
private val FilterRowTop = 6.dp
