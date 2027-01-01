package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.selection.MediaQuery

/** True for the Photos timeline, the only grid that shows a stack as one tile. */
val MediaQuery.foldsStacks: Boolean
    get() = scope == MediaQuery.Scope.Timeline && !trashedOnly && !favoriteOnly &&
        archiveMode != MediaQuery.ArchiveMode.Only &&
        fromTimelineMillisInclusive == null && toTimelineMillisExclusive == null

/** Every photo [query] allows of the stacks that hold any of [keys], stack by stack in their own order. */
internal fun buildViewerStackQuery(query: MediaQuery, keys: List<MediaKey>): SimpleSQLiteQuery {
    val args = mutableListOf<Any>()
    val wanted = keys.groupBy({ it.volumeName }, { it.mediaStoreId }).entries
        .joinToString(" OR ") { (volume, ids) ->
            args += volume
            "(k.volumeName=? AND k.mediaStoreId IN (${ids.joinToString(",")}))"
        }.ifEmpty { "0" }
    val where = mutableListOf(
        "p.stackId IN (SELECT k.stackId FROM photo_stack_members k WHERE $wanted)",
        "m.mediaType=1",
    )
    addListedPredicates(query, "m", where, args)
    return SimpleSQLiteQuery(
        "SELECT m.*, p.stackId AS viewerStackId, " +
            "(m.volumeName=s.coverVolumeName AND m.mediaStoreId=s.coverMediaStoreId) AS viewerStackCover " +
            "FROM photo_stack_members p JOIN photo_stacks s ON s.stackId=p.stackId " +
            "JOIN media_items m ON m.volumeName=p.volumeName AND m.mediaStoreId=p.mediaStoreId " +
            "WHERE ${where.joinToString(" AND ")} " +
            "ORDER BY p.stackId, p.ordinal, m.volumeName, m.mediaStoreId",
        args.toTypedArray(),
    )
}

/**
 * Keeps a row of `m` unless another photo that [query] also allows stands for its stack: the cover, or the
 * first photo when the cover is not there. The timeline ranks its representatives the same way.
 */
internal fun foldedStackPredicate(query: MediaQuery, args: MutableList<Any>): String {
    val other = mutableListOf(
        "p.volumeName=m.volumeName",
        "p.mediaStoreId=m.mediaStoreId",
        "o.mediaType=1",
    )
    addListedPredicates(query, "o", other, args)
    val isCover = "(p.volumeName=s.coverVolumeName AND p.mediaStoreId=s.coverMediaStoreId)"
    val otherIsCover = "(q.volumeName=s.coverVolumeName AND q.mediaStoreId=s.coverMediaStoreId)"
    val otherComesFirst = "(q.ordinal<p.ordinal OR (q.ordinal=p.ordinal AND (q.volumeName<p.volumeName OR " +
        "(q.volumeName=p.volumeName AND q.mediaStoreId<p.mediaStoreId))))"
    other += "NOT $isCover"
    other += "($otherIsCover OR $otherComesFirst)"
    return "(m.mediaType<>1 OR NOT EXISTS (SELECT 1 FROM photo_stack_members p " +
        "JOIN photo_stacks s ON s.stackId=p.stackId " +
        "JOIN photo_stack_members q ON q.stackId=p.stackId " +
        "JOIN media_items o ON o.volumeName=q.volumeName AND o.mediaStoreId=q.mediaStoreId " +
        "WHERE ${other.joinToString(" AND ")}))"
}

/** Puts every photo of a stack where its main photo is in [folded], once per stack. */
internal fun unfoldStacks(folded: ViewerMediaWindow, stacks: List<ViewerStack>): ViewerMediaWindow {
    if (stacks.isEmpty()) return folded
    val byPhoto = HashMap<MediaKey, ViewerStack>()
    stacks.forEach { stack -> stack.photos.forEach { byPhoto[it.key] = stack } }
    val placed = HashSet<String>()
    val items = ArrayList<TimelineMedia>()
    folded.items.forEach { item ->
        val stack = byPhoto[item.key]
        if (stack == null) items += item else if (placed.add(stack.id)) items += stack.photos
    }
    return folded.copy(items = items, stacks = stacks.filter { it.id in placed })
}
