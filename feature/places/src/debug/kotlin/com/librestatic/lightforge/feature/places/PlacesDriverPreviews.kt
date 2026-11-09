package com.librestatic.lightforge.feature.places

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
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

private val demoPhotos =
    listOf(
        PlacePhoto(MediaKey("external", 101), -34.6037, -58.3816, 1_700_000_000_000L, 1),
        PlacePhoto(MediaKey("external", 102), -34.6040, -58.3820, 1_700_000_000_000L - DAY, 1),
        PlacePhoto(MediaKey("external", 103), -34.9011, -57.9544, 1_690_000_000_000L, 1),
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
        years = listOf(2023, 2024, 2025),
        page = PlacesPhotoPage(demoPhotos, demoPhotos.size.toLong()),
        facts = demoFacts,
        locationAccessGranted = true,
        locationIndexing = false,
        locationIndexed = 1240,
        locationFailed = 12,
    )

@Composable
private fun PlacesFrame(state: PlacesScreenState) {
    LightforgeTheme {
        PlacesScreenContent(
            state = state,
            packFile = { File(it.fileName) },
            onBack = {},
            onPhotoClick = {},
            thumbnail = null,
            onQueryChange = { _, _ -> },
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

/** One installed pack, geotagged photos in two place groups, three years to filter by. */
@Preview
@Composable
fun PlacesPreview() = PlacesFrame(demoState)

/** No map installed yet: the import and world-map actions are the only way forward. */
@Preview
@Composable
fun PlacesNoPacksPreview() =
    PlacesFrame(demoState.copy(packs = emptyList(), page = PlacesPhotoPage(emptyList(), 0), years = emptyList()))

/** The world map is downloading while the installed pack stays selectable. */
@Preview
@Composable
fun PlacesDownloadingPreview() =
    PlacesFrame(
        demoState.copy(
            tasks =
                listOf(
                    OfflineMapTask(
                        id = "task-world",
                        name = "World map",
                        source = "https://example.invalid/world.pmtiles",
                        world = true,
                        status = OfflineMapTaskStatus.Downloading,
                        copied = 180_000_000L,
                        total = 700_000_000L,
                    ),
                    OfflineMapTask(
                        id = "task-wifi",
                        name = "Spain",
                        source = "local",
                        world = false,
                        status = OfflineMapTaskStatus.WaitingWifi,
                        copied = 0L,
                        total = 300_000_000L,
                    ),
                )
        )
    )

/** Photo location access has not been granted: the explanation and the allow button replace the photo list. */
@Preview
@Composable
fun PlacesPermissionNeededPreview() =
    PlacesFrame(demoState.copy(locationAccessGranted = false, years = emptyList(), page = PlacesPhotoPage(emptyList(), 0)))

/** Locations are being read from photos, and a storage failure banner is showing. */
@Preview
@Composable
fun PlacesIndexingFailurePreview() =
    PlacesFrame(demoState.copy(locationIndexing = true, locationIndexed = 310, storageFailure = true))
