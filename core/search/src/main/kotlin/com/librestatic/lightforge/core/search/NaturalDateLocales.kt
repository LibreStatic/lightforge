package com.librestatic.lightforge.core.search

import java.time.DayOfWeek

internal enum class DateUnit { Week, Weekend, Month, Year }

internal enum class AgoUnit { Day, Week, Month, Year }

internal enum class Season { Spring, Summer, Autumn, Winter }

/** A yearly holiday as an inclusive day range inside one calendar year. */
internal enum class Holiday(val startMonth: Int, val startDay: Int, val endMonth: Int, val endDay: Int, val key: String) {
    Christmas(12, 24, 12, 26, "christmas"),
    NewYear(1, 1, 1, 2, "new_year"),
    NewYearsEve(12, 31, 12, 31, "new_years_eve"),
}

/**
 * The words one language uses in date expressions, all accent-stripped and lowercase (the form
 * `SearchTextNormalizer` produces). Month names split by how safely they read as a date:
 * [months] work alone, [ambiguousMonths] are also everyday words ("may", "march") and need a
 * preposition from [monthPrepositions] or an adjacent day/year, and [monthAbbreviations] need an adjacent
 * day/year.
 */
internal class DateLexicon(
    val months: Map<String, Int>,
    val ambiguousMonths: Map<String, Int>,
    val monthAbbreviations: Map<String, Int>,
    val monthPrepositions: Set<String>,
    val connectors: Set<String>,
    val articles: Set<String>,
    val lastCues: Set<String>,
    val thisCues: Set<String>,
    val nextCues: Set<String>,
    val weekdays: Map<String, DayOfWeek>,
    val units: Map<List<String>, DateUnit>,
    val days: Map<List<String>, Int>,
    val seasons: Map<String, Season>,
    /** Season words that are also everyday words ("fall"): a date only with a year or a last/this/next cue. */
    val ambiguousSeasons: Map<String, Season>,
    val holidays: Map<List<String>, Holiday>,
    /** (words before the number, words after the unit) of "N units ago". */
    val agoPatterns: List<Pair<List<String>, List<String>>>,
    val agoUnits: Map<String, AgoUnit>,
    val oneWords: Set<String>,
    val rangeFrom: List<List<String>>,
    val rangeTo: List<List<String>>,
    val ordinalSuffixes: Set<String>,
)

private fun words(value: String) = value.split(' ')

private fun <T> phrases(vararg pairs: Pair<String, T>): Map<List<String>, T> =
    pairs.associate { words(it.first) to it.second }

private fun set(value: String): Set<String> = value.split(' ').toSet()

private fun monthMap(value: String): Map<String, Int> =
    value.split(' ').filter(String::isNotEmpty).mapNotNull { entry ->
        val (name, month) = entry.split('=')
        name to month.toInt()
    }.toMap()

private fun weekdayMap(value: String): Map<String, DayOfWeek> = value.split(' ').associate { entry ->
    val (name, day) = entry.split('=')
    name to DayOfWeek.of(day.toInt())
}

private fun agoUnitMap(value: String): Map<String, AgoUnit> = value.split(' ').associate { entry ->
    val (name, unit) = entry.split('=')
    name to AgoUnit.valueOf(unit)
}

private fun phraseList(value: String): List<List<String>> = value.split('|').map(::words)

private val English = DateLexicon(
    months = monthMap(
        "january=1 february=2 april=4 june=6 july=7 august=8 september=9 october=10 november=11 december=12",
    ),
    ambiguousMonths = monthMap("march=3 may=5"),
    monthAbbreviations = monthMap("jan=1 feb=2 mar=3 apr=4 jun=6 jul=7 aug=8 sep=9 sept=9 oct=10 nov=11 dec=12"),
    monthPrepositions = set("in"),
    connectors = set("of"),
    articles = set("the"),
    lastCues = set("last"),
    thisCues = set("this"),
    nextCues = set("next"),
    weekdays = weekdayMap("monday=1 tuesday=2 wednesday=3 thursday=4 friday=5 saturday=6 sunday=7"),
    units = phrases(
        "week" to DateUnit.Week, "weekend" to DateUnit.Weekend, "week end" to DateUnit.Weekend,
        "month" to DateUnit.Month, "year" to DateUnit.Year,
    ),
    days = phrases("today" to 0, "yesterday" to -1, "day before yesterday" to -2),
    seasons = mapOf(
        "summer" to Season.Summer, "winter" to Season.Winter, "spring" to Season.Spring,
        "autumn" to Season.Autumn,
    ),
    ambiguousSeasons = mapOf("fall" to Season.Autumn),
    holidays = phrases(
        "christmas" to Holiday.Christmas, "xmas" to Holiday.Christmas,
        "new year" to Holiday.NewYear, "new years" to Holiday.NewYear, "new year s" to Holiday.NewYear,
        "new years eve" to Holiday.NewYearsEve, "new year s eve" to Holiday.NewYearsEve,
    ),
    agoPatterns = listOf(emptyList<String>() to words("ago")),
    agoUnits = agoUnitMap("day=Day days=Day week=Week weeks=Week month=Month months=Month year=Year years=Year"),
    oneWords = set("a an one"),
    rangeFrom = phraseList("from"),
    rangeTo = phraseList("to|until|through|till"),
    ordinalSuffixes = set("st nd rd th"),
)

private val Spanish = DateLexicon(
    months = monthMap(
        "enero=1 febrero=2 marzo=3 abril=4 mayo=5 junio=6 julio=7 agosto=8 septiembre=9 setiembre=9 " +
            "octubre=10 noviembre=11 diciembre=12",
    ),
    ambiguousMonths = emptyMap(),
    monthAbbreviations = monthMap("ene=1 feb=2 mar=3 abr=4 jun=6 jul=7 ago=8 sep=9 sept=9 oct=10 nov=11 dic=12"),
    monthPrepositions = set("en"),
    connectors = set("de del"),
    articles = set("el la los las un una"),
    lastCues = set("pasado pasada ultimo ultima"),
    thisCues = set("este esta"),
    nextCues = set("proximo proxima"),
    weekdays = weekdayMap("lunes=1 martes=2 miercoles=3 jueves=4 viernes=5 sabado=6 domingo=7"),
    units = phrases(
        "semana" to DateUnit.Week, "fin de semana" to DateUnit.Weekend, "finde" to DateUnit.Weekend,
        "mes" to DateUnit.Month, "ano" to DateUnit.Year,
    ),
    days = phrases("hoy" to 0, "ayer" to -1, "anteayer" to -2, "antes de ayer" to -2, "antier" to -2),
    seasons = mapOf(
        "verano" to Season.Summer, "invierno" to Season.Winter, "primavera" to Season.Spring,
        "otono" to Season.Autumn,
    ),
    ambiguousSeasons = emptyMap(),
    holidays = phrases(
        "navidad" to Holiday.Christmas, "navidades" to Holiday.Christmas,
        "ano nuevo" to Holiday.NewYear, "nochevieja" to Holiday.NewYearsEve,
    ),
    agoPatterns = listOf(words("hace") to emptyList()),
    agoUnits = agoUnitMap("dia=Day dias=Day semana=Week semanas=Week mes=Month meses=Month ano=Year anos=Year"),
    oneWords = set("un una"),
    rangeFrom = phraseList("de|desde|del"),
    rangeTo = phraseList("a|hasta|al"),
    ordinalSuffixes = set("o"),
)

private val French = DateLexicon(
    months = monthMap(
        "janvier=1 fevrier=2 avril=4 juin=6 juillet=7 aout=8 septembre=9 octobre=10 novembre=11 decembre=12",
    ),
    ambiguousMonths = monthMap("mars=3 mai=5"),
    monthAbbreviations = monthMap("janv=1 fevr=2 avr=4 juil=7 sept=9 oct=10 nov=11 dec=12"),
    monthPrepositions = set("en"),
    connectors = emptySet(),
    articles = set("le la l les un une"),
    lastCues = set("dernier derniere passe passee"),
    thisCues = set("ce cet cette"),
    nextCues = set("prochain prochaine"),
    weekdays = weekdayMap("lundi=1 mardi=2 mercredi=3 jeudi=4 vendredi=5 samedi=6 dimanche=7"),
    units = phrases(
        "semaine" to DateUnit.Week, "weekend" to DateUnit.Weekend, "week end" to DateUnit.Weekend,
        "week-end" to DateUnit.Weekend, "mois" to DateUnit.Month, "an" to DateUnit.Year,
        "annee" to DateUnit.Year,
    ),
    days = phrases(
        "aujourd hui" to 0, "hier" to -1, "avant hier" to -2, "avant-hier" to -2,
    ),
    seasons = mapOf(
        "ete" to Season.Summer, "hiver" to Season.Winter, "printemps" to Season.Spring,
        "automne" to Season.Autumn,
    ),
    ambiguousSeasons = emptyMap(),
    holidays = phrases("noel" to Holiday.Christmas, "nouvel an" to Holiday.NewYear),
    agoPatterns = listOf(words("il y a") to emptyList()),
    agoUnits = agoUnitMap(
        "jour=Day jours=Day semaine=Week semaines=Week mois=Month an=Year ans=Year annee=Year annees=Year",
    ),
    oneWords = set("un une"),
    rangeFrom = phraseList("de|depuis|du"),
    rangeTo = phraseList("a|jusqu a|jusqua|au"),
    ordinalSuffixes = set("er e"),
)

private val Portuguese = DateLexicon(
    months = monthMap(
        "janeiro=1 fevereiro=2 marco=3 abril=4 maio=5 junho=6 julho=7 agosto=8 setembro=9 outubro=10 " +
            "novembro=11 dezembro=12",
    ),
    ambiguousMonths = emptyMap(),
    monthAbbreviations = monthMap("jan=1 fev=2 mar=3 abr=4 jun=6 jul=7 ago=8 set=9 out=10 nov=11 dez=12"),
    monthPrepositions = set("em"),
    connectors = set("de do"),
    articles = set("o a os as um uma"),
    lastCues = set("passado passada ultimo ultima"),
    thisCues = set("este esta neste nesta"),
    nextCues = set("proximo proxima"),
    weekdays = weekdayMap(
        "sabado=6 domingo=7 segunda-feira=1 terca-feira=2 quarta-feira=3 quinta-feira=4 sexta-feira=5",
    ),
    units = phrases(
        "semana" to DateUnit.Week, "fim de semana" to DateUnit.Weekend, "fds" to DateUnit.Weekend,
        "mes" to DateUnit.Month, "ano" to DateUnit.Year,
    ),
    days = phrases("hoje" to 0, "ontem" to -1, "anteontem" to -2, "antes de ontem" to -2),
    seasons = mapOf(
        "verao" to Season.Summer, "inverno" to Season.Winter, "primavera" to Season.Spring,
        "outono" to Season.Autumn,
    ),
    ambiguousSeasons = emptyMap(),
    holidays = phrases(
        "natal" to Holiday.Christmas, "ano novo" to Holiday.NewYear, "reveillon" to Holiday.NewYearsEve,
    ),
    agoPatterns = listOf(words("ha") to emptyList(), emptyList<String>() to words("atras")),
    agoUnits = agoUnitMap("dia=Day dias=Day semana=Week semanas=Week mes=Month meses=Month ano=Year anos=Year"),
    oneWords = set("um uma"),
    rangeFrom = phraseList("de|desde|do"),
    rangeTo = phraseList("a|ate|ao"),
    ordinalSuffixes = set("o a"),
)

private val Italian = DateLexicon(
    months = monthMap(
        "gennaio=1 febbraio=2 marzo=3 aprile=4 maggio=5 giugno=6 luglio=7 agosto=8 settembre=9 ottobre=10 " +
            "novembre=11 dicembre=12",
    ),
    ambiguousMonths = emptyMap(),
    monthAbbreviations = monthMap("gen=1 feb=2 mar=3 apr=4 mag=5 giu=6 lug=7 ago=8 set=9 ott=10 nov=11 dic=12"),
    monthPrepositions = set("a in ad nel"),
    connectors = set("di del"),
    articles = set("il lo la l i gli le un uno una"),
    lastCues = set("scorso scorsa"),
    thisCues = set("questo questa quest"),
    nextCues = set("prossimo prossima"),
    weekdays = weekdayMap("lunedi=1 martedi=2 mercoledi=3 giovedi=4 venerdi=5 sabato=6 domenica=7"),
    units = phrases(
        "settimana" to DateUnit.Week, "weekend" to DateUnit.Weekend, "fine settimana" to DateUnit.Weekend,
        "mese" to DateUnit.Month, "anno" to DateUnit.Year,
    ),
    days = phrases(
        "oggi" to 0, "ieri" to -1, "l altro ieri" to -2, "avantieri" to -2, "ieri l altro" to -2,
    ),
    seasons = mapOf(
        "estate" to Season.Summer, "inverno" to Season.Winter, "primavera" to Season.Spring,
        "autunno" to Season.Autumn,
    ),
    ambiguousSeasons = emptyMap(),
    holidays = phrases(
        "natale" to Holiday.Christmas, "capodanno" to Holiday.NewYear, "san silvestro" to Holiday.NewYearsEve,
    ),
    agoPatterns = listOf(words("ha") to emptyList(), emptyList<String>() to words("fa")),
    agoUnits = agoUnitMap(
        "giorno=Day giorni=Day settimana=Week settimane=Week mese=Month mesi=Month anno=Year anni=Year",
    ),
    oneWords = set("un uno una"),
    rangeFrom = phraseList("da|dal|dall"),
    rangeTo = phraseList("a|al|fino a"),
    ordinalSuffixes = set("o"),
)

private val German = DateLexicon(
    months = monthMap(
        "januar=1 februar=2 marz=3 april=4 juni=6 juli=7 august=8 september=9 oktober=10 november=11 " +
            "dezember=12",
    ),
    ambiguousMonths = monthMap("mai=5"),
    monthAbbreviations = monthMap("jan=1 feb=2 mrz=3 apr=4 jun=6 jul=7 aug=8 sep=9 sept=9 okt=10 nov=11 dez=12"),
    monthPrepositions = set("im in"),
    connectors = emptySet(),
    articles = set("der die das dem den"),
    lastCues = set("letzte letzten letztes letzter vergangene vergangenen vergangenes"),
    thisCues = set("diese diesen dieses dieser diesem"),
    nextCues = set("nachste nachsten nachstes nachster kommende kommenden kommendes"),
    weekdays = weekdayMap(
        "montag=1 dienstag=2 mittwoch=3 donnerstag=4 freitag=5 samstag=6 sonnabend=6 sonntag=7",
    ),
    units = phrases(
        "woche" to DateUnit.Week, "wochenende" to DateUnit.Weekend, "monat" to DateUnit.Month,
        "jahr" to DateUnit.Year,
    ),
    days = phrases("heute" to 0, "gestern" to -1, "vorgestern" to -2),
    seasons = mapOf(
        "sommer" to Season.Summer, "winter" to Season.Winter, "fruhling" to Season.Spring,
        "herbst" to Season.Autumn,
    ),
    ambiguousSeasons = emptyMap(),
    holidays = phrases(
        "weihnachten" to Holiday.Christmas, "weihnacht" to Holiday.Christmas, "neujahr" to Holiday.NewYear,
        "silvester" to Holiday.NewYearsEve, "sylvester" to Holiday.NewYearsEve,
    ),
    agoPatterns = listOf(words("vor") to emptyList()),
    agoUnits = agoUnitMap(
        "tag=Day tagen=Day woche=Week wochen=Week monat=Month monaten=Month jahr=Year jahren=Year",
    ),
    oneWords = set("ein einem einer einen"),
    rangeFrom = phraseList("von|vom|ab"),
    rangeTo = phraseList("bis"),
    ordinalSuffixes = emptySet(),
)

internal val NaturalDateLanguages: List<DateLexicon> = listOf(English, Spanish, French, Portuguese, Italian, German)
