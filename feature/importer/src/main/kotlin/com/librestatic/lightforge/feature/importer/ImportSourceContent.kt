package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing

enum class ImportDeviceKind { Camera, UsbDrive, MemoryCard }

/**
 * Something connected to the phone: a camera or phone over USB, or a drive or card the system can read.
 * [allowed] says that its photos can be read without asking for anything else.
 */
@Immutable
data class ImportDeviceUi(
    val id: String,
    val label: String,
    val kind: ImportDeviceKind = ImportDeviceKind.Camera,
    val allowed: Boolean = false,
)

@Immutable
data class ImportSourceUiState(
    val devices: List<ImportDeviceUi> = emptyList(),
    /** Set after a camera was chosen but its permission was refused or it could not be opened. */
    val problem: ImportSourceProblem? = null,
    /** The camera [problem] is about. */
    val problemLabel: String = "",
)

enum class ImportSourceProblem { PermissionDenied, OpenFailed }

/**
 * First step of the import: what is connected, how to connect something when there is nothing, or what to check
 * when a camera did not let the app in.
 */
@Composable
fun ImportSourceContent(
    state: ImportSourceUiState,
    onSelectDevice: (ImportDeviceUi) -> Unit,
    onChooseFolder: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.importer_source_title)
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val device = state.devices.firstOrNull { it.id == chosen } ?: state.devices.firstOrNull()
    val problem = state.problem
    when {
        problem != null -> ImportPage(
            title, onBack, "importer-source-problem", modifier,
            action = ImportPageAction(
                stringResource(R.string.importer_try_again), GalleryIcons.Refresh, tag = "importer-try-again", onClick = onRetry,
            ),
        ) { problemContent(problem, state.problemLabel) }
        device != null -> ImportPage(
            title, onBack, "importer-devices", modifier,
            action = ImportPageAction(
                stringResource(
                    if (device.kind == ImportDeviceKind.Camera || device.allowed) R.string.importer_see_photos
                    else R.string.importer_pick_folder_on,
                    device.label,
                ),
                if (device.kind == ImportDeviceKind.Camera || device.allowed) GalleryIcons.PhotoLibrary else GalleryIcons.Folder,
                tag = "importer-see-photos",
            ) { onSelectDevice(device) },
        ) { devicesContent(state.devices, device.id, { chosen = it.id }, onChooseFolder) }
        else -> ImportPage(
            title, onBack, "importer-start", modifier,
            action = ImportPageAction(
                stringResource(R.string.importer_choose_folder_device), GalleryIcons.Folder,
                tag = "importer-choose-folder", onClick = onChooseFolder,
            ),
        ) { startContent() }
    }
}

private fun LazyListScope.startContent() {
    item {
        ImportHero(
            stringResource(R.string.importer_hero_title),
            icons = listOf(GalleryIcons.Camera, GalleryIcons.Usb, GalleryIcons.SdCard),
        ) { ImportHeroText(stringResource(R.string.importer_hero_body)) }
    }
    item { ImportHeading(stringResource(R.string.importer_how_title)) }
    item {
        ImportInfoCard(
            stringResource(R.string.importer_how_camera_title), stringResource(R.string.importer_how_camera_body), GalleryIcons.Camera,
        )
    }
    item {
        ImportInfoCard(stringResource(R.string.importer_how_usb_title), stringResource(R.string.importer_how_usb_body), GalleryIcons.Usb)
    }
    item {
        ImportInfoCard(
            stringResource(R.string.importer_how_card_title), stringResource(R.string.importer_how_card_body), GalleryIcons.SdCard,
        )
    }
    item { PlainLine(stringResource(R.string.importer_none_connected), GalleryIcons.Info) }
}

private fun LazyListScope.devicesContent(
    devices: List<ImportDeviceUi>,
    chosen: String,
    onChoose: (ImportDeviceUi) -> Unit,
    onChooseFolder: () -> Unit,
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
            Text(
                stringResource(R.string.importer_choose_device_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(R.string.importer_choose_device_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    item { ImportHeading(stringResource(R.string.importer_connected_count, devices.size)) }
    items(devices, key = { it.id }) { device -> DeviceCard(device, device.id == chosen) { onChoose(device) } }
    if (devices.none { it.kind == ImportDeviceKind.MemoryCard }) {
        item {
            ImportNote(
                stringResource(R.string.importer_card_tip_title), stringResource(R.string.importer_card_tip_body), GalleryIcons.SdCard,
            )
        }
    }
    item {
        OutlinedButton(onChooseFolder, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("importer-choose-folder")) {
            Icon(GalleryIcons.Folder, null, Modifier.padding(end = GallerySpacing.Sm).size(20.dp))
            Text(stringResource(R.string.importer_other_folder))
        }
    }
}

private val ImportDeviceKind.icon: ImageVector
    get() = when (this) {
        ImportDeviceKind.Camera -> GalleryIcons.Camera
        ImportDeviceKind.UsbDrive -> GalleryIcons.Usb
        ImportDeviceKind.MemoryCard -> GalleryIcons.SdCard
    }

@Composable
private fun DeviceCard(device: ImportDeviceUi, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth()
            .testTag("importer-device-${device.id}")
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = GalleryShapes.Card,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Row(
            Modifier.padding(GallerySpacing.Lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg),
        ) {
            ImportIcon(device.kind.icon)
            Column(Modifier.weight(1f)) {
                Text(device.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        when {
                            device.allowed -> R.string.importer_access_yes
                            device.kind == ImportDeviceKind.Camera -> R.string.importer_access_ask
                            else -> R.string.importer_drive_pick
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            RadioButton(selected, onClick = null)
        }
    }
}

private fun LazyListScope.problemContent(problem: ImportSourceProblem, label: String) {
    item {
        ImportHero(
            stringResource(
                if (problem == ImportSourceProblem.PermissionDenied) R.string.importer_access_title
                else R.string.importer_open_failed_title,
            ),
            ImportTone.Attention,
            listOf(if (problem == ImportSourceProblem.PermissionDenied) GalleryIcons.Lock else GalleryIcons.UsbOff),
        ) { ImportHeroText(stringResource(R.string.importer_access_body, label)) }
    }
    item { ImportHeading(stringResource(R.string.importer_check_title)) }
    val steps = listOf(R.string.importer_check_on, R.string.importer_check_allow, R.string.importer_check_cable)
    steps.forEachIndexed { index, step ->
        item {
            Surface(
                Modifier.fillMaxWidth(),
                GalleryShapes.Card,
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    Modifier.padding(GallerySpacing.Lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg),
                ) {
                    Text("${index + 1}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(step), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    item { PlainLine(stringResource(R.string.importer_nothing_copied), GalleryIcons.Info) }
}

@Composable
private fun PlainLine(text: String, icon: ImageVector) {
    Row(
        Modifier.padding(vertical = GallerySpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
