package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchMatchReason.Kind

internal fun Kind.icon(): ImageVector = when (this) {
    Kind.Person -> Icons.Outlined.Person
    Kind.Place -> Icons.Outlined.Place
    Kind.Date -> Icons.Outlined.CalendarMonth
    Kind.Qr -> Icons.Outlined.QrCode2
    Kind.Tag -> Icons.Outlined.Label
    Kind.Description -> Icons.Outlined.Description
    Kind.Rating -> Icons.Outlined.Star
    Kind.Ocr -> Icons.Outlined.TextFields
    Kind.Name -> Icons.Outlined.Image
    Kind.Album -> Icons.Outlined.PhotoAlbum
    Kind.Folder -> Icons.Outlined.Folder
    Kind.Semantic -> Icons.Outlined.AutoAwesome
}

@Composable
internal fun Kind.label(): String = stringResource(
    when (this) {
        Kind.Person -> R.string.search_reason_person
        Kind.Place -> R.string.search_reason_place
        Kind.Date -> R.string.search_reason_date
        Kind.Qr -> R.string.search_reason_qr
        Kind.Tag -> R.string.search_reason_tag
        Kind.Description -> R.string.search_reason_description
        Kind.Rating -> R.string.search_reason_rating
        Kind.Ocr -> R.string.search_reason_ocr
        Kind.Name -> R.string.search_reason_name
        Kind.Album -> R.string.search_reason_album
        Kind.Folder -> R.string.search_reason_folder
        Kind.Semantic -> R.string.search_reason_semantic
    },
)

/** All the reasons of a hit as one sentence for the tile's accessibility description; null when it has none. */
@Composable
internal fun List<SearchMatchReason>.describe(): String? {
    if (isEmpty()) return null
    val labels = map { it.kind.label() }
    return stringResource(R.string.search_result_reasons, labels.joinToString())
}

/** The strongest reason as a small icon on the thumbnail; the label is spoken through the tile's description. */
@Composable
internal fun ReasonBadge(kind: Kind, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Icon(kind.icon(), contentDescription = null, Modifier.padding(4.dp).size(14.dp))
    }
}

/** The OCR text around the match, the matched words in bold on a tertiary container. */
@Composable
internal fun ReasonSnippet(full: SearchMatchReason, modifier: Modifier = Modifier) {
    val reason = full.windowed()
    val snippet = reason.snippet ?: return
    val scheme = MaterialTheme.colorScheme
    val text = buildAnnotatedString {
        val oneLine = snippet.replace('\n', ' ')
        var at = 0
        reason.highlights.filter { it.last < oneLine.length }.forEach { range ->
            append(oneLine.substring(at, range.first))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = scheme.tertiaryContainer, color = scheme.onTertiaryContainer)) {
                append(oneLine.substring(range.first, range.last + 1))
            }
            at = range.last + 1
        }
        append(oneLine.substring(at))
    }
    Row(modifier, verticalAlignment = Alignment.Top) {
        Icon(Kind.Ocr.icon(), contentDescription = null, Modifier.padding(top = 2.dp, end = 4.dp).size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
