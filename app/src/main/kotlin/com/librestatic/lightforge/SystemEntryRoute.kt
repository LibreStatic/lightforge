package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.core.data.GalleryHighlightKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long an "on this day" request waits for the highlights to load before falling back to Photos. */
private const val HighlightWaitMillis = 3_000L

/** Opens the screen a shortcut, the Quick Settings tile or a widget asked for; kept out of ProductionGalleryApp. */
@Composable
internal fun SystemEntryRoute(viewModel: GalleryViewModel, onNavigate: (SurfaceRoute, RootTab?) -> Unit) {
    val pending by viewModel.pendingSystemDestination.collectAsState()
    LaunchedEffect(pending) {
        val destination = pending ?: return@LaunchedEffect
        when (destination) {
            SystemDestination.Search -> onNavigate(SurfaceRoute.Root, RootTab.Search)
            SystemDestination.Trash -> onNavigate(SurfaceRoute.Trash, null)
            // Lands on the private album's own gate; the shortcut never unlocks anything.
            SystemDestination.PrivateAlbum -> onNavigate(SurfaceRoute.PrivateAlbum, null)
            is SystemDestination.OnThisDay -> {
                val highlight = withTimeoutOrNull(HighlightWaitMillis) {
                    viewModel.highlights.first { list -> list.any { it.kind == GalleryHighlightKind.YearsAgo } }
                }?.firstOrNull { it.kind == GalleryHighlightKind.YearsAgo }
                if (highlight != null) {
                    viewModel.openHighlight(highlight)
                    onNavigate(SurfaceRoute.HighlightCollection, null)
                } else {
                    onNavigate(SurfaceRoute.Root, RootTab.Photos)
                }
            }
            is SystemDestination.Person -> onNavigate(SurfaceRoute.People, null)
            SystemDestination.Import -> onNavigate(SurfaceRoute.Import, null)
        }
        viewModel.consumeSystemDestination()
    }
}
