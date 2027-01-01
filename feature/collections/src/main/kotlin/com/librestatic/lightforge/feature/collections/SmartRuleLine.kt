package com.librestatic.lightforge.feature.collections

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource

/** What a smart album collects, in one quiet line. Rules that were left open are not mentioned. */
@Composable
internal fun SmartRuleLine(
    kind: String,
    minMinutes: Int?,
    topic: String?,
    person: String?,
    year: Int?,
    thisMonth: Boolean,
    favoritesOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val parts = listOfNotNull(
        kind,
        minMinutes?.let { stringResource(R.string.smart_min_duration_value, it) },
        topic,
        person,
        year?.toString(),
        if (thisMonth) stringResource(R.string.smart_this_month) else null,
        if (favoritesOnly) stringResource(R.string.smart_favorites) else null,
    )
    Text(
        parts.joinToString(" · "),
        modifier.testTag("smart-rule-line"),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
