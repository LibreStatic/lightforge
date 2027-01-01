package com.librestatic.lightforge

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.mediastore.ScopedMediaOperations

/** Creation GIF surface; moved out of ProductionGalleryApp to keep it under the JVM method-size limit. */
@Composable
internal fun CreationGifRoute(
    viewModel: GalleryViewModel,
    restoring: Boolean,
    session: CreationGifPreparedSession?,
    onBackKeepingRecovery: () -> Unit,
    onClose: () -> Unit,
    onExported: () -> Unit,
) {
    val context = LocalContext.current
    if (restoring) Column(Modifier.fillMaxSize()) {
        GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth())
        GalleryTopAppBar(
            title = stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_title),
            onBack = onBackKeepingRecovery,
            navigationContentDescription = stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_back),
        )
        GalleryStateContent(
            title = stringResource(com.librestatic.lightforge.feature.photos.R.string.library_loading_title),
            body = stringResource(com.librestatic.lightforge.feature.photos.R.string.library_loading_body),
            illustrationDescription = stringResource(com.librestatic.lightforge.feature.photos.R.string.library_loading_title),
            modifier = Modifier.fillMaxSize(),
        )
    } else session?.let { session ->
        fun launchGifResult(intent: Intent) {
            val chooser = Intent.createChooser(intent, null)
            context.startActivity(chooser)
            com.librestatic.lightforge.feature.collage.CreationGifCommitProbe.afterHandoff(context, session.id, intent, chooser)
        }
        com.librestatic.lightforge.feature.collage.CreationGifContent(
            sessionId = session.id,
            title = stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_title),
            sources = session.sources,
            sourcesAvailable = session.sourcesAvailable,
            onBackKeepingRecovery = onBackKeepingRecovery,
            onOpen = { uri -> launchGifResult(ScopedMediaOperations.viewIntent(uri, "image/gif").apply {
                clipData = android.content.ClipData.newUri(context.contentResolver, "GIF", uri)
            }) },
            onShare = { uri -> launchGifResult(Intent(Intent.ACTION_SEND).apply {
                type = "image/gif"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(context.contentResolver, "GIF", uri)
            }) },
            onBack = onClose,
            onExported = { onExported() },
        )
    } ?: Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        LeaveWhenMadeInBackground(viewModel, CreationKind.Gif, onClose)
        Column(Modifier.fillMaxSize()) {
            GalleryTopAppBar(
                title = stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_title),
                onBack = onClose,
                navigationContentDescription = stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_back),
            )
            Text(stringResource(com.librestatic.lightforge.feature.collage.R.string.creation_gif_error), Modifier.padding(24.dp))
        }
    }
}
