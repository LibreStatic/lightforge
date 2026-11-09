package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.DateEditMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private const val PreviewLimit = 3

/** "Edit date and time": shifts or sets the capture date of [items]; [onApply] gets the chosen mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateEditSheet(
    items: List<DateEditSheetItem>,
    zone: ZoneId,
    onApply: (DateEditMode) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, modifier = modifier) {
        DateEditSheetContent(items = items, zone = zone, onApply = onApply, onDismiss = onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateEditSheetContent(
    items: List<DateEditSheetItem>,
    zone: ZoneId,
    onApply: (DateEditMode) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: Int = 0,
) {
    val locale = LocalConfiguration.current.locales[0]
    val editable = remember(items) { editableItems(items) }
    val earliest = remember(editable) { editable.minOfOrNull { it.originalMillis } }
    val seed = remember(earliest, zone) {
        Instant.ofEpochMilli(earliest ?: 0L).atZone(zone).toLocalDateTime()
    }

    var tab by remember { mutableIntStateOf(initialTab) }
    var days by remember { mutableStateOf("0") }
    var hours by remember { mutableStateOf("0") }
    var minutes by remember { mutableStateOf("0") }
    var date by remember(seed) { mutableStateOf(seed.toLocalDate()) }
    val timeState = rememberTimePickerState(seed.hour, seed.minute, is24Hour = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current))
    var keepOrder by remember { mutableStateOf(true) }

    val mode: DateEditMode? = if (tab == 0) {
        shiftMode(days, hours, minutes)
    } else {
        setExactMode(date, LocalTime.of(timeState.hour, timeState.minute), zone, keepOrder)
    }
    val preview = remember(items, mode, zone) { mode?.let { previewRows(items, it, zone) } ?: DateEditPreview.Invalid }
    val canApply = mode != null && editable.isNotEmpty() && preview is DateEditPreview.Rows

    Column(modifier.fillMaxWidth().testTag("date_edit")) {
        Text(
            if (items.size == 1) stringResource(R.string.date_edit_title)
            else pluralStringResource(R.plurals.date_edit_title_items, items.size, items.size),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
        )
        SecondaryTabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 12.dp)) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.date_edit_tab_shift)) },
                modifier = Modifier.testTag("date_edit_tab_shift"))
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.date_edit_tab_set)) },
                modifier = Modifier.testTag("date_edit_tab_set"))
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tab == 0) {
                SignedStepper(stringResource(R.string.date_edit_days), days, { days = it }, "date_edit_days")
                SignedStepper(stringResource(R.string.date_edit_hours), hours, { hours = it }, "date_edit_hours")
                SignedStepper(stringResource(R.string.date_edit_minutes), minutes, { minutes = it }, "date_edit_minutes")
                Text(
                    stringResource(R.string.date_edit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                DateField(date, locale, onPick = { date = it })
                Text(stringResource(R.string.date_edit_time), style = MaterialTheme.typography.labelLarge)
                TimeInput(timeState, modifier = Modifier.testTag("date_edit_time"))
                if (editable.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text(stringResource(R.string.date_edit_keep), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.date_edit_keep_s),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = keepOrder, onCheckedChange = { keepOrder = it }, modifier = Modifier.testTag("date_edit_keep_order"))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PreviewSection(items, preview, zone, locale)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("date_edit_cancel")) {
                Text(stringResource(R.string.date_edit_cancel))
            }
            Button(
                onClick = { mode?.let(onApply) },
                enabled = canApply,
                modifier = Modifier.testTag("date_edit_apply"),
            ) { Text(stringResource(R.string.date_edit_apply)) }
        }
    }
}

@Composable
private fun SignedStepper(label: String, value: String, onChange: (String) -> Unit, tag: String) {
    val inc = stringResource(R.string.date_edit_inc, label)
    val dec = stringResource(R.string.date_edit_dec, label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onChange(stepSignedField(value, -1)) }, modifier = Modifier.semantics { contentDescription = dec }.testTag("${tag}_dec")) {
            Text("−")
        }
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(sanitizeSignedInput(it)) },
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f).testTag(tag),
        )
        OutlinedButton(onClick = { onChange(stepSignedField(value, 1)) }, modifier = Modifier.semantics { contentDescription = inc }.testTag("${tag}_inc")) {
            Text("+")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(date: LocalDate, locale: Locale, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    Text(stringResource(R.string.date_edit_date), style = MaterialTheme.typography.labelLarge)
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().testTag("date_edit_date")) {
        Text(formatter.format(date))
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text(stringResource(R.string.date_edit_apply)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.date_edit_cancel)) } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun PreviewSection(items: List<DateEditSheetItem>, preview: DateEditPreview, zone: ZoneId, locale: Locale) {
    val formatter = remember(locale, zone) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone)
    }
    fun format(millis: Long) = formatter.format(Instant.ofEpochMilli(millis))
    Text(stringResource(R.string.date_edit_preview), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    val indexOnly = items.count { it.note == DateEditItemNote.IndexOnly }
    val skipped = items.count { it.note == DateEditItemNote.WillSkip }
    if (indexOnly > 0) SummaryLine(pluralStringResource(R.plurals.date_edit_summary_index_only, indexOnly, indexOnly))
    if (skipped > 0) SummaryLine(pluralStringResource(R.plurals.date_edit_summary_skipped, skipped, skipped))
    when (preview) {
        DateEditPreview.Invalid -> Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().testTag("date_edit_error"),
        ) {
            Text(stringResource(R.string.date_edit_invalid), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
        }
        is DateEditPreview.Rows -> {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    preview.rows.take(PreviewLimit).forEach { row ->
                        Column {
                            Text(row.item.title, style = MaterialTheme.typography.labelLarge)
                            val before = format(row.item.originalMillis)
                            if (row.newMillis == null) {
                                Text("$before · ${stringResource(R.string.date_edit_not_changed)}", style = MaterialTheme.typography.bodyMedium)
                            } else {
                                val after = format(row.newMillis)
                                val description = stringResource(R.string.date_edit_arrow, before, after)
                                Text("$before → $after", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { contentDescription = description })
                            }
                            val note = when (row.item.note) {
                                DateEditItemNote.IndexOnly -> R.string.date_edit_n_idx
                                DateEditItemNote.PrivateAlbum -> R.string.date_edit_n_priv
                                else -> null
                            }
                            if (note != null) {
                                Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    val more = preview.rows.size - PreviewLimit
                    if (more > 0) {
                        Text(pluralStringResource(R.plurals.date_edit_more, more, more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryLine(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
