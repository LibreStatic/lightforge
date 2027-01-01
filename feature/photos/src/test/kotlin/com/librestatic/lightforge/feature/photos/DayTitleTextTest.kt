package com.librestatic.lightforge.feature.photos

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayTitleTextTest {
    private val today = LocalDate.of(2026, 12, 29)

    /** The patterns Android gives for each skeleton. */
    private val spanish = mapOf("yyMd" to "d/M/yy", "MMMd" to "d MMM", "Md" to "d/M")
    private val german = mapOf("yyMd" to "d.M.yy", "MMMd" to "d. MMM", "Md" to "d.M.")

    /** Every character is ten pixels wide. */
    private fun titles(locale: Locale, patterns: Map<String, String>, today: String, yesterday: String) =
        DayTitleText(locale, today, yesterday, { patterns[it] ?: it }) { it.length * 10f }

    private val es = titles(Locale("es"), spanish, "Hoy", "Ayer")
    private val de = titles(Locale.GERMAN, german, "Heute", "Gestern")

    @Test
    fun aDateIsWrittenShorterAsTheRoomShrinksAndNeverCut() {
        val date = LocalDate.of(2026, 9, 5)
        assertTrue(es.textFor(date, today, 200f).startsWith("5 sep"))
        assertEquals("5/9", es.textFor(date, today, 55f))
        assertEquals("5", es.textFor(date, today, 30f))
    }

    @Test
    fun aDateOfAnotherYearSaysTheYearWhileItFits() {
        val date = LocalDate.of(2025, 9, 28)
        assertTrue(es.textFor(date, today, 300f).endsWith("2025"))
        assertEquals("28/9/25", es.textFor(date, today, 85f))
        assertEquals("28/9", es.textFor(date, today, 55f))
    }

    @Test
    fun daysWithTheSameRoomReadAlike() {
        // "1 ene" would fit in 65 px, "28 sept" would not, so none of them uses the name of the month.
        val room = es.widthOf(DayForm.DayAndMonth) - 1f
        for (month in 1..12) assertTrue(es.textFor(LocalDate.of(2026, month, 1), today, room).startsWith("1/"))
        val enough = es.widthOf(DayForm.DayAndMonth)
        for (month in 1..12) assertTrue('/' !in es.textFor(LocalDate.of(2026, month, 1), today, enough))
    }

    @Test
    fun recentDaysUseTheirWordOnlyWhereItFits() {
        assertEquals("Hoy", es.textFor(today, today, 100f))
        assertEquals("Gestern", de.textFor(today.minusDays(1), today, 70f))
        assertEquals("28.12.", de.textFor(today.minusDays(1), today, 60f))
        // Thursday 24, in full and shortened.
        assertEquals("Donnerstag", de.textFor(today.minusDays(5), today, 100f))
        assertTrue(de.textFor(today.minusDays(5), today, 40f).startsWith("Do"))
    }

    @Test
    fun screenReadersGetTheWholeDate() {
        assertEquals("Domingo, 28 de septiembre de 2025", es.spoken(LocalDate.of(2025, 9, 28), today))
        assertTrue(de.spoken(today, today).startsWith("Heute, Dienstag"))
    }
}
