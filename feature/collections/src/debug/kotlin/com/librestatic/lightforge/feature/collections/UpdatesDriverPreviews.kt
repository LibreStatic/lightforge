package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.core.data.GalleryActivityType
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real UpdatesContent.

private const val MINUTE = 60_000L

private fun event(id: Long, type: GalleryActivityType, minutesAgo: Long, count: Long = 0) =
    GalleryActivityEvent(id, type, System.currentTimeMillis() - minutesAgo * MINUTE, count, detail = null)

/** Updates with varied recent events; the rail layout also shows the in-content title. */
@Composable
fun UpdatesPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            UpdatesContent(
                events = listOf(
                    event(1, GalleryActivityType.Exported, 5, 3),
                    event(2, GalleryActivityType.AnalysisCompleted, 42),
                    event(3, GalleryActivityType.Archived, 3 * 60, 12),
                    event(4, GalleryActivityType.Trashed, 26 * 60, 1),
                    event(5, GalleryActivityType.Restored, 3 * 24 * 60, 2),
                    event(6, GalleryActivityType.AnalysisFailed, 5 * 24 * 60),
                    event(7, GalleryActivityType.Imported, 9 * 24 * 60, 48),
                ),
                showTitle = true,
            )
        }
    }
}

/** Updates with no recent activity: the illustration and the on-device note. */
@Composable
fun UpdatesEmptyPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            UpdatesContent(events = emptyList(), showTitle = true)
        }
    }
}

/** Updates with two interrupted saves above the activity list. */
@Composable
fun UpdatesInterruptedSavesPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            UpdatesContent(
                events = listOf(
                    event(1, GalleryActivityType.Exported, 5, 3),
                    event(2, GalleryActivityType.Archived, 3 * 60, 12),
                ),
                showTitle = true,
                interruptedSaves = 2,
            )
        }
    }
}

/** Empty Updates that still shows the interrupted-saves card. */
@Composable
fun UpdatesEmptyInterruptedSavesPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            UpdatesContent(events = emptyList(), showTitle = true, interruptedSaves = 2)
        }
    }
}

/** Updates while the app has no photo access and a save was interrupted. */
@Composable
fun UpdatesPhotoAccessMissingPreview() {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            UpdatesContent(events = emptyList(), showTitle = true, interruptedSaves = 1, photoAccessMissing = true)
        }
    }
}
