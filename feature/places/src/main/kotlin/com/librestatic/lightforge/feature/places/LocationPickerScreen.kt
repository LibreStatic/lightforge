package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale
import kotlin.math.abs

/** A place derived from the geotagged photos already in the library. */
data class LibraryPlace(val label: String, val lat: Double, val lon: Double, val count: Int)

/** A location the user chose recently. */
data class RecentPlace(val label: String, val lat: Double, val lon: Double)

/** The installed offline map the picker draws; null means the picker runs without a map. */
data class LocationPickerMap(val pack: OfflineMapPackage, val file: File, val dark: Boolean)

/**
 * Plain (non-ViewModel) holder for the picker. The app layer owns it, for example with
 * `remember`, and the screen only reads it and calls the methods below.
 */
class LocationPickerState(
    initialLatitude: Double? = null,
    initialLongitude: Double? = null,
    val itemCount: Int = 1,
    val canRemove: Boolean = false,
    initialQuery: String = "",
) {
    var query by mutableStateOf(initialQuery)
        private set

    /** Picked point; with a map this follows the camera center. Null until one is known. */
    var latitude: Double? by mutableStateOf(initialLatitude)
        private set

    var longitude: Double? by mutableStateOf(initialLongitude)
        private set

    /** Where the map camera starts, or was last sent by a search or chip choice. */
    var cameraLatitude by mutableDoubleStateOf(initialLatitude ?: 0.0)
        private set

    var cameraLongitude by mutableDoubleStateOf(initialLongitude ?: 0.0)
        private set

    var cameraZoom by mutableDoubleStateOf(if (initialLatitude != null) 12.0 else 3.0)
        private set

    /** Bumped when the camera has to be recreated at a new position. */
    var cameraToken by mutableIntStateOf(0)
        private set

    var mapReady by mutableStateOf(false)
        private set

    var mapFailed by mutableStateOf(false)
        private set

    val hasPoint: Boolean
        get() = latitude != null && longitude != null

    fun updateQuery(value: String) {
        query = value
    }

    /** Picks a place from search or a chip: sets the point and sends the camera there. */
    fun moveTo(lat: Double, lon: Double) {
        latitude = lat
        longitude = lon
        cameraLatitude = lat
        cameraLongitude = lon
        cameraZoom = 12.0
        cameraToken++
        query = ""
    }

    /** The user panned or zoomed the map; the picked point is the camera center. */
    fun onCamera(camera: OfflineMapCamera) {
        latitude = camera.latitude
        longitude = camera.longitude
        cameraLatitude = camera.latitude
        cameraLongitude = camera.longitude
        cameraZoom = camera.zoom
    }

    /** Sets the starting camera when the selection has no location yet. */
    fun initCamera(lat: Double, lon: Double, zoom: Double) {
        if (latitude == null && cameraToken == 0) {
            cameraLatitude = lat
            cameraLongitude = lon
            cameraZoom = zoom
        }
    }

    fun onMapReady() {
        mapReady = true
        if (!hasPoint) {
            latitude = cameraLatitude
            longitude = cameraLongitude
        }
    }

    fun onMapFailed() {
        mapFailed = true
    }
}

/** The map slot; production passes the real [OfflinePlacesMap], driver previews a placeholder. */
typealias LocationPickerMapContent =
    @Composable
    (
        map: LocationPickerMap,
        camera: OfflineMapCamera,
        onCamera: (OfflineMapCamera) -> Unit,
        onReady: () -> Unit,
        onFailure: () -> Unit,
        modifier: Modifier,
    ) -> Unit

private val RealMapContent: LocationPickerMapContent =
    { map, camera, onCamera, onReady, onFailure, modifier ->
        OfflinePlacesMap(
            pack = map.pack,
            file = map.file,
            groups = emptyList(),
            camera = camera,
            dark = map.dark,
            onCamera = { c, _ -> onCamera(c) },
            onGroup = {},
            onReady = onReady,
            onFailure = onFailure,
            modifier = modifier,
        )
    }

private const val NEAREST_CITY_MAX_KM = 300.0
private const val SEARCH_LIMIT = 6

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationPickerScreen(
    state: LocationPickerState,
    map: LocationPickerMap?,
    libraryPlaces: List<LibraryPlace>,
    recentPlaces: List<RecentPlace>,
    onConfirm: (lat: Double, lon: Double) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    gazetteer: OfflineGazetteer = remember { OfflineGazetteer(BundledGazetteer.load()) },
    mapContent: LocationPickerMapContent = RealMapContent,
) {
    val showMap = map != null && !state.mapFailed
    val lat = state.latitude
    val lon = state.longitude
    val canConfirm = lat != null && lon != null && (!showMap || state.mapReady)
    var menuOpen by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier.testTag("location-picker"),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.location_picker_title)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("location-picker-close")) {
                        Icon(Icons.Default.Close, stringResource(R.string.location_picker_close))
                    }
                },
                actions = {
                    if (state.canRemove) {
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.testTag("location-picker-more"),
                            ) {
                                Icon(Icons.Default.MoreVert, stringResource(R.string.location_picker_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.location_picker_remove)) },
                                    onClick = {
                                        menuOpen = false
                                        onRemove()
                                    },
                                    modifier = Modifier.testTag("location-picker-remove"),
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PointReadout(lat, lon, gazetteer, showMap, state.mapFailed)
                    Button(
                        onClick = { if (lat != null && lon != null) onConfirm(lat, lon) },
                        enabled = canConfirm,
                        modifier = Modifier.fillMaxWidth().testTag("location-picker-confirm"),
                    ) {
                        Text(
                            if (state.itemCount >= 2)
                                pluralStringResource(
                                    R.plurals.location_picker_confirm_items,
                                    state.itemCount,
                                    state.itemCount,
                                )
                            else stringResource(R.string.location_picker_use)
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (showMap && map != null) {
                val camera =
                    OfflineMapCamera(state.cameraLatitude, state.cameraLongitude, state.cameraZoom)
                if (state.latitude == null && state.cameraToken == 0) {
                    val b = map.pack.bounds
                    // Where most of the photos are is a likelier start than the middle of the map, which may be the sea.
                    val usual = libraryPlaces.firstOrNull { b.contains(it.lat, it.lon) }
                    state.initCamera(
                        usual?.lat ?: ((b.north + b.south) / 2),
                        usual?.lon ?: if (b.west <= b.east) (b.west + b.east) / 2 else 0.0,
                        map.pack.minZoom.coerceAtLeast(if (usual != null) 5 else 3).toDouble(),
                    )
                }
                key(state.cameraToken, map.pack.id, map.dark) {
                    mapContent(
                        map,
                        camera,
                        state::onCamera,
                        state::onMapReady,
                        state::onMapFailed,
                        Modifier.fillMaxSize().testTag("location-picker-map"),
                    )
                }
                Icon(
                    Icons.Default.Place,
                    contentDescription = stringResource(R.string.location_picker_pin),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier =
                        Modifier.align(Alignment.Center)
                            .offset(y = (-24).dp)
                            .size(48.dp)
                            .testTag("location-picker-pin"),
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                ) {
                    Text(
                        remember(map.pack.attribution) {
                            android.text.Html.fromHtml(
                                    map.pack.attribution,
                                    android.text.Html.FROM_HTML_MODE_LEGACY,
                                )
                                .toString()
                                .trim()
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (!state.mapReady) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.align(Alignment.Center).offset(y = 48.dp),
                    ) {
                        Text(
                            stringResource(R.string.location_picker_loading_map),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxSize().then(if (showMap) Modifier else Modifier.verticalScroll(rememberScrollState())),
            ) {
                SearchPanel(state, gazetteer, libraryPlaces, recentPlaces, showMap)
            }
        }
    }
}

@Composable
private fun SearchPanel(
    state: LocationPickerState,
    gazetteer: OfflineGazetteer,
    libraryPlaces: List<LibraryPlace>,
    recentPlaces: List<RecentPlace>,
    showMap: Boolean,
) {
    val names = rememberPlaceNames()
    val results = remember(state.query, gazetteer, names) { gazetteer.search(state.query, SEARCH_LIMIT, names) }
    val searching = state.query.isNotBlank()
    // Once a place is chosen the keyboard would only hide the confirm button.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.cameraToken) { if (state.cameraToken > 0) focusManager.clearFocus() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 3.dp,
        shadowElevation = if (showMap) 4.dp else 0.dp,
        modifier = Modifier.padding(12.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = state.query,
                onValueChange = state::updateQuery,
                singleLine = true,
                placeholder = { Text(stringResource(R.string.location_picker_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searching)
                        IconButton(onClick = { state.updateQuery("") }) {
                            Icon(
                                Icons.Default.Close,
                                stringResource(R.string.location_picker_search_clear),
                            )
                        }
                },
                // The surface around it already frames the field.
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("location-picker-search"),
            )
            if (searching) {
                if (results.isEmpty())
                    GalleryInlineEmpty(
                        stringResource(R.string.location_picker_no_results),
                        modifier = Modifier.testTag("location-picker-no-results"),
                        icon = GalleryIcons.Place,
                    )
                else
                    Column(Modifier.testTag("location-picker-results")) {
                        results.forEachIndexed { index, city ->
                            if (index > 0) HorizontalDivider()
                            ListItem(
                                headlineContent = { Text(names.city(city)) },
                                supportingContent = {
                                    Text(names.regionAndCountry(city))
                                },
                                leadingContent = { Icon(Icons.Default.Place, contentDescription = null) },
                                modifier =
                                    Modifier.clickable { state.moveTo(city.lat, city.lon) }
                                        .testTag("location-picker-result-$index"),
                            )
                        }
                    }
            } else {
                if (libraryPlaces.isNotEmpty())
                    ChipRow(stringResource(R.string.location_picker_library)) {
                        items(libraryPlaces) { place ->
                            AssistChip(
                                onClick = { state.moveTo(place.lat, place.lon) },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.location_picker_chip_count,
                                            place.label,
                                            place.count,
                                        )
                                    )
                                },
                            )
                        }
                    }
                if (recentPlaces.isNotEmpty())
                    ChipRow(stringResource(R.string.location_picker_recent)) {
                        items(recentPlaces) { place ->
                            AssistChip(
                                onClick = { state.moveTo(place.lat, place.lon) },
                                label = { Text(place.label) },
                            )
                        }
                    }
            }
        }
    }
    if (!showMap) {
        GalleryInlineEmpty(
            stringResource(
                if (state.mapFailed) R.string.location_picker_map_failed
                else R.string.location_picker_no_map
            ),
            modifier = Modifier.padding(horizontal = 8.dp).testTag("location-picker-no-map"),
            icon = if (state.mapFailed) GalleryIcons.Warning else GalleryIcons.Place,
        )
    }
}

@Composable
private fun ChipRow(label: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun PointReadout(
    lat: Double?,
    lon: Double?,
    gazetteer: OfflineGazetteer,
    showMap: Boolean,
    mapFailed: Boolean,
) {
    val names = rememberPlaceNames()
    val nearest = remember(lat, lon, gazetteer) {
        if (lat == null || lon == null) null
        else gazetteer.reverseGeocode(lat, lon)?.takeIf { it.distanceKm <= NEAREST_CITY_MAX_KM }?.city
    }
    Column(Modifier.testTag("location-picker-readout")) {
        if (lat == null || lon == null) {
            Text(
                stringResource(
                    if (showMap || mapFailed) R.string.location_picker_drag_hint
                    else R.string.location_picker_pick_prompt
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(
                stringResource(
                    R.string.location_picker_coordinates,
                    axis(abs(lat), if (lat >= 0) R.string.location_picker_north else R.string.location_picker_south),
                    axis(abs(lon), if (lon >= 0) R.string.location_picker_east else R.string.location_picker_west),
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("location-picker-coordinates"),
            )
            if (nearest != null)
                Text(
                    stringResource(R.string.location_picker_near, names.city(nearest), names.country(nearest)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("location-picker-nearest"),
                )
        }
    }
}

@Composable
private fun axis(value: Double, hemisphere: Int): String =
    stringResource(
        R.string.location_picker_axis,
        String.format(Locale.US, "%.4f", value),
        stringResource(hemisphere),
    )
