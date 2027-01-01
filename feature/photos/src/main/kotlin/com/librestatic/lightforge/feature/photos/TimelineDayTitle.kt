package com.librestatic.lightforge.feature.photos

import android.text.format.DateFormat
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.EnumMap
import java.util.Locale

/** Ways to write a day, from the most to the least room they need. [skeleton] null stands for the locale's medium date. */
internal enum class DayForm(val skeleton: String?) {
    Weekday("EEEE"),
    ShortWeekday("EEE"),
    WithYear(null),
    NumericWithYear("yyMd"),
    DayAndMonth("MMMd"),
    Numeric("Md"),
    DayOnly("d"),
}

/**
 * Chooses how to write a day so that it is never cut. A form is used only when it fits for every month (or every
 * weekday), so days with the same room read alike instead of "1 May 2025" next to "28/9/25".
 */
internal class DayTitleText(
    private val locale: Locale,
    private val todayWord: String,
    private val yesterdayWord: String,
    private val bestPattern: (String) -> String,
    private val widthOf: (String) -> Float,
) {
    private val widest = EnumMap<DayForm, Float>(DayForm::class.java)

    fun textFor(date: LocalDate, today: LocalDate, room: Float): String {
        val label = relativeDayLabel(date, today)
        val word = when (label) {
            DayLabel.Today -> todayWord
            DayLabel.Yesterday -> yesterdayWord
            else -> null
        }
        if (word != null && widthOf(word) <= room) return word
        val forms = when {
            label is DayLabel.Weekday -> WeekdayForms
            label is DayLabel.Date && label.includeYear -> YearForms
            else -> DateForms
        }
        return write(date, forms.firstOrNull { widthOf(it) <= room } ?: forms.last())
    }

    /** Room the widest date of [form] needs. */
    fun widthOf(form: DayForm): Float = widest.getOrPut(form) {
        val samples = if (form == DayForm.Weekday || form == DayForm.ShortWeekday) {
            DayOfWeek.entries.map { SampleDay.with(it) }
        } else {
            (1..12).map(SampleDay::withMonth)
        }
        samples.maxOf { widthOf(write(it, form)) }
    }

    private fun write(date: LocalDate, form: DayForm): String {
        val medium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val formatter = when (form.skeleton) {
            null -> medium
            "d" -> DateTimeFormatter.ofPattern("d", locale)
            else -> runCatching { DateTimeFormatter.ofPattern(bestPattern(form.skeleton), locale) }.getOrDefault(medium)
        }
        return capitalizeForDisplay(date.format(formatter), locale)
    }

    /** The whole date, for screen readers: a short title says little on its own. */
    fun spoken(date: LocalDate, today: LocalDate): String {
        val full = capitalizeForDisplay(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)), locale)
        return when (relativeDayLabel(date, today)) {
            DayLabel.Today -> "$todayWord, $full"
            DayLabel.Yesterday -> "$yesterdayWord, $full"
            else -> full
        }
    }

    private companion object {
        /** A two-digit day in a year with nothing special about it. */
        val SampleDay: LocalDate = LocalDate.of(2028, 1, 28)
        val DateForms = listOf(DayForm.DayAndMonth, DayForm.Numeric, DayForm.DayOnly)
        val YearForms = listOf(DayForm.WithYear, DayForm.NumericWithYear) + DateForms
        val WeekdayForms = listOf(DayForm.Weekday, DayForm.ShortWeekday) + DateForms
    }
}

/** How the day titles of one grid look: the narrower its columns, the smaller the text, the same for every title. */
internal class DayTitleLook(
    val text: DayTitleText,
    val style: TextStyle,
    val countStyle: TextStyle,
    /** Small room at the start, so a title does not touch the edge of the screen or the title before it. */
    val inset: Dp,
    private val measurer: TextMeasurer,
) {
    fun countWidth(count: String): Float = measurer.measure(count, countStyle, softWrap = false, maxLines = 1).size.width.toFloat()
    fun dateWidth(date: String): Float = measurer.measure(date, style, softWrap = false, maxLines = 1).size.width.toFloat()
}

@Composable
internal fun rememberDayTitleLook(cell: Dp): DayTitleLook {
    val locale = LocalConfiguration.current.locales[0]
    val type = MaterialTheme.typography
    val (style, countStyle, inset) = when {
        cell >= 120.dp -> Triple(type.titleMedium, type.labelLarge, GallerySpacing.Sm)
        cell >= 60.dp -> Triple(type.titleSmall, type.labelMedium, GallerySpacing.Xs)
        cell >= 40.dp -> Triple(type.labelMedium, type.labelSmall, 2.dp)
        else -> Triple(type.labelSmall, type.labelSmall, 0.dp)
    }
    val today = stringResource(R.string.timeline_day_today)
    val yesterday = stringResource(R.string.timeline_day_yesterday)
    val measurer = rememberTextMeasurer(cacheSize = 32)
    return remember(locale, style, countStyle, today, yesterday, measurer) {
        val text = DayTitleText(locale, today, yesterday, { DateFormat.getBestDateTimePattern(locale, it) }) {
            measurer.measure(it, style, softWrap = false, maxLines = 1).size.width.toFloat()
        }
        DayTitleLook(text, style, countStyle, inset, measurer)
    }
}

/** What the menu of a day can do; a null action hides its entry. */
internal class DayMenuActions(
    val onSelect: (() -> Unit)?,
    val onShare: (() -> Unit)?,
    val onCreateMemory: (() -> Unit)?,
)

/**
 * The title of a day, above its first photo and at most [room] pixels wide. There is no room for buttons in a
 * narrow one, so the title itself opens the day's menu, or picks the whole day while selecting (then the menu is a
 * long press away). The count shows only when it fits next to the date.
 */
@Composable
internal fun TimelineDayTitle(
    epochDay: Long,
    look: DayTitleLook,
    room: Float,
    count: Int?,
    showCount: Boolean,
    modifier: Modifier = Modifier,
    groupSelected: Boolean = false,
    onToggleGroup: (() -> Unit)? = null,
    menu: DayMenuActions? = null,
) {
    val date = LocalDate.ofEpochDay(epochDay)
    val now = LocalDate.now()
    val density = LocalDensity.current
    val available = with(density) { room - look.inset.toPx() }
    val mark = with(density) { (MarkSize + MarkGap).toPx() }
    // The mark gives way before the date does; the color still tells a picked day apart.
    val showMark = onToggleGroup != null && look.text.widthOf(DayForm.Numeric) + mark <= available
    val forDate = if (showMark) available - mark else available
    val title = remember(look, epochDay, now, forDate) { look.text.textFor(date, now, forDate) }
    val spokenCount = count?.let { pluralStringResource(R.plurals.timeline_group_count, it, it) }
    val countText = spokenCount?.takeIf { showCount }?.let { " · $it" }
    val left = remember(look, title, countText, forDate) {
        forDate - look.dateWidth(title) - (countText?.let(look::countWidth) ?: 0f)
    }
    // Without some air after it, a count reads as part of the next title.
    val air = with(density) { CountAir.toPx() }
    val shownCount = countText?.takeIf { left >= air }
    val spokenDate = remember(look, epochDay, now) { look.text.spoken(date, now) }
    val description = if (spokenCount == null) spokenDate else "$spokenDate, $spokenCount"

    var expanded by remember { mutableStateOf(false) }
    val options = stringResource(R.string.timeline_day_options)
    val toggle = stringResource(if (groupSelected) R.string.timeline_deselect_group else R.string.timeline_select_group, spokenDate)
    val select = stringResource(R.string.timeline_day_select)
    val target = when {
        onToggleGroup != null -> Modifier.combinedClickable(
            onClickLabel = toggle,
            onLongClickLabel = options.takeIf { menu != null },
            onLongClick = if (menu != null) ({ expanded = true }) else null,
            onClick = onToggleGroup,
        )
        menu != null -> Modifier.combinedClickable(
            onClickLabel = options,
            onLongClickLabel = select.takeIf { menu.onSelect != null },
            onLongClick = menu.onSelect,
            onClick = { expanded = true },
        )
        else -> Modifier
    }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .then(target)
            .testTag("timeline_day_menu")
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = description
                text = AnnotatedString(title)
                if (onToggleGroup != null) {
                    role = Role.Checkbox
                    toggleableState = if (groupSelected) ToggleableState.On else ToggleableState.Off
                } else if (menu != null) {
                    role = Role.Button
                }
            },
        // Close to its photos and away from the row above.
        contentAlignment = Alignment.BottomStart,
    ) {
        Row(
            // As tall as the mark in every title, so the ones without it do not sit lower.
            Modifier.padding(start = look.inset, bottom = 6.dp).heightIn(min = MarkSize).clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The two texts differ in size, so they share a baseline.
            Row {
                Text(
                    text = title,
                    style = look.style,
                    color = if (groupSelected && onToggleGroup != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.alignByBaseline(),
                )
                if (shownCount != null) Text(
                    text = shownCount,
                    style = look.countStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            when {
                showMark -> Icon(
                    if (groupSelected) GalleryIcons.CheckCircle else GalleryIcons.Unchecked,
                    contentDescription = null,
                    tint = if (groupSelected) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    modifier = Modifier.padding(start = MarkGap).size(MarkSize),
                )
                // Like the date pill: a small arrow says that the date opens something.
                menu != null && onToggleGroup == null && showCount && left >= mark + air -> Icon(
                    GalleryIcons.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = MarkGap).size(MarkSize),
                )
            }
        }
        if (menu != null) TimelineDayMenu(menu, expanded) { expanded = false }
    }
}

@Composable
private fun TimelineDayMenu(actions: DayMenuActions, expanded: Boolean, onDismiss: () -> Unit) {
    GalleryDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.onSelect?.let { select ->
            GalleryMenuItem(
                text = stringResource(R.string.timeline_day_select),
                icon = GalleryIcons.CheckCircle,
                onClick = { onDismiss(); select() },
                testTag = "timeline_day_select",
            )
        }
        actions.onShare?.let { share ->
            GalleryMenuItem(
                text = stringResource(R.string.timeline_day_share),
                icon = GalleryIcons.Share,
                onClick = { onDismiss(); share() },
                testTag = "timeline_day_share",
            )
        }
        actions.onCreateMemory?.let { create ->
            GalleryMenuItem(
                text = stringResource(R.string.timeline_day_create_memory),
                icon = GalleryIcons.AutoAwesome,
                onClick = { onDismiss(); create() },
                testTag = "timeline_day_create_memory",
            )
        }
    }
}

private val MarkSize = 18.dp
private val MarkGap = 4.dp
private val CountAir = 6.dp
