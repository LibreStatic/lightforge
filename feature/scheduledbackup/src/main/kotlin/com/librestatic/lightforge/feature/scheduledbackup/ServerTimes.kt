package com.librestatic.lightforge.feature.scheduledbackup

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal fun dayOf(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

/** "Today", "Yesterday" or the date. */
@Composable
internal fun dayText(epochDay: Long, now: Long): String {
    val context = LocalContext.current
    val today = dayOf(now)
    val date = LocalDate.ofEpochDay(epochDay)
    val start = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val plain =
        DateUtils.formatDateTime(
            context,
            start,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or
                if (date.year == LocalDate.ofEpochDay(today).year) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR,
        )
    return when (epochDay) {
        today -> stringResource(R.string.server_today, plain)
        today - 1 -> stringResource(R.string.server_yesterday, plain)
        else -> plain
    }
}

@Composable
internal fun timeText(millis: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(millis)

/** "Today, 08:10". */
@Composable
internal fun momentText(millis: Long, now: Long): String {
    val time = timeText(millis)
    return when (dayOf(millis) - dayOf(now)) {
        0L -> stringResource(R.string.server_today_at, time)
        -1L -> stringResource(R.string.server_yesterday_at, time)
        1L -> stringResource(R.string.server_tomorrow_at, time)
        else ->
            DateUtils.formatDateTime(
                LocalContext.current,
                millis,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
    }
}
