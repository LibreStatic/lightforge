package com.librestatic.lightforge.feature.photoeditor

import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing

internal fun PhotoToolDestination.searchKey(): String =
    listOfNotNull(tool.name.lowercase(), adjustTile?.token, cropTool?.token, looksTab?.name?.lowercase(), drawTool?.token).joinToString("-")

/** A text field over the tools that filters every tool by its localized name; a tap on a result opens it. */
@Composable
internal fun PhotoToolSearchPanel(
    entries: List<PhotoToolEntry>,
    onSelect: (PhotoToolDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val labels = entries.associateWith { stringResource(it.labelRes) }
    val results = filterToolEntries(entries, query) { labels.getValue(it) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        modifier.fillMaxWidth().padding(GallerySpacing.Sm).testTag("photo-tool-search-sheet"),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.photo_editor_search_tools)) },
            leadingIcon = { Icon(GalleryIcons.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.photo_editor_search_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("photo-tool-search-field"),
        )
        if (results.isEmpty()) {
            GalleryInlineEmpty(
                stringResource(R.string.photo_editor_search_empty, query.trim()),
                icon = GalleryIcons.Search,
            )
        } else {
            LazyColumn(Modifier.weight(1f, fill = false).testTag("photo-tool-search-results")) {
                items(results, key = { it.destination.searchKey() }) { entry ->
                    ListItem(
                        headlineContent = { Text(labels.getValue(entry)) },
                        leadingContent = { Icon(entry.icon, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .testTag("photo-tool-result-${entry.destination.searchKey()}")
                            .clickable { onSelect(entry.destination) },
                    )
                }
            }
        }
    }
}
