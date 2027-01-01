package com.librestatic.lightforge.core.selection

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.model.isServer
import java.io.Serializable

/**
 * Bounded selection representation. QueryAll represents any library size with one query snapshot
 * and only stores explicit exceptions.
 */
sealed interface SelectionSpec : Serializable {
    data class Explicit internal constructor(val keys: Set<MediaKey>) : SelectionSpec

    data class QueryAll internal constructor(
        val querySnapshot: MediaQuery,
        val exclusions: Set<MediaKey>,
    ) : SelectionSpec

    /**
     * Everything that a list with photos of servers too shows. The part on the device is a selection of its own, so
     * that whatever is done to files of the device gets [device] and never sees the rest.
     */
    data class Everywhere internal constructor(
        val device: QueryAll,
        val serverExclusions: Set<MediaKey>,
    ) : SelectionSpec

    companion object {
        fun explicit(keys: Collection<MediaKey> = emptyList()): Explicit =
            Explicit(keys.toSet())

        fun queryAll(
            querySnapshot: MediaQuery,
            exclusions: Collection<MediaKey> = emptyList(),
        ): QueryAll = QueryAll(querySnapshot, exclusions.toSet())

        fun everywhere(device: QueryAll, serverExclusions: Collection<MediaKey> = emptyList()): Everywhere {
            require(serverExclusions.all { it.isServer })
            return Everywhere(device, serverExclusions.toSet())
        }
    }
}

/** Stateless transitions keep ViewModels and saved-state integration straightforward. */
object SelectionReducer {
    /** With [servers], also what the same list shows of servers. */
    fun selectAll(query: MediaQuery, servers: Boolean = false): SelectionSpec =
        SelectionSpec.queryAll(query).let { if (servers) SelectionSpec.everywhere(it) else it }

    fun clear(): SelectionSpec = SelectionSpec.explicit()

    fun toggle(
        selection: SelectionSpec,
        key: MediaKey,
        belongsToQuerySnapshot: Boolean = true,
    ): SelectionSpec = when (selection) {
        is SelectionSpec.Explicit -> {
            val next = selection.keys.toMutableSet()
            if (!next.add(key)) next.remove(key)
            SelectionSpec.explicit(next)
        }
        is SelectionSpec.QueryAll -> {
            if (!belongsToQuerySnapshot || !key.isOnDevice) return selection
            val next = selection.exclusions.toMutableSet()
            if (!next.add(key)) next.remove(key)
            SelectionSpec.queryAll(selection.querySnapshot, next)
        }
        is SelectionSpec.Everywhere ->
            if (key.isServer) {
                if (!belongsToQuerySnapshot) return selection
                val next = selection.serverExclusions.toMutableSet()
                if (!next.add(key)) next.remove(key)
                SelectionSpec.everywhere(selection.device, next)
            } else {
                selection.copy(device = toggle(selection.device, key, belongsToQuerySnapshot) as SelectionSpec.QueryAll)
            }
    }

    fun setSelected(
        selection: SelectionSpec,
        key: MediaKey,
        selected: Boolean,
        belongsToQuerySnapshot: Boolean = true,
    ): SelectionSpec {
        val current = isSelected(selection, key, belongsToQuerySnapshot)
        return if (current == selected) selection else {
            toggle(selection, key, belongsToQuerySnapshot)
        }
    }

    /** Adds [keys] right behind [anchor], so photos that belong together stay together in pick order. */
    fun insertAfter(selection: SelectionSpec.Explicit, anchor: MediaKey, keys: Collection<MediaKey>): SelectionSpec.Explicit {
        if (anchor !in selection.keys) return SelectionSpec.explicit(selection.keys + keys)
        val added = keys.filterNot { it in selection.keys }
        return SelectionSpec.explicit(selection.keys.flatMap { if (it == anchor) listOf(it) + added else listOf(it) })
    }

    /**
     * The 1-based number each photo shows while picking. Photos of one group (see [groupOf]) share a tile and
     * therefore a number, so the numbers on screen never skip.
     */
    fun pickNumbers(keys: Collection<MediaKey>, groupOf: Map<MediaKey, String>): Map<MediaKey, Int> {
        val numbers = HashMap<Any, Int>()
        return keys.associateWith { key -> numbers.getOrPut(groupOf[key] ?: key) { numbers.size + 1 } }
    }

    fun isSelected(
        selection: SelectionSpec,
        key: MediaKey,
        belongsToQuerySnapshot: Boolean = true,
    ): Boolean = when (selection) {
        is SelectionSpec.Explicit -> key in selection.keys
        // A query is about the library of the device. What it selects can be deleted, and nothing on a server is in it.
        is SelectionSpec.QueryAll -> belongsToQuerySnapshot && key.isOnDevice && key !in selection.exclusions
        is SelectionSpec.Everywhere ->
            if (key.isServer) belongsToQuerySnapshot && key !in selection.serverExclusions
            else isSelected(selection.device, key, belongsToQuerySnapshot)
    }

    /** [serverMatchCount] is how many the query of a [SelectionSpec.Everywhere] finds on servers. */
    fun count(selection: SelectionSpec, queryMatchCount: Long? = null, serverMatchCount: Long? = null): Long = when (selection) {
        is SelectionSpec.Explicit -> selection.keys.size.toLong()
        is SelectionSpec.QueryAll -> {
            requireNotNull(queryMatchCount) { "QueryAll count requires its query snapshot count" }
            (queryMatchCount - selection.exclusions.size).coerceAtLeast(0)
        }
        is SelectionSpec.Everywhere -> {
            requireNotNull(serverMatchCount) { "A selection with servers requires their count" }
            count(selection.device, queryMatchCount) + (serverMatchCount - selection.serverExclusions.size).coerceAtLeast(0)
        }
    }
}
