package com.librestatic.lightforge.feature.viewer

/**
 * An A-B repeat region of the video being watched, in milliseconds. Either point can be missing
 * while the user is still choosing; the loop only runs once both are set and at least
 * [MinLengthMillis] apart, which every operation here preserves.
 */
data class AbLoop(val startMillis: Long? = null, val endMillis: Long? = null) {
    /** True when playback should loop between the two points. */
    val isActive: Boolean get() = startMillis != null && endMillis != null

    val isEmpty: Boolean get() = startMillis == null && endMillis == null

    /** Marks A at [positionMillis]. If B is no longer far enough after it, B is dropped. */
    fun withStartAt(positionMillis: Long, durationMillis: Long = Long.MAX_VALUE): AbLoop {
        val a = positionMillis.coerceIn(0L, durationMillis.coerceAtLeast(0L))
        val b = endMillis?.takeIf { it - a >= MinLengthMillis }
        return AbLoop(a, b)
    }

    /** Marks B at [positionMillis]. If A is no longer far enough before it, A is dropped. */
    fun withEndAt(positionMillis: Long, durationMillis: Long = Long.MAX_VALUE): AbLoop {
        val b = positionMillis.coerceIn(0L, durationMillis.coerceAtLeast(0L))
        val a = startMillis?.takeIf { b - it >= MinLengthMillis }
        return AbLoop(a, b)
    }

    /** Moves A by [deltaMillis], clamped to the start of the video and to [MinLengthMillis] before B. */
    fun nudgeStart(deltaMillis: Long): AbLoop {
        val a = startMillis ?: return this
        val upper = endMillis?.let { it - MinLengthMillis } ?: Long.MAX_VALUE
        return copy(startMillis = (a + deltaMillis).coerceIn(0L, upper.coerceAtLeast(0L)))
    }

    /** Moves B by [deltaMillis], clamped to [durationMillis] and to [MinLengthMillis] after A. */
    fun nudgeEnd(deltaMillis: Long, durationMillis: Long = Long.MAX_VALUE): AbLoop {
        val b = endMillis ?: return this
        val lower = startMillis?.let { it + MinLengthMillis } ?: 0L
        val upper = durationMillis.coerceAtLeast(0L)
        // A video shorter than the minimum length simply keeps B where it is.
        if (upper < lower) return this
        return copy(endMillis = (b + deltaMillis).coerceIn(lower, upper))
    }

    companion object {
        const val MinLengthMillis = 500L
        const val NudgeMillis = 100L
        val None = AbLoop()
    }
}
