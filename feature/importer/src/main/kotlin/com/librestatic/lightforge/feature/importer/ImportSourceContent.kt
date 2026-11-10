package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar

/** A camera or phone attached over USB that speaks PTP/MTP. [id] is the platform device name. */
@Immutable
data class ImportDeviceUi(val id: String, val label: String)

@Immutable
data class ImportSourceUiState(
    val devices: List<ImportDeviceUi> = emptyList(),
    /** Set after a device was tapped but its permission was refused or it could not be opened. */
    val problem: ImportSourceProblem? = null,
)

enum class ImportSourceProblem { PermissionDenied, OpenFailed }

/**
 * First step of the import flow: the attached cameras, or an explanation when there are none. The only
 * other action, choosing a folder (a USB drive, SD card or any storage), is the top-bar button.
 */
@Composable
fun ImportSourceContent(
    state: ImportSourceUiState,
    onSelectDevice: (ImportDeviceUi) -> Unit,
    onChooseFolder: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GalleryTopAppBar(
                title = stringResource(R.string.importer_source_title),
                onBack = onBack,
                navigationContentDescription = stringResource(R.string.importer_back),
                actions = {
                    IconButton(onClick = onChooseFolder, modifier = Modifier.testTag("importer-choose-folder")) {
                        Icon(GalleryIcons.Folder, contentDescription = stringResource(R.string.importer_choose_folder))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (state.devices.isEmpty()) {
                GalleryEmptyState(
                    title = stringResource(R.string.importer_source_empty_title),
                    body = stringResource(R.string.importer_source_empty_body),
                    icon = GalleryIcons.Camera,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    val problem = state.problem
                    if (problem != null) {
                        Text(
                            text = stringResource(
                                if (problem == ImportSourceProblem.PermissionDenied) R.string.importer_source_permission_denied
                                else R.string.importer_source_open_failed,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm)
                                .testTag("importer-source-problem"),
                        )
                    }
                    Text(
                        text = stringResource(R.string.importer_source_devices_header),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Md)
                            .semantics { heading() },
                    )
                    LazyColumn(Modifier.fillMaxSize().testTag("importer-devices")) {
                        items(state.devices, key = { it.id }) { device ->
                            ListItem(
                                headlineContent = { Text(device.label) },
                                leadingContent = { Icon(GalleryIcons.Camera, contentDescription = null) },
                                modifier = Modifier.clickable { onSelectDevice(device) }.testTag("importer-device-${device.id}"),
                            )
                        }
                    }
                }
            }
        }
    }
}
