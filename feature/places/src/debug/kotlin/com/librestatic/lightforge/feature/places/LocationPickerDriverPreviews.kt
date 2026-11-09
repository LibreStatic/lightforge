package com.librestatic.lightforge.feature.places

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import java.io.File

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real LocationPickerScreen. MapLibre's native renderer does not exist under Robolectric, so the
// map slot is a plain placeholder surface that reports ready; the pin, search, chips and readout
// are the production composables.

private val demoPack =
    OfflineMapPackage(
        id = "pack-demo",
        name = "San Francisco Bay",
        fileName = "00000000-0000-0000-0000-000000000000.pmtiles",
        format = OfflineMapFormat.PMTilesVector,
        bytes = 120_000_000L,
        sha256 = "3f2a9c5e1b7d4f80a6c2e91d5b3a7f604c8e2d1b9a5f3e7c0d4b8a6f2e1c9d57",
        bounds = PlaceBounds(-123.0, 37.0, -121.5, 38.2),
        minZoom = 0,
        maxZoom = 14,
        schema = "protomaps-v4",
        attribution = "&copy; OpenStreetMap contributors",
        installedAt = 1_700_000_000_000L,
        source = "local",
    )

private val demoMap = LocationPickerMap(demoPack, File(demoPack.fileName), dark = false)

private val library =
    listOf(
        LibraryPlace("San Francisco", 37.7749, -122.4194, 312),
        LibraryPlace("Buenos Aires", -34.6037, -58.3816, 1204),
        LibraryPlace("Mar del Plata", -38.0023, -57.5575, 87),
    )

private val recent =
    listOf(RecentPlace("Lisbon", 38.7223, -9.1393), RecentPlace("Tokyo", 35.6762, 139.6503))

private val placeholderMap: LocationPickerMapContent =
    { _, _, _, onReady, _, modifier ->
        LaunchedEffect(Unit) { onReady() }
        Box(
            modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text("Map placeholder (driver preview)", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable
private fun PickerFrame(
    state: LocationPickerState,
    map: LocationPickerMap?,
    withChips: Boolean = true,
    dark: Boolean = false,
) {
    LightforgeTheme {
        LocationPickerScreen(
            state = state,
            map = map?.copy(dark = dark),
            libraryPlaces = if (withChips) library else emptyList(),
            recentPlaces = if (withChips) recent else emptyList(),
            onConfirm = { _, _ -> },
            onRemove = {},
            onDismiss = {},
            mapContent = placeholderMap,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Map with the centered pin over an existing location, several items selected. */
@Preview
@Composable
fun LocationPickerMapPreview() =
    PickerFrame(remember { LocationPickerState(37.7749, -122.4194, itemCount = 12) }, demoMap)

/** Search open: city results dropdown over the map. */
@Preview
@Composable
fun LocationPickerSearchPreview() =
    PickerFrame(
        remember { LocationPickerState(37.7749, -122.4194, itemCount = 12, initialQuery = "san") },
        demoMap,
    )

/** No offline map installed: search and chips only, nothing chosen yet. */
@Preview
@Composable
fun LocationPickerNoMapPreview() =
    PickerFrame(remember { LocationPickerState(itemCount = 3) }, map = null)

/** The selection already has a location, so Remove location is offered in the overflow menu. */
@Preview
@Composable
fun LocationPickerRemovePreview() =
    PickerFrame(
        remember { LocationPickerState(37.7749, -122.4194, itemCount = 1, canRemove = true) },
        demoMap,
        dark = true,
    )
