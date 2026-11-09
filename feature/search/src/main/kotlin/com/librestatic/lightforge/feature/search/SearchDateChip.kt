package com.librestatic.lightforge.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.search.DateChip
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The interpreted range of [chip] in [locale]'s own words and order: a year ("2019"), a month ("March 2024"),
 * a day ("June 5, 2023") or a "start – end" range. Whole-year and whole-month ranges are collapsed so
 * "summer 2023" reads as the three months it covers rather than as two dates.
 */
fun dateChipLabel(chip: DateChip, locale: Locale): String {
    val from = chip.fromDate
    val to = chip.toDateInclusive
    val year = DateTimeFormatter.ofPattern("yyyy", locale)
    val month = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val shortMonth = DateTimeFormatter.ofPattern("LLL yyyy", locale)
    val day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    fun LocalDate.isMonthStart() = dayOfMonth == 1
    fun LocalDate.isMonthEnd() = plusDays(1).dayOfMonth == 1
    return when {
        from == to -> from.format(day)
        from.dayOfYear == 1 && to == from.withDayOfYear(from.lengthOfYear()) -> from.format(year)
        from.isMonthStart() && to.isMonthEnd() && from.year == to.year && from.month == to.month -> from.format(month)
        from.isMonthStart() && to.isMonthEnd() -> "${from.format(shortMonth)} – ${to.format(shortMonth)}"
        else -> "${from.format(day)} – ${to.format(day)}"
    }.replaceFirstChar { it.titlecase(locale) }
}

/** The removable chip showing how a date expression in the query was read; [onRemove] drops its words. */
@Composable
internal fun SearchDateChipRow(chip: DateChip, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    @Suppress("DEPRECATION")
    val locale = LocalConfiguration.current.locales[0]
    val label = dateChipLabel(chip, locale)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InputChip(
            selected = true,
            onClick = onRemove,
            label = { Text(label) },
            leadingIcon = { Icon(GalleryIcons.CalendarMonth, contentDescription = null, Modifier.size(InputChipDefaults.IconSize)) },
            trailingIcon = {
                Icon(
                    GalleryIcons.Close,
                    contentDescription = stringResource(R.string.search_date_remove, label),
                    modifier = Modifier.size(InputChipDefaults.IconSize),
                )
            },
            colors = InputChipDefaults.inputChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            modifier = Modifier.testTag("search-date-chip"),
        )
    }
}
