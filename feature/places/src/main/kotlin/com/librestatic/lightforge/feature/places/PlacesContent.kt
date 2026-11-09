package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    thumbnail: (suspend (MediaKey) -> Bitmap?)? = null,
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
    var queryBounds by remember { mutableStateOf(PlaceBounds.World) }
    var queryYear by remember { mutableStateOf<Int?>(null) }
    var years by remember { mutableStateOf<List<Int>>(emptyList()) }
    var page by remember { mutableStateOf(PlacesPhotoPage(emptyList(), 0)) }
    var revision by remember { mutableLongStateOf(0L) }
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
    LaunchedEffect(source) { source.revision.collect { revision = it } }
    LaunchedEffect(source, revision, locationAccessGranted) {
        try {
            years = if (locationAccessGranted) source.years() else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure = true
        }
    }
    LaunchedEffect(source, queryBounds, queryYear, revision, locationAccessGranted) {
        try {
            page =
                if (locationAccessGranted) source.query(queryBounds, queryYear, 2000)
                else PlacesPhotoPage(emptyList(), 0)
            failure = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            page = PlacesPhotoPage(emptyList(), 0)
            failure = true
        }
    }
    PlacesScreenContent(
        state =
            PlacesScreenState(
                packs = packs,
                tasks = tasks,
                storageFailure = storageFailure,
                failure = failure,
                years = years,
                page = page,
                facts = facts,
                locationAccessGranted = locationAccessGranted,
                locationIndexing = locationIndexing,
                locationIndexed = locationIndexed,
                locationFailed = locationFailed,
                review = review,
            ),
        packFile = controller::file,
        onBack = onBack,
        onPhotoClick = onPhotoClick,
        thumbnail = thumbnail,
        onQueryChange = { bounds, year ->
            queryBounds = bounds
            queryYear = year
        },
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
