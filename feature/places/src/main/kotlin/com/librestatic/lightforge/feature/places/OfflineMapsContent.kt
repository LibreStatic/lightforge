package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import com.librestatic.lightforge.core.designsystem.HideNavigationPanel
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.designsystem.GalleryIconRefresh
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySectionHeader
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsOverflow

/** The maps kept on the device: import one, download the detailed world, follow the downloads and choose which to show. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineMapsContent(
    state: PlacesScreenState,
    onBack: () -> Unit,
    onSelect: (packId: String) -> Unit,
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
    modifier: Modifier = Modifier,
) {
    // A management screen with its own buttons: it goes without the floating navigation.
    HideNavigationPanel()
    val context = LocalContext.current
    val packs = state.packs
    val tasks = state.tasks
    val facts = state.facts
    val review = state.review
    var remove by remember { mutableStateOf<OfflineMapPackage?>(null) }
    var worldDialog by rememberSaveable { mutableStateOf(false) }
    var worldConfirmed by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    Column(modifier.fillMaxSize().testTag("places-maps")) {
        GalleryTopAppBar(
            title = stringResource(R.string.places_section_maps),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.places_back),
            // The shell scaffold already placed this route below the status bar.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("places-list"),
            contentPadding = readableListPadding(maxWidth),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            item(key = "maps-body") { SupportingText(stringResource(R.string.places_section_maps_body)) }
            if (state.failure || state.storageFailure)
                item(key = "error") { PlacesErrorBanner() }
            item(key = "import-world") {
                val reviewWorld = {
                    onRefreshDeviceFacts()
                    worldConfirmed = false
                    worldDialog = true
                }
                if (maxWidth >= 600.dp)
                    Row(
                        Modifier.height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
                    ) {
                        ImportMapCard({ onImport(null) }, Modifier.weight(1f).fillMaxHeight())
                        WorldMapCard(facts, reviewWorld, Modifier.weight(1f).fillMaxHeight())
                    }
                else
                    Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                        ImportMapCard({ onImport(null) })
                        WorldMapCard(facts, reviewWorld)
                    }
            }
            items(packs, key = { "pack-${it.id}" }) { pack ->
                PlacesCard(Modifier.testTag("places-pack-${pack.id}")) {
                    Text(pack.name, style = MaterialTheme.typography.titleMedium)
                    SupportingText(
                        stringResource(
                            R.string.places_details,
                            placesFormatLabel(pack.format.name),
                            Formatter.formatShortFileSize(context, pack.bytes),
                            pack.minZoom,
                            pack.maxZoom,
                        )
                    )
                    SupportingText(
                        pack.sha256,
                        small = true,
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 1,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                        TextButton(
                            onClick = { onSelect(pack.id) },
                            modifier = Modifier.testTag("places-select-${pack.id}"),
                        ) {
                            Text(stringResource(R.string.places_select))
                        }
                        TextButton(
                            onClick = { onImport(pack.id) },
                            modifier = Modifier.testTag("places-replace-${pack.id}"),
                        ) {
                            Text(stringResource(R.string.places_replace))
                        }
                        TextButton(
                            onClick = { remove = pack },
                            modifier = Modifier.testTag("places-remove-${pack.id}"),
                        ) {
                            Text(stringResource(R.string.places_remove))
                        }
                    }
                }
            }
            if (tasks.isNotEmpty()) {
                item(key = "tasks-header") {
                    GallerySectionHeader(
                        title = stringResource(R.string.places_tasks),
                        modifier = Modifier.padding(top = GallerySpacing.Md),
                    )
                }
                items(tasks.reversed(), key = { "task-${it.id}" }) { job ->
                    PlacesCard {
                        Text(job.name, style = MaterialTheme.typography.titleMedium)
                        SupportingText(
                            stringResource(
                                if (job.status == OfflineMapTaskStatus.Failed && job.failure == "SOURCE_GONE")
                                    R.string.places_status_source_gone
                                else statusResource(job.status)
                            ),
                            modifier = Modifier.testTag("places-task-${job.id}"),
                        )
                        SupportingText(
                            "${Formatter.formatShortFileSize(context, job.copied)} / " +
                                Formatter.formatShortFileSize(context, job.total),
                            small = true,
                        )
                        if (job.total > 0)
                            GalleryProgressIndicator(
                                progress = {
                                    (job.copied.toDouble() / job.total).toFloat().coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (job.status == OfflineMapTaskStatus.ReadyForReview)
                                TextButton(
                                    onClick = { onReview(job) },
                                    modifier = Modifier.testTag("places-review-${job.id}"),
                                ) {
                                    Text(stringResource(R.string.places_review))
                                }
                            if (
                                job.status in
                                    setOf(
                                        OfflineMapTaskStatus.Queued,
                                        OfflineMapTaskStatus.Copying,
                                        OfflineMapTaskStatus.Downloading,
                                        OfflineMapTaskStatus.Verifying,
                                    )
                            )
                                TextButton(onClick = { onPause(job.id) }) {
                                    Text(stringResource(R.string.places_pause))
                                }
                            if (
                                job.status !in
                                    setOf(
                                        OfflineMapTaskStatus.Installed,
                                        OfflineMapTaskStatus.Cancelled,
                                        OfflineMapTaskStatus.ReadyForReview,
                                        OfflineMapTaskStatus.Copying,
                                        OfflineMapTaskStatus.Downloading,
                                        OfflineMapTaskStatus.Verifying,
                                        OfflineMapTaskStatus.Queued,
                                        OfflineMapTaskStatus.WaitingPermission,
                                    )
                            )
                                TextButton(onClick = { onResume(job.id) }) {
                                    Text(stringResource(R.string.places_resume))
                                }
                            if (job.status == OfflineMapTaskStatus.WaitingPermission)
                                TextButton(
                                    onClick = { onRegrant(job.id) }
                                ) {
                                    Text(stringResource(R.string.places_regrant))
                                }
                            if (
                                job.status !in
                                    setOf(
                                        OfflineMapTaskStatus.Installed,
                                        OfflineMapTaskStatus.Cancelled,
                                    )
                            )
                                TextButton(
                                    onClick = { onCancel(job.id) },
                                    modifier = Modifier.testTag("places-cancel-${job.id}"),
                                ) {
                                    Text(stringResource(R.string.places_cancel))
                                }
                        }
                    }
            }
            }
        }
        }
    }
    if (remove != null)
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(stringResource(R.string.places_remove)) },
            text = { Text(stringResource(R.string.places_remove_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = requireNotNull(remove).id
                        remove = null
                        onRemovePack(id)
                    }
                ) {
                    Text(stringResource(R.string.places_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { remove = null }) {
                    Text(stringResource(R.string.places_back))
                }
            },
        )
    if (review != null) {
        val (job, info) = review
        AlertDialog(
            onDismissRequest = onDismissReview,
            title = { Text(stringResource(R.string.places_review)) },
            text = {
                Column {
                    Text(job.name)
                    Text(
                        stringResource(
                            R.string.places_details,
                            placesFormatLabel(info.format.name),
                            android.text.format.Formatter.formatShortFileSize(LocalContext.current, job.total),
                            info.minZoom,
                            info.maxZoom,
                        )
                    )
                    Text(
                        stringResource(
                            R.string.places_bounds,
                            info.bounds.west,
                            info.bounds.south,
                            info.bounds.east,
                            info.bounds.north,
                        )
                    )
                    Text(
                        remember(info.attribution) {
                            android.text.Html.fromHtml(
                                    info.attribution,
                                    android.text.Html.FROM_HTML_MODE_LEGACY,
                                )
                                .toString()
                                .trim()
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onConfirmImport(job.id)
                    },
                    modifier = Modifier.testTag("places-install"),
                ) {
                    Text(stringResource(R.string.places_install))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissReview) {
                    Text(stringResource(R.string.places_back))
                }
            },
        )
    }
    if (worldDialog)
        AlertDialog(
            onDismissRequest = { worldDialog = false },
            title = { Text(stringResource(R.string.places_world)) },
            text = {
                Column {
                    Text(stringResource(R.string.places_world_body))
                    Row(
                        Modifier.toggleable(
                            value = worldConfirmed,
                            role = Role.Checkbox,
                            onValueChange = { worldConfirmed = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = worldConfirmed,
                            onCheckedChange = null,
                            modifier = Modifier.testTag("places-world-consent"),
                        )
                        Text(stringResource(R.string.places_world_confirm))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = worldConfirmed,
                    onClick = {
                        worldDialog = false
                        onDownloadWorld()
                    },
                    modifier = Modifier.testTag("places-world-download"),
                ) {
                    Text(stringResource(R.string.places_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { worldDialog = false }) {
                    Text(stringResource(R.string.places_back))
                }
            },
        )
}

internal fun statusResource(status: OfflineMapTaskStatus): Int =
    when (status) {
        OfflineMapTaskStatus.Queued -> R.string.places_status_queued
        OfflineMapTaskStatus.Copying -> R.string.places_status_copying
        OfflineMapTaskStatus.Downloading -> R.string.places_status_downloading
        OfflineMapTaskStatus.Verifying -> R.string.places_status_verifying
        OfflineMapTaskStatus.ReadyForReview -> R.string.places_status_readyforreview
        OfflineMapTaskStatus.Installed -> R.string.places_status_installed
        OfflineMapTaskStatus.Paused -> R.string.places_status_paused
        OfflineMapTaskStatus.WaitingWifi -> R.string.places_status_waitingwifi
        OfflineMapTaskStatus.WaitingCharging -> R.string.places_status_waitingcharging
        OfflineMapTaskStatus.WaitingStorage -> R.string.places_status_waitingstorage
        OfflineMapTaskStatus.WaitingHardware -> R.string.places_status_waitinghardware
        OfflineMapTaskStatus.WaitingPermission -> R.string.places_status_waitingpermission
        OfflineMapTaskStatus.Failed -> R.string.places_status_failed
        OfflineMapTaskStatus.Cancelled -> R.string.places_status_cancelled
    }

/** Display name of a map archive format; the enum name is an internal identifier. */
private fun placesFormatLabel(enumName: String) = if (enumName.startsWith("PM")) "PMTiles" else "MBTiles"

