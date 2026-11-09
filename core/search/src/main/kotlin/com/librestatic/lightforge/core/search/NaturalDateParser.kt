package com.librestatic.lightforge.core.search

import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class Hemisphere { North, South }

/**
 * A date expression found in a query. [label] is a stable language-independent key ("yesterday", "last_week",
 * "summer", "range", "day", "month", "year"...); the UI localizes it. The tokens `[startToken, endTokenExclusive)`
 * of the list given to [NaturalDateParser.extract] were consumed.
 */
data class DateMatch(
    val fromMillisInclusive: Long,
    val toMillisExclusive: Long,
    val label: String,
    val startToken: Int,
    val endTokenExclusive: Int,
    val fromDate: LocalDate,
    val toDateInclusive: LocalDate,
)

/**
 * Deterministic natural-language date parser for search queries in English, Spanish, French, Portuguese,
 * Italian and German. It works on tokens already split on whitespace; each is run through
 * [SearchTextNormalizer] (accents stripped, lowercase) so "Mayo", "5." and "l'été" are accepted as typed.
 *
 * Days are local calendar days in [zone] (a DST day is 23 or 25 hours long). Choices where the phrase is vague:
 * - Weeks run from [weekStart]; "last week" is the previous full week. "Last weekend" is the most recent
 *   Saturday+Sunday pair that is completely over (on a Saturday or Sunday that is the previous weekend);
 *   "this weekend" is the Saturday+Sunday of the current or upcoming weekend; "next weekend" is a week later.
 * - A weekday name is its most recent occurrence before today (today's own name means a week ago).
 * - "N days ago" is that single day; "N weeks ago" the calendar week containing it; "N months ago" and
 *   "N years ago" the calendar month or year.
 * - A bare year (`2019`) is a date only between 1900 and next year. A bare number is never a date.
 * - "march 2024" and "5 june" without a year resolve to the most recent occurrence that is not in the future.
 * - Seasons are meteorological (north: spring Mar-May, summer Jun-Aug, autumn Sep-Nov, winter Dec-Feb;
 *   south: the opposite). Season YYYY starts in year YYYY, so "winter 2023" (north) is Dec 2023..Feb 2024.
 *   Without a year the most recent season that has started is used (the current one counts, whole range);
 *   "last <season>" is the latest one that is over, "next <season>" the next one to start.
 * - Christmas is Dec 24..26, new year Jan 1..2, new year's eve Dec 31, of the given year or the most recent one.
 * - Ranges: "from may to july 2023", "2019-2021" (both years inclusive), "2024-03", "2024-03-05". A year after
 *   the end of a range applies to both ends; without one the most recent past is used.
 *
 * Conservative ambiguity: words that are also everyday words ("may", "march", "mars", "mai") are months only
 * with a preposition ("in may", "en marzo") or an adjacent day or year ("may 2023", "5 may"); abbreviations
 * ("mar", "sept", "jan", "dom"...) only with an adjacent day or year; weekday abbreviations are not supported.
 * Unambiguous full names (june, junio, lunes, yesterday, ayer, summer, hier) work alone.
 * The leftmost, then longest, expression wins and only that one is consumed.
 */
class NaturalDateParser(
    private val clock: Clock,
    private val zone: ZoneId,
    private val hemisphere: Hemisphere = Hemisphere.North,
    private val weekStart: DayOfWeek = DayOfWeek.MONDAY,
) {
    /** Returns the first date expression and [tokens] without the tokens it used, or null when there is none. */
    fun extract(tokens: List<String>): Pair<DateMatch, List<String>>? {
        val words = tokens.flatMapIndexed { index, token ->
            SearchTextNormalizer.normalize(token).split(' ').filter(String::isNotEmpty).map { Word(it, index) }
        }
        if (words.isEmpty()) return null
        val run = Run(words, LocalDate.now(clock.withZone(zone)))
        for (i in words.indices) {
            val found = run.longestAt(i) ?: continue
            val start = words[i].token
            val end = words[found.end - 1].token + 1
            val match = DateMatch(
                fromMillisInclusive = found.from.startMillis(),
                toMillisExclusive = found.to.plusDays(1).startMillis(),
                label = found.label,
                startToken = start,
                endTokenExclusive = end,
                fromDate = found.from,
                toDateInclusive = found.to,
            )
            return match to tokens.filterIndexed { index, _ -> index < start || index >= end }
        }
        return null
    }

    private fun LocalDate.startMillis() = atStartOfDay(zone).toInstant().toEpochMilli()

    private class Word(val text: String, val token: Int)

    private class Cand(val end: Int, val from: LocalDate, val to: LocalDate, val label: String)

    private class Cued<T>(val value: T, val rel: Int?, val end: Int)

    private class MonthRef(val month: Int, val kind: MonthKind)

    private enum class MonthKind { Plain, Ambiguous, Abbreviation }

    private class Part(val end: Int, val month: Int?, val year: Int?)

    private inner class Run(private val words: List<Word>, private val today: LocalDate) {
        fun longestAt(i: Int): Cand? {
            val found = mutableListOf<Cand?>(iso(i), year(null, i))
            for (lang in NaturalDateLanguages) {
                found += range(lang, i)
                found += dayMonth(lang, i)
                found += monthExpr(lang, i)
                found += year(lang, i)
                found += season(lang, i)
                found += holiday(lang, i)
                found += relative(lang, i)
                found += simpleDay(lang, i)
                found += weekday(lang, i)
                found += ago(lang, i)
            }
            return found.filterNotNull().maxByOrNull { it.end }
        }

        private fun w(i: Int): String? = words.getOrNull(i)?.text

        private fun matches(phrase: List<String>, i: Int) =
            phrase.isNotEmpty() && phrase.indices.all { w(i + it) == phrase[it] }

        private fun <T> phraseAt(map: Map<List<String>, T>, i: Int): Pair<T, Int>? =
            map.entries.filter { matches(it.key, i) }.maxByOrNull { it.key.size }?.let { it.value to it.key.size }

        private fun yearAt(i: Int): Int? {
            val text = w(i) ?: return null
            if (text.length != 4 || !text.all(Char::isDigit)) return null
            return text.toInt().takeIf { it in 1900..today.year + 1 }
        }

        private fun dayAt(lang: DateLexicon, i: Int): Int? {
            val match = DayRegex.matchEntire(w(i) ?: return null) ?: return null
            val suffix = match.groupValues[2]
            if (suffix.isNotEmpty() && suffix !in lang.ordinalSuffixes) return null
            return match.groupValues[1].toInt().takeIf { it in 1..31 }
        }

        private fun monthAt(lang: DateLexicon, i: Int): MonthRef? {
            val text = w(i) ?: return null
            lang.months[text]?.let { return MonthRef(it, MonthKind.Plain) }
            lang.ambiguousMonths[text]?.let { return MonthRef(it, MonthKind.Ambiguous) }
            lang.monthAbbreviations[text]?.let { return MonthRef(it, MonthKind.Abbreviation) }
            return null
        }

        /** The year after an optional "of"/"de" connector at [i], as (year, tokens used). */
        private fun yearAfter(lang: DateLexicon, i: Int): Pair<Int, Int>? {
            if (w(i) in lang.connectors) yearAt(i + 1)?.let { return it to 2 }
            return yearAt(i)?.let { it to 1 }
        }

        private fun recentMonthYear(month: Int) = if (month <= today.monthValue) today.year else today.year - 1

        private fun recentDay(month: Int, day: Int): LocalDate? {
            for (year in today.year downTo today.year - 8) {
                val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: continue
                if (!date.isAfter(today)) return date
            }
            return null
        }

        private fun datedMonth(month: Int, year: Int?, end: Int): Cand {
            val ym = YearMonth.of(year ?: recentMonthYear(month), month)
            return Cand(end, ym.atDay(1), ym.atEndOfMonth(), "month")
        }

        private fun datedDay(month: Int, day: Int, year: Int?, end: Int): Cand? {
            val date = if (year != null) runCatching { LocalDate.of(year, month, day) }.getOrNull()
            else recentDay(month, day)
            return date?.let { Cand(end, it, it, "day") }
        }

        private fun iso(i: Int): Cand? {
            val text = w(i) ?: return null
            val match = IsoRegex.matchEntire(text) ?: return null
            val year = match.groupValues[1].toInt().takeIf { it in 1900..today.year + 1 } ?: return null
            val second = match.groupValues[2]
            if (second.length == 4) {
                val last = second.toInt().takeIf { it in year..today.year + 1 } ?: return null
                return Cand(i + 1, LocalDate.of(year, 1, 1), LocalDate.of(last, 12, 31), "range")
            }
            val month = second.toInt()
            val day = match.groupValues[3]
            return runCatching {
                if (day.isEmpty()) {
                    val ym = YearMonth.of(year, month)
                    Cand(i + 1, ym.atDay(1), ym.atEndOfMonth(), "month")
                } else {
                    val date = LocalDate.of(year, month, day.toInt())
                    Cand(i + 1, date, date, "day")
                }
            }.getOrNull()
        }

        private fun year(lang: DateLexicon?, i: Int): Cand? {
            var p = i
            if (lang != null && w(p) in lang.monthPrepositions) p++
            val year = yearAt(p) ?: return null
            return Cand(p + 1, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), "year")
        }

        private fun dayMonth(lang: DateLexicon, i: Int): Cand? {
            val day = dayAt(lang, i) ?: return null
            var p = i + 1
            if (w(p) in lang.connectors && monthAt(lang, p + 1) != null) p++
            val month = monthAt(lang, p) ?: return null
            p++
            val after = yearAfter(lang, p)
            return datedDay(month.month, day, after?.first, p + (after?.second ?: 0))
        }

        private fun monthExpr(lang: DateLexicon, i: Int): Cand? {
            var p = i
            val preposition = w(p) in lang.monthPrepositions
            if (preposition) p++
            val month = monthAt(lang, p) ?: return null
            p++
            var year: Int? = null
            var day: Int? = null
            val after = yearAfter(lang, p)
            if (after != null) {
                year = after.first
                p += after.second
            } else dayAt(lang, p)?.let {
                day = it
                p++
                yearAt(p)?.let { y -> year = y; p++ }
            }
            val licensed = when (month.kind) {
                MonthKind.Plain -> true
                MonthKind.Ambiguous -> preposition || day != null || year != null
                MonthKind.Abbreviation -> day != null || year != null
            }
            if (!licensed) return null
            return if (day != null) datedDay(month.month, day, year, p) else datedMonth(month.month, year, p)
        }

        private fun part(lang: DateLexicon, i: Int): Part? {
            monthAt(lang, i)?.let { month ->
                val after = yearAfter(lang, i + 1)
                return Part(i + 1 + (after?.second ?: 0), month.month, after?.first)
            }
            return yearAt(i)?.let { Part(i + 1, null, it) }
        }

        private fun range(lang: DateLexicon, i: Int): Cand? {
            for (fromWords in lang.rangeFrom.filter { matches(it, i) }) {
                val x = part(lang, i + fromWords.size) ?: continue
                for (toWords in lang.rangeTo.filter { matches(it, x.end) }) {
                    val y = part(lang, x.end + toWords.size) ?: continue
                    val end = if (y.month != null) {
                        YearMonth.of(y.year ?: recentMonthYear(y.month), y.month).atEndOfMonth()
                    } else LocalDate.of(y.year!!, 12, 31)
                    val start = if (x.month != null) {
                        val year = x.year ?: if (x.month <= (y.month ?: 12)) end.year else end.year - 1
                        LocalDate.of(year, x.month, 1)
                    } else LocalDate.of(x.year!!, 1, 1)
                    if (start.isAfter(end)) continue
                    return Cand(y.end, start, end, "range")
                }
            }
            return null
        }

        private fun seasonStart(season: Season, year: Int): LocalDate {
            val north = hemisphere == Hemisphere.North
            val month = when (season) {
                Season.Spring -> if (north) 3 else 9
                Season.Summer -> if (north) 6 else 12
                Season.Autumn -> if (north) 9 else 3
                Season.Winter -> if (north) 12 else 6
            }
            return LocalDate.of(year, month, 1)
        }

        private fun <T> cued(lang: DateLexicon, i: Int, noun: (Int) -> Pair<T, Int>?): Cued<T>? {
            var p = i
            if (w(p) in lang.articles) p++
            var rel = cueAt(lang, p)
            if (rel != null) p++
            val (value, length) = noun(p) ?: return null
            p += length
            if (rel == null) {
                rel = cueAt(lang, p)
                if (rel != null) p++
            }
            return Cued(value, rel, p)
        }

        private fun cueAt(lang: DateLexicon, i: Int): Int? = when (w(i)) {
            null -> null
            in lang.lastCues -> -1
            in lang.thisCues -> 0
            in lang.nextCues -> 1
            else -> null
        }

        private fun season(lang: DateLexicon, i: Int): Cand? {
            var p = i
            if (w(p) in lang.monthPrepositions) p++
            val cued = cued(lang, p) { at ->
                val text = w(at)
                lang.seasons[text]?.let { (it to false) to 1 } ?: lang.ambiguousSeasons[text]?.let { (it to true) to 1 }
            } ?: return null
            val (season, ambiguous) = cued.value
            val after = yearAfter(lang, cued.end)
            val end = cued.end + (after?.second ?: 0)
            val year = after?.first
            if (ambiguous && year == null && cued.rel == null) return null
            val label = season.name.lowercase()
            fun instance(y: Int) = seasonStart(season, y).let { it to it.plusMonths(3).minusDays(1) }
            val (from, to) = when {
                year != null -> instance(year)
                cued.rel == -1 -> (today.year downTo today.year - 2).map(::instance).first { it.second.isBefore(today) }
                cued.rel == 1 -> (today.year..today.year + 1).map(::instance).first { it.first.isAfter(today) }
                else -> instance(today.year).takeUnless { it.first.isAfter(today) } ?: instance(today.year - 1)
            }
            return Cand(end, from, to, label)
        }

        private fun holiday(lang: DateLexicon, i: Int): Cand? {
            var p = i
            if (w(p) in lang.monthPrepositions) p++
            val (holiday, length) = phraseAt(lang.holidays, p) ?: return null
            p += length
            val after = yearAfter(lang, p)
            fun instance(y: Int) = LocalDate.of(y, holiday.startMonth, holiday.startDay) to
                LocalDate.of(y, holiday.endMonth, holiday.endDay)
            val (from, to) = after?.let { instance(it.first) }
                ?: instance(today.year).takeUnless { it.first.isAfter(today) } ?: instance(today.year - 1)
            return Cand(p + (after?.second ?: 0), from, to, holiday.key)
        }

        private fun weekOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(weekStart))

        private fun weekendStart(rel: Int): LocalDate {
            val current = when (today.dayOfWeek) {
                DayOfWeek.SATURDAY -> today
                DayOfWeek.SUNDAY -> today.minusDays(1)
                else -> today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
            }
            return when (rel) {
                0 -> current
                1 -> current.plusWeeks(1)
                else -> today.with(TemporalAdjusters.previous(DayOfWeek.SATURDAY))
                    .let { if (it.plusDays(1).isBefore(today)) it else it.minusWeeks(1) }
            }
        }

        private fun relative(lang: DateLexicon, i: Int): Cand? {
            val cued = cued(lang, i) { phraseAt(lang.units, it) } ?: return null
            val rel = cued.rel ?: return null
            val (from, to) = when (cued.value) {
                DateUnit.Week -> weekOf(today).plusWeeks(rel.toLong()).let { it to it.plusDays(6) }
                DateUnit.Weekend -> weekendStart(rel).let { it to it.plusDays(1) }
                DateUnit.Month -> YearMonth.from(today).plusMonths(rel.toLong()).let { it.atDay(1) to it.atEndOfMonth() }
                DateUnit.Year -> LocalDate.of(today.year + rel, 1, 1) to LocalDate.of(today.year + rel, 12, 31)
            }
            val prefix = when (rel) { -1 -> "last"; 0 -> "this"; else -> "next" }
            return Cand(cued.end, from, to, prefix + "_" + cued.value.name.lowercase())
        }

        private fun simpleDay(lang: DateLexicon, i: Int): Cand? {
            val (offset, length) = phraseAt(lang.days, i) ?: return null
            val date = today.plusDays(offset.toLong())
            val label = when (offset) { 0 -> "today"; -1 -> "yesterday"; else -> "day_before_yesterday" }
            return Cand(i + length, date, date, label)
        }

        private fun weekday(lang: DateLexicon, i: Int): Cand? {
            val cued = cued(lang, i) { at -> lang.weekdays[w(at)]?.let { it to 1 } } ?: return null
            if (cued.rel == 1) return null
            val date = today.with(TemporalAdjusters.previous(cued.value))
            return Cand(cued.end, date, date, "weekday")
        }

        private fun ago(lang: DateLexicon, i: Int): Cand? {
            for ((before, after) in lang.agoPatterns) {
                if (before.isNotEmpty() && !matches(before, i)) continue
                var p = i + before.size
                val text = w(p) ?: continue
                val count = if (text in lang.oneWords) 1 else {
                    text.takeIf { it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in 1..999 } ?: continue
                }
                p++
                val unit = lang.agoUnits[w(p) ?: continue] ?: continue
                p++
                if (after.isNotEmpty() && !matches(after, p)) continue
                val end = p + after.size
                val n = count.toLong()
                return when (unit) {
                    AgoUnit.Day -> today.minusDays(n).let { Cand(end, it, it, "days_ago") }
                    AgoUnit.Week -> weekOf(today.minusWeeks(n)).let { Cand(end, it, it.plusDays(6), "weeks_ago") }
                    AgoUnit.Month -> YearMonth.from(today).minusMonths(n)
                        .let { Cand(end, it.atDay(1), it.atEndOfMonth(), "months_ago") }
                    AgoUnit.Year -> (today.year - count).let {
                        Cand(end, LocalDate.of(it, 1, 1), LocalDate.of(it, 12, 31), "years_ago")
                    }
                }
            }
            return null
        }
    }

    private companion object {
        val DayRegex = Regex("(\\d{1,2})([a-z]{0,3})")
        val IsoRegex = Regex("(\\d{4})-(\\d{1,2}|\\d{4})(?:-(\\d{1,2}))?")
    }
}
