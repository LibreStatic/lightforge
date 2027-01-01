package com.librestatic.lightforge.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion

private class FixGroup(val title: Int, val icon: ImageVector, val fixes: Array<String>)

@Composable
internal fun ReleaseFixes() {
    val groups = listOf(
        FixGroup(R.string.news_group_library, Icons.Outlined.PhotoLibrary, stringArrayResource(R.array.news_fixes_library)),
        FixGroup(R.string.news_group_photo, Icons.Outlined.Brush, stringArrayResource(R.array.news_fixes_photo)),
        FixGroup(R.string.news_group_video, Icons.Outlined.Movie, stringArrayResource(R.array.news_fixes_video)),
        FixGroup(R.string.news_group_viewer, Icons.Outlined.Image, stringArrayResource(R.array.news_fixes_viewer)),
        FixGroup(R.string.news_group_large, Icons.Outlined.FormatSize, stringArrayResource(R.array.news_fixes_large)),
    ).filter { it.fixes.isNotEmpty() }
    val total = groups.sumOf { it.fixes.size }
    val reduced = rememberGalleryReducedMotion()
    Text(stringResource(R.string.news_fixes), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    Text(
        pluralStringResource(R.plurals.news_total, total, total),
        Modifier.padding(top = 2.dp, bottom = 14.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEachIndexed { index, group ->
            key(group.title) { FixCard(group, index == 0, reduced) }
        }
    }
}

@Composable
private fun FixCard(group: FixGroup, initiallyOpen: Boolean, reduced: Boolean) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val state = stringResource(if (open) R.string.news_expanded else R.string.news_collapsed)
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .semantics { stateDescription = state }
                    .clickable(role = Role.Button) { open = !open }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(group.icon, null, Modifier.size(20.dp), tint = colors.primary)
                Text(stringResource(group.title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Box(
                    Modifier.background(colors.secondaryContainer, CircleShape).sizeIn(minWidth = 24.dp, minHeight = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(group.fixes.size.toString(), Modifier.padding(horizontal = 6.dp),
                        color = colors.onSecondaryContainer, style = MaterialTheme.typography.labelMedium)
                }
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            AnimatedVisibility(
                visible = open,
                enter = if (reduced) EnterTransition.None else expandVertically(tween(200), expandFrom = Alignment.Top),
                exit = if (reduced) ExitTransition.None else shrinkVertically(tween(160), shrinkTowards = Alignment.Top),
            ) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                    group.fixes.forEachIndexed { index, fix ->
                        if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = colors.outlineVariant)
                        Text(fix, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
