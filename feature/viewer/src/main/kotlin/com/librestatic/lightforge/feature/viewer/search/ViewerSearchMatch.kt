package com.librestatic.lightforge.feature.viewer.search

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.feature.viewer.R

/** The text of the open photo that made it a search result, with the matched ranges of [snippet]. */
data class ViewerSearchMatch(val snippet: String, val highlights: List<IntRange>)

/** A dismissible strip above the viewer actions that shows [match]'s snippet with the matched words highlighted. */
@Composable
internal fun ViewerSearchMatchChip(match: ViewerSearchMatch, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val oneLine = match.snippet.replace('\n', ' ')
    val text = buildAnnotatedString {
        var at = 0
        match.highlights.filter { it.last < oneLine.length }.forEach { range ->
            append(oneLine.substring(at, range.first))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = scheme.tertiaryContainer, color = scheme.onTertiaryContainer)) {
                append(oneLine.substring(range.first, range.last + 1))
            }
            at = range.last + 1
        }
        append(oneLine.substring(at))
    }
    val description = stringResource(R.string.viewer_search_match_description, oneLine)
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = scheme.secondaryContainer,
        contentColor = scheme.onSecondaryContainer,
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TextFields, contentDescription = null, Modifier.size(18.dp))
            Text(
                text,
                Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp).semantics { contentDescription = description },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.viewer_search_match_dismiss), Modifier.size(18.dp))
            }
        }
    }
}
