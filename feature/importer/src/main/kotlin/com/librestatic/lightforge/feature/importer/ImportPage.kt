package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryColorPair
import com.librestatic.lightforge.core.designsystem.GalleryColorRoles
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalGalleryAttentionColors
import com.librestatic.lightforge.core.designsystem.LocalGallerySuccessColors
import com.librestatic.lightforge.core.designsystem.MediaTilePicture

/** Loads the picture of something already on the phone for a square of the given size in pixels. */
typealias ImportedThumbnailLoader = suspend (ImportedMedia, Int) -> ImageBitmap?

internal val ImportPageWidth = 640.dp

/** Every step of the import but the picker: bar, one readable column and, at most, one main button. */
@Composable
internal fun ImportPage(
    title: String,
    onBack: (() -> Unit)?,
    tag: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    action: ImportPageAction? = null,
    content: LazyListScope.() -> Unit,
) = ImportFrame(title, onBack, modifier, actions, action) { pageModifier, padding ->
    LazyColumn(
        pageModifier.testTag(tag),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
        content = content,
    )
}

/** The same page when all it has to say is [notice], which goes in the middle of the free height. */
@Composable
internal fun ImportNoticePage(
    title: String,
    onBack: (() -> Unit)?,
    tag: String,
    modifier: Modifier = Modifier,
    action: ImportPageAction? = null,
    header: @Composable ColumnScope.() -> Unit,
    notice: @Composable ColumnScope.() -> Unit,
) = ImportFrame(title, onBack, modifier, {}, action) { pageModifier, padding ->
    GalleryNoticePage(pageModifier.testTag(tag), padding, header = header, notice = notice)
}

@Composable
private fun ImportFrame(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier,
    actions: @Composable RowScope.() -> Unit,
    action: ImportPageAction?,
    body: @Composable (Modifier, PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GalleryTopAppBar(
                title = title,
                onBack = onBack,
                navigationContentDescription = stringResource(R.string.importer_back),
                actions = actions,
            )
        },
        bottomBar = { if (action != null) ImportBottomArea { ImportMainButton(action) } },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            body(
                Modifier.widthIn(max = ImportPageWidth).fillMaxSize(),
                PaddingValues(start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = GallerySpacing.Sm, bottom = GallerySpacing.Xl),
            )
        }
    }
}

internal class ImportPageAction(
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val tag: String,
    val onClick: () -> Unit,
)

/** The bottom of a page, kept in view and clear of the system bar. */
@Composable
internal fun ImportBottomArea(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = ImportPageWidth).navigationBarsPadding().padding(horizontal = GallerySpacing.Lg)) {
            HorizontalDivider()
            Column(
                Modifier.padding(vertical = GallerySpacing.Md),
                verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
                content = content,
            )
        }
    }
}

@Composable
internal fun ImportMainButton(action: ImportPageAction, modifier: Modifier = Modifier) {
    Button(
        onClick = action.onClick,
        enabled = action.enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(action.tag),
    ) {
        if (action.icon != null) Icon(action.icon, null, Modifier.padding(end = GallerySpacing.Sm).size(20.dp))
        Text(action.label, textAlign = TextAlign.Center)
    }
}

internal enum class ImportTone {
    Calm, Done, Attention;

    @Composable
    fun colors(): GalleryColorPair = when (this) {
        Calm -> GalleryColorRoles.current.accent
        Done -> LocalGallerySuccessColors.current.run { GalleryColorPair(container, onContainer) }
        Attention -> LocalGalleryAttentionColors.current.run { GalleryColorPair(container, onContainer) }
    }
}

/** The big card that says where the import is. */
@Composable
internal fun ImportHero(
    title: String,
    tone: ImportTone = ImportTone.Calm,
    icons: List<ImageVector> = emptyList(),
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = tone.colors()
    Surface(Modifier.fillMaxWidth(), GalleryShapes.Sheet, colors.container, colors.content) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            if (icons.isNotEmpty()) {
                Row(Modifier.padding(bottom = GallerySpacing.Sm), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Xl)) {
                    for (icon in icons) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
                            Icon(icon, null, Modifier.padding(14.dp).size(28.dp))
                        }
                    }
                }
            }
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            content()
        }
    }
}

@Composable
internal fun ImportHeroText(text: String, strong: Boolean = false) {
    Text(
        text,
        style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun ImportHeroNumber(done: Int, total: Int) {
    Text(
        stringResource(R.string.importer_progress_count, done, total),
        Modifier.testTag("importer-count"),
        style = MaterialTheme.typography.displayMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun ImportHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = GallerySpacing.Sm).semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

/** A card with something worth knowing or doing. */
@Composable
internal fun ImportNote(title: String, body: String, icon: ImageVector, tone: ImportTone? = null, modifier: Modifier = Modifier) {
    val colors = tone?.colors() ?: GalleryColorRoles.current.active
    Surface(modifier.fillMaxWidth(), GalleryShapes.Card, colors.container, colors.content) {
        Row(Modifier.padding(GallerySpacing.Lg), horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md)) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A plain card with an icon and two lines. */
@Composable
internal fun ImportInfoCard(
    title: String,
    body: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Surface(
        modifier.fillMaxWidth(),
        GalleryShapes.Card,
        MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(GallerySpacing.Lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg),
        ) {
            ImportIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

@Composable
internal fun ImportIcon(icon: ImageVector) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) { Icon(icon, null, Modifier.padding(10.dp).size(24.dp)) }
}

/** Rows of pictures already on the phone. They only illustrate the count above them, so nothing is read aloud. */
@Composable
internal fun ImportedPictures(media: List<ImportedMedia>, columns: Int, loader: ImportedThumbnailLoader, checked: Boolean = false) {
    Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
        for (row in media.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                for (item in row) ImportedPicture(item, loader, checked, Modifier.weight(1f))
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ImportedPicture(item: ImportedMedia, loader: ImportedThumbnailLoader, checked: Boolean, modifier: Modifier) {
    val picture by produceState(MediaTilePicture(null), item) {
        val loaded = loader(item, PictureSize)
        value = MediaTilePicture(loaded?.asAndroidBitmap(), failed = loaded == null)
    }
    Box(modifier.aspectRatio(1f).clip(GalleryShapes.Plate).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        ImportPicture(picture.bitmap?.asImageBitmap(), item.isVideo, picture.failed)
        if (checked) ImportMark(GalleryIcons.Check, Modifier.align(Alignment.TopEnd))
        else if (item.isVideo) ImportMark(GalleryIcons.Play, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
internal fun ImportPicture(picture: ImageBitmap?, isVideo: Boolean, failed: Boolean) {
    if (picture != null) {
        Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (failed) BrokenMediaPlate(isVideo)
            else Icon(
                if (isVideo) GalleryIcons.Video else GalleryIcons.Image,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportMark(icon: ImageVector, modifier: Modifier) {
    Surface(
        modifier.padding(6.dp),
        CircleShape,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.onPrimary,
    ) { Icon(icon, null, Modifier.padding(4.dp).size(16.dp)) }
}

/** Decode size of the pictures of these pages, which are at most a third of a phone wide. */
private const val PictureSize = 384
