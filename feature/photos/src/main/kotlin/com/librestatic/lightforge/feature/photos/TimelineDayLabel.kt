package com.librestatic.lightforge.feature.photos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How a day header names its day, before localisation. */
internal sealed interface DayLabel {
    data object Today : DayLabel
    data object Yesterday : DayLabel
    /** 2 to 6 days ago: the weekday alone is unambiguous. */
    data class Weekday(val date: LocalDate) : DayLabel
    /** Anything older (or in the future); the year is left out only within [today]'s year. */
    data class Date(val date: LocalDate, val includeYear: Boolean) : DayLabel
}

internal fun relativeDayLabel(date: LocalDate, today: LocalDate): DayLabel {
    val daysAgo = ChronoUnit.DAYS.between(date, today)
    return when (daysAgo) {
        0L -> DayLabel.Today
        1L -> DayLabel.Yesterday
        in 2L..6L -> DayLabel.Weekday(date)
        else -> DayLabel.Date(date, includeYear = date.year != today.year)
    }
}

/**
 * The local calendar day, refreshed by the system broadcasts for date, time and timezone changes.
 * One observer lives for the whole timeline and is unregistered when it leaves composition.
 */
@Composable
internal fun rememberLocalToday(): State<LocalDate> {
    val context = LocalContext.current
    val today = remember { mutableStateOf(LocalDate.now()) }
    DisposableEffect(context) {
        today.value = LocalDate.now()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                today.value = LocalDate.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return today
}

/** The label as text, with platform formatters for the weekday and the date. */
@Composable
internal fun dayLabelText(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val locale = LocalConfiguration.current.locales[0]
    val label = relativeDayLabel(date, today)
    val todayText = stringResource(R.string.timeline_day_today)
    val yesterdayText = stringResource(R.string.timeline_day_yesterday)
    return remember(label, locale, todayText, yesterdayText) {
        when (label) {
            DayLabel.Today -> todayText
            DayLabel.Yesterday -> yesterdayText
            is DayLabel.Weekday -> capitalizeForDisplay(label.date.format(DateTimeFormatter.ofPattern("EEEE", locale)), locale)
            is DayLabel.Date -> capitalizeForDisplay(formatDate(label, locale), locale)
        }
    }
}

private fun formatDate(label: DayLabel.Date, locale: Locale): String {
    val medium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    if (label.includeYear) return label.date.format(medium)
    return runCatching {
        label.date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale))
    }.getOrElse { label.date.format(medium) }
}

/** Upper-cases a leading letter (es, fr, it and pt write weekdays and months in lowercase); digits stay as they are. */
internal fun capitalizeForDisplay(text: String, locale: Locale): String =
    text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
