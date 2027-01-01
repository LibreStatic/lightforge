package com.librestatic.lightforge.feature.places

import android.graphics.PointF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource

/** Close enough to tell one house from the next; the bundled world map has no more detail but photos still spread out. */
internal const val PhotoMapMaxZoom = 18.0
private const val FlyMillis = 700
private const val FollowMillis = 350

/** The map behind the photo list: moves it and tells where its points are on the screen. */
@Stable
internal class PhotoHeatMapState(initial: OfflineMapCamera) {
    /** Last camera at rest; also where a new map starts. */
    var camera by mutableStateOf(initial)
        internal set
    var ready by mutableStateOf(false)
        internal set
    internal var map by mutableStateOf<MapLibreMap?>(null)

    /** Changes with every frame of a camera movement, so that whatever is drawn over the map follows it. */
    internal var frame by mutableIntStateOf(0)

    /** The current movement only keeps the photo being looked at in view, so the photo list must stay as it is. */
    internal var following = false

    /** Goes to [target]; before the map exists it only becomes the place where it starts. */
    fun fly(target: OfflineMapCamera, animated: Boolean = true) {
        following = false
        move(target, if (animated) FlyMillis else 0)
        if (map == null) camera = target
    }

    fun follow(target: OfflineMapCamera) {
        following = true
        move(target, FollowMillis)
    }

    private fun move(target: OfflineMapCamera, millis: Int) {
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(target.latitude, target.longitude), target.zoom)
        map?.run { if (millis == 0) moveCamera(update) else animateCamera(update, millis) }
    }

    /** Where a point is on the map view, in px. Reading it in a draw or layout block keeps it up to date. */
    fun positionOf(latitude: Double, longitude: Double): Offset? {
        frame
        val point = map?.projection?.toScreenLocation(LatLng(latitude, longitude)) ?: return null
        return Offset(point.x, point.y)
    }

    /** The land between [top] and [bottom] px of a map view [width] px wide. */
    fun boundsOf(width: Float, top: Float, bottom: Float): PlaceBounds? {
        val projection = map?.projection ?: return null
        if (width <= 0f || bottom <= top) return null
        val north = projection.fromScreenLocation(PointF(width / 2, top)).latitude
        val south = projection.fromScreenLocation(PointF(width / 2, bottom)).latitude
        val west = projection.fromScreenLocation(PointF(0f, top)).longitude
        val east = projection.fromScreenLocation(PointF(width, top)).longitude
        val limit = PlaceBounds.World.north
        fun wrapped(longitude: Double) = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        val everyLongitude = east - west >= 360.0 || east <= west && camera.zoom < 2
        return PlaceBounds(
            if (everyLongitude) -180.0 else wrapped(west),
            minOf(south, north).coerceIn(-limit, limit),
            if (everyLongitude) 180.0 else wrapped(east),
            maxOf(south, north).coerceIn(-limit, limit),
        )
    }
}

/**
 * The map with every photo as heat: a faint spot where there is one, brighter the more there are. [world] is the
 * bundled map of the world; [pack] and [file] are a more detailed one drawn over it, if there is any.
 * [onRest] is called when any movement ends; [PhotoHeatMapState.following] tells which kind it was.
 */
@Composable
internal fun PhotoHeatMap(
    state: PhotoHeatMapState,
    world: File,
    pack: OfflineMapPackage?,
    file: File?,
    photos: List<PlacePhoto>,
    dark: Boolean,
    onRest: () -> Unit,
    onTap: (latitude: Double, longitude: Double) -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val restCallback by rememberUpdatedState(onRest)
    val tapCallback by rememberUpdatedState(onTap)
    val failureCallback by rememberUpdatedState(onFailure)
    val language = rememberPlaceNames().locale.language
    val mapView =
        remember(world, pack?.id, dark, language) {
            OfflineMapNetworkGuard.install()
            MapLibre.getInstance(context)
            MapView(context).apply { onCreate(null) }
        }
    DisposableEffect(mapView, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        mapView.addOnDidFailLoadingMapListener { failureCallback() }
        var disposed = false
        mapView.getMapAsync { m ->
            if (disposed) return@getMapAsync
            m.uiSettings.isAttributionEnabled = false // The screen shows it over the map all the time.
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isCompassEnabled = false
            m.setMinZoomPreference(0.0)
            m.setMaxZoomPreference(PhotoMapMaxZoom)
            m.cameraPosition =
                CameraPosition.Builder()
                    .target(LatLng(state.camera.latitude, state.camera.longitude))
                    .zoom(state.camera.zoom)
                    .build()
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) state.following = false
            }
            m.addOnCameraMoveListener { state.frame++ }
            m.addOnCameraIdleListener {
                val c = m.cameraPosition
                c.target?.let { state.camera = OfflineMapCamera(it.latitude, it.longitude, c.zoom) }
                state.frame++
                restCallback()
            }
            m.addOnMapClickListener { tapCallback(it.latitude, it.longitude); true }
            runCatching {
                    m.setStyle(
                        Style.Builder().fromJson(OfflineMapStyle.heat(world, pack, file, dark, language))
                    ) {
                        state.map = m
                        state.frame++
                        state.ready = true
                        restCallback()
                    }
                }
                .onFailure { failureCallback() }
        }
        onDispose {
            disposed = true
            owner.lifecycle.removeObserver(observer)
            state.map = null
            state.ready = false
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
    LaunchedEffect(state.map, photos) {
        val map = state.map ?: return@LaunchedEffect
        val points = withContext(Dispatchers.Default) { heatPoints(photos) }
        map.getStyle { it.getSourceAs<GeoJsonSource>("photos")?.setGeoJson(points) }
    }
    androidx.compose.runtime.key(mapView) { AndroidView(factory = { mapView }, modifier = modifier) }
}

/** GeoJSON with one point per photo. Written by hand: thousands of JSON objects would take far longer. */
internal fun heatPoints(photos: List<PlacePhoto>): String = buildString(photos.size * 48 + 64) {
    append("""{"type":"FeatureCollection","features":[{"type":"Feature","properties":{},"geometry":{"type":"MultiPoint","coordinates":[""")
    photos.forEachIndexed { index, photo ->
        if (index > 0) append(',')
        append('[').append(photo.longitude).append(',').append(photo.latitude).append(']')
    }
    append("]}}]}")
}
