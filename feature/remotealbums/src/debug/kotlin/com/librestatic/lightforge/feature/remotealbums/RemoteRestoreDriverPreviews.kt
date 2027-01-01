package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

private val notes =
    listOf(
        RemoteRestoreNote(RemoteRestoreNote.Kind.ServerAlreadyHere, "Home NAS"),
        RemoteRestoreNote(RemoteRestoreNote.Kind.UnknownServerType, "Old box"),
        RemoteRestoreNote(RemoteRestoreNote.Kind.AlbumOutsideFolder, "Family photos from the attic"),
        RemoteRestoreNote(RemoteRestoreNote.Kind.PasswordNeeded, "Home NAS"),
    )

@Composable
fun RemoteRestorePreviewPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            RemoteRestorePreviewDialog(
                RemoteRestorePreview(
                    servers =
                        listOf(
                            RemoteRestoreServer("a", "Home NAS", "SFTP nas.home:22", "ana", listOf("Holidays", "Scans"), true, true, false),
                            RemoteRestoreServer("b", "Office share", "SMB office.example:445", "ana", listOf("Receipts"), false, false, true),
                        ),
                    allowsChangesEverywhere = false,
                    notes = notes.take(3),
                ),
                onRestore = {},
                onCancel = {},
            )
        }
    }
}

@Composable
fun RemoteRestoreSummaryPreview() {
    LightforgeTheme { Surface(Modifier.fillMaxSize()) { RemoteRestoreSummaryDialog(RemoteRestoreSummary(2, 3, notes), onClose = {}) } }
}
