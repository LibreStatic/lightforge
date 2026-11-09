package com.librestatic.lightforge.core.mediastore

/** One file of a batch: where it is now and the name the planner chose for it. */
data class RenameOrderEntry(val folderKey: String, val from: String, val to: String)

/** One real rename: entry [index] gets [toName]; a [temporary] step parks a file to break a cycle. */
data class RenameStep(val index: Int, val toName: String, val temporary: Boolean)

/**
 * The planner guarantees the final names are unique, but a file system rename of `a -> b` fails while
 * another item still holds `b` (`b -> a` swaps, or `1 -> 2 -> 3` shifts). This orders the renames so
 * a target is never taken, and parks one item under a temporary name only when a true cycle remains.
 */
object BatchRenameOrdering {
    fun order(entries: List<RenameOrderEntry>): List<RenameStep> {
        val steps = ArrayList<RenameStep>()
        entries.indices.groupBy { entries[it].folderKey }.values.forEach { group ->
            val current = HashMap<Int, String>()
            group.forEach { current[it] = entries[it].from }
            val pending = LinkedHashSet(group)
            while (pending.isNotEmpty()) {
                val occupied = pending.groupBy { current.getValue(it).lowercase() }
                val ready = pending.firstOrNull { i ->
                    occupied[entries[i].to.lowercase()].orEmpty().all { it == i }
                }
                if (ready != null) {
                    steps += RenameStep(ready, entries[ready].to, temporary = false)
                    pending.remove(ready)
                } else {
                    val parked = pending.first()
                    val temp = temporaryName(parked, entries[parked].from)
                    steps += RenameStep(parked, temp, temporary = true)
                    current[parked] = temp
                }
            }
        }
        return steps
    }

    private fun temporaryName(index: Int, from: String): String {
        val dot = from.lastIndexOf('.')
        val extension = if (dot > 0) from.substring(dot) else ""
        return "__lfrename_${index}__$extension"
    }
}
