package com.librestatic.lightforge.feature.remotebackup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.feature.settings.BackupManifest
import com.librestatic.lightforge.feature.settings.LocalBackupOrganizationReview
import java.io.File

// Debug-only, zero-argument entry points for tools/compose-driver: the real review dialog of a
// downloaded backup in each state of its "Restore to Gallery" button.

/** Saved without organization: the files can still go back to the gallery. */
@Composable
fun RemoteReviewPhotosOnlyPreview() = ReviewFixture(organization = null)

/** Part of the organization is missing: the gallery button waits for the check box. */
@Composable
fun RemoteReviewPartialPreview() =
    ReviewFixture(
        LocalBackupOrganizationReview(emptyList(), 2, 1, 0, 1, canRestore = true, totalSources = 3)
    )

/** Organization this app cannot bring back: only a folder works. */
@Composable
fun RemoteReviewUnavailablePreview() =
    ReviewFixture(
        LocalBackupOrganizationReview(emptyList(), 3, 0, 0, 0, canRestore = false)
    )

@Composable
private fun ReviewFixture(organization: LocalBackupOrganizationReview?) {
    var allowPartial by remember { mutableStateOf(false) }
    var importGlobal by remember { mutableStateOf(false) }
    val entries =
        listOf(
            BackupManifest.Entry("0", "IMG_20260814_101112.jpg", "image/jpeg", 3_400_000, ""),
            BackupManifest.Entry("1", "IMG_20260814_101530.jpg", "image/jpeg", 2_900_000, ""),
            BackupManifest.Entry("2", "VID_20260814_102001.mp4", "video/mp4", 48_000_000, ""),
        )
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            RemoteReviewDialog(
                name = "Summer 2026",
                location = "nas.local/backups",
                review =
                    RemoteArchiveReview(
                        File("backup"),
                        BackupManifest(
                            entries,
                            organization?.let { BackupManifest.Organization(3, 1_000, "") },
                        ),
                        organization,
                    ),
                upload = false,
                busy = false,
                allowPartial = allowPartial,
                onAllowPartialChange = { allowPartial = it },
                importGlobal = importGlobal,
                onImportGlobalChange = { importGlobal = it },
                onUpload = {},
                onRestoreToGallery = {},
                onRestoreToFolder = {},
                onDismiss = {},
            )
        }
    }
}
