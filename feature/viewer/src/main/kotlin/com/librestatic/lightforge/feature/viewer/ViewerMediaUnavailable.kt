package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar

/**
 * Full-screen state for an item the viewer cannot open: an expired temporary grant, or a file that
 * was moved or deleted. Leaving is the top bar's back arrow, so no loose button sits in the body.
 */
@Composable
fun ViewerMediaUnavailable(onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize().testTag("viewer-media-unavailable"),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.fillMaxSize()) {
            GalleryTopAppBar(
                title = "",
                onBack = onClose,
                navigationContentDescription = stringResource(R.string.viewer_back),
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                GalleryEmptyState(
                    title = stringResource(R.string.viewer_unavailable_title),
                    body = stringResource(R.string.viewer_unavailable_body),
                    icon = GalleryIcons.BrokenImage,
                )
            }
        }
    }
}

/** A video of a server that stopped answering. Nothing is said about the file, which may well be fine. */
@Composable
internal fun ViewerServerGone(retry: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            Modifier.widthIn(max = 480.dp).padding(16.dp).testTag("viewer-server-gone"),
            shape = GalleryShapes.Card,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.viewer_server_gone), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = retry, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.repair_retry))
                }
            }
        }
    }
}

/**
 * Centered in-page state for a photo or video the viewer cannot decode. It sits on the always-black
 * viewer stage, so text uses the overlay content color rather than theme roles that turn dark in a
 * light theme; the icon plate keeps its own semantic container pair. The page's top bar and overflow
 * menu stay available, and the hint points at Open with there instead of adding a loose button.
 */
@Composable
internal fun ViewerUnsupportedMedia(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().padding(GallerySpacing.Xxl).testTag("viewer-unsupported"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 420.dp).semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            Surface(
                modifier = Modifier.size(72.dp),
                shape = MaterialTheme.shapes.extraExtraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(GalleryIcons.BrokenImage, contentDescription = null, modifier = Modifier.size(36.dp))
                }
            }
            Spacer(Modifier.height(GallerySpacing.Sm))
            Text(
                stringResource(R.string.viewer_unsupported_title),
                style = MaterialTheme.typography.titleLarge,
                color = GalleryOverlayTokens.Content,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.viewer_unsupported),
                style = MaterialTheme.typography.bodyLarge,
                color = GalleryOverlayTokens.Content.copy(alpha = 0.84f),
                textAlign = TextAlign.Center,
            )
            val hintAction = stringResource(R.string.viewer_unsupported_hint_action)
            val hint = stringResource(R.string.viewer_unsupported_hint, hintAction)
            Text(
                remember(hint, hintAction) {
                    buildAnnotatedString {
                        append(hint)
                        val start = hint.indexOf(hintAction)
                        if (start >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, start + hintAction.length)
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = GalleryOverlayTokens.Content.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
            )
        }
    }
}
