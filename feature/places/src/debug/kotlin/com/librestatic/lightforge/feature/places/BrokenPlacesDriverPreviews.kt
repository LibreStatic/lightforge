package com.librestatic.lightforge.feature.places

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.BrokenMediaIcon
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind

private val photos = List(6) {
    PlacePhoto(
        MediaKey("external", 900L + it), -34.6, -58.4, 1_700_000_000_000L, 1,
        kind = if (it == 1) MediaKind.Video else MediaKind.Image, displayName = "IMG_$it.jpg",
    )
}

/**
 * Debug-only: covers and photos of a place when none can be read, then a cover that is still loading. The last
 * circle is the graphic of the map bubble at its size; the bubble itself needs the map, which does not run here.
 */
@Composable
fun BrokenPlacesPreview() = LightforgeTheme {
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints {
            val layout = mediaTileGridLayout(maxWidth, LocalThumbnailTileSettings.current)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlaceCover(photos[0], 104.dp) { _, _ -> null }
                    PlaceCover(photos[1], 104.dp) { _, _ -> null }
                    PlaceCover(photos[2], 104.dp, thumbnail = null)
                }
                photos.chunked(layout.columns).forEach { row -> PlacePhotoRow(row, layout, 256, { _, _ -> null }) {} }
                Box(Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
                    BrokenMediaIcon(isVideo = false)
                }
            }
        }
    }
}
