package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.BrokenMediaIcon
import com.librestatic.lightforge.core.designsystem.GalleryIconChevronForward
import com.librestatic.lightforge.core.designsystem.GalleryIconClose
import com.librestatic.lightforge.core.designsystem.GalleryIconLayers
import com.librestatic.lightforge.core.designsystem.GalleryIconRefresh
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.MediaGridLayout
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// The pieces of the photo map: what floats over it and the list of photos.

internal val PlacesSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val BubbleSize = 84.dp
private val BubbleGap = 14.dp

/** A round button over the map, readable on any map color. */
@Composable
internal fun MapButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier.testTag(tag).size(48.dp).padding(2.dp).shadow(3.dp, CircleShape, clip = false),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Icon(icon, contentDescription = label) }
}

/** Who made the map; its license asks for this to be in view. */
@Composable
internal fun MapCredit(modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Text(
            stringResource(R.string.places_map_preview_attribution),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** What there is behind the list while the map gets ready, or when this device cannot draw it. */
@Composable
internal fun NoMapBackdrop(loading: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(GallerySpacing.Section),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) GalleryIndeterminateProgressIndicator()
        else Text(
            stringResource(R.string.places_renderer_unavailable),
            modifier = Modifier.testTag("places-renderer-unavailable"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
    }
}

/** How many photos are in view and from when. With a [sheet], it is also what moves the list up and down. */
@Composable
internal fun PlacesSheetHeader(
    state: PlacesScreenState,
    area: PlacesArea?,
    sheet: PlacesSheetState?,
    year: Int? = null,
    onClearYear: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val raise = stringResource(R.string.places_expand)
    val lower = stringResource(R.string.places_collapse)
    // With no photos there is nothing to raise.
    val empty = state.locationAccessGranted && !state.photosLoading && state.photos.isEmpty()
    if (sheet != null && empty) LaunchedEffect(Unit) { sheet.moveTo(PlacesSheetStop.Peek) }
    val moves = if (sheet == null || empty) Modifier else Modifier
        .draggable(
            rememberDraggableState { sheet.drag(-it) },
            Orientation.Vertical,
            onDragStopped = { sheet.settle(-it) },
        )
        .clickable(
            onClickLabel = if (sheet.stop == PlacesSheetStop.Full) lower else raise,
            interactionSource = null,
            indication = null,
        ) {
            scope.launch {
                sheet.moveTo(
                    when (sheet.stop) {
                        PlacesSheetStop.Peek -> PlacesSheetStop.Half
                        PlacesSheetStop.Half -> PlacesSheetStop.Full
                        PlacesSheetStop.Full -> PlacesSheetStop.Peek
                    }
                )
            }
        }
    Column(
        modifier.fillMaxWidth().then(moves).testTag("places-sheet-header").padding(bottom = GallerySpacing.Md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (sheet != null && !empty)
            Box(
                Modifier.padding(vertical = 10.dp).size(32.dp, 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), CircleShape)
            )
        else Spacer(Modifier.height(GallerySpacing.Lg))
        val photos = area?.photos.orEmpty()
        Text(
            when {
                !state.locationAccessGranted -> stringResource(R.string.places_title)
                photos.isNotEmpty() ->
                    pluralStringResource(R.plurals.places_area_photos, photos.size, NumberFormat.getIntegerInstance(locale).format(photos.size))
                state.photosLoading || area == null -> stringResource(R.string.places_loading)
                state.photos.isEmpty() -> stringResource(R.string.places_none_located)
                year != null -> stringResource(R.string.places_no_photos_year, year.toString())
                else -> stringResource(R.string.places_no_photos)
            },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = GallerySpacing.Lg).testTag("places-count").semantics { heading() },
        )
        if (photos.isNotEmpty())
            Text(
                monthRange(photos.last().timelineSortMillis, photos.first().timelineSortMillis, locale),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("places-range"),
            )
        if (year != null)
            InputChip(
                selected = true,
                onClick = onClearYear,
                label = { Text(year.toString()) },
                trailingIcon = { Icon(GalleryIconClose, stringResource(R.string.places_all_years), Modifier.size(18.dp)) },
                modifier = Modifier.testTag("places-year-active"),
            )
        if (state.locationIndexing)
            Text(
                stringResource(R.string.places_location_indexing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

private fun formatter(skeleton: String, locale: Locale) =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

@Composable
private fun monthRange(from: Long, to: Long, locale: Locale): String = remember(from, to, locale) {
    val months = formatter("MMMMyyyy", locale)
    val zone = java.time.ZoneId.systemDefault()
    fun month(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(zone).format(months)
    listOf(month(from), month(to)).distinct().joinToString(" – ")
}

/** How many items [PlacesPhotoList] has before the first of [PlacesArea.rows]. */
internal fun placesLeadingItems(area: PlacesArea?): Int = if ((area?.places?.size ?: 0) > 1) 1 else 0

/** The photos of the part of the map in view, by day; first, the cities in it when there is more than one. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlacesPhotoList(
    state: PlacesScreenState,
    area: PlacesArea?,
    layout: MediaGridLayout,
    list: LazyListState,
    bottomPadding: Dp,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    onPhotoClick: (MediaKey) -> Unit,
    onPlaceClick: (NamedPlace) -> Unit,
    onRequestLocationAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.locationAccessGranted) {
        Column(
            modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = GallerySpacing.Xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Lg),
        ) {
            Text(
                stringResource(R.string.places_location_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRequestLocationAccess, modifier = Modifier.testTag("places-location-access")) {
                Text(stringResource(R.string.places_location_allow))
            }
        }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val days = remember(locale) { formatter("EEEdMMMyyyy", locale) }
    val sizePx = layout.cellSizePx(LocalDensity.current.density)
    LazyColumn(
        modifier.fillMaxWidth().testTag("places-photos"),
        state = list,
        contentPadding = layout.contentPadding(bottom = bottomPadding + galleryBottomContentPadding(GallerySpacing.Lg)),
        verticalArrangement = Arrangement.spacedBy(layout.gap),
    ) {
        if (area == null) return@LazyColumn
        if (placesLeadingItems(area) > 0)
            item(key = "places") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = layout.headerInset),
                    horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
                    modifier = Modifier.testTag("places-cities").padding(bottom = GallerySpacing.Sm),
                ) {
                    items(area.places, key = { it.id }) { place -> PlaceCard(place, thumbnail) { onPlaceClick(place) } }
                }
            }
        area.rows.forEach { row ->
            when (row) {
                is PlacesRow.Day ->
                    stickyHeader(key = row.key, contentType = "day") { DayTitle(row.date, days, layout.headerInset) }
                is PlacesRow.Photos ->
                    item(key = row.key, contentType = "photos") {
                        PlacePhotoRow(row.photos, layout, sizePx, thumbnail, onPhotoClick)
                    }
            }
        }
    }
}

@Composable
private fun DayTitle(date: LocalDate, days: DateTimeFormatter, inset: Dp) {
    Text(
        remember(date, days) { date.format(days).replaceFirstChar { it.titlecase(days.locale) } },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = inset, vertical = GallerySpacing.Sm)
            .semantics { heading() },
    )
}

/** A city or country: its latest photo, its name and how many photos there are. */
@Composable
private fun PlaceCard(place: NamedPlace, thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?, onClick: () -> Unit) {
    Column(
        Modifier.width(104.dp).clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.places_show_on_map), onClick = onClick)
            .testTag("places-place-${place.id}"),
    ) {
        PlaceCover(place.photos.first(), 104.dp, thumbnail)
        Text(place.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = GallerySpacing.Xs))
        Text(
            pluralStringResource(R.plurals.places_place_photos, place.photos.size, place.photos.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * Where the photos in the list were taken: a ring for each one, and the first one in a round picture over its place.
 * Everything is placed while drawing, so it goes with the map without composing again.
 */
@Composable
internal fun PlacesMapMarks(
    map: PhotoHeatMapState,
    photos: List<PlacePhoto>,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    onPhotoClick: (MediaKey) -> Unit,
    modifier: Modifier = Modifier,
    /** Where the part of the map on the screen starts, in px. */
    top: () -> Float = { 0f },
) {
    val first = photos.firstOrNull() ?: return
    Box(modifier) {
        val spots = remember(photos) { photos.map { it.latitude to it.longitude }.distinct() }
        Canvas(Modifier.matchParentSize()) {
            spots.asReversed().forEach { (latitude, longitude) ->
                val at = map.positionOf(latitude, longitude) ?: return@forEach
                drawCircle(Color.Black.copy(alpha = 0.55f), 8.dp.toPx(), at)
                drawCircle(Color.White, 6.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
            }
        }
        val density = LocalDensity.current
        val sizePx = with(density) { BubbleSize.roundToPx() }
        val gapPx = with(density) { BubbleGap.toPx() }
        val date = mediaTileDate(first.timelineSortMillis)
        val open = stringResource(R.string.places_open_photo)
        val description = if (date == null) open else stringResource(R.string.places_open_photo_dated, date)
        val (bitmap, failed) = rememberPlacePicture(first, sizePx, thumbnail)
        Box(
            Modifier
                .offset {
                    val at = map.positionOf(first.latitude, first.longitude) ?: Offset(-10_000f, -10_000f)
                    // Over its place, or under it when there is no room above.
                    val above = at.y - gapPx - sizePx
                    IntOffset((at.x - sizePx / 2f).roundToInt(), (if (above >= top()) above else at.y + gapPx).roundToInt())
                }
                .size(BubbleSize)
                .graphicsLayer { shadowElevation = 6.dp.toPx(); shape = CircleShape; clip = true }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(3.dp, Color.White, CircleShape)
                .clickable(onClickLabel = open) { onPhotoClick(first.key) }
                .testTag("places-bubble")
                .semantics { contentDescription = description },
        ) {
            if (bitmap != null)
                Image(bitmap.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (failed) BrokenMediaIcon(first.kind == MediaKind.Video, Modifier.align(Alignment.Center))
        }
    }
}

/** What can be changed on the map, and what it is made from. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlacesOptionsSheet(
    state: PlacesScreenState,
    years: List<Int>,
    year: Int?,
    onYear: (Int?) -> Unit,
    onOpenMaps: () -> Unit,
    onRefreshLocations: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).testTag("places-options-sheet").padding(bottom = GallerySpacing.Xxl)) {
            if (years.size > 1) {
                OptionsTitle(stringResource(R.string.places_year))
                FlowRow(
                    Modifier.padding(horizontal = GallerySpacing.Xxl),
                    horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
                ) {
                    FilterChip(
                        selected = year == null,
                        onClick = { onYear(null) },
                        label = { Text(stringResource(R.string.places_all_years)) },
                        modifier = Modifier.testTag("places-year-all"),
                    )
                    years.forEach { y ->
                        FilterChip(
                            selected = year == y,
                            onClick = { onYear(y) },
                            label = { Text(y.toString()) },
                            modifier = Modifier.testTag("places-year-$y"),
                        )
                    }
                }
                Spacer(Modifier.height(GallerySpacing.Sm))
            }
            val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
            ListItem(
                headlineContent = { Text(stringResource(R.string.places_section_maps)) },
                supportingContent = { Text(stringResource(R.string.places_section_maps_body)) },
                leadingContent = { Icon(GalleryIconLayers, contentDescription = null) },
                trailingContent = { Icon(GalleryIconChevronForward, contentDescription = null) },
                colors = clear,
                modifier = Modifier.clickable(onClick = onOpenMaps).testTag("places-open-maps"),
            )
            if (state.locationAccessGranted)
                ListItem(
                    headlineContent = {
                        Text(stringResource(if (state.locationIndexing) R.string.places_location_indexing else R.string.places_location_read))
                    },
                    supportingContent = {
                        Text(
                            locationStatusText(state.locationIndexing, state.locationIndexed, state.locationFailed),
                            modifier = Modifier.testTag("places-location-index-status"),
                        )
                    },
                    leadingContent = { Icon(GalleryIconRefresh, contentDescription = null) },
                    colors = clear,
                    modifier = Modifier.clickable(enabled = !state.locationIndexing, onClick = onRefreshLocations)
                        .testTag("places-location-refresh"),
                )
            OptionsTitle(stringResource(R.string.places_about))
            Text(
                stringResource(R.string.places_about_body) + "\n\n" + stringResource(R.string.places_privacy),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = GallerySpacing.Xxl),
            )
        }
    }
}

@Composable
private fun OptionsTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = GallerySpacing.Xxl, vertical = GallerySpacing.Sm).semantics { heading() },
    )
}
