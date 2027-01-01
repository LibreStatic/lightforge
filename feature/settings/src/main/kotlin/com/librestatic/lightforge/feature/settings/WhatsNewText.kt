package com.librestatic.lightforge.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

private const val NoBreakSpace = '\u00A0'

/** Invisible and silent; as the text under an icon it also forbids a line break next to it. */
private const val WordJoiner = "\u2060"

/** Longer control names may wrap between their words; shorter ones stay on one line. */
private const val UnbrokenLabel = 22

/** Title, one lead sentence and up to three action rows. */
@Composable
internal fun NewsPageText(feature: Highlight, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(feature.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        NewsText(stringResource(feature.lead), MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(2.dp))
        stringArrayResource(feature.rows).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "•",
                    Modifier.clearAndSetSemantics {},
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                NewsText(row, MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** One marked up string. Icons grow with the text, take its colour and are skipped by screen readers. */
@Composable
internal fun NewsText(markup: String, style: TextStyle, modifier: Modifier = Modifier) {
    val spans = parseNewsMarkup(markup)
    val labels = spans.filterIsInstance<NewsSpan.Control>().associate { span ->
        val control = NewsControl.byKey.getValue(span.key)
        span.key to (control.label?.let { stringResource(it) } ?: span.label.orEmpty())
    }
    val icons = mutableMapOf<String, InlineTextContent>()
    val text = buildAnnotatedString {
        spans.forEach { span ->
            when (span) {
                is NewsSpan.Words -> {
                    // A path separator stays with the name before it.
                    val words = span.text.replace(" ›", "$NoBreakSpace›")
                    if (span.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words) } else append(words)
                }
                is NewsSpan.Control -> {
                    NewsControl.byKey.getValue(span.key).icon?.let { icon ->
                        icons[span.key] = InlineTextContent(
                            Placeholder(1.15.em, 1.15.em, PlaceholderVerticalAlign.TextCenter),
                        ) { Icon(icon(), contentDescription = null, Modifier.fillMaxSize()) }
                        appendInlineContent(span.key, WordJoiner)
                        append(NoBreakSpace)
                    }
                    val label = labels.getValue(span.key)
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(if (label.length <= UnbrokenLabel) label.replace(' ', NoBreakSpace) else label)
                    }
                }
            }
        }
    }
    Text(text, modifier, style = style, inlineContent = icons)
}
