package com.librestatic.lightforge.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.isServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The videos on servers whose start is being downloaded right now, so that they play at once. */
val LocalVideosArriving = staticCompositionLocalOf<StateFlow<Set<MediaKey>>> { MutableStateFlow(emptySet()) }

/** Only the tile whose answer changes is drawn again. */
@Composable
fun isVideoArriving(key: MediaKey?): Boolean {
    if (key == null || !key.isServer) return false
    val all = LocalVideosArriving.current
    val arriving by remember(all, key) { all.map { key in it }.distinctUntilChanged() }.collectAsState(key in all.value)
    return arriving
}
