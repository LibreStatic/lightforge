package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.lazy.rememberLazyListState
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.search.TypeSuggestion
import com.librestatic.lightforge.core.search.TypeSuggestionKind

/** One tappable suggestion chip; [label] is already localized or comes from the data. */
internal class SuggestionChip(val label: String, val onClick: () -> Unit)

/** One person-style card: an icon above a label. */
internal class SuggestionCard(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** The localized label of a content type chip. */
@Composable
internal fun typeSuggestionLabel(type: TypeSuggestion): String = stringResource(
    when (type.kind) {
        TypeSuggestionKind.Screenshots -> R.string.search_screenshots
        TypeSuggestionKind.Selfies -> R.string.search_selfies
        TypeSuggestionKind.Videos -> R.string.search_video
        TypeSuggestionKind.Camera -> R.string.search_camera
        TypeSuggestionKind.Raw -> R.string.search_raw
        TypeSuggestionKind.Documents -> R.string.search_documents
    },
)

/**
 * Whether the top preset chip for [presetLabelRes] duplicates a content-type suggestion and should
 * be left out. Photos has no content-type twin and always stays.
 */
internal fun presetDuplicatesType(presetLabelRes: Int, types: List<TypeSuggestion>): Boolean =
    types.any { type ->
        (type.kind == TypeSuggestionKind.Videos && presetLabelRes == R.string.search_videos) ||
            (type.kind == TypeSuggestionKind.Documents && presetLabelRes == R.string.search_documents)
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SuggestionChipRow(chips: List<SuggestionChip>, icon: ImageVector?, wrap: Boolean) {
    val chip: @Composable (SuggestionChip) -> Unit = { suggestion ->
        AssistChip(
            onClick = suggestion.onClick,
            label = { Text(suggestion.label) },
            leadingIcon = icon?.let { vector -> { Icon(vector, contentDescription = null) } },
        )
    }
    if (wrap) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { chips.forEach { chip(it) } }
    } else {
        val rowState = rememberLazyListState()
        LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 16.dp)) {
            items(chips) { chip(it) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SuggestionCardRow(cards: List<SuggestionCard>, wrap: Boolean) {
    val entry: @Composable (SuggestionCard) -> Unit = { card ->
        Card(onClick = card.onClick) {
            Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.extraLarge),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(card.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Text(card.label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (wrap) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { cards.forEach { entry(it) } }
    } else {
        val rowState = rememberLazyListState()
        LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 16.dp)) {
            items(cards) { entry(it) }
        }
    }
}
