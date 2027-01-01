package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.model.MediaKey
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RefreshPauseMillis = 1_500L

/**
 * Stateful Places screen: gathers the controller and source state and wires the callbacks of the
 * stateless [PlacesScreenContent], which is also what the Compose Driver previews render.
 */
@Composable
fun PlacesContent(
    controller: OfflinePlacesController,
    source: PlacesSource,
    onBack: () -> Unit,
    onPhotoClick: (MediaKey) -> Unit,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)? = null,
    modifier: Modifier = Modifier,
    locationAccessGranted: Boolean = true,
    onRequestLocationAccess: () -> Unit = {},
    locationIndexing: Boolean = false,
    locationIndexed: Int = 0,
    locationFailed: Int = 0,
    onRefreshLocations: () -> Unit = {},
    focus: OfflineMapCamera? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val packs by controller.packs.collectAsState()
    val tasks by controller.tasks.collectAsState()
    val storageFailure by controller.storageFailure.collectAsState()
    var photos by remember { mutableStateOf<List<PlacePhoto>>(emptyList()) }
    var places by remember { mutableStateOf<List<NamedPlace>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val world by produceState<File?>(null, context) {
        value = try {
            BundledBasemap.file(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Places", "The bundled map could not be prepared", e)
            null
        }
    }
    val gazetteer = remember { OfflineGazetteer(BundledGazetteer.load()) }
    val placeNames = rememberPlaceNames()
    var failure by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<Pair<OfflineMapTask, OfflineMapInspection>?>(null) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    var regranting by rememberSaveable { mutableStateOf<String?>(null) }
    var facts by remember { mutableStateOf(controller.deviceFacts()) }
    fun action(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                failure = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = true
            }
        }
    }
    val defaultMapName = stringResource(R.string.places_local_map_name)
    val nearTemplate = context.getText(R.string.places_place_near).toString()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null)
                action {
                    val name =
                        context.contentResolver
                            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                            ?.take(120) ?: defaultMapName
                    if (regranting != null) controller.regrant(requireNotNull(regranting), uri)
                    else controller.importPackage(uri, name, replacing)
                    replacing = null
                    regranting = null
                }
        }
    // While locations are being read the library changes all the time: load what there is and then rest a little.
    LaunchedEffect(source, locationAccessGranted, placeNames) {
        source.revision.onStart { emit(0L) }.conflate().collect {
            try {
                val read = if (locationAccessGranted) source.all() else emptyList()
                if (read != photos) {
                    places = withContext(Dispatchers.Default) { namePlaces(read, gazetteer::reverseGeocode, nearTemplate, placeNames) }
                    photos = read
                }
                loading = false
                failure = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Places", "Photos with a location could not be read", e)
                loading = false
                failure = true
            }
            delay(RefreshPauseMillis)
        }
    }
    PlacesScreenContent(
        state =
            PlacesScreenState(
                packs = packs,
                tasks = tasks,
                storageFailure = storageFailure,
                failure = failure,
                facts = facts,
                locationAccessGranted = locationAccessGranted,
                locationIndexing = locationIndexing,
                locationIndexed = locationIndexed,
                locationFailed = locationFailed,
                review = review,
                photos = photos,
                photosLoading = loading,
                places = places,
                world = world,
            ),
        packFile = controller::file,
        onBack = onBack,
        onPhotoClick = onPhotoClick,
        thumbnail = thumbnail,
        onImport = { replaceId ->
            if (replaceId == null) regranting = null
            replacing = replaceId
            picker.launch(arrayOf("*/*"))
        },
        onRegrant = { taskId ->
            regranting = taskId
            picker.launch(arrayOf("*/*"))
        },
        onRemovePack = { id -> action { controller.removePackage(id) } },
        onReview = { job -> action { review = job to controller.review(job.id) } },
        onDismissReview = { review = null },
        onConfirmImport = { id ->
            controller.confirmImport(id)
            review = null
        },
        onRefreshDeviceFacts = { facts = controller.deviceFacts() },
        onDownloadWorld = { action { controller.downloadWorld(true) } },
        onPause = controller::pause,
        onResume = controller::resume,
        onCancel = controller::cancel,
        onRequestLocationAccess = onRequestLocationAccess,
        onRefreshLocations = onRefreshLocations,
        modifier = modifier,
        focus = focus,
    )
}
