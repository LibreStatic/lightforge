package com.librestatic.lightforge.core.preferences

/**
 * The cards above Photos the person hid. An entry is "day:<epoch day>" for the card of one day, or the name of a card
 * that is not of a day. A day older than the cards reach is never offered again, so its entry goes.
 */
object HiddenMemoryCards {
    const val Maximum = 200
    /** The cards go ten years back; one more of margin. */
    private const val KeptDays = 11 * 366L
    private const val DayPrefix = "day:"

    fun prune(entries: Set<String>, today: Long): Set<String> {
        val (days, others) = entries.partition { it.startsWith(DayPrefix) }
        val recent = days.mapNotNull { entry -> entry.removePrefix(DayPrefix).toLongOrNull()?.let { it to entry } }
            .filter { it.first >= today - KeptDays }
            .sortedByDescending { it.first }
            .map { it.second }
        return (others.sorted() + recent).take(Maximum).toSet()
    }
}
