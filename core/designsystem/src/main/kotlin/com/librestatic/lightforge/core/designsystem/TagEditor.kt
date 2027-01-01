package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import java.util.Locale

private val CombiningMarks = Regex("\\p{M}+")
private val Whitespace = Regex("\\s+")

/**
 * Lower-case, diacritic-free, whitespace-collapsed form of a tag, the same comparison key the library
 * database stores (`normalizeMediaTag`), so applied tags and suggestions match the way storage does.
 * Must stay identical to it (this module cannot depend on core/database); TagKeyAgreementTest in :app pins both.
 */
fun tagKey(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(CombiningMarks, "")
    .lowercase(Locale.ROOT)
    .replace(Whitespace, " ")
    .trim()

/** Splits typed text at commas into trimmed, non-blank tags. */
fun parseTagInput(text: String): List<String> = text.split(',', ';', '\n').map { it.trim() }.filter { tagKey(it).isNotEmpty() }

/**
 * Autocomplete: the [available] tags (most used first) whose key starts with what is typed, leaving out the
 * [applied] ones and duplicates. Nothing is suggested for blank input.
 */
fun tagSuggestions(query: String, available: List<String>, applied: Collection<String>, limit: Int = 6): List<String> {
    val typed = tagKey(query.substringAfterLast(','))
    if (typed.isEmpty()) return emptyList()
    val taken = applied.mapTo(HashSet(), ::tagKey)
    val seen = HashSet<String>()
    return available.asSequence()
        .filter { candidate ->
            val key = tagKey(candidate)
            key.startsWith(typed) && key != typed && key !in taken && seen.add(key)
        }
        .take(limit)
        .toList()
}

/**
 * Removable tag chips and a text field that adds tags (Done, a comma, or the add button), with autocomplete
 * suggestions from [available] shown as chips under the field.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagChipsEditor(
    tags: List<String>,
    available: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    label: String,
    addLabel: String,
    /** Accessibility label of a chip, a format with one `%1$s` for the tag ("Remove tag %1$s"). */
    removeDescriptionFormat: String,
    modifier: Modifier = Modifier,
    emptyText: String? = null,
    testTagPrefix: String = "tag",
    /** Focused when set, so a host that opens the editor on demand can put the cursor in the field. */
    focusRequester: FocusRequester? = null,
    /** With [onDone], an end-aligned button that commits the typed draft and then calls [onDone]. */
    doneLabel: String? = null,
    /** Also called when the keyboard's Done key is pressed on an empty draft. */
    onDone: (() -> Unit)? = null,
) {
    var draft by remember { mutableStateOf("") }
    fun commit(text: String) {
        val parsed = parseTagInput(text)
        if (parsed.isEmpty()) return
        val taken = tags.mapTo(HashSet(), ::tagKey)
        parsed.filter { taken.add(tagKey(it)) }.forEach(onAdd)
        draft = ""
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tags.isEmpty()) {
            if (emptyText != null) Text(emptyText, style = MaterialTheme.typography.bodyMedium)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tags.forEach { tag ->
                    InputChip(
                        selected = false,
                        onClick = { onRemove(tag) },
                        label = { Text(tag) },
                        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier
                            .testTag("$testTagPrefix-chip-$tag")
                            .semantics {
                            contentDescription = String.format(Locale.getDefault(), removeDescriptionFormat, tag)
                            role = Role.Button
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { value -> if (value.endsWith(',')) commit(value) else draft = value },
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = { if (onDone != null && tagKey(draft).isEmpty()) onDone() else commit(draft) },
            ),
            trailingIcon = {
                IconButton(onClick = { commit(draft) }, enabled = tagKey(draft).isNotEmpty()) {
                    Icon(Icons.Rounded.Add, contentDescription = addLabel)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .testTag("$testTagPrefix-input"),
        )
        val suggestions = tagSuggestions(draft, available, tags)
        if (suggestions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                suggestions.forEach { suggestion ->
                    SuggestionChip(
                        onClick = { commit(suggestion) },
                        label = { Text(suggestion) },
                        modifier = Modifier.testTag("$testTagPrefix-suggestion-$suggestion"),
                    )
                }
            }
        }
        if (onDone != null && doneLabel != null) {
            TextButton(
                onClick = {
                    commit(draft)
                    onDone()
                },
                modifier = Modifier.align(Alignment.End).testTag("$testTagPrefix-done"),
            ) { Text(doneLabel) }
        }
    }
}
