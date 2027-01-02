package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.rememberPreviewThumbnailLoader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// Each one feeds fake state into the real CleanupContent; thumbnails use the fake loader.

/** Analysis results with duplicates and every section filled. Trash buttons open the confirmation dialog. */
@Preview
@Composable
fun CleanupPreview() = CleanupFrame(
    CleanupUiState(
        loading = false,
        analysisEnabled = true,
        duplicateGroups = listOf(
            CleanupDuplicateGroupUi(
                "beach", keys(1, 3), keep = key(1), memberCount = 3, recoverableBytes = 8_400_000,
                memberFolders = mapOf(key(1) to "Camera", key(2) to "WhatsApp Images", key(3) to "Download"),
            ),
            CleanupDuplicateGroupUi(
                "receipt", keys(10, 2), keep = key(11), memberCount = 2, recoverableBytes = 1_900_000,
                memberFolders = mapOf(key(10) to "Telegram", key(11) to "Pictures"),
            ),
        ),
        duplicateGroupCount = 2,
        duplicateBytes = 10_300_000,
        largeVideos = keys(20, 4),
        largeVideoCount = 4,
        largeVideoBytes = 2_150_000_000,
        screenshots = keys(30, 12),
        screenshotCount = 37,
        screenshotBytes = 84_000_000,
        blurry = keys(60, 5),
        blurryCount = 5,
        blurryBytes = 21_500_000,
        storage = previewStorage(),
    ),
)

/** A large duplicate group: 31 members in total, with the 30-item preview list. */
@Preview
@Composable
fun CleanupLargeGroupPreview() = CleanupFrame(
    CleanupUiState(
        loading = false,
        analysisEnabled = true,
        duplicateGroups = listOf(
            CleanupDuplicateGroupUi(
                "beach", keys(1, 30), keep = key(1), memberCount = 31, recoverableBytes = 84_000_000,
                memberFolders = keys(1, 30).mapIndexed { index, key ->
                    key to when (index % 3) {
                        0 -> "Camera"
                        1 -> "WhatsApp Images"
                        else -> "Download"
                    }
                }.toMap(),
            ),
        ),
        duplicateGroupCount = 1,
        duplicateBytes = 84_000_000,
    ),
)

/** Storage chart only: a tiny RAW segment next to big ones, five folders, no device line. Tapping a folder does nothing. */
@Preview
@Composable
fun CleanupStoragePreview() = CleanupFrame(
    CleanupUiState(
        loading = false,
        analysisEnabled = true,
        storage = previewStorage().copy(deviceTotalBytes = null, deviceUsedBytes = null),
    ),
)

/** Empty library: no segments, so the storage card is hidden. */
@Preview
@Composable
fun CleanupStorageEmptyLibraryPreview() = CleanupFrame(
    CleanupUiState(loading = false, analysisEnabled = true, storage = StorageBreakdownUi()),
)

/** First visit: analysis is off, so the screen offers to enable it. */
@Preview
@Composable
fun CleanupAnalysisOffPreview() = CleanupFrame(CleanupUiState(loading = false, analysisEnabled = false))

/** Analysis is on but found nothing to clean up. */
@Preview
@Composable
fun CleanupEmptyPreview() = CleanupFrame(CleanupUiState(loading = false, analysisEnabled = true))

/** Results are still loading. */
@Preview
@Composable
fun CleanupLoadingPreview() = CleanupFrame(CleanupUiState(loading = true, analysisEnabled = true))

@Composable
private fun CleanupFrame(initial: CleanupUiState) {
    // Remembered here so tapping a copy moves the Keep badge, as the ViewModel does in the app.
    var state by remember { mutableStateOf(initial) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CleanupContent(
                state = state,
                thumbnailLoader = rememberPreviewThumbnailLoader(),
                onBack = {},
                onEnableAnalysis = {},
                onOpen = { _, _ -> },
                onChooseKeep = { groupId, key ->
                    state = state.copy(
                        duplicateGroups = state.duplicateGroups.map { if (it.id == groupId) it.copy(keep = key) else it },
                    )
                },
                onTrashDuplicateCopies = { _, _ -> },
                onTrashSection = {},
            )
        }
    }
}

private fun previewStorage() = StorageBreakdownUi(
    segments = listOf(
        StorageSegmentUi(StorageKind.Photos, 38_400_000_000, 9_210),
        StorageSegmentUi(StorageKind.Videos, 21_700_000_000, 412),
        StorageSegmentUi(StorageKind.Screenshots, 1_300_000_000, 1_845),
        StorageSegmentUi(StorageKind.Raw, 90_000_000, 3),
        StorageSegmentUi(StorageKind.Documents, 640_000_000, 188),
        StorageSegmentUi(StorageKind.Trash, 2_900_000_000, 54),
    ),
    folders = listOf(
        StorageFolderUi("external_primary", "DCIM/Camera/", 1, "Camera", 41_000_000_000, 6_120),
        StorageFolderUi("external_primary", "Pictures/WhatsApp Images/", 2, "WhatsApp Images", 9_800_000_000, 3_300),
        StorageFolderUi("external_primary", "Movies/Telegram/", 3, "Telegram", 5_200_000_000, 140),
        StorageFolderUi("external_primary", "Pictures/Screenshots/", 4, "Screenshots", 1_300_000_000, 1_845),
        StorageFolderUi("external_primary", "Download/", 5, "Download", 640_000_000, 1),
    ),
    deviceTotalBytes = 128_000_000_000,
    deviceUsedBytes = 85_000_000_000,
)

private fun key(id: Long) = MediaKey("external_primary", id)

private fun keys(first: Long, count: Int) = List(count) { key(first + it) }
