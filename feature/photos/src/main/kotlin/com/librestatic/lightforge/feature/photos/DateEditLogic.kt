package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.DateEditInput
import com.librestatic.lightforge.core.model.DateEditMode
import com.librestatic.lightforge.core.model.DateEditPlanner
import com.librestatic.lightforge.core.model.MediaKey
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What the date edit can do for one item. */
enum class DateEditItemNote {
    Normal,

    /** A video: the date changes only inside Lightforge. */
    IndexOnly,

    /** The file format cannot carry the date, so it is not changed. */
    WillSkip,

    /** The item is in the private album: the edit changes its order there. */
    PrivateAlbum,
}

data class DateEditSheetItem(
    val key: MediaKey,
    val title: String,
    val originalMillis: Long,
    val note: DateEditItemNote,
)

data class DateEditPreviewRow(
    val item: DateEditSheetItem,
    /** Null when the item is not changed ([DateEditItemNote.WillSkip]). */
    val newMillis: Long?,
)

sealed interface DateEditPreview {
    data class Rows(val rows: List<DateEditPreviewRow>) : DateEditPreview
    data object Invalid : DateEditPreview
}

internal fun DateEditSheetItem.editable(): Boolean = note != DateEditItemNote.WillSkip

/** Items that will actually change, in the given order. */
internal fun editableItems(items: List<DateEditSheetItem>): List<DateEditSheetItem> = items.filter { it.editable() }

/** Plans [mode] over the editable items; skipped ones are kept in order with no new date. Invalid when the planner rejects it. */
fun previewRows(items: List<DateEditSheetItem>, mode: DateEditMode, zone: ZoneId): DateEditPreview {
    val editable = editableItems(items)
    val changes = try {
        DateEditPlanner.plan(editable.map { DateEditInput(it.key, it.originalMillis) }, mode, zone)
    } catch (_: IllegalArgumentException) {
        return DateEditPreview.Invalid
    } catch (_: ArithmeticException) {
        return DateEditPreview.Invalid
    }
    val byKey = changes.associate { it.key to it.newMillis }
    return DateEditPreview.Rows(items.map { DateEditPreviewRow(it, if (it.editable()) byKey[it.key] else null) })
}

/** Parses a sign-aware integer field; blank, a lone sign or "-" count as 0, anything else invalid is null. */
internal fun parseSignedInt(text: String): Int? {
    val trimmed = text.trim().replace('−', '-')
    if (trimmed.isEmpty() || trimmed == "-" || trimmed == "+") return 0
    return trimmed.removePrefix("+").toIntOrNull()
}

/** Keeps only what a signed integer field may hold: an optional leading minus and up to [maxDigits] digits. */
internal fun sanitizeSignedInput(text: String, maxDigits: Int = 6): String {
    val negative = text.trimStart().startsWith("-")
    val digits = text.filter { it.isDigit() }.take(maxDigits)
    return if (negative) "-$digits" else digits
}

internal fun shiftMode(days: String, hours: String, minutes: String): DateEditMode.Shift? {
    val d = parseSignedInt(days) ?: return null
    val h = parseSignedInt(hours) ?: return null
    val m = parseSignedInt(minutes) ?: return null
    return DateEditMode.Shift(d, h, m)
}

internal fun setExactMode(date: LocalDate, time: LocalTime, zone: ZoneId, keepOrder: Boolean): DateEditMode.SetExact =
    DateEditMode.SetExact(date.atTime(time).atZone(zone).toInstant().toEpochMilli(), keepOrder)

/** Moves a signed field by [delta], wrapping nothing: the result is returned as text. */
internal fun stepSignedField(text: String, delta: Int): String {
    val value = (parseSignedInt(text) ?: 0).toLong() + delta
    return value.coerceIn(-999_999L, 999_999L).toString()
}
