package com.librestatic.lightforge.feature.collections

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.MemoriesFilter
import com.librestatic.lightforge.core.data.MomentRepository
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryScrims
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * Every memory, independent of the Collections preview limit: the saved ones large, then the
 * suggestions. Each group is paged on its own, so both stay complete however many there are.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MemoriesBrowserContent(
    repository: MomentRepository,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onMomentClick: (MomentEntity) -> Unit,
    modifier: Modifier = Modifier,
    momentPlaceLabels: ((String) -> Flow<String?>)? = null,
    onCreate: (() -> Unit)? = null,
) {
    var filter by rememberSaveable { mutableStateOf(MemoriesFilter.All) }
    BackHandler(onBack = onBack)
    val saved = remember(repository) { repository.browser(MemoriesFilter.Saved) }.collectAsLazyPagingItems()
    val suggested = remember(repository) { repository.browser(MemoriesFilter.Suggested) }.collectAsLazyPagingItems()
    val groups = when (filter) {
        MemoriesFilter.All -> listOf(saved, suggested)
        MemoriesFilter.Saved -> listOf(saved)
        MemoriesFilter.Suggested -> listOf(suggested)
    }
    Surface(
        modifier.fillMaxSize().testTag("memories-browser-screen").semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 1_200.dp).fillMaxSize()) {
                GalleryTopAppBar(
                    title = stringResource(R.string.memories_browser_title),
                    onBack = onBack,
                    navigationContentDescription = stringResource(R.string.memories_browser_back),
                )
                SingleChoiceSegmentedButtonRow(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                    MemoriesFilter.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = choice == filter,
                            onClick = { filter = choice },
                            shape = SegmentedButtonDefaults.itemShape(index, MemoriesFilter.entries.size),
                            icon = {},
                            modifier = Modifier.testTag("memories-filter-${choice.name.lowercase()}"),
                        ) {
                            Text(stringResource(when (choice) {
                                MemoriesFilter.All -> R.string.memories_browser_all
                                MemoriesFilter.Saved -> R.string.memories_browser_saved
                                MemoriesFilter.Suggested -> R.string.memories_browser_suggested
                            }), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                // Shrink a long localized label before cutting it.
                                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize))
                        }
                    }
                }
                val loading = groups.any { it.loadState.refresh is LoadState.Loading && it.itemCount == 0 }
                val failed = groups.filter { it.loadState.refresh is LoadState.Error || it.loadState.append is LoadState.Error }
                val empty = !loading && failed.isEmpty() && groups.all { it.itemCount == 0 }
                if (empty) GalleryEmptyState(
                    title = stringResource(R.string.memories_browser_empty),
                    body = stringResource(R.string.memories_browser_empty_body),
                    icon = GalleryIcons.AutoAwesome,
                    hero = true,
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("memories-browser-empty"),
                ) else if (groups.all { it.itemCount == 0 }) GalleryNoticePage(Modifier.fillMaxWidth().weight(1f), PaddingValues(16.dp)) {
                    if (failed.isNotEmpty()) MemoriesError { failed.forEach { it.retry() } }
                    else {
                        GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth().testTag("memories-browser-loading"))
                        Text(stringResource(R.string.memories_browser_loading))
                    }
                } else key(filter) {
                    LazyVerticalGrid(
                        columns = PairedColumns,
                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("memories-browser-list"),
                        state = rememberLazyGridState(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (loading) item("loading", span = { GridItemSpan(maxLineSpan) }) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth().testTag("memories-browser-loading"))
                                Text(stringResource(R.string.memories_browser_loading))
                            }
                        }
                        if (filter != MemoriesFilter.Suggested && saved.itemCount > 0) {
                            groupHeader("saved") { MemoryGroupHeader(R.string.memories_browser_saved, saved, null) }
                            group("saved", saved, large = true, repository, thumbnailLoader, onMomentClick, momentPlaceLabels)
                        } else if (filter == MemoriesFilter.All && !loading && suggested.itemCount > 0) {
                            groupHeader("saved-none") {
                                GalleryInlineEmpty(stringResource(R.string.memories_none_saved), icon = GalleryIcons.AutoAwesome)
                            }
                        }
                        if (filter != MemoriesFilter.Saved && suggested.itemCount > 0) {
                            groupHeader("suggested") {
                                MemoryGroupHeader(R.string.memories_browser_suggested, suggested, R.string.memories_suggested_body)
                            }
                            group("suggested", suggested, large = false, repository, thumbnailLoader, onMomentClick, momentPlaceLabels)
                        }
                        if (failed.isNotEmpty()) groupHeader("error") { MemoriesError { failed.forEach { it.retry() } } }
                    }
                }
                if (onCreate != null) Button(
                    onClick = onCreate,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                        .defaultMinSize(minHeight = 52.dp).testTag("memories-create"),
                ) {
                    Icon(GalleryIcons.Plus, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.manual_moment_title), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** As many columns of at least 152 dp as fit, always an even number: a saved memory takes two of them. */
private object PairedColumns : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val fitting = (availableSize + spacing) / (152.dp.roundToPx() + spacing)
        val count = maxOf(2, fitting - fitting % 2)
        val room = availableSize - spacing * (count - 1)
        return List(count) { index -> room / count + if (index < room % count) 1 else 0 }
    }
}

private fun LazyGridScope.groupHeader(key: String, content: @Composable () -> Unit) =
    item("header:$key", span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.group(
    name: String,
    pages: LazyPagingItems<MomentSummaryRow>,
    large: Boolean,
    repository: MomentRepository,
    loader: ThumbnailLoader?,
    onOpen: (MomentEntity) -> Unit,
    placeLabels: ((String) -> Flow<String?>)?,
) {
    items(
        pages.itemCount,
        key = pages.itemKey { "$name:${it.moment.momentId}" },
        span = { GridItemSpan(if (large) 2 else 1) },
    ) { index ->
        pages[index]?.let { row -> MemoryBrowserCard(row, large, repository, loader, onOpen, placeLabels) }
    }
    if (pages.loadState.append is LoadState.Loading) item("more:$name", span = { GridItemSpan(maxLineSpan) }) {
        GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun MemoryGroupHeader(title: Int, pages: LazyPagingItems<MomentSummaryRow>, body: Int?) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            // Only once every page is here: a partial count would be a wrong one.
            if (pages.loadState.append.endOfPaginationReached) Text(
                pluralStringResource(R.plurals.memories_count, pages.itemCount, pages.itemCount),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (body != null) Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MemoriesError(onRetry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.memories_browser_error), Modifier.weight(1f).testTag("memories-browser-error"))
            TextButton(onClick = onRetry, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                modifier = Modifier.testTag("memories-browser-retry")) {
                Text(stringResource(R.string.memories_browser_retry))
            }
        }
    }
}

@Composable
private fun MemoryBrowserCard(
    row: MomentSummaryRow,
    large: Boolean,
    repository: MomentRepository,
    loader: ThumbnailLoader?,
    onOpen: (MomentEntity) -> Unit,
    placeLabels: ((String) -> Flow<String?>)?,
) {
    Card(
        onClick = { onOpen(row.moment) },
        shape = RoundedCornerShape(if (large) 28.dp else 20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier = Modifier.fillMaxWidth().testTag("memories-open-${row.moment.momentId}"),
    ) {
        Box(Modifier.fillMaxWidth().then(if (large) Modifier.aspectRatio(16f / 9f) else Modifier.aspectRatio(1f))) {
            val key = row.coverVolumeName?.let { volume -> row.coverMediaStoreId?.let { MediaKey(volume, it) } }
            MemoryBrowserCover(key, repository, loader, if (large) 720 else 384, Modifier.fillMaxSize())
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(GalleryScrims.bottom())
                    .padding(start = if (large) 20.dp else 12.dp, end = if (large) 16.dp else 12.dp, top = 40.dp, bottom = if (large) 16.dp else 12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        momentDisplayTitle(row.moment, placeLabels),
                        color = GalleryScrims.Content,
                        style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val count = row.memberCount.toInt()
                    val photos = if (count == 0) stringResource(R.string.memories_browser_hidden)
                        else pluralStringResource(R.plurals.manual_moment_count, count, count)
                    Text(
                        if (large && count > 0) formatMomentDateRange(row.moment.startMillis, row.moment.endMillis) + " · " + photos.replace(' ', '\u00a0') else photos,
                        color = GalleryScrims.Content,
                        style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    )
                }
                // The whole card opens the memory; this only says what is inside.
                if (large && row.memberCount > 0) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(start = 12.dp)) {
                    Icon(GalleryIcons.Play, contentDescription = null, Modifier.padding(10.dp).size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun MemoryBrowserCover(key: MediaKey?, repository: MomentRepository, loader: ThumbnailLoader?, pixels: Int, modifier: Modifier) {
    val media =
        if (key != null) remember(repository, key) { repository.browserCover(key) }.collectAsState(initial = null).value
        else null
    val request =
        media
            ?.takeIf { it.isAccessible && !it.isTrashed }
            ?.let { ThumbnailRequest(checkNotNull(key), it.generationModified, pixels, pixels) }
    val picture by
        produceState(MediaTilePicture(null), request, loader) {
            value = MediaTilePicture(null)
            try {
                value = MediaTilePicture(request?.let { loader?.load(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                value = MediaTilePicture(null, failed = true)
            }
        }
    val image = picture.bitmap
    // Without a photo the card is as dark as its scrim, so the white title stays readable, and the icon keeps clear of it.
    Box(if (image == null) modifier.background(GalleryScrims.Label) else modifier, contentAlignment = BiasAlignment(0f, -0.6f)) {
        image?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: if (picture.failed) BrokenMediaPlate(isVideo = false) else Icon(GalleryIcons.Image, null, Modifier.size(28.dp), tint = GalleryScrims.Content)
    }
}
