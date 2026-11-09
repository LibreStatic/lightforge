package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey

/** What a batch left behind when the app stopped in the middle of it. */
internal data class BatchRenameRecoveryPlan(
    /** The journal entries after checking each pending one against the file's real name. */
    val resolved: List<BatchRenameEntry>,
    /** Files still under a temporary name; each entry renames the temporary name back to the original. */
    val parked: List<BatchRenameEntry>,
    val renamed: Int,
    /** True when the user has to choose: files to restore or renames to undo or keep. */
    val needsDecision: Boolean,
)

internal object BatchRenameRecovery {
    private val Temporary = Regex("""__lfrename_\d+__(\..*)?""")

    fun isTemporary(name: String?): Boolean = name != null && Temporary.matches(name)

    /**
     * [currentNames] is each pending entry's name on the device now (null when the file is gone). A
     * pending entry is done when it already has its new name, parked when it has a temporary name, and
     * otherwise left as it was and counted as not renamed. A batch with nothing pending was finished.
     */
    fun plan(entries: List<BatchRenameEntry>, currentNames: Map<MediaKey, String?>): BatchRenameRecoveryPlan {
        val hadPending = entries.any { it.state == BatchEntryState.Pending }
        val parked = ArrayList<BatchRenameEntry>()
        val resolved = entries.map { entry ->
            if (entry.state != BatchEntryState.Pending) return@map entry
            val current = currentNames[entry.key]
            when {
                current == null -> entry.copy(state = BatchEntryState.Failed)
                isTemporary(current) -> {
                    parked += entry.copy(oldName = current, newName = entry.oldName)
                    entry
                }
                current == entry.newName -> entry.copy(state = BatchEntryState.Done)
                else -> entry.copy(state = BatchEntryState.Failed)
            }
        }
        val renamed = resolved.count { it.state == BatchEntryState.Done }
        return BatchRenameRecoveryPlan(resolved, parked, renamed, needsDecision = hadPending && (parked.isNotEmpty() || renamed > 0))
    }

    /** The entries to hand the apply path: restore parked files and, when asked, undo the renamed ones. */
    fun restoreEntries(plan: BatchRenameRecoveryPlan, undoRenamed: Boolean): List<BatchRenameEntry> =
        plan.parked + if (undoRenamed) {
            plan.resolved.filter { it.state == BatchEntryState.Done }
                .map { it.copy(oldName = it.newName, newName = it.oldName, state = BatchEntryState.Pending) }
        } else emptyList()
}
