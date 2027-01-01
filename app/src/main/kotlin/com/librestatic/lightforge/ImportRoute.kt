package com.librestatic.lightforge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.feature.importer.ImportDeviceKind
import com.librestatic.lightforge.feature.importer.ImportResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.librestatic.lightforge.feature.importer.ImportPickerContent
import com.librestatic.lightforge.feature.importer.ImportProgressContent
import com.librestatic.lightforge.feature.importer.ImportProgressUiState
import com.librestatic.lightforge.feature.importer.ImportSourceContent

/**
 * Import from a camera or a folder: choose the source, pick, then follow [GalleryImportWorker]. Kept out of
 * ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun ImportRoute(onBack: () -> Unit, onOpenFolder: (AlbumSummary) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { ImportFlowController(context, scope) }
    val run by ImportRunStore.state.collectAsState()

    // Attached and detached cameras change the list while the first screen is open.
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = controller.refreshDevices()
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(context, receiver, ImportDrives.filter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        controller.refreshDevices()
        onDispose {
            context.unregisterReceiver(receiver)
            controller.dispose()
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Reading is what import needs; write access is only used by "delete after import".
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }.onFailure {
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            controller.chooseFolder(uri)
        }
    }

    when (controller.stage) {
        ImportStage.Source -> {
            val back = { if (controller.sourceState.problem != null) controller.clearProblem() else onBack() }
            BackHandler(onBack = back)
            ImportSourceContent(
                state = controller.sourceState,
                onSelectDevice = { device ->
                    if (device.kind == ImportDeviceKind.Camera) controller.selectDevice(device)
                    else ImportDrives.allowedFolder(context, device.id)?.let(controller::chooseFolder)
                        ?: folderLauncher.launch(ImportDrives.start(context, device.id))
                },
                onChooseFolder = { folderLauncher.launch(null) },
                onRetry = controller::retryDevice,
                onBack = back,
            )
        }
        ImportStage.Picker -> {
            BackHandler(onBack = controller::backToSource)
            val loader = controller.thumbnails
            ImportPickerContent(
                state = controller.picker,
                actions = controller.pickerActions.copy(onChooseFolder = { folderLauncher.launch(null) }),
                thumbnail = { item, sizePx -> loader?.load(item, sizePx) },
            )
        }
        ImportStage.Progress -> {
            val state = run
            if (state == null) {
                // Cancelled or never started: fall back to the first screen.
                LaunchedEffect(Unit) { controller.backToSource() }
            } else {
                val done = { ImportRunStore.publish(null); onBack() }
                // A running import goes on without the screen, and opening it again shows it.
                BackHandler { if (state is ImportProgressUiState.Finished) done() else onBack() }
                val lost = (state as? ImportProgressUiState.Finished)?.result is ImportResult.SourceLost
                val reachable by produceState(false, lost) {
                    while (lost) {
                        value = controller.canResume()
                        delay(1_500)
                    }
                }
                ImportProgressContent(
                    state = state,
                    imported = { media, sizePx -> ImportedPhotos.thumbnail(context, media, sizePx) },
                    onCancel = controller::cancelImport,
                    onDone = done,
                    onRetry = controller::resume,
                    onViewPhotos = {
                        scope.launch {
                            val album = ImportedPhotos.album(context, state.run.destination)
                            ImportRunStore.publish(null)
                            if (album == null) onBack() else onOpenFolder(album)
                        }
                    },
                    onLeave = onBack,
                    reachable = reachable,
                    notifies = remember { NotificationManagerCompat.from(context).areNotificationsEnabled() },
                )
            }
        }
    }
}
