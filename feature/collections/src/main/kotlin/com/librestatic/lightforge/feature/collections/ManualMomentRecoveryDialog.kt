package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What was found about a memory whose saving did not finish normally. */
enum class ManualMomentRecoveryState { Committed, Missing, Conflict, Unavailable }

/**
 * Offers to finish, keep for later or discard a memory save that was interrupted. [title],
 * [photoCount] and [cover] describe it and are null when it could not be read, and then it cannot
 * be discarded.
 */
@Composable
fun ManualMomentRecoveryDialog(
    state: ManualMomentRecoveryState,
    title: String?,
    photoCount: Int?,
    cover: MediaKey?,
    busy: Boolean,
    error: Boolean,
    onContinue: () -> Unit,
    onDiscard: () -> Unit,
    onLater: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val image by produceState<ImageBitmap?>(null, cover) {
        value = null
        if (cover == null) return@produceState
        val loader = ThumbnailLoader.native(context, NativeImageDecoder(context), 1024L * 1024)
        try {
            // The draft does not know the photo's generation; this loader is used once, so any will do.
            value = loader.load(ThumbnailRequest(cover, 0, CoverPixels, CoverPixels)).asImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The photo may be gone; the placeholder stays.
        } finally {
            // The bitmap on screen must outlive the loader's cache, so it is only dropped, not recycled.
            loader.close()
        }
    }
    ManualMomentRecoveryDialog(state, title, photoCount, image, busy, error, onContinue, onDiscard, onLater)
}

/** The same with the cover already loaded, so it renders without a library. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ManualMomentRecoveryDialog(
    state: ManualMomentRecoveryState,
    title: String?,
    photoCount: Int?,
    cover: ImageBitmap?,
    busy: Boolean,
    error: Boolean,
    onContinue: () -> Unit,
    onDiscard: () -> Unit,
    onLater: () -> Unit,
) {
    val root = Modifier.semantics { testTagsAsResourceId = true }
        .testTag("manual-memory-recovery-${state.name.lowercase(java.util.Locale.ROOT)}")
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    if (LocalConfiguration.current.screenWidthDp < 600) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = onLater, modifier = root, sheetState = sheet, containerColor = container) {
            ManualMomentRecoveryContent(state, title, photoCount, cover, busy, error, onContinue, onDiscard,
                onLater = { scope.launch { sheet.hide() }.invokeOnCompletion { onLater() } },
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp))
        }
    } else {
        Dialog(onDismissRequest = onLater) {
            Surface(root.widthIn(max = 420.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = container) {
                ManualMomentRecoveryContent(state, title, photoCount, cover, busy, error, onContinue, onDiscard, onLater, Modifier.padding(24.dp))
            }
        }
    }
}

/** What the sheet and the dialog show. */
@Composable
internal fun ManualMomentRecoveryContent(
    state: ManualMomentRecoveryState,
    title: String?,
    photoCount: Int?,
    cover: ImageBitmap?,
    busy: Boolean,
    error: Boolean,
    onContinue: () -> Unit,
    onDiscard: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.verticalScroll(rememberScrollState()).then(modifier)) {
        Text(stringResource(when (state) {
            ManualMomentRecoveryState.Committed -> R.string.manual_recovery_committed
            ManualMomentRecoveryState.Missing -> R.string.manual_recovery_missing
            ManualMomentRecoveryState.Conflict -> R.string.manual_recovery_conflict
            ManualMomentRecoveryState.Unavailable -> R.string.manual_recovery_unavailable
        }), Modifier.semantics { heading() }, style = type.titleLarge)
        if (photoCount != null) Row(
            Modifier.padding(top = 16.dp).semantics(mergeDescendants = true) { },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.large).background(colors.surfaceContainerHighest), Alignment.Center) {
                if (cover != null) Image(cover, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(title?.takeIf(String::isNotBlank) ?: stringResource(R.string.manual_recovery_untitled),
                    style = type.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.manual_recovery_photo_count, photoCount, photoCount),
                    style = type.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        if (error) Text(stringResource(R.string.manual_moment_error), Modifier.padding(top = 16.dp), color = colors.error, style = type.bodyMedium)
        GalleryProgressSlot(busy, Modifier.padding(vertical = 4.dp))
        RecoveryButtons(state, busy, onContinue, onLater)
        // A saved memory leaves nothing to discard, unless it cannot be opened.
        if (photoCount != null && (state != ManualMomentRecoveryState.Committed || error)) {
            HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 8.dp), color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onDiscard)
                    .testTag("manual-memory-recovery-discard").heightIn(min = 56.dp).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (busy) colors.onSurface.copy(alpha = 0.38f) else colors.error
                androidx.compose.material3.Icon(GalleryIcons.Trash, contentDescription = null, Modifier.size(24.dp), tint = ink)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.manual_recovery_dismiss), style = type.labelLarge, color = ink)
                    Text(stringResource(R.string.manual_recovery_dismiss_info), style = type.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * "Later" and the main action on one line, the main one taking what is left. When their text does
 * not fit (large fonts), each gets its own line with the main one first; text is never cut.
 */
@Composable
private fun RecoveryButtons(state: ManualMomentRecoveryState, busy: Boolean, onContinue: () -> Unit, onLater: () -> Unit) {
    // Kept small so both fit on narrow windows with large fonts; "Later" gets more room when there is any.
    val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        FilledTonalButton(onLater, Modifier.heightIn(min = 48.dp).testTag("manual-memory-recovery-later"), enabled = !busy, contentPadding = padding) {
            Text(stringResource(R.string.manual_recovery_later), textAlign = TextAlign.Center)
        }
        if (state != ManualMomentRecoveryState.Conflict) Button(
            onContinue,
            Modifier.heightIn(min = 48.dp).testTag(
                if (state == ManualMomentRecoveryState.Committed) "manual-memory-recovery-open" else "manual-memory-recovery-retry"),
            enabled = !busy,
            contentPadding = padding,
        ) {
            Text(stringResource(when (state) {
                ManualMomentRecoveryState.Committed -> R.string.manual_recovery_open
                ManualMomentRecoveryState.Missing -> R.string.manual_recovery_retry
                else -> R.string.manual_recovery_check
            }), textAlign = TextAlign.Center)
        }
    }) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val later = measurables[0]
        val main = measurables.getOrNull(1)
        val room = width - gap - (main?.maxIntrinsicWidth(Constraints.Infinity) ?: 0)
        val laterText = later.maxIntrinsicWidth(Constraints.Infinity)
        val laterWidth = (laterText + 16.dp.roundToPx()).coerceAtMost(maxOf(room, laterText))
        if (main == null) {
            val only = later.measure(Constraints.fixedWidth(width))
            layout(width, only.height) { only.placeRelative(0, 0) }
        } else if (laterText <= room) {
            val start = later.measure(Constraints.fixedWidth(laterWidth))
            val end = main.measure(Constraints.fixedWidth(width - gap - laterWidth))
            layout(width, maxOf(start.height, end.height)) {
                start.placeRelative(0, 0)
                end.placeRelative(laterWidth + gap, 0)
            }
        } else {
            val top = main.measure(Constraints.fixedWidth(width))
            val bottom = later.measure(Constraints.fixedWidth(width))
            layout(width, top.height + gap + bottom.height) {
                top.placeRelative(0, 0)
                bottom.placeRelative(0, top.height + gap)
            }
        }
    }
}

private const val CoverPixels = 256
