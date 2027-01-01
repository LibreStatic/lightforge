package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.navigationPanelEndSpace
import com.librestatic.lightforge.core.designsystem.LocalNavigationPanelSpace
import com.librestatic.lightforge.core.designsystem.GalleryIconBack
import com.librestatic.lightforge.core.designsystem.GalleryIconFitScreen
import com.librestatic.lightforge.core.designsystem.GalleryIconMore
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.model.MediaKey
import java.io.File
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything [PlacesScreenContent] shows that comes from outside the screen. */
internal data class PlacesScreenState(
    val packs: List<OfflineMapPackage>,
    val tasks: List<OfflineMapTask>,
    val storageFailure: Boolean,
    /** A load or action failed; shown together with [storageFailure] in one error banner. */
    val failure: Boolean,
    val facts: OfflineMapDeviceFacts,
    val locationAccessGranted: Boolean,
    val locationIndexing: Boolean,
    val locationIndexed: Int,
    val locationFailed: Int,
    /** Every photo with a location, newest first. */
    val photos: List<PlacePhoto> = emptyList(),
    /** [photos] has not been read yet, so the empty state must not show. */
    val photosLoading: Boolean = false,
    /** [photos] grouped by city or country. */
    val places: List<NamedPlace> = emptyList(),
    /** The map of the world that comes with the app; null until it is ready to use. */
    val world: File? = null,
    /** A finished import waiting for the user to install it, shown as a dialog. */
    val review: Pair<OfflineMapTask, OfflineMapInspection>? = null,
)

/** What the list shows for the part of the map in view. */
internal data class PlacesArea(val photos: List<PlacePhoto>, val rows: List<PlacesRow>, val places: List<NamedPlace>)

/** Below this height the list goes beside the map: there is no room for one over the other. */
private val SidePanelBelowHeight = 480.dp
private val SidePanelWidth = 360.dp

/** The strip under the floating buttons, where nothing important should end up. */
private val ButtonsHeight = 64.dp

/** How close to a photo a tap on the map must be. */
private const val TapReachDp = 40.0

/**
 * Stateless Places screen: the map of all the photos on the whole screen and, over it, a list with the photos of the
 * part in view. Moving the map changes the list; scrolling the list shows on the map where each photo was taken.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PlacesScreenContent(
    state: PlacesScreenState,
    packFile: (OfflineMapPackage) -> File,
    onBack: () -> Unit,
    onPhotoClick: (MediaKey) -> Unit,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    onImport: (replaceId: String?) -> Unit,
    onRegrant: (taskId: String) -> Unit,
    onRemovePack: (packId: String) -> Unit,
    onReview: (OfflineMapTask) -> Unit,
    onDismissReview: () -> Unit,
    onConfirmImport: (taskId: String) -> Unit,
    onRefreshDeviceFacts: () -> Unit,
    onDownloadWorld: () -> Unit,
    onPause: (taskId: String) -> Unit,
    onResume: (taskId: String) -> Unit,
    onCancel: (taskId: String) -> Unit,
    onRequestLocationAccess: () -> Unit,
    onRefreshLocations: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the map centred here (e.g. from a Search suggestion) instead of on all the photos. */
    focus: OfflineMapCamera? = null,
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showMaps by rememberSaveable { mutableStateOf(false) }
    val kept = rememberSaveableStateHolder()
    Surface(
        modifier.fillMaxSize().testTag("places-screen").semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        if (showMaps)
            OfflineMapsContent(
                state = state,
                onBack = { showMaps = false },
                onSelect = { selectedId = it; showMaps = false },
                onImport = onImport,
                onRegrant = onRegrant,
                onRemovePack = onRemovePack,
                onReview = onReview,
                onDismissReview = onDismissReview,
                onConfirmImport = onConfirmImport,
                onRefreshDeviceFacts = onRefreshDeviceFacts,
                onDownloadWorld = onDownloadWorld,
                onPause = onPause,
                onResume = onResume,
                onCancel = onCancel,
            )
        else
            kept.SaveableStateProvider("map") {
                PlacesMap(
                    state, selectedId, packFile, onBack, onPhotoClick, thumbnail,
                    onOpenMaps = { showMaps = true }, onRequestLocationAccess, onRefreshLocations, focus,
                )
            }
    }
}

private val CameraSaver = listSaver<OfflineMapCamera, Double>(
    save = { listOf(it.latitude, it.longitude, it.zoom) },
    restore = { OfflineMapCamera(it[0], it[1], it[2]) },
)

private val AreaSaver = listSaver<PlaceBounds?, Double>(
    save = { it?.run { listOf(west, south, east, north) }.orEmpty() },
    restore = { if (it.size == 4) PlaceBounds(it[0], it[1], it[2], it[3]) else null },
)

/** Whether two views of the map are the same but for rounding, as when it opens again where it was. */
private fun PlaceBounds.isAbout(other: PlaceBounds): Boolean {
    val tolerance = (north - south) * 0.01
    return abs(west - other.west) < tolerance && abs(east - other.east) < tolerance &&
        abs(south - other.south) < tolerance && abs(north - other.north) < tolerance
}

/** Whether the map still is where it was put; what counts as moving it depends on how close it is. */
private fun OfflineMapCamera.isAbout(other: OfflineMapCamera, degrees: Double = 10.0): Boolean {
    val tolerance = degrees / 2.0.pow(zoom)
    return abs(zoom - other.zoom) < 0.05 && abs(latitude - other.latitude) < tolerance && abs(longitude - other.longitude) < tolerance
}

@Composable
private fun PlacesMap(
    state: PlacesScreenState,
    selectedId: String?,
    packFile: (OfflineMapPackage) -> File,
    onBack: () -> Unit,
    onPhotoClick: (MediaKey) -> Unit,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    onOpenMaps: () -> Unit,
    onRequestLocationAccess: () -> Unit,
    onRefreshLocations: () -> Unit,
    focus: OfflineMapCamera?,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val zone = remember { ZoneId.systemDefault() }
    val photos = if (state.locationAccessGranted) state.photos else emptyList()
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var options by rememberSaveable { mutableStateOf(false) }
    var mapFailed by remember { mutableStateOf(false) }
    var camera by rememberSaveable(stateSaver = CameraSaver) { mutableStateOf(focus ?: OfflineMapCamera(20.0, 0.0, 1.0)) }
    var area by rememberSaveable(stateSaver = AreaSaver) { mutableStateOf<PlaceBounds?>(null) }
    // Where the map was when [area] was worked out, or when it last moved without changing it.
    var listedAt by rememberSaveable(stateSaver = CameraSaver) { mutableStateOf(camera) }
    var framed by rememberSaveable { mutableStateOf(focus != null) }
    // Where the map was put to show all the photos; it is only moved again if the person left it there.
    var placed by remember { mutableStateOf<OfflineMapCamera?>(null) }
    var openedFocus by rememberSaveable(stateSaver = CameraSaver) { mutableStateOf(focus ?: camera) }
    val map = remember { PhotoHeatMapState(camera) }
    val sheet = rememberSaveable(saver = PlacesSheetState.Saver) {
        PlacesSheetState(if (state.locationAccessGranted) PlacesSheetStop.Peek else PlacesSheetStop.Half)
    }
    val list = rememberLazyListState()
    // The photo tapped on the map, until the list for the new view shows it.
    var wanted by remember { mutableStateOf<PlacePhoto?>(null) }
    var backToTop by remember { mutableStateOf(false) }
    val mapUsable = state.world != null && state.facts.rendererCompatible && !mapFailed

    BackHandler {
        if (sheet.stop == PlacesSheetStop.Full) scope.launch { sheet.moveTo(PlacesSheetStop.Half) } else onBack()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val beside = maxHeight < SidePanelBelowHeight && maxWidth > maxHeight
        val mapWidth = if (beside) maxWidth - SidePanelWidth else maxWidth
        val panelWidth = if (beside) SidePanelWidth else maxWidth
        val layout = mediaTileGridLayout(panelWidth, LocalThumbnailTileSettings.current)
        val fullHeight = maxHeight
        val fullPx = with(density) { maxHeight.toPx() }

        /** What the list hides of the map when it rests at [stop]. */
        fun covered(stop: PlacesSheetStop): Dp =
            if (beside) 0.dp else with(density) { sheet.covering(sheet.heightOf(stop)).toDp() }

        // The map goes up with the list, so what is in the middle of the free part does not depend on where the list is.
        fun inFreeArea(target: OfflineMapCamera) =
            centredInFreeArea(target, ButtonsHeight.value.toDouble(), covered(PlacesSheetStop.Peek).value.toDouble())

        fun shiftAt(stop: PlacesSheetStop) = if (beside) 0f else sheet.mapShift(sheet.heightOf(stop))

        /** The part of the map in view, leaving out [top] of it, when the list rests where it is or is going to. */
        fun seenBounds(top: Dp = 0.dp): PlaceBounds? {
            val shift = shiftAt(sheet.stop)
            return with(density) {
                map.boundsOf(mapWidth.toPx(), shift + top.toPx(), shift + (fullHeight - covered(sheet.stop)).toPx())
            }
        }

        fun updateArea() {
            camera = map.camera
            // Raising the list must not take photos out of it, nor opening the screen again with the list raised.
            val sameView = area != null && listedAt.isAbout(map.camera, degrees = 1.0)
            if (map.following || sameView && sheet.stop != PlacesSheetStop.Peek) {
                listedAt = map.camera
                return
            }
            val seen = seenBounds() ?: return
            listedAt = map.camera
            if (area?.isAbout(seen) == true) return
            area = seen
            backToTop = true
        }

        fun showEverything(animated: Boolean) {
            val points = photos.filter { year == null || it.day(zone).year == year }.map { it.latitude to it.longitude }
            framePins(points, PlaceBounds.World, 0.5, PhotoMapMaxZoom)?.let { all ->
                val target = inFreeArea(all)
                placed = target
                map.fly(target, animated)
            }
        }

        LaunchedEffect(photos.size, fullPx, sheet.heightOf(PlacesSheetStop.Peek)) {
            if (photos.isEmpty() || sheet.heightOf(PlacesSheetStop.Peek) <= 0f && !beside) return@LaunchedEffect
            // Photos keep arriving while their places are being read.
            if (framed && placed?.isAbout(map.camera) != true) return@LaunchedEffect
            framed = true
            showEverything(animated = false)
        }
        LaunchedEffect(focus) {
            if (focus != null && focus != openedFocus) {
                openedFocus = focus
                map.fly(inFreeArea(focus))
            }
        }
        val shown by produceState<PlacesArea?>(null, photos, state.places, area, year, layout.columns, mapUsable) {
            // Without a map there is no part of it in view, so the list has everything.
            val seen = area.takeIf { mapUsable } ?: PlaceBounds.World
            value = withContext(Dispatchers.Default) {
                val here = photosInArea(photos, seen, year, zone)
                val keys = here.mapTo(HashSet(here.size)) { it.key }
                PlacesArea(
                    here,
                    placesRows(here, layout.columns, zone),
                    state.places.mapNotNull { place ->
                        place.photos.filter { it.key in keys }.takeIf { it.isNotEmpty() }?.let { place.copy(photos = it) }
                    }.sortedByDescending { it.photos.size },
                )
            }
        }
        var lastStop by remember { mutableStateOf(sheet.stop) }
        // Where the map was before raising the list, and where it was then put to keep every photo in view.
        var raisedFrom by remember { mutableStateOf<OfflineMapCamera?>(null) }
        var raisedTo by remember { mutableStateOf<OfflineMapCamera?>(null) }
        LaunchedEffect(sheet.stop, map.ready, beside) {
            if (!map.ready) return@LaunchedEffect
            val before = lastStop
            lastStop = sheet.stop
            if (wanted != null) return@LaunchedEffect
            if (!beside && before == PlacesSheetStop.Peek && sheet.stop != PlacesSheetStop.Peek && area != null) {
                // The list keeps the photos it had, so the map comes back a little if some of them got covered.
                val seen = seenBounds(top = ButtonsHeight) ?: return@LaunchedEffect
                val listed = shown?.photos.orEmpty()
                raisedFrom = null
                raisedTo = null
                if (listed.all { seen.contains(it.latitude, it.longitude) }) return@LaunchedEffect
                framePins(listed.map { it.latitude to it.longitude }, PlaceBounds.World, 0.5, PhotoMapMaxZoom)?.let { all ->
                    raisedFrom = map.camera
                    map.follow(inFreeArea(all.copy(zoom = minOf(all.zoom, map.camera.zoom))))
                }
            } else if (!beside && before != PlacesSheetStop.Peek && sheet.stop == PlacesSheetStop.Peek) {
                val origin = raisedFrom.takeIf { raisedTo?.isAbout(map.camera, degrees = 1.0) != false }
                raisedFrom = null
                raisedTo = null
                if (origin != null) map.follow(origin)
                else {
                    map.following = false
                    updateArea()
                }
            } else updateArea()
        }
        val leading = placesLeadingItems(shown)
        LaunchedEffect(shown) {
            val rows = shown?.rows ?: return@LaunchedEffect
            val row = wanted?.let { photo -> rows.indexOfFirst { it is PlacesRow.Photos && photo in it.photos } } ?: -1
            if (row >= 0) {
                wanted = null
                backToTop = false
                // Its day title stays pinned over the first row, so go to the title when the photo is right under it.
                list.scrollToItem((leading + row - 1).coerceAtLeast(0))
            } else if (backToTop) {
                backToTop = false
                list.scrollToItem(0)
            }
        }

        val looking = !options && (beside || sheet.stop == PlacesSheetStop.Half)
        val visiblePx = if (beside) fullPx else sheet.heightOf(PlacesSheetStop.Half) - sheet.heightOf(PlacesSheetStop.Peek)
        val inList by remember(shown, looking, visiblePx) {
            derivedStateOf {
                val rows = shown?.rows
                if (!looking || rows == null) emptyList()
                else list.layoutInfo.visibleItemsInfo
                    // A row counts once half of it is out from under the day title.
                    .filter { it.offset + it.size / 2 > 0 && it.offset < visiblePx }
                    .flatMap { (rows.getOrNull(it.index - leading) as? PlacesRow.Photos)?.photos.orEmpty() }
            }
        }
        LaunchedEffect(looking, mapUsable) {
            if (!looking || !mapUsable) return@LaunchedEffect
            snapshotFlow { inList.firstOrNull().takeIf { list.canScrollBackward } }.collectLatest { photo ->
                if (photo == null) return@collectLatest
                delay(80)
                val at = map.positionOf(photo.latitude, photo.longitude)?.let { it.copy(y = it.y - shiftAt(PlacesSheetStop.Half)) }
                    ?: return@collectLatest
                val free = with(density) { (fullHeight - covered(PlacesSheetStop.Half)).toPx() }
                val margin = with(density) { 24.dp.toPx() }
                val top = with(density) { ButtonsHeight.toPx() }
                val seen = at.x in margin..(with(density) { mapWidth.toPx() } - margin) && at.y in top..(free - margin)
                if (!seen) map.follow(inFreeArea(OfflineMapCamera(photo.latitude, photo.longitude, map.camera.zoom)))
            }
        }

        val mapShift = { if (beside) 0f else sheet.mapShift() }
        val withList = Modifier.offset { IntOffset(0, -mapShift().roundToInt()) }
        val panel: @Composable (Modifier, Dp) -> Unit = { panelModifier, bottom ->
            PlacesPhotoList(
                state = state,
                area = shown,
                layout = layout,
                list = list,
                bottomPadding = bottom,
                thumbnail = thumbnail,
                onPhotoClick = onPhotoClick,
                onPlaceClick = { place ->
                    // A list on the whole screen would hide the map that is about to show the place.
                    if (sheet.stop == PlacesSheetStop.Full) scope.launch { sheet.moveTo(PlacesSheetStop.Half) }
                    framePins(place.photos.map { it.latitude to it.longitude }, PlaceBounds.World, 0.5, PhotoMapMaxZoom)
                        ?.let { map.fly(inFreeArea(it)) }
                },
                onRequestLocationAccess = onRequestLocationAccess,
                modifier = panelModifier,
            )
        }

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                val dark = MaterialTheme.colorScheme.surface.luminance() < 0.3f
                if (mapUsable) {
                    val pack = remember(selectedId, state.packs, photos.isNotEmpty()) { detailedMap(state.packs, selectedId, photos) }
                    PhotoHeatMap(
                        state = map,
                        world = requireNotNull(state.world),
                        pack = pack,
                        file = pack?.let(packFile),
                        photos = remember(photos, year) { if (year == null) photos else photos.filter { it.day(zone).year == year } },
                        dark = dark,
                        onRest = {
                            if (map.following && raisedFrom != null && raisedTo == null) raisedTo = map.camera
                            updateArea()
                        },
                        onTap = { latitude, longitude ->
                            val photo = nearestPhoto(shown?.photos.orEmpty(), latitude, longitude, map.camera.zoom, TapReachDp)
                            if (photo != null) {
                                wanted = photo
                                // From far away a tap also comes closer: the spot is a whole city.
                                val zoom = map.camera.zoom.let { if (it < 11) (it + 3).coerceAtMost(12.0) else it }
                                val target = OfflineMapCamera(photo.latitude, photo.longitude, zoom)
                                scope.launch { sheet.moveTo(PlacesSheetStop.Half) }
                                map.fly(inFreeArea(target))
                            }
                        },
                        onFailure = { mapFailed = true },
                        modifier = withList.fillMaxSize().testTag(if (map.ready) "places-map-ready" else "places-map"),
                    )
                    if (looking) PlacesMapMarks(map, inList, thumbnail, onPhotoClick, withList.matchParentSize(), top = mapShift)
                } else {
                    NoMapBackdrop(
                        loading = state.world == null && state.facts.rendererCompatible,
                        Modifier.fillMaxWidth().height(fullHeight - covered(PlacesSheetStop.Half)),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(GallerySpacing.Sm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MapButton(GalleryIconBack, stringResource(R.string.places_back), "places-back", onBack)
                    MapButton(GalleryIconMore, stringResource(R.string.places_options), "places-options") { options = true }
                }
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        // Rides on the list, and stays at half when it covers the map.
                        .offset {
                            val sheetHeight = if (beside) 0f else sheet.covering()
                            IntOffset(0, (fullPx - sheetHeight - 56.dp.toPx()).roundToInt())
                        }
                        .padding(horizontal = GallerySpacing.Sm)
                        // The floating navigation is over the map, or over the list beside it.
                        .padding(
                            start = LocalNavigationPanelSpace.current.start,
                            end = if (beside) 0.dp else LocalNavigationPanelSpace.current.end,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (mapUsable) {
                        MapCredit()
                        if (photos.isNotEmpty())
                            MapButton(GalleryIconFitScreen, stringResource(R.string.places_show_all), "places-show-all") {
                                showEverything(animated = true)
                            }
                    }
                }
                if (!beside) {
                    val sheetScroll = Modifier.nestedScroll(sheet.nestedScroll)
                    Surface(
                        Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .height(fullHeight)
                            .offset { IntOffset(0, (fullPx - sheet.height).roundToInt()) }
                            .testTag("places-sheet"),
                        shape = if (sheet.stop == PlacesSheetStop.Full) MaterialTheme.shapes.extraSmall else PlacesSheetShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Column {
                            PlacesSheetHeader(
                                state, shown, sheet, year, { year = null; backToTop = true },
                                Modifier.onSizeChanged { sheet.measure(it.height.toFloat(), fullPx * 0.55f, fullPx) },
                            )
                            panel(sheetScroll.weight(1f), fullHeight - with(density) { sheet.heightOf(sheet.stop).toDp() })
                        }
                    }
                }
            }
            if (beside)
                Surface(
                    Modifier.width(SidePanelWidth).fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.navigationPanelEndSpace()) {
                        PlacesSheetHeader(state, shown, null, year, { year = null; backToTop = true })
                        panel(Modifier.weight(1f), 0.dp)
                    }
                }
        }
    }
    if (options)
        PlacesOptionsSheet(
            state = state,
            years = remember(photos) { placeYears(photos, zone) },
            year = year,
            onYear = { year = it; backToTop = true },
            onOpenMaps = { options = false; onOpenMaps() },
            onRefreshLocations = onRefreshLocations,
            onDismiss = { options = false },
        )
}

/** The map the person chose, or else the most detailed one with photos in it; null when only the world is left. */
internal fun detailedMap(packs: List<OfflineMapPackage>, selectedId: String?, photos: List<PlacePhoto>): OfflineMapPackage? =
    packs.firstOrNull { it.id == selectedId }
        ?: packs.filter { pack -> photos.any { pack.bounds.contains(it.latitude, it.longitude) } }
            .maxWithOrNull(compareBy({ it.maxZoom }, { it.format.name.endsWith("Vector") }, { it.installedAt }))
