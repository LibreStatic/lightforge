package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import com.librestatic.lightforge.core.designsystem.LocalVideosArriving
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** For the tiles of Photos, where a video of a server has a key of its own. Nothing of servers starts until one asks. */
@Composable
internal fun providesVideosArriving(gallery: GalleryViewModel): ProvidedValue<*> {
    val host = LocalContext.current.applicationContext as RemoteAlbumsHost
    return LocalVideosArriving provides remember(gallery, host) {
        flow { emitAll(host.remoteAlbums.autoLoader.videosArriving) }
            .map { refs -> refs.mapNotNullTo(HashSet()) { gallery.serverPhoto(it)?.key } }
            .flowOn(Dispatchers.Default)
            .stateIn(gallery.viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    }
}
