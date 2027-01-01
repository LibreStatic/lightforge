package com.librestatic.lightforge.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader

@Composable
fun rememberPreviewThumbnailLoader(): ThumbnailLoader {
    val loader = remember { fakeThumbnailLoader() }
    DisposableEffect(loader) { onDispose { loader.close() } }
    return loader
}
