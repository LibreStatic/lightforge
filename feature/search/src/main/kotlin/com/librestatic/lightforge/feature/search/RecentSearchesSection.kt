package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryIcons


@Composable
private fun recentLabel(query: String, suggestions: com.librestatic.lightforge.core.search.SearchSuggestions?): String =
    when {
        query == "type:raw" -> stringResource(R.string.search_raw)
        query == "type:selfie" -> stringResource(R.string.search_selfies)
        query.startsWith("person:") -> suggestions?.people?.firstOrNull { it.query == query }?.name
            ?: stringResource(R.string.search_people)
        else -> query
    }

/**
 * Recent searches above the discovery shortcuts: tap runs one, the x removes one, long press asks
 * before removing, Clear all empties the list. Renders nothing when [items] is empty.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecentSearches(
    items: List<String>,
    onRun: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
    suggestions: com.librestatic.lightforge.core.search.SearchSuggestions? = null,
) {
    if (items.isEmpty()) return
    var pendingRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    val haptics = LocalHapticFeedback.current
    Column(modifier.fillMaxWidth().testTag("search-recent"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.search_recent),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onClearAll, modifier = Modifier.testTag("search-recent-clear")) {
                Text(stringResource(R.string.search_recent_clear))
            }
        }
        items.forEach { query ->
            val label = recentLabel(query, suggestions)
            val removeLabel = stringResource(R.string.search_recent_remove)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .combinedClickable(
                        onClick = { onRun(query) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            pendingRemoval = query
                        },
                        onLongClickLabel = removeLabel,
                    )
                    .semantics { customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove(query); true }) }
                    .testTag("search-recent-item"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(GalleryIcons.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                GalleryExpressiveIconButton(onClick = { onRemove(query) }) {
                    Icon(
                        GalleryIcons.Close,
                        contentDescription = stringResource(R.string.search_recent_remove_named, label),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    pendingRemoval?.let { query ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.search_recent_remove_title)) },
            text = { Text(recentLabel(query, suggestions)) },
            confirmButton = {
                TextButton(onClick = { onRemove(query); pendingRemoval = null }) {
                    Text(stringResource(R.string.search_recent_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.search_cancel)) }
            },
        )
    }
}
