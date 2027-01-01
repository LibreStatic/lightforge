package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaActionPhase
import com.librestatic.lightforge.core.mediastore.MediaActionSnapshot

/**
 * Whether a system consent flow still owns the next write. A finished flow keeps its Complete state
 * until the next action replaces it, so it must not count as in progress.
 */
/** A system confirmation was launched and its result has not come back yet. */
internal fun systemRequestInFlight(state: MediaActionSnapshot?): Boolean =
    state?.phase is MediaActionPhase.AwaitingSystem

internal fun systemActionBlocksNewWrite(state: MediaActionSnapshot?): Boolean =
    state != null && state.phase != MediaActionPhase.Complete
