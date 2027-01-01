package com.librestatic.lightforge.feature.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real stateless PlacesScreenContent. The offline map needs MapLibre's native renderer, which does
// not exist under Robolectric, so every preview reports a renderer that cannot run and the map card
// shows its own "renderer unavailable" message instead.

private const val DAY = 86_400_000L

private val demoPack =
    OfflineMapPackage(
        id = "pack-demo",
        name = "Buenos Aires region",
        fileName = "00000000-0000-0000-0000-000000000000.pmtiles",
        format = OfflineMapFormat.PMTilesVector,
        bytes = 412_000_000L,
        sha256 = "3f2a9c5e1b7d4f80a6c2e91d5b3a7f604c8e2d1b9a5f3e7c0d4b8a6f2e1c9d57",
        bounds = PlaceBounds(-59.0, -35.2, -57.5, -34.2),
        minZoom = 0,
        maxZoom = 14,
        schema = "protomaps-v4",
        attribution = "&copy; OpenStreetMap contributors",
        installedAt = 1_700_000_000_000L,
        source = "local",
    )

private fun demoPlace(
    id: String,
    name: String,
    region: String?,
    latitude: Double,
    longitude: Double,
    count: Int,
    firstId: Long,
) =
    NamedPlace(
        id = id,
        name = name,
        region = region,
        latitude = latitude,
        longitude = longitude,
        zoom = 10.0,
        photos =
            (0 until count).map {
                val video = it % 4 == 1
                PlacePhoto(
                    MediaKey("external", firstId + it), latitude, longitude, 1_700_000_000_000L - it * DAY, 1,
                    kind = if (video) MediaKind.Video else MediaKind.Image,
                    displayName = when {
                        video -> "VID_${firstId + it}.mp4"
                        it % 3 == 0 -> "Holiday with the whole family and both dogs, day $it.jpg"
                        else -> "IMG_${firstId + it}.jpg"
                    },
                    durationMillis = if (video) 42_000 else 0,
                    isFavorite = it % 5 == 2,
                )
            },
    )

private val demoPlaces =
    listOf(
        demoPlace("city:Buenos Aires|Argentina", "Buenos Aires", "Argentina", -34.6037, -58.3816, 18, 1000),
        demoPlace("city:Barcelona|Spain", "Barcelona", "Spain", 41.3851, 2.1734, 9, 2000),
        demoPlace("city:Tokyo|Japan", "Tokyo", "Japan", 35.6762, 139.6503, 5, 3000),
        demoPlace("country:Chile", "Chile", null, -33.0, -71.0, 2, 4000),
        demoPlace("cell:1,2", "45.00° S, 140.00° W", null, -45.0, -140.0, 1, 5000),
    )

private val demoFacts =
    OfflineMapDeviceFacts(
        freeBytes = 48_000_000_000L,
        totalRamBytes = 8_000_000_000L,
        lowRam = false,
        rendererCompatible = false,
        wifi = true,
        charging = true,
    )

private val demoState =
    PlacesScreenState(
        packs = listOf(demoPack),
        tasks = emptyList(),
        storageFailure = false,
        failure = false,
        facts = demoFacts,
        locationAccessGranted = true,
        locationIndexing = false,
        locationIndexed = 1240,
        locationFailed = 12,
        photos = demoPlaces.flatMap { it.photos }.sortedByDescending { it.timelineSortMillis },
        places = demoPlaces,
    )

@Composable
private fun PlacesFrame(
    state: PlacesScreenState,
    details: Boolean = false,
) {
    var showDetails by remember { mutableStateOf(details) }
    LightforgeTheme {
        CompositionLocalProvider(
            LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = showDetails),
            LocalMediaTileDetailsChange provides { showDetails = it },
        ) {
        PlacesScreenContent(
            state = state,
            packFile = { File(it.fileName) },
            onBack = {},
            onPhotoClick = {},
            thumbnail = null,
            onImport = {},
            onRegrant = {},
            onRemovePack = {},
            onReview = {},
            onDismissReview = {},
            onConfirmImport = {},
            onRefreshDeviceFacts = {},
            onDownloadWorld = {},
            onPause = {},
            onResume = {},
            onCancel = {},
            onRequestLocationAccess = {},
            onRefreshLocations = {},
        )
        }
    }
}

/** The list over the map with photos of five places; tap its title to raise it. */
@Preview
@Composable
fun PlacesPreview() = PlacesFrame(demoState)

/** The same photos in the detailed view: name and date below each picture. */
@Preview
@Composable
fun PlacesDetailsPreview() = PlacesFrame(demoState, details = true)

/** Photo location access has not been granted: the explanation and the allow button replace the photos. */
@Preview
@Composable
fun PlacesPermissionNeededPreview() =
    PlacesFrame(demoState.copy(locationAccessGranted = false, photos = emptyList(), places = emptyList()))

/** Nothing to show yet: locations are still being read from the photos. */
@Preview
@Composable
fun PlacesEmptyIndexingPreview() =
    PlacesFrame(demoState.copy(locationIndexing = true, locationIndexed = 0, locationFailed = 0, photos = emptyList(), places = emptyList()))

/** The maps kept on the device, with the world map downloading, another one waiting and a storage failure. */
@Preview
@Composable
fun OfflineMapsPreview() =
    LightforgeTheme {
        androidx.compose.material3.Surface {
            OfflineMapsContent(
                state = demoState.copy(
                    storageFailure = true,
                    tasks = listOf(
                        OfflineMapTask(
                            id = "task-world", name = "World map", source = "https://example.invalid/world.pmtiles", world = true,
                            status = OfflineMapTaskStatus.Downloading, copied = 180_000_000L, total = 700_000_000L,
                        ),
                        OfflineMapTask(
                            id = "task-wifi", name = "Spain", source = "local", world = false,
                            status = OfflineMapTaskStatus.WaitingWifi, copied = 0L, total = 300_000_000L,
                        ),
                    ),
                ),
                onBack = {}, onSelect = {}, onImport = {}, onRegrant = {}, onRemovePack = {}, onReview = {}, onDismissReview = {},
                onConfirmImport = {}, onRefreshDeviceFacts = {}, onDownloadWorld = {}, onPause = {}, onResume = {}, onCancel = {},
            )
        }
    }
