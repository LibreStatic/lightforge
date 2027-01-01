package com.librestatic.lightforge

import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditMode
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.places.BundledBasemap
import com.librestatic.lightforge.feature.places.LocationPickerMap
import com.librestatic.lightforge.feature.places.LocationPickerScreen
import com.librestatic.lightforge.feature.places.LocationPickerState
import com.librestatic.lightforge.feature.places.OfflinePlacesController
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * The batch location edit surfaces, wired to [controller]: the picker, the confirmation with the privacy line,
 * a small progress dialog with Cancel while files are written, and the result snackbar with Undo. One call
 * from ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun GeoEditHost(controller: GeoEditController, offlinePlaces: OfflinePlacesController, snackbarHostState: SnackbarHostState) {
    val picker by controller.picker.collectAsState()
    val confirm by controller.confirm.collectAsState()
    val progress by controller.progress.collectAsState()
    val outcome by controller.outcome.collectAsState()
    picker?.let { state -> GeoEditPicker(state, controller, offlinePlaces) }
    confirm?.let { state -> GeoEditConfirmDialog(state, controller) }
    progress?.let { current ->
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(stringResource(if (current.undo) PhotosR.string.geo_edit_undo_progress_title else PhotosR.string.geo_edit_progress_title))
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { if (current.total == 0) 0f else current.done.toFloat() / current.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(PhotosR.string.geo_edit_progress, current.done, current.total),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = controller::cancel) { Text(stringResource(PhotosR.string.geo_edit_cancel)) }
            },
        )
    }
    val shown = outcome ?: return
    val message = geoEditOutcomeMessage(shown)
    val undoLabel = stringResource(PhotosR.string.geo_edit_undo)
    LaunchedEffect(shown.id) {
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (shown.undoBatchId != null) undoLabel else null,
            duration = SnackbarDuration.Long,
        )
        controller.consumeOutcome(shown.id)
        if (result == SnackbarResult.ActionPerformed) shown.undoBatchId?.let(controller::undo)
    }
}

@Composable
private fun GeoEditPicker(state: GeoEditPickerState, controller: GeoEditController, offlinePlaces: OfflinePlacesController) {
    val packs by offlinePlaces.packs.collectAsState()
    val dark = isSystemInDarkTheme()
    // Same rule as the Places screen: an installed pack or the world map, and a renderer that can draw it, else search and coordinates only.
    val context = LocalContext.current
    val world by produceState<File?>(null, context) {
        value = try {
            BundledBasemap.file(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("GeoEdit", "The bundled map could not be prepared", failure)
            null
        }
    }
    val map = remember(packs, world, dark) {
        if (!offlinePlaces.deviceFacts().rendererCompatible) null
        else packs.firstOrNull()?.let { LocationPickerMap(it, offlinePlaces.file(it), dark) }
            // The map of the world that comes with the app, as in the Places screen.
            ?: world?.let { LocationPickerMap(BundledBasemap.pack, it, dark) }
    }
    val pickerState = remember(state) {
        LocationPickerState(
            initialLatitude = state.initial?.latitude,
            initialLongitude = state.initial?.longitude,
            itemCount = state.itemCount,
            canRemove = state.canRemove,
        )
    }
    Dialog(
        onDismissRequest = controller::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            LocationPickerScreen(
                state = pickerState,
                map = map,
                libraryPlaces = state.libraryPlaces,
                recentPlaces = state.recents,
                onConfirm = { lat, lon ->
                    // The map camera can wrap past the antimeridian; the file stores -180..180.
                    val wrapped = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
                    runCatching { GeoCoordinate(lat, wrapped) }.getOrNull()?.let { controller.choose(GeoEditMode.Set(it)) }
                },
                onRemove = { controller.choose(GeoEditMode.Remove) },
                onDismiss = controller::dismiss,
            )
        }
    }
}

@Composable
private fun GeoEditConfirmDialog(state: GeoEditConfirmState, controller: GeoEditController) {
    val summary = state.summary
    val setting = state.mode is GeoEditMode.Set
    val changing = summary.exifCount + summary.indexOnlyCount - summary.notChangedCount
    AlertDialog(
        onDismissRequest = controller::dismiss,
        title = {
            Text(stringResource(if (setting) PhotosR.string.geo_edit_confirm_set_title else PhotosR.string.geo_edit_confirm_remove_title))
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(pluralStringResource(PhotosR.plurals.geo_edit_confirm_items, state.itemCount, state.itemCount))
                if (setting && summary.overwrittenCount > 0) {
                    Text(
                        pluralStringResource(PhotosR.plurals.geo_edit_confirm_overwrite, summary.overwrittenCount, summary.overwrittenCount),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (!setting && summary.removedCount > 0) {
                    Text(
                        pluralStringResource(PhotosR.plurals.geo_edit_confirm_removed, summary.removedCount, summary.removedCount),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (!setting && summary.notChangedCount > 0) {
                    Text(
                        pluralStringResource(PhotosR.plurals.geo_edit_confirm_nothing_to_remove, summary.notChangedCount, summary.notChangedCount),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (summary.indexOnlyCount > 0) {
                    Text(
                        pluralStringResource(PhotosR.plurals.geo_edit_confirm_index_only, summary.indexOnlyCount, summary.indexOnlyCount),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (summary.skippedCount > 0) {
                    Text(
                        pluralStringResource(PhotosR.plurals.geo_edit_confirm_unsupported, summary.skippedCount, summary.skippedCount),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(stringResource(PhotosR.string.geo_edit_privacy), modifier = Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = controller::apply, enabled = changing > 0) {
                Text(stringResource(if (setting) PhotosR.string.geo_edit_apply else PhotosR.string.geo_edit_remove))
            }
        },
        dismissButton = {
            TextButton(onClick = controller::backToPicker) { Text(stringResource(PhotosR.string.geo_edit_back)) }
        },
    )
}

@Composable
private fun geoEditOutcomeMessage(outcome: GeoEditResult): String {
    val parts = buildList {
        val changedLabel = if (outcome.kind == GeoEditOutcomeKind.Undone) PhotosR.string.geo_edit_result_restored else PhotosR.string.geo_edit_result_changed
        if (outcome.changed > 0) add(stringResource(changedLabel, outcome.changed))
        if (outcome.removed > 0) add(stringResource(PhotosR.string.geo_edit_result_removed, outcome.removed))
        if (outcome.indexOnly > 0) add(stringResource(PhotosR.string.geo_edit_result_index_only, outcome.indexOnly))
        if (outcome.unsupported > 0) add(stringResource(PhotosR.string.geo_edit_result_unsupported, outcome.unsupported))
        if (outcome.readOnly > 0) add(stringResource(PhotosR.string.geo_edit_result_read_only, outcome.readOnly))
        if (outcome.ioError > 0) add(stringResource(PhotosR.string.geo_edit_result_io_error, outcome.ioError))
        if (outcome.locationAccess > 0) add(stringResource(PhotosR.string.geo_edit_result_location_access, outcome.locationAccess))
        if (outcome.notChanged > 0) add(stringResource(PhotosR.string.geo_edit_result_not_changed, outcome.notChanged))
    }
    return if (parts.isEmpty()) stringResource(PhotosR.string.geo_edit_result_none) else parts.joinToString(". ")
}
