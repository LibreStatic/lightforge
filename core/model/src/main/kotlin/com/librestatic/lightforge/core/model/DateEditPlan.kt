package com.librestatic.lightforge.core.model

import java.time.Instant
import java.time.ZoneId

/** How a batch date edit moves capture times. */
sealed interface DateEditMode {
    /** Moves every item by the same amount. Components may be negative. Days follow the local calendar; hours and minutes are elapsed time. */
    data class Shift(val days: Int, val hours: Int, val minutes: Int) : DateEditMode

    /** Sets the batch to [firstMillis]. With [keepOrder] the earliest item gets it and the rest keep their gaps; otherwise every item gets it. */
    data class SetExact(val firstMillis: Long, val keepOrder: Boolean) : DateEditMode
}

data class DateEditInput(val key: MediaKey, val originalMillis: Long)

data class DateEditChange(val key: MediaKey, val originalMillis: Long, val newMillis: Long)

object DateEditPlanner {
    /**
     * Computes the new capture time of every input, in input order.
     * Throws [IllegalArgumentException] when any resulting time is not after the epoch (<= 0).
     */
    fun plan(inputs: List<DateEditInput>, mode: DateEditMode, zone: ZoneId): List<DateEditChange> {
        if (inputs.isEmpty()) return emptyList()
        val result = when (mode) {
            is DateEditMode.Shift -> inputs.map { input ->
                val moved = Instant.ofEpochMilli(input.originalMillis)
                    .atZone(zone)
                    .plusDays(mode.days.toLong())
                    .toInstant()
                    .toEpochMilli()
                val elapsed = (mode.hours.toLong() * 60L + mode.minutes.toLong()) * 60_000L
                DateEditChange(input.key, input.originalMillis, Math.addExact(moved, elapsed))
            }
            is DateEditMode.SetExact -> {
                val earliest = inputs.minOf { it.originalMillis }
                inputs.map { input ->
                    val target = if (mode.keepOrder) {
                        Math.addExact(mode.firstMillis, input.originalMillis - earliest)
                    } else {
                        mode.firstMillis
                    }
                    DateEditChange(input.key, input.originalMillis, target)
                }
            }
        }
        require(result.all { it.newMillis > 0L }) { "A capture date must be after 1970-01-01" }
        return result
    }
}
