package com.librestatic.lightforge.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Fixed clock: Monday 2026-11-09 10:00 in Madrid unless a test says otherwise. */
class NaturalDateParserTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun parserAt(
        dateTime: String,
        zone: ZoneId = madrid,
        hemisphere: Hemisphere = Hemisphere.North,
        weekStart: DayOfWeek = DayOfWeek.MONDAY,
    ) = NaturalDateParser(
        Clock.fixed(java.time.LocalDateTime.parse(dateTime).atZone(zone).toInstant(), zone),
        zone, hemisphere, weekStart,
    )

    private val parser = parserAt("2026-11-09T10:00")

    private class Row(val text: String, val range: String, val label: String? = null)

    private fun row(text: String, range: String, label: String? = null) = Row(text, range, label)

    private fun checkTable(parser: NaturalDateParser, rows: List<Row>, negatives: List<String>) {
        val failures = mutableListOf<String>()
        rows.forEach { row ->
            val bounds = row.range.split("..")
            val from = LocalDate.parse(bounds[0])
            val to = LocalDate.parse(bounds.last())
            val result = parser.extract(row.text.split(' '))
            val match = result?.first
            when {
                match == null -> failures += "'${row.text}': no match, expected ${row.range}"
                match.fromDate != from || match.toDateInclusive != to ->
                    failures += "'${row.text}': got ${match.fromDate}..${match.toDateInclusive}, expected ${row.range}"
                row.label != null && match.label != row.label ->
                    failures += "'${row.text}': label ${match.label}, expected ${row.label}"
                result.second.isNotEmpty() -> failures += "'${row.text}': left over ${result.second}"
            }
        }
        negatives.forEach { text ->
            val result = parser.extract(text.split(' '))
            if (result != null) failures += "'$text': unexpectedly matched ${result.first.fromDate}..${result.first.toDateInclusive}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun `English expressions`() = checkTable(
        parser,
        listOf(
            row("yesterday", "2026-11-08", "yesterday"),
            row("today", "2026-11-09", "today"),
            row("day before yesterday", "2026-11-07", "day_before_yesterday"),
            row("YESTERDAY", "2026-11-08"),
            row("last week", "2026-11-02..2026-11-08", "last_week"),
            row("the last week", "2026-11-02..2026-11-08"),
            row("this week", "2026-11-09..2026-11-15", "this_week"),
            row("next week", "2026-11-16..2026-11-22", "next_week"),
            row("last weekend", "2026-11-07..2026-11-08", "last_weekend"),
            row("this weekend", "2026-11-14..2026-11-15"),
            row("last month", "2026-10-01..2026-10-31", "last_month"),
            row("this month", "2026-11-01..2026-11-30"),
            row("last year", "2025-01-01..2025-12-31", "last_year"),
            row("this year", "2026-01-01..2026-12-31"),
            row("2 days ago", "2026-11-07", "days_ago"),
            row("a day ago", "2026-11-08"),
            row("2 weeks ago", "2026-10-26..2026-11-01", "weeks_ago"),
            row("3 months ago", "2026-08-01..2026-08-31", "months_ago"),
            row("2 years ago", "2024-01-01..2024-12-31", "years_ago"),
            row("monday", "2026-11-02", "weekday"),
            row("last friday", "2026-11-06"),
            row("sunday", "2026-11-08"),
            row("march 2024", "2024-03-01..2024-03-31", "month"),
            row("in march", "2026-03-01..2026-03-31"),
            row("June", "2026-06-01..2026-06-30"),
            row("in may", "2026-05-01..2026-05-31"),
            row("may 2023", "2023-05-01..2023-05-31"),
            row("june 5", "2026-06-05", "day"),
            row("5 june", "2026-06-05"),
            row("5th of june 2023", "2023-06-05"),
            row("june 5 2023", "2023-06-05"),
            row("dec 25", "2025-12-25"),
            row("december 5", "2025-12-05"),
            row("2019", "2019-01-01..2019-12-31", "year"),
            row("in 2019", "2019-01-01..2019-12-31"),
            row("2019-2021", "2019-01-01..2021-12-31", "range"),
            row("from may to july 2023", "2023-05-01..2023-07-31", "range"),
            row("from may to july", "2026-05-01..2026-07-31"),
            row("from november to february 2027", "2026-11-01..2027-02-28"),
            row("from 2019 to 2021", "2019-01-01..2021-12-31"),
            row("2024-03-05", "2024-03-05"),
            row("2024-03", "2024-03-01..2024-03-31"),
            row("summer", "2026-06-01..2026-08-31", "summer"),
            row("summer 2023", "2023-06-01..2023-08-31"),
            row("winter", "2025-12-01..2026-02-28", "winter"),
            row("winter 2023", "2023-12-01..2024-02-29"),
            row("autumn", "2026-09-01..2026-11-30"),
            row("fall 2022", "2022-09-01..2022-11-30"),
            row("last autumn", "2025-09-01..2025-11-30"),
            row("last summer", "2026-06-01..2026-08-31"),
            row("christmas", "2025-12-24..2025-12-26", "christmas"),
            row("christmas 2022", "2022-12-24..2022-12-26"),
            row("new year", "2026-01-01..2026-01-02", "new_year"),
            row("new year 2023", "2023-01-01..2023-01-02"),
            row("new years eve 2022", "2022-12-31"),
            row("feb 29", "2024-02-29"),
        ),
        listOf(
            "may", "march", "mar", "sun", "sat", "beach", "5", "12", "fall", "a march", "1850", "2028", "mar of",
            "dec", "sept", "next may", "in the",
        ),
    )

    @Test fun `Spanish expressions`() = checkTable(
        parser,
        listOf(
            row("ayer", "2026-11-08", "yesterday"),
            row("hoy", "2026-11-09"),
            row("anteayer", "2026-11-07"),
            row("antes de ayer", "2026-11-07"),
            row("la semana pasada", "2026-11-02..2026-11-08"),
            row("semana pasada", "2026-11-02..2026-11-08"),
            row("esta semana", "2026-11-09..2026-11-15"),
            row("el fin de semana pasado", "2026-11-07..2026-11-08"),
            row("el mes pasado", "2026-10-01..2026-10-31"),
            row("el año pasado", "2025-01-01..2025-12-31"),
            row("este año", "2026-01-01..2026-12-31"),
            row("hace 2 días", "2026-11-07"),
            row("hace 2 semanas", "2026-10-26..2026-11-01"),
            row("hace 3 meses", "2026-08-01..2026-08-31"),
            row("hace 2 años", "2024-01-01..2024-12-31"),
            row("hace un año", "2025-01-01..2025-12-31"),
            row("marzo 2024", "2024-03-01..2024-03-31"),
            row("marzo de 2024", "2024-03-01..2024-03-31"),
            row("mar 2024", "2024-03-01..2024-03-31"),
            row("en marzo", "2026-03-01..2026-03-31"),
            row("Mayo", "2026-05-01..2026-05-31"),
            row("5 de junio", "2026-06-05"),
            row("5 de junio de 2023", "2023-06-05"),
            row("junio 2024", "2024-06-01..2024-06-30"),
            row("lunes", "2026-11-02"),
            row("el lunes pasado", "2026-11-02"),
            row("2019", "2019-01-01..2019-12-31"),
            row("de mayo a julio 2023", "2023-05-01..2023-07-31"),
            row("desde mayo hasta julio de 2023", "2023-05-01..2023-07-31"),
            row("verano 2023", "2023-06-01..2023-08-31"),
            row("verano", "2026-06-01..2026-08-31"),
            row("invierno", "2025-12-01..2026-02-28"),
            row("navidad", "2025-12-24..2025-12-26"),
            row("navidad 2022", "2022-12-24..2022-12-26"),
            row("año nuevo 2023", "2023-01-01..2023-01-02"),
        ),
        listOf("mar", "dom", "sab", "mie", "playa", "5", "en", "de"),
    )

    @Test fun `French expressions`() = checkTable(
        parser,
        listOf(
            row("hier", "2026-11-08"),
            row("avant hier", "2026-11-07"),
            row("avant-hier", "2026-11-07"),
            row("aujourd'hui", "2026-11-09"),
            row("la semaine dernière", "2026-11-02..2026-11-08"),
            row("semaine derniere", "2026-11-02..2026-11-08"),
            row("cette semaine", "2026-11-09..2026-11-15"),
            row("le week-end dernier", "2026-11-07..2026-11-08"),
            row("le mois dernier", "2026-10-01..2026-10-31"),
            row("l'année dernière", "2025-01-01..2025-12-31"),
            row("l'an dernier", "2025-01-01..2025-12-31"),
            row("cette année", "2026-01-01..2026-12-31"),
            row("il y a 2 jours", "2026-11-07"),
            row("il y a 2 semaines", "2026-10-26..2026-11-01"),
            row("il y a 3 mois", "2026-08-01..2026-08-31"),
            row("il y a 2 ans", "2024-01-01..2024-12-31"),
            row("mars 2024", "2024-03-01..2024-03-31"),
            row("mai 2023", "2023-05-01..2023-05-31"),
            row("en mars", "2026-03-01..2026-03-31"),
            row("juin", "2026-06-01..2026-06-30"),
            row("5 juin", "2026-06-05"),
            row("5 juin 2023", "2023-06-05"),
            row("1er mai", "2026-05-01"),
            row("juin 2024", "2024-06-01..2024-06-30"),
            row("lundi", "2026-11-02"),
            row("été 2023", "2023-06-01..2023-08-31"),
            row("l'été", "2026-06-01..2026-08-31"),
            row("hiver", "2025-12-01..2026-02-28"),
            row("noël 2022", "2022-12-24..2022-12-26"),
            row("noel", "2025-12-24..2025-12-26"),
            row("nouvel an", "2026-01-01..2026-01-02"),
            row("de mai à juillet 2023", "2023-05-01..2023-07-31"),
            row("depuis mai jusqu'à juillet 2023", "2023-05-01..2023-07-31"),
            row("2019", "2019-01-01..2019-12-31"),
        ),
        listOf("mars", "mai", "mar", "plage", "5", "sam", "en"),
    )

    @Test fun `Portuguese expressions`() = checkTable(
        parser,
        listOf(
            row("ontem", "2026-11-08"),
            row("anteontem", "2026-11-07"),
            row("hoje", "2026-11-09"),
            row("semana passada", "2026-11-02..2026-11-08"),
            row("a semana passada", "2026-11-02..2026-11-08"),
            row("esta semana", "2026-11-09..2026-11-15"),
            row("fim de semana passado", "2026-11-07..2026-11-08"),
            row("o mês passado", "2026-10-01..2026-10-31"),
            row("ano passado", "2025-01-01..2025-12-31"),
            row("há 2 dias", "2026-11-07"),
            row("há 2 semanas", "2026-10-26..2026-11-01"),
            row("há 3 meses", "2026-08-01..2026-08-31"),
            row("há 2 anos", "2024-01-01..2024-12-31"),
            row("há um ano", "2025-01-01..2025-12-31"),
            row("2 anos atrás", "2024-01-01..2024-12-31"),
            row("março 2024", "2024-03-01..2024-03-31"),
            row("março de 2024", "2024-03-01..2024-03-31"),
            row("em março", "2026-03-01..2026-03-31"),
            row("junho", "2026-06-01..2026-06-30"),
            row("5 de junho", "2026-06-05"),
            row("5 de junho de 2023", "2023-06-05"),
            row("junho 2024", "2024-06-01..2024-06-30"),
            row("domingo", "2026-11-08"),
            row("sábado", "2026-11-07"),
            row("segunda-feira", "2026-11-02"),
            row("de maio a julho 2023", "2023-05-01..2023-07-31"),
            row("desde maio até julho de 2023", "2023-05-01..2023-07-31"),
            row("verão 2023", "2023-06-01..2023-08-31"),
            row("inverno", "2025-12-01..2026-02-28"),
            row("outono", "2026-09-01..2026-11-30"),
            row("natal", "2025-12-24..2025-12-26"),
            row("natal 2022", "2022-12-24..2022-12-26"),
            row("ano novo 2023", "2023-01-01..2023-01-02"),
        ),
        listOf("mar", "dom", "sab", "praia", "5", "set", "em"),
    )

    @Test fun `Italian expressions`() = checkTable(
        parser,
        listOf(
            row("ieri", "2026-11-08"),
            row("l'altro ieri", "2026-11-07"),
            row("avantieri", "2026-11-07"),
            row("oggi", "2026-11-09"),
            row("settimana scorsa", "2026-11-02..2026-11-08"),
            row("la settimana scorsa", "2026-11-02..2026-11-08"),
            row("questa settimana", "2026-11-09..2026-11-15"),
            row("weekend scorso", "2026-11-07..2026-11-08"),
            row("il fine settimana scorso", "2026-11-07..2026-11-08"),
            row("mese scorso", "2026-10-01..2026-10-31"),
            row("anno scorso", "2025-01-01..2025-12-31"),
            row("2 giorni fa", "2026-11-07"),
            row("2 settimane fa", "2026-10-26..2026-11-01"),
            row("3 mesi fa", "2026-08-01..2026-08-31"),
            row("2 anni fa", "2024-01-01..2024-12-31"),
            row("ha 2 anni", "2024-01-01..2024-12-31"),
            row("marzo 2024", "2024-03-01..2024-03-31"),
            row("a marzo", "2026-03-01..2026-03-31"),
            row("in marzo", "2026-03-01..2026-03-31"),
            row("giugno", "2026-06-01..2026-06-30"),
            row("5 giugno", "2026-06-05"),
            row("5 giugno 2023", "2023-06-05"),
            row("giugno 2024", "2024-06-01..2024-06-30"),
            row("domenica", "2026-11-08"),
            row("da maggio a luglio 2023", "2023-05-01..2023-07-31"),
            row("estate 2023", "2023-06-01..2023-08-31"),
            row("estate", "2026-06-01..2026-08-31"),
            row("inverno", "2025-12-01..2026-02-28"),
            row("autunno 2022", "2022-09-01..2022-11-30"),
            row("natale", "2025-12-24..2025-12-26"),
            row("natale 2022", "2022-12-24..2022-12-26"),
            row("capodanno 2023", "2023-01-01..2023-01-02"),
        ),
        listOf("mare", "dom", "mer", "mar", "spiaggia", "5", "a", "in"),
    )

    @Test fun `German expressions`() = checkTable(
        parser,
        listOf(
            row("gestern", "2026-11-08"),
            row("vorgestern", "2026-11-07"),
            row("heute", "2026-11-09"),
            row("letzte Woche", "2026-11-02..2026-11-08"),
            row("diese Woche", "2026-11-09..2026-11-15"),
            row("letztes Wochenende", "2026-11-07..2026-11-08"),
            row("letzten Monat", "2026-10-01..2026-10-31"),
            row("letztes Jahr", "2025-01-01..2025-12-31"),
            row("dieses Jahr", "2026-01-01..2026-12-31"),
            row("vor 2 Tagen", "2026-11-07"),
            row("vor 2 Wochen", "2026-10-26..2026-11-01"),
            row("vor 3 Monaten", "2026-08-01..2026-08-31"),
            row("vor 2 Jahren", "2024-01-01..2024-12-31"),
            row("März 2024", "2024-03-01..2024-03-31"),
            row("im März", "2026-03-01..2026-03-31"),
            row("Juni", "2026-06-01..2026-06-30"),
            row("5 Juni", "2026-06-05"),
            row("5. Juni 2023", "2023-06-05"),
            row("Juni 2024", "2024-06-01..2024-06-30"),
            row("Mai 2023", "2023-05-01..2023-05-31"),
            row("im Mai", "2026-05-01..2026-05-31"),
            row("Montag", "2026-11-02"),
            row("Sonntag", "2026-11-08"),
            row("2019", "2019-01-01..2019-12-31"),
            row("2019-2021", "2019-01-01..2021-12-31"),
            row("von Mai bis Juli 2023", "2023-05-01..2023-07-31"),
            row("Sommer 2023", "2023-06-01..2023-08-31"),
            row("Sommer", "2026-06-01..2026-08-31"),
            row("Winter 2023", "2023-12-01..2024-02-29"),
            row("Herbst", "2026-09-01..2026-11-30"),
            row("Frühling", "2026-03-01..2026-05-31"),
            row("Weihnachten 2022", "2022-12-24..2022-12-26"),
            row("Weihnachten", "2025-12-24..2025-12-26"),
            row("Neujahr 2023", "2023-01-01..2023-01-02"),
            row("Silvester 2022", "2022-12-31"),
        ),
        listOf("mai", "mar", "Strand", "5", "dom", "im", "von"),
    )

    @Test fun `only the first expression is consumed and the other tokens are returned`() {
        val (match, rest) = parser.extract(listOf("beach", "summer", "2023", "sunset"))!!
        assertEquals(1, match.startToken)
        assertEquals(3, match.endTokenExclusive)
        assertEquals(listOf("beach", "sunset"), rest)

        val (first, remaining) = parser.extract(listOf("yesterday", "last", "week"))!!
        assertEquals("yesterday", first.label)
        assertEquals(listOf("last", "week"), remaining)

        assertEquals(0, parser.extract(listOf("5.", "juni", "2023"))!!.first.startToken)
        assertNull(parser.extract(emptyList()))
        assertNull(parser.extract(listOf("-", "?")))
    }

    @Test fun `the leftmost expression wins over a longer later one`() {
        val (match, rest) = parser.extract(listOf("ayer", "verano", "2023"))!!
        assertEquals("yesterday", match.label)
        assertEquals(listOf("verano", "2023"), rest)
    }

    @Test fun `a year is only a date between 1900 and next year`() {
        assertNotNull(parser.extract(listOf("1900")))
        assertNotNull(parser.extract(listOf("2027")))
        assertNull(parser.extract(listOf("1899")))
        assertNull(parser.extract(listOf("2028")))
        assertNull(parser.extract(listOf("20266")))
    }

    @Test fun `millis cover whole local days`() {
        val match = parser.extract(listOf("last", "week"))!!.first
        assertEquals(LocalDate.of(2026, 11, 2).atStartOfDay(madrid).toInstant().toEpochMilli(), match.fromMillisInclusive)
        assertEquals(LocalDate.of(2026, 11, 9).atStartOfDay(madrid).toInstant().toEpochMilli(), match.toMillisExclusive)
    }

    @Test fun `the Sunday week start moves last week`() {
        val sunday = parserAt("2026-11-09T10:00", weekStart = DayOfWeek.SUNDAY)
        checkTable(
            sunday,
            listOf(
                row("last week", "2026-11-01..2026-11-07"),
                row("this week", "2026-11-08..2026-11-14"),
                row("2 weeks ago", "2026-10-25..2026-10-31"),
            ),
            emptyList(),
        )
    }

    @Test fun `the southern hemisphere inverts the seasons`() {
        val buenosAires = parserAt(
            "2026-11-09T10:00", ZoneId.of("America/Argentina/Buenos_Aires"), Hemisphere.South,
        )
        checkTable(
            buenosAires,
            listOf(
                row("summer", "2025-12-01..2026-02-28"),
                row("verano", "2025-12-01..2026-02-28"),
                row("summer 2023", "2023-12-01..2024-02-29"),
                row("winter", "2026-06-01..2026-08-31"),
                row("autumn", "2026-03-01..2026-05-31"),
                row("spring", "2026-09-01..2026-11-30"),
                row("yesterday", "2026-11-08"),
            ),
            emptyList(),
        )
    }

    @Test fun `a daylight saving day is 23 or 25 hours long`() {
        val newYork = ZoneId.of("America/New_York")
        val springForward = parserAt("2026-03-09T12:00", newYork).extract(listOf("yesterday"))!!.first
        assertEquals(LocalDate.of(2026, 3, 8), springForward.fromDate)
        assertEquals(23L * 3_600_000, springForward.toMillisExclusive - springForward.fromMillisInclusive)

        val fallBack = parserAt("2026-11-02T12:00", newYork).extract(listOf("yesterday"))!!.first
        assertEquals(LocalDate.of(2026, 11, 1), fallBack.fromDate)
        assertEquals(25L * 3_600_000, fallBack.toMillisExclusive - fallBack.fromMillisInclusive)

        val week = parserAt("2026-03-05T12:00", newYork).extract(listOf("this", "week"))!!.first
        assertEquals(7 * 24L * 3_600_000 - 3_600_000, week.toMillisExclusive - week.fromMillisInclusive)
    }

    @Test fun `expressions cross the year boundary`() {
        val saturday = parserAt("2027-01-02T09:00")
        checkTable(
            saturday,
            listOf(
                row("yesterday", "2027-01-01"),
                row("last week", "2026-12-21..2026-12-27"),
                row("this week", "2026-12-28..2027-01-03"),
                row("last year", "2026-01-01..2026-12-31"),
                row("december", "2026-12-01..2026-12-31"),
                row("november", "2026-11-01..2026-11-30"),
                row("january", "2027-01-01..2027-01-31"),
                row("winter", "2026-12-01..2027-02-28"),
                row("christmas", "2026-12-24..2026-12-26"),
                row("new year", "2027-01-01..2027-01-02"),
                row("last weekend", "2026-12-26..2026-12-27"),
                row("this weekend", "2027-01-02..2027-01-03"),
                row("2 months ago", "2026-11-01..2026-11-30"),
                row("dec 31", "2026-12-31"),
                row("2027", "2027-01-01..2027-12-31"),
            ),
            emptyList(),
        )
        // On a Sunday the weekend is not over yet, so "last weekend" is the one before.
        checkTable(
            parserAt("2027-01-03T09:00"),
            listOf(row("last weekend", "2026-12-26..2026-12-27"), row("this weekend", "2027-01-02..2027-01-03")),
            emptyList(),
        )
        checkTable(
            parserAt("2027-01-04T09:00"),
            listOf(row("last weekend", "2027-01-02..2027-01-03")),
            emptyList(),
        )
    }

    @Test fun `a leap day clock resolves years and February 29`() {
        val leap = parserAt("2024-02-29T12:00")
        checkTable(
            leap,
            listOf(
                row("yesterday", "2024-02-28"),
                row("2 years ago", "2022-01-01..2022-12-31"),
                row("1 year ago", "2023-01-01..2023-12-31"),
                row("feb 29", "2024-02-29"),
                row("february", "2024-02-01..2024-02-29"),
                row("in march", "2023-03-01..2023-03-31"),
                row("last month", "2024-01-01..2024-01-31"),
                row("winter", "2023-12-01..2024-02-29"),
                row("4 years ago", "2020-01-01..2020-12-31"),
                row("12 months ago", "2023-02-01..2023-02-28"),
            ),
            emptyList(),
        )
        // The 29th does not exist in 2026: the most recent one is used.
        checkTable(parser, listOf(row("29 feb", "2024-02-29"), row("feb 29 2024", "2024-02-29")), emptyList())
        // An impossible date is not consumed as a day; only the year (or month and year) that follows is.
        assertEquals(2, parser.extract(listOf("feb", "29", "2025"))!!.first.startToken)
        assertEquals("month", parser.extract(listOf("31", "april", "2024"))!!.first.label)
    }

    @Test fun `conservative words stay text unless anchored`() {
        // Bare everyday words are not dates, but the same words with a day, a year or a preposition are.
        assertNull(parser.extract(listOf("may")))
        assertNull(parser.extract(listOf("march")))
        assertNull(parser.extract(listOf("march", "photos")))
        assertNotNull(parser.extract(listOf("may", "5")))
        assertNotNull(parser.extract(listOf("5", "may")))
        assertNotNull(parser.extract(listOf("in", "may")))
        assertNotNull(parser.extract(listOf("march", "2024")))
        val (_, rest) = parser.extract(listOf("march", "in", "march", "2024"))!!
        assertEquals(listOf("march"), rest)
    }
}
