package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryHeights
import com.librestatic.lightforge.core.designsystem.GalleryIconExpandMore
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind

// Building blocks of the Places screen: cards and the place rows. The photos are in PlacesPhotoGrid.kt.

/** A card on the screen's surface; content inherits the container's content color. */
@Composable
internal fun PlacesCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.padding(GallerySpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
            content = content,
        )
    }
}

@Composable
internal fun SupportingText(
    text: String,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style =
            if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The cover of a place: a small picture on a placeholder container, with no action of its own. */
@Composable
internal fun PlaceCover(photo: PlacePhoto, size: Dp, thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?) {
    val (bitmap, failed) = rememberPlacePicture(photo, with(LocalDensity.current) { size.roundToPx() }, thumbnail)
    Box(
        Modifier
            .size(size)
            .clip(GalleryShapes.Thumbnail)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null)
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        else if (failed) BrokenMediaPlate(photo.kind == MediaKind.Video)
        else
            Icon(
                GalleryIcons.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

/** Offers a map file from the device; the button lives inside the card. */
@Composable
internal fun ImportMapCard(onImport: () -> Unit, modifier: Modifier = Modifier) {
    PlacesCard(modifier) {
        Text(stringResource(R.string.places_import_title), style = MaterialTheme.typography.titleMedium)
        SupportingText(stringResource(R.string.places_import_body))
        SupportingText(stringResource(R.string.places_formats), small = true)
        Spacer(Modifier.weight(1f))
        Button(onClick = onImport, modifier = Modifier.testTag("places-import")) {
            Text(stringResource(R.string.places_import))
        }
    }
}

/** The optional detailed world map: size, free space, why it cannot start yet, and a review button. */
@Composable
internal fun WorldMapCard(
    facts: OfflineMapDeviceFacts,
    onReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    PlacesCard(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            Text(
                stringResource(R.string.places_world_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
                shape = GalleryShapes.Pill,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    stringResource(R.string.places_optional),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = GallerySpacing.Sm, vertical = GallerySpacing.Xs),
                )
            }
        }
        SupportingText(
            stringResource(
                R.string.places_world_size,
                Formatter.formatShortFileSize(context, OfflineMapCatalog.World.bytes),
            )
        )
        SupportingText(
            stringResource(
                R.string.places_capacity,
                Formatter.formatShortFileSize(context, facts.freeBytes),
                Formatter.formatShortFileSize(context, facts.totalRamBytes),
            )
        )
        val waiting = OfflineMapEligibility.waiting(facts, OfflineMapCatalog.World.bytes, true)
        if (waiting != null) SupportingText(stringResource(statusResource(waiting)))
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onReview, modifier = Modifier.testTag("places-world")) {
            Text(stringResource(R.string.places_world_review))
        }
    }
}

/** The error banner: errorContainer with its matching content color. */
@Composable
internal fun PlacesErrorBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Text(
            stringResource(R.string.places_error),
            modifier = Modifier.padding(GallerySpacing.Lg).testTag("places-error"),
        )
    }
}

/** Plain totals: photos with a location, plus how many could not be read once the search has finished. */
@Composable
internal fun locationStatusText(running: Boolean, located: Int, unread: Int): String {
    val count = pluralStringResource(R.plurals.places_location_count, located, located)
    if (running || unread <= 0) return count
    return count + " · " + pluralStringResource(R.plurals.places_location_unread, unread, unread)
}
