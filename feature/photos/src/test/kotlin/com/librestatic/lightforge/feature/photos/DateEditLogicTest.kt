package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.model.DateEditMode
import com.librestatic.lightforge.core.model.MediaKey
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateEditLogicTest {
    private val zone = ZoneOffset.UTC
    private fun item(id: Long, millis: Long, note: DateEditItemNote = DateEditItemNote.Normal) =
        DateEditSheetItem(MediaKey("external", id), "IMG_$id", millis, note)

    @Test fun parsesSignedFields() {
        assertEquals(0, parseSignedInt(""))
        assertEquals(0, parseSignedInt("-"))
        assertEquals(-5, parseSignedInt("-5"))
        assertEquals(3, parseSignedInt("+3"))
        assertNull(parseSignedInt("abc"))
    }

    @Test fun sanitizesInput() {
        assertEquals("-12", sanitizeSignedInput("-1a2"))
        assertEquals("12", sanitizeSignedInput("1-2"))
        assertEquals("1234567".take(6), sanitizeSignedInput("1234567"))
    }

    @Test fun stepsFields() {
        assertEquals("1", stepSignedField("0", 1))
        assertEquals("-1", stepSignedField("", -1))
        assertEquals("0", stepSignedField("-1", 1))
    }

    @Test fun buildsShiftMode() {
        assertEquals(DateEditMode.Shift(1, -5, 30), shiftMode("1", "-5", "30"))
        assertNull(shiftMode("x", "0", "0"))
    }

    @Test fun buildsSetExactMode() {
        val mode = setExactMode(LocalDate.of(1970, 1, 2), LocalTime.of(0, 1), zone, keepOrder = true)
        assertEquals(DateEditMode.SetExact(86_400_000L + 60_000L, true), mode)
    }

    @Test fun previewSkipsUnwritableItems() {
        val items = listOf(item(1, 1_000_000), item(2, 2_000_000, DateEditItemNote.WillSkip))
        val preview = previewRows(items, DateEditMode.Shift(0, 0, 1), zone) as DateEditPreview.Rows
        assertEquals(1_060_000L, preview.rows[0].newMillis)
        assertNull(preview.rows[1].newMillis)
    }

    @Test fun previewKeepsGapsWhenSettingExact() {
        val items = listOf(item(1, 5_000), item(2, 9_000))
        val preview = previewRows(items, DateEditMode.SetExact(100_000, true), zone) as DateEditPreview.Rows
        assertEquals(listOf(100_000L, 104_000L), preview.rows.map { it.newMillis })
    }

    @Test fun previewIsInvalidWhenBeforeEpoch() {
        val items = listOf(item(1, 60_000))
        assertTrue(previewRows(items, DateEditMode.Shift(0, 0, -5), zone) is DateEditPreview.Invalid)
    }

    @Test fun onlySkippedItemsMeansNothingEditable() {
        val items = listOf(item(1, 1_000, DateEditItemNote.WillSkip))
        assertTrue(editableItems(items).isEmpty())
    }
}
