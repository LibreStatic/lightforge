package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.feature.details.LocalDetailsLocationMap
import com.librestatic.lightforge.feature.places.PlaceMapPreview

/**
 * Gives the Details panel its map: the most detailed installed offline map that covers the photo, or the
 * world basemap bundled with the app. Wired here, outside [ProductionGalleryApp], which is at its size limit.
 */
@Composable
internal fun DetailsLocationMapScope(viewModel: GalleryViewModel, content: @Composable () -> Unit) {
    val controller = viewModel.offlinePlacesController
    CompositionLocalProvider(
        LocalDetailsLocationMap provides { latitude, longitude ->
            val packs by controller.packs.collectAsState()
            PlaceMapPreview(latitude, longitude, packs, controller::file)
        },
        content = content,
    )
}
