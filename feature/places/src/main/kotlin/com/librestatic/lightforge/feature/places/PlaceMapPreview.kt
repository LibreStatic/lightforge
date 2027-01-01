package com.librestatic.lightforge.feature.places

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter

/** What a [PlaceMapRenderer] is asked to draw: one pin on [pack], rendered at the given size. */
class PlaceMapRequest(
    val pack: OfflineMapPackage,
    val file: File,
    val latitude: Double,
    val longitude: Double,
    val widthPx: Int,
    val heightPx: Int,
    val pixelRatio: Float,
    val dark: Boolean,
    val pinColor: Int,
    val pinTextColor: Int,
    /** Language of the city and country labels. */
    val language: String = "en",
)

/** Renders a static map. Returns null on any failure; implementations must not throw. */
fun interface PlaceMapRenderer {
    suspend fun render(request: PlaceMapRequest): ImageBitmap?
}

/** MapLibre [MapSnapshotter] renderer. Cancelling the coroutine cancels the snapshot. */
@Composable
fun rememberMapLibrePlaceRenderer(): PlaceMapRenderer {
    val context = LocalContext.current.applicationContext
    return remember(context) { PlaceMapRenderer { renderWithMapLibre(context, it) } }
}

internal suspend fun renderWithMapLibre(context: Context, request: PlaceMapRequest): ImageBitmap? =
    withContext(Dispatchers.Main.immediate) {
        runCatching {
                OfflineMapNetworkGuard.install()
                MapLibre.getInstance(context)
                val features =
                    JSONObject()
                        .put("type", "FeatureCollection")
                        .put(
                            "features",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("type", "Feature")
                                        .put(
                                            "geometry",
                                            JSONObject()
                                                .put("type", "Point")
                                                .put(
                                                    "coordinates",
                                                    JSONArray(
                                                        listOf(request.longitude, request.latitude)
                                                    ),
                                                ),
                                        )
                                        .put("properties", JSONObject())
                                ),
                        )
                        .toString()
                val style =
                    OfflineMapStyle.json(
                        request.pack,
                        request.file,
                        request.dark,
                        request.pinColor,
                        request.pinTextColor,
                        photos = features,
                        countLabel = false,
                        language = request.language,
                    )
                val options =
                    MapSnapshotter.Options(request.widthPx, request.heightPx)
                        .withPixelRatio(request.pixelRatio)
                        .withStyleJson(style)
                        .withLogo(false)
                        .withAttribution(false)
                        .withCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(request.latitude, request.longitude))
                                .zoom((request.pack.maxZoom + 1).coerceIn(3, 12).toDouble())
                                .build()
                        )
                val snapshotter = MapSnapshotter(context, options)
                try {
                    suspendCancellableCoroutine<Bitmap?> { cont ->
                        snapshotter.start(
                            { if (cont.isActive) cont.resume(it.bitmap) },
                            { if (cont.isActive) cont.resume(null) },
                        )
                        cont.invokeOnCancellation { snapshotter.cancel() }
                    }
                } finally {
                    snapshotter.cancel()
                }
            }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
            ?.asImageBitmap()
    }

/**
 * Static map of where something was taken: a bitmap with one pin, drawn from the best installed
 * map that covers the point or else the bundled world basemap. No live MapView, so it is safe in a
 * scrolling sheet. Collapses to nothing if rendering fails.
 */
@Composable
fun PlaceMapPreview(
    latitude: Double,
    longitude: Double,
    packs: List<OfflineMapPackage>,
    fileOf: (OfflineMapPackage) -> File,
    modifier: Modifier = Modifier,
    render: PlaceMapRenderer = rememberMapLibrePlaceRenderer(),
    height: Dp = 132.dp,
) {
    val context = LocalContext.current.applicationContext
    val density = androidx.compose.ui.platform.LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val pinColor = colors.primary.toArgb()
    val pinTextColor = colors.onPrimary.toArgb()
    val language = rememberPlaceNames().locale.language
    var failed by remember(latitude, longitude, packs) { mutableStateOf(false) }
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(if (failed) 0.dp else height)
    ) {
        val widthPx = with(density) { maxWidth.roundToPx() }
        val heightPx = with(density) { height.roundToPx() }
        var image by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(
            latitude,
            longitude,
            packs,
            widthPx,
            heightPx,
            dark,
            pinColor,
            pinTextColor,
            language,
            render,
        ) {
            if (widthPx <= 0 || heightPx <= 0) return@LaunchedEffect
            val result =
                runCatching {
                        val chosen = bestOfflineMapFor(packs, latitude, longitude)
                        val pack = chosen ?: BundledBasemap.pack
                        val file = if (chosen != null) fileOf(chosen) else BundledBasemap.file(context)
                        render.render(
                            PlaceMapRequest(
                                pack,
                                file,
                                latitude,
                                longitude,
                                widthPx,
                                heightPx,
                                density.density,
                                dark,
                                pinColor,
                                pinTextColor,
                                language,
                            )
                        )
                    }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            image = result
            failed = result == null
        }
        Surface(
            color = colors.surfaceContainerHighest,
            contentColor = colors.onSurface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(height).testTag("place-map-preview"),
        ) {
            Box {
                image?.let {
                    Image(
                        bitmap = it,
                        contentDescription = stringResource(R.string.places_map_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().clip(MaterialTheme.shapes.medium),
                    )
                    Surface(
                        color = colors.surface.copy(alpha = 0.8f),
                        contentColor = colors.onSurface,
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.places_map_preview_attribution),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
