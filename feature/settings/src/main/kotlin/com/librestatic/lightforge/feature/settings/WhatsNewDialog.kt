package com.librestatic.lightforge.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.librestatic.lightforge.core.designsystem.verticalScrollCue

@Composable
fun WhatsNewDialog(onClose: (neverAgain: Boolean) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var never by rememberSaveable { mutableStateOf(false) }
    val last = Highlight.entries.size
    val close = { onClose(never) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Measured where the dialog is drawn, so folding, rotating and split screen are all followed.
        BoxWithConstraints {
            val window = NewsWindow(maxWidth, maxHeight)
            Surface(
                modifier = Modifier.padding(window.margin).widthIn(max = window.cardWidth).fillMaxWidth().testTag("release-news"),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                // The card is as tall on every page, so nothing moves between them.
                Column(Modifier.padding(horizontal = 20.dp, vertical = if (window.snug) 8.dp else 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            // Holds the room of the longest count, which may wrap where the first pages do not.
                            Text(
                                stringResource(R.string.news_header, last + 1, last + 1),
                                Modifier.alpha(0f).clearAndSetSemantics {},
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(stringResource(R.string.news_header, page + 1, last + 1), style = MaterialTheme.typography.titleSmall)
                        }
                        TextButton(onClick = close) { Text(stringResource(R.string.news_skip)) }
                    }
                    ProgressBar((page + 1f) / (last + 1), Modifier.padding(bottom = if (window.snug) 8.dp else 16.dp))
                    // Takes the height of the tallest page, or what the header and the buttons leave if that is less.
                    NewsPageArea(window, Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        key(page) {
                            val scroll = rememberScrollState()
                            BoxWithConstraints {
                                val height = maxHeight
                                Column(
                                    Modifier.testTag("release-body").fillMaxSize()
                                        .verticalScrollCue(scroll).verticalScroll(scroll).padding(end = PageEndPadding),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    val feature = Highlight.entries.getOrNull(page)
                                    if (feature != null) {
                                        NewsFeaturePage(feature, window, height)
                                    } else {
                                        // Lines as long as the whole wide card are tiring to read.
                                        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()) { ReleaseFixes() }
                                    }
                                }
                            }
                        }
                    }
                    if (!window.short) Spacer(Modifier.height(8.dp))
                    NewsFooterRow(
                        never = {
                            Row(
                                Modifier.testTag("release-never").toggleable(never, role = Role.Checkbox) { never = it },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val space = if (window.snug) 8.dp else 14.dp
                                Checkbox(never, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp, top = space, bottom = space))
                                Text(stringResource(R.string.news_never), style = MaterialTheme.typography.bodyMedium)
                            }
                        },
                        back = { TextButton(onClick = { page-- }) { Text(stringResource(R.string.news_back)) } },
                        showBack = page > 0,
                        next = {
                            // One width for its three labels, so its edges stay where they are.
                            val measurer = rememberTextMeasurer()
                            val style = MaterialTheme.typography.labelLarge
                            val labels = listOf(R.string.news_next, R.string.news_fixes_action, R.string.news_done)
                                .map { stringResource(it) }
                            val widest = with(LocalDensity.current) { labels.maxOf { measurer.measure(it, style).size.width }.toDp() }
                            Button(
                                onClick = { if (page == last) close() else page++ },
                                modifier = Modifier.widthIn(min = widest + 48.dp),
                            ) {
                                Text(stringResource(when (page) {
                                    last -> R.string.news_done
                                    last - 1 -> R.string.news_fixes_action
                                    else -> R.string.news_next
                                }))
                            }
                        },
                    )
                }
            }
        }
    }
}

/** One bar for the whole run: a segment per page stops being readable with this many pages. */
@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.small
    Box(modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceVariant, shape)) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(MaterialTheme.colorScheme.primary, shape))
    }
}
