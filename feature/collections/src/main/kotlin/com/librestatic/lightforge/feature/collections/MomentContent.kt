package com.librestatic.lightforge.feature.collections

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryScrims
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridLayout
import com.librestatic.lightforge.core.designsystem.MediaTileBadges
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.galleryWindowClass
import com.librestatic.lightforge.core.designsystem.mediaGridRowSpacing
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileSectionLayout
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException

data class MomentMemberUi(
    val member: MomentMemberEntity,
    val key: MediaKey,
    val generationModified: Long = member.generationModifiedAtSelection,
    val displayName: String? = null,
    val isFavorite: Boolean = false,
)

private val HeroShape = RoundedCornerShape(28.dp)
internal const val MemoryLargePixels = 1080

/**
 * A memory: its cover, one primary action to play it, and its photos. Everything that changes it is
 * in the editor ([onEdit]) or in the menu. [onSave] is only offered while it is a suggestion.
 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun MomentContent(
    moment: MomentEntity,
    members: List<MomentMemberUi>,
    thumbnailLoader: ThumbnailLoader?,
    dateLabel: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    /** The photo chosen for the cover; the first one is used while it cannot be shown. */
    cover: MediaKey? = null,
    onMakeVideo: (() -> Unit)? = null,
    onMemoryControls: (() -> Unit)? = null,
    momentPlaceLabels: ((String) -> kotlinx.coroutines.flow.Flow<String?>)? = null,
) {
    // Old-route emissions must never display another moment's photos during navigation.
    val visible = members.filter { it.member.momentId == moment.momentId }
    val title = momentDisplayTitle(moment, momentPlaceLabels)
    val coverPhoto = visible.firstOrNull { it.key == cover } ?: visible.firstOrNull()
    val story = rememberMomentStoryState(moment.momentId)
    var deleting by rememberSaveable(moment.momentId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val wide = galleryWindowClass(LocalConfiguration.current.screenWidthDp.dp) != GalleryWindowClass.Compact
    val count = pluralStringResource(R.plurals.manual_moment_count, visible.size, visible.size)
    val hero: @Composable (Modifier) -> Unit = { heroModifier ->
        Box(heroModifier.clip(HeroShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).testTag("moment-cover")) {
            if (coverPhoto != null) MemoryImage(coverPhoto, thumbnailLoader, Modifier.fillMaxSize(), pixels = MemoryLargePixels)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(GalleryScrims.bottom())
                    .padding(start = 20.dp, end = 20.dp, top = 56.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, Modifier.semantics { heading() }.testTag("moment-heading"), color = GalleryScrims.Content,
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(listOf(dateLabel, count).filter { it.isNotBlank() }.joinToString(" · "), color = GalleryScrims.Content,
                    style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    val play: @Composable () -> Unit = {
        if (coverPhoto != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { story.play(from = null) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp).testTag("moment-play")) {
                Icon(GalleryIcons.Play, contentDescription = null, Modifier.size(24.dp))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.memories_play), style = MaterialTheme.typography.titleMedium)
            }
            if (moment.state == "SUGGESTED") FilledTonalButton(onClick = onSave,
                modifier = Modifier.defaultMinSize(minHeight = 56.dp).testTag("moment-save")) {
                Text(stringResource(R.string.moment_save), style = MaterialTheme.typography.titleMedium)
            }
        } else GalleryInlineEmpty(stringResource(R.string.memory_empty), modifier = Modifier.testTag("moment-empty"),
            icon = GalleryIcons.AutoAwesome)
    }
    val photosHeader: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.memories_photos), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(count, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val rowSpacing = 16.dp
    val tiles = LocalThumbnailTileSettings.current
    // Photos share this page with the cover: same columns and gaps as Photos, inside its margins.
    fun LazyListScope.gridItems(layout: MediaGridLayout) {
        itemsIndexed(visible.chunked(layout.columns), key = { row, _ -> "tiles:${layout.columns}:$row" }) { index, row ->
            Row(
                (if (index == 0) Modifier else Modifier.mediaGridRowSpacing(rowSpacing, layout.gap)).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(layout.gap),
            ) {
                row.forEach { member ->
                    MomentPhotoTile(member, visible.indexOf(member) + 1, thumbnailLoader,
                        onOpen = { story.show(member.key) }, modifier = Modifier.weight(1f))
                }
                repeat(layout.columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Surface(
        modifier.fillMaxSize().testTag("moment-screen").semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = if (wide) 1_200.dp else 720.dp).fillMaxSize()) {
                GalleryTopAppBar(
                    title = stringResource(R.string.memories_browser_title),
                    onBack = onBack,
                    navigationContentDescription = stringResource(R.string.memories_browser_back),
                    actions = {
                        MomentActions(
                            photos = visible.size, onEdit = onEdit, onMakeVideo = onMakeVideo,
                            onMemoryControls = onMemoryControls, onDelete = { deleting = true },
                        )
                    },
                )
                if (wide) Row(Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        hero(Modifier.fillMaxWidth().aspectRatio(5f / 4f))
                        play()
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val layout = mediaTileSectionLayout(maxWidth - 28.dp, pageWidth = maxWidth, settings = tiles)
                        LazyColumn(
                            Modifier.fillMaxSize().testTag("moment-list"), state = listState,
                            contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(rowSpacing),
                        ) {
                            if (visible.isNotEmpty()) item("photos") { photosHeader() }
                            gridItems(layout)
                        }
                    }
                } else BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val layout = mediaTileSectionLayout(maxWidth - 32.dp, pageWidth = maxWidth, settings = tiles)
                    LazyColumn(
                        Modifier.fillMaxSize().testTag("moment-list"), state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(rowSpacing),
                    ) {
                        item("cover") { hero(Modifier.fillMaxWidth().aspectRatio(5f / 4f)) }
                        item("play") { play() }
                        if (visible.isNotEmpty()) item("photos") { photosHeader() }
                        gridItems(layout)
                    }
                }
            }
        }
    }
    if (story.open && visible.isNotEmpty()) MomentStoryDialog(story, title, visible, thumbnailLoader)
    if (deleting) MomentDeleteDialog(title, visible.size, onDismiss = { deleting = false }) {
        deleting = false
        onDelete()
    }
}

@Composable
private fun MomentActions(
    photos: Int,
    onEdit: () -> Unit,
    onMakeVideo: (() -> Unit)?,
    onMemoryControls: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    IconButton(onClick = onEdit, modifier = Modifier.testTag("moment-edit")) {
        Icon(GalleryIcons.Edit, contentDescription = stringResource(R.string.memories_edit))
    }
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.testTag("moment-more")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.memories_more))
        }
        GalleryDropdownMenu(menu, onDismissRequest = { menu = false }) {
            GalleryMenuItem(stringResource(R.string.memories_edit), onClick = { menu = false; onEdit() },
                icon = GalleryIcons.Edit, testTag = "moment-menu-edit")
            if (onMakeVideo != null) GalleryMenuItem(stringResource(R.string.memories_make_video), onClick = { menu = false; onMakeVideo() },
                icon = GalleryIcons.Video, enabled = photos > 0, testTag = "moment-make-video")
            if (onMemoryControls != null) GalleryMenuItem(stringResource(R.string.memory_controls_title),
                onClick = { menu = false; onMemoryControls() }, icon = GalleryIcons.VisibilityOff, testTag = "moment-memory-controls")
            GalleryMenuItem(stringResource(R.string.memories_delete), onClick = { menu = false; onDelete() },
                icon = GalleryIcons.Trash, destructive = true, testTag = "moment-delete")
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun MomentDeleteDialog(title: String, photos: Int, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        icon = { Icon(GalleryIcons.Trash, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.memory_delete_title)) },
        text = {
            val named = stringResource(R.string.memories_delete_named, title)
            Text(if (photos > 0) named + "\n" + pluralStringResource(R.plurals.memories_delete_photos, photos, photos) else named)
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.moment_cancel)) }
        },
        confirmButton = {
            Button(
                onClick = onDelete,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.testTag("moment-delete-confirm"),
            ) { Text(stringResource(R.string.moment_delete)) }
        },
    )
}

/** One photo of the memory; a tap shows it large, in the story. */
@Composable
private fun MomentPhotoTile(
    member: MomentMemberUi,
    position: Int,
    loader: ThumbnailLoader?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = mediaTileDescription(
        base = listOfNotNull(stringResource(R.string.memory_select_photo, position), member.displayName).joinToString(", "),
        isFavorite = member.isFavorite,
        displayName = member.displayName,
        isVideo = false,
    )
    // There is no name to show under these photos, so they look the same in the detailed view.
    val press = rememberMediaTilePress(details = false)
    var picture by remember(member.key, member.generationModified) { mutableStateOf<Bitmap?>(null) }
    val ratio = wholePictureRatio(picture)
    MediaTileFrame(
        title = "",
        pictureRatio = ratio,
        press = press,
        details = false,
        modifier = modifier
            .testTag("moment-photo-${member.member.ordinal}")
            .semantics { contentDescription = description }
            .clickable(press.source, press.indication, role = Role.Button, onClick = onOpen),
    ) {
        Surface(
            Modifier.fillMaxSize(),
            color = if (ratio == null) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            MemoryImage(
                member, loader, Modifier.fillMaxSize(),
                if (LocalThumbnailTileSettings.current.cropToFill) ContentScale.Crop else ContentScale.Fit,
                onPicture = { picture = it },
            )
        }
        // Already part of the description of the tile.
        Box(Modifier.align(Alignment.TopStart).padding(6.dp).clearAndSetSemantics { }) {
            MediaTileBadges(isFavorite = member.isFavorite, displayName = member.displayName, isVideo = false)
        }
    }
}

@Composable
internal fun MemoryImage(
    member: MomentMemberUi,
    loader: ThumbnailLoader?,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    pixels: Int = 384,
    onPicture: (Bitmap) -> Unit = {},
) {
    key(member.key, member.generationModified, loader) {
        var failed by remember { mutableStateOf(false) }
        val bitmap by
            produceState<ImageBitmap?>(null, member.key, member.generationModified, loader) {
                if (loader != null)
                    try {
                        val loaded = loader.load(ThumbnailRequest(member.key, member.generationModified, pixels, pixels))
                        onPicture(loaded)
                        value = loaded.asImageBitmap()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        value = null
                        failed = true
                    }
            }
        Box(modifier, contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image != null)
                Image(
                    image,
                    contentDescription = null,
                    modifier =
                        Modifier.fillMaxSize()
                            .testTag(
                                "moment-image-loaded-${member.key.volumeName}:${member.key.mediaStoreId}-${member.generationModified}"
                            ),
                    contentScale = contentScale,
                )
            else if (failed) BrokenMediaPlate(isVideo = false)
            else
                Icon(GalleryIcons.Image, contentDescription = null, modifier = Modifier.size(48.dp))
        }
    }
}

@Composable
fun MomentUnavailableContent(onBack: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.fillMaxSize()) {
            GalleryTopAppBar(
                title = stringResource(R.string.memories_browser_title),
                onBack = onBack,
                navigationContentDescription = stringResource(R.string.memories_browser_back),
            )
            GalleryNoticePage(contentPadding = PaddingValues(24.dp)) {
                Text(stringResource(R.string.memory_unavailable), textAlign = TextAlign.Center)
            }
        }
    }
}

/** The days of a memory: a single date when it starts and ends on the same one. */
fun formatMomentDateRange(startMillis: Long, endMillis: Long): String {
    val format = DateFormat.getDateInstance()
    val start = format.format(Date(startMillis))
    val end = format.format(Date(endMillis))
    return if (start == end) start else "$start – $end"
}

fun MomentContentPreviewData(): List<MomentMemberUi> = emptyList()
