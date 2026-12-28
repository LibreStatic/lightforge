package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader

// Debug-only, zero-argument entry points for tools/compose-driver. They feed a fake memory into its
// real screens; thumbnails are flat tinted bitmaps.

internal fun memoryMembers(count: Int) = List(count) { index ->
    MomentMemberUi(
        member = MomentMemberEntity("preview", index, "external_primary", 900L + index, 1, "User", 1f),
        key = MediaKey("external_primary", 900L + index),
        displayName = "IMG_$index.jpg",
        isFavorite = index == 3,
    )
}

/** A saved memory with a dozen photos: cover, Play and the photos in their order. */
@Composable
fun MomentPreview() = Memory("SAVED")

/** A memory the app suggested: Save goes next to Play until it is kept. */
@Composable
fun MomentSuggestedPreview() = Memory("SUGGESTED")

@Composable
private fun Memory(state: String) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            MomentContent(
                moment = MomentEntity(
                    momentId = "preview",
                    origin = "Manual",
                    state = state,
                    algorithmVersion = "preview",
                    startMillis = 1_780_000_000_000L,
                    endMillis = 1_780_010_000_000L,
                    title = "A weekend in the mountains",
                    titleMode = "User",
                    isUserEdited = true,
                    createdAtMillis = 0,
                    updatedAtMillis = 0,
                ),
                members = memoryMembers(12),
                thumbnailLoader = remember { fakeThumbnailLoader() },
                dateLabel = "May 28, 2026",
                onBack = {},
                onEdit = {},
                onSave = {},
                onDelete = {},
                onMakeVideo = {},
                onMemoryControls = {},
            )
        }
    }
}
