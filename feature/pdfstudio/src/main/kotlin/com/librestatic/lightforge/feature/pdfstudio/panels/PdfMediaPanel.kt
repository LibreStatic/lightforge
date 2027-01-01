package com.librestatic.lightforge.feature.pdfstudio

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveChoiceGroup
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridLayout
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsOverflow
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.mediaGridLayout
import com.librestatic.lightforge.core.designsystem.mediaTileGridLayout
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.wholePicturePlace
import com.librestatic.lightforge.core.designsystem.wholePictureRatio

private enum class PdfMediaChip {
    All,
    Photos,
    Documents,
    InProject,
}

/** The Media tab's source chips (order matches [PdfMediaChip]). */
@Composable
internal fun PdfMediaFilterChips(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val labels =
        listOf(
            stringResource(R.string.pdf_media_all),
            stringResource(R.string.pdf_media_photos),
            stringResource(R.string.pdf_media_documents),
            stringResource(R.string.pdf_media_in_project),
        )
    GalleryExpressiveChoiceGroup(
        labels = labels,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        icons =
            listOf(GalleryIcons.PhotoLibrary, GalleryIcons.Photo, GalleryIcons.Description, GalleryIcons.PictureAsPdf),
        minimumItemWidth = 84.dp,
        wrap = true,
    )
}

/**
 * Media tab (Phase F item 3): chips All / Photos / Documents / In this project, a thumbnail grid
 * and tap-to-insert into the current page. "In this project" never touches [PdfMediaSource]: it
 * lists the open project's own image assets and re-adds the chosen one by hash, with no copy (see
 * [PdfStudioViewModel.insertOwnAsset]). Every other chip queries [mediaSource]; callers must gate
 * showing this tab on it being non-null.
 */
@Composable
internal fun PdfMediaPanel(vm: PdfStudioViewModel, s: PdfStudioState, mediaSource: PdfMediaSource?) {
    val project = s.project ?: return
    var chip by rememberSaveable { mutableStateOf(PdfMediaChip.All) }
    val details = LocalThumbnailTileSettings.current.showDetails
    // User feedback item 3: this panel now expects to be hosted in a container that gives it a
    // real bounded height (weight(1f) inside a fillMaxHeight/fillMaxSize parent — see
    // PdfInspectorColumn, the compact ModalBottomSheet and the tabletop panel host), so its own
    // grid below can take Modifier.weight(1f) and fill+scroll the remaining space instead of
    // stopping at a fixed heightIn(max = ...) with dead space below it.
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pdf_media), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            // Pictures already in the project have no name to show.
            if (chip != PdfMediaChip.InProject) MediaTileDetailsOverflow()
        }
        PdfMediaFilterChips(selectedIndex = chip.ordinal, onSelect = { chip = PdfMediaChip.entries[it] })
        Spacer(Modifier.height(8.dp))
        if (chip == PdfMediaChip.InProject) {
            val ownItems = project.assets.filter { it.mime.startsWith("image/") }
            if (ownItems.isEmpty())
                GalleryStateContent(
                    title = stringResource(R.string.pdf_media_empty_title),
                    body = stringResource(R.string.pdf_media_empty_body),
                    illustrationDescription = stringResource(R.string.pdf_media_empty_title),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            else
                // Pictures already in the project have no file name, so there are no details to show.
                PdfMediaGrid(details = false, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    items(ownItems, key = { it.hash }) { asset ->
                        val bitmap by
                            produceState<Bitmap?>(null, asset.hash) {
                                value =
                                    runCatching {
                                            vm.repository.imageBitmap(
                                                vm.repository.file(asset.hash),
                                                asset.orientation,
                                                256,
                                            )
                                        }
                                        .getOrNull()
                            }
                        val label = stringResource(R.string.pdf_media_item_label, stringResource(R.string.pdf_media_in_project))
                        val addLabel = stringResource(R.string.pdf_media_add_to_page)
                        PdfMediaThumbnail(
                            bitmap = bitmap,
                            contentDescription = label,
                            onClick = { vm.insertOwnAsset(asset.hash) },
                            addActionLabel = addLabel,
                        )
                    }
                }
        } else {
            val scope =
                when (chip) {
                    PdfMediaChip.Photos -> PdfMediaScope.Photos
                    PdfMediaChip.Documents -> PdfMediaScope.Documents
                    else -> PdfMediaScope.All
                }
            if (mediaSource == null) {
                GalleryStateContent(
                    title = stringResource(R.string.pdf_media_empty_title),
                    body = stringResource(R.string.pdf_media_empty_body),
                    illustrationDescription = stringResource(R.string.pdf_media_empty_title),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                val access by mediaSource.access.collectAsState()
                if (access.state == PdfMediaAccessState.Denied) {
                    GalleryStateContent(
                        title = access.message ?: stringResource(R.string.pdf_media_empty_title),
                        body = access.message ?: stringResource(R.string.pdf_media_empty_body),
                        illustrationDescription = stringResource(R.string.pdf_media_empty_title),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        action =
                            access.actionLabel?.let { label ->
                                { TextButton(onClick = { access.onAction?.invoke() }) { Text(label) } }
                            },
                    )
                } else {
                    if (access.state == PdfMediaAccessState.Partial && access.message != null)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(access.message!!, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            access.actionLabel?.let { label ->
                                TextButton(onClick = { access.onAction?.invoke() }) { Text(label) }
                            }
                        }
                    val items by
                        remember(mediaSource, scope) { mediaSource.items(PdfMediaFilter(scope)) }
                            .collectAsState(initial = emptyList())
                    if (items.isEmpty())
                        GalleryStateContent(
                            title = stringResource(R.string.pdf_media_empty_title),
                            body = stringResource(R.string.pdf_media_empty_body),
                            illustrationDescription = stringResource(R.string.pdf_media_empty_title),
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    else
                        PdfMediaGrid(details = details, modifier = Modifier.weight(1f).fillMaxWidth()) {
                            items(items, key = { it.key }) { item ->
                                // produceState (rather than a manually-remembered MutableState +
                                // a sibling LaunchedEffect) is the idiomatic way to turn a suspend
                                // call into Compose state: it can't drift out of sync with the key
                                // the way two separately-keyed `remember`/`LaunchedEffect` calls
                                // could if either one's key expression were ever wrong.
                                val bitmap by
                                    produceState<Bitmap?>(null, mediaSource, item.key) {
                                        value = runCatching { mediaSource.thumbnail(item, 256) }.getOrNull()
                                    }
                                val addLabel = stringResource(R.string.pdf_media_add_to_page)
                                val label = stringResource(R.string.pdf_media_item_label, item.displayName)
                                PdfMediaThumbnail(
                                    bitmap = bitmap,
                                    contentDescription = label,
                                    onClick = { vm.insertMedia(item.uri) },
                                    addActionLabel = addLabel,
                                    title = item.displayName,
                                    details = details,
                                    isDocument = item.isDocument,
                                    dragUri = item.uri,
                                )
                            }
                        }
                }
            }
        }
    }
}

/**
 * The grid of the media panel: the tiles and gap of Photos, across the whole panel. The panel is much narrower
 * than Photos, so it ignores the column count chosen there, which could leave tiles too small to tap.
 */
internal fun pdfMediaGridLayout(width: Dp, details: Boolean): MediaGridLayout =
    if (details) {
        mediaTileGridLayout(width, ThumbnailTileSettings(), details = true, detailsGutter = 0.dp)
    } else {
        mediaGridLayout(width, edgePadding = 0.dp)
    }

@Composable
internal fun PdfMediaGrid(details: Boolean, modifier: Modifier, content: LazyGridScope.() -> Unit) {
    BoxWithConstraints(modifier) {
        AdaptiveMediaGrid(
            modifier = Modifier.fillMaxSize(),
            bottomPadding = 0.dp,
            layout = pdfMediaGridLayout(maxWidth, details),
        ) { content() }
    }
}

/** One grid cell, with the look of a Photos tile: tap inserts, long-press drags onto
 * the canvas or a page-strip thumbnail (Compose's own `dragAndDropSource`, per the plan's "simpler
 * and robust" allowance), and a TalkBack custom action duplicates the tap for users who can't
 * drag. [dragUri] is null for "In this project" items, which are re-inserted by hash instead of by
 * URI (see [PdfStudioViewModel.insertOwnAsset]) and so are not drag sources (tap/custom action
 * only) in this first cut. [details] shows [title] below the picture. */
@Composable
internal fun PdfMediaThumbnail(
    bitmap: Bitmap?,
    contentDescription: String,
    onClick: () -> Unit,
    addActionLabel: String,
    title: String = "",
    details: Boolean = false,
    isDocument: Boolean = false,
    dragUri: android.net.Uri? = null,
) {
    // The drag source must sit OUTSIDE the click handler: pointer events reach inner modifiers
    // first, and a drag source placed inside consumed every down event, so taps never reached
    // clickable (device-verified). With this order a tap still inserts and a long press starts
    // the local drag.
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    val ratio = wholePictureRatio(bitmap)
    val press = rememberMediaTilePress(details)
    var modifier: Modifier = Modifier
    if (dragUri != null)
        modifier =
            modifier.dragAndDropSource(
                // An explicit drag decoration: the default one records the tile's content once
                // for the drag shadow and kept showing that first frame, so thumbnails that
                // loaded afterwards never appeared (device-verified).
                drawDragDecoration = {
                    // Only the square picture, also when the tile has a name below it.
                    val side = size.minDimension
                    drawRect(container, size = Size(side, side))
                    bitmap?.let {
                        drawImage(
                            it.asImageBitmap(),
                            dstSize = IntSize(side.toInt(), side.toInt()),
                        )
                    }
                },
            ) { _ ->
                // Privacy: local drag only (flags = 0, no DRAG_FLAG_GLOBAL/GRANT_READ), so the
                // content URI can only land on PdfCanvas's own dragAndDropTarget, never in
                // another app's window in split screen.
                DragAndDropTransferData(
                    android.content.ClipData.newUri(null, "pdf-media", dragUri),
                    dragUri,
                    0,
                )
            }
    modifier =
        modifier
            .clickable(press.source, press.indication, onClickLabel = addActionLabel, role = Role.Button, onClick = onClick)
            .semantics {
                this.contentDescription = contentDescription
                customActions = listOf(CustomAccessibilityAction(addActionLabel) { onClick(); true })
            }
    MediaTileFrame(title = title, modifier = modifier, details = details, supportingLines = 0, pictureRatio = ratio, press = press) {
        Box(Modifier.fillMaxSize().then(if (ratio == null) Modifier.background(container) else Modifier), contentAlignment = Alignment.Center) {
            if (bitmap != null)
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = wholePicturePlace(ratio),
                    contentScale = ContentScale.Crop,
                )
            else
                Icon(
                    if (isDocument) GalleryIcons.PictureAsPdf else GalleryIcons.Photo,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
}
