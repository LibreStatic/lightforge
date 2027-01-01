package com.librestatic.lightforge.core.designsystem

/** What the navigation panel does while the content is scrolled. */
enum class NavigationPanelScrollBehavior { Hide, Dim, Keep }

/** The choices of the person about the floating navigation panel. */
data class NavigationPanelRules(
    val namesAtStart: Boolean = true,
    val namesOnChange: Boolean = true,
    val onScroll: NavigationPanelScrollBehavior = NavigationPanelScrollBehavior.Hide,
    val dimWhenIdle: Boolean = true,
    val idleMillis: Long = 5_000,
)

/**
 * Whether the panel shows its names, is put away or is faded. Every change is a plain function of
 * the previous state, so the timers and gestures that drive it live outside.
 */
data class NavigationPanelState(
    val expanded: Boolean = false,
    val hidden: Boolean = false,
    /** A scroll that went past [ScrollSlopDp] is going on. */
    val scrolling: Boolean = false,
    val idle: Boolean = false,
    /** Distance in dp moved in one direction; positive goes towards the end of the list. */
    val travel: Float = 0f,
) {
    fun showNames() = copy(expanded = true, hidden = false, idle = false)

    fun namesTimedOut() = copy(expanded = false)

    /** A finger on the content: the names make room at once. */
    fun contentTouched() = copy(expanded = false, idle = false)

    fun panelTouched() = copy(idle = false)

    /**
     * [consumed] is what the content really moved and [leftover] what it could not, both in dp and
     * positive towards the end of the list. Only real movement puts the panel away, so a list too
     * short to scroll and the bounce at either end leave it where it is.
     */
    fun scrolled(rules: NavigationPanelRules, consumed: Float, leftover: Float): NavigationPanelState {
        // Pulled further down at the top of the list.
        if (consumed == 0f && leftover < 0f) return copy(hidden = false, idle = false, travel = 0f)
        if (consumed == 0f) return this
        val moved = if (travel * consumed < 0f) consumed else travel + consumed
        if (!scrolling && kotlin.math.abs(moved) < ScrollSlopDp) return copy(travel = moved)
        val putAway = when {
            rules.onScroll != NavigationPanelScrollBehavior.Hide -> false
            moved >= HideTravelDp -> true
            moved <= -ShowTravelDp -> false
            else -> hidden
        }
        return copy(expanded = false, idle = false, scrolling = true, hidden = putAway, travel = moved)
    }

    fun scrollStopped() = copy(scrolling = false, travel = 0f)

    fun idleTimedOut(rules: NavigationPanelRules) =
        if (rules.dimWhenIdle) copy(idle = true, expanded = false) else this

    /** Another screen is shown: it starts with the panel in full. */
    fun screenChanged() = copy(hidden = false, idle = false, scrolling = false, travel = 0f)

    /**
     * What is drawn. With a screen reader or switch access ([assisted]) the panel is never put away
     * nor faded; with the keyboard on it ([focused]) neither.
     */
    fun appearance(rules: NavigationPanelRules, assisted: Boolean, focused: Boolean): NavigationPanelAppearance =
        if (assisted || focused) {
            NavigationPanelAppearance(visible = true, dimmed = false, expanded = expanded && !assisted)
        } else {
            NavigationPanelAppearance(
                visible = !(hidden && rules.onScroll == NavigationPanelScrollBehavior.Hide),
                dimmed = (idle && rules.dimWhenIdle) ||
                    (scrolling && rules.onScroll != NavigationPanelScrollBehavior.Keep),
                expanded = expanded,
            )
        }

    companion object {
        const val ScrollSlopDp = 8f
        const val HideTravelDp = 56f
        const val ShowTravelDp = 24f
        const val NamesMillis = 2_500L

        /** With no scroll movement for this long the scroll is over. */
        const val ScrollSettleMillis = 250L
    }
}

data class NavigationPanelAppearance(val visible: Boolean, val dimmed: Boolean, val expanded: Boolean)
