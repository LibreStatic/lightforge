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

private fun key(id: Long) = MediaKey("external_primary", id)

private fun keys(first: Long, count: Int) = List(count) { key(first + it) }
