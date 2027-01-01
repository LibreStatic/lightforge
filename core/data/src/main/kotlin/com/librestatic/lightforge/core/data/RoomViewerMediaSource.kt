package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.selection.MediaQuery
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ViewerMediaWindow(
    val items: List<TimelineMedia>,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    /** The stacks whose photos are among [items]; only filled by [RoomViewerMediaSource.stackedWindow]. */
    val stacks: List<ViewerStack> = emptyList(),
)

/**
 * Builds the window from keyset pages fetched with `radius + 1` rows. A stale anchor (renamed file,
 * repaired date, edited size) can make its own row show up in either page; it is dropped so the
 * viewer never receives the same item twice.
 */
internal fun assembleViewerWindow(
    previous: List<TimelineMedia>,
    anchor: TimelineMedia,
    next: List<TimelineMedia>,
    radius: Int,
): ViewerMediaWindow {
    val before = previous.filterNot { it.key == anchor.key }
    val after = next.filterNot { it.key == anchor.key }
    return ViewerMediaWindow(
        items = before.take(radius).asReversed() + anchor + after.take(radius),
        hasPrevious = before.size > radius,
        hasNext = after.size > radius,
    )
}

/** Loads a bounded, source-ordered window around the viewer anchor. */
class RoomViewerMediaSource(database: GalleryDatabase) {
    private val dao = database.libraryDao()
    private val stackDao = database.photoStackDao()

    /** The stack [anchor] belongs to with the photos [query] allows, or null when it stands alone there. */
    suspend fun stackOf(query: MediaQuery, anchor: MediaKey): ViewerStack? =
        stacks(query, listOf(anchor)).firstOrNull { anchor in it }

    /**
     * The window of a grid that folds stacks: each stack takes the place of its main photo and shows its
     * photos one after another, wherever their own dates would put them.
     */
    suspend fun stackedWindow(
        query: MediaQuery,
        anchor: TimelineMedia,
        radius: Int = DefaultRadius,
        /** Whether the list has photos of servers too. */
        servers: Boolean = false,
    ): ViewerMediaWindow {
        require(radius in 1..MaxRadius)
        require(query.foldsStacks)
        // A photo inside a stack sits where the stack's main photo does, not at its own date.
        val own = stackOf(query, anchor.key)
        val pivot = own?.let { stack -> stack.photos.first { it.key == stack.main } } ?: anchor
        suspend fun side(side: ViewerPageSide) =
            page(query, pivot, side, radius + 1, servers, foldStacks = true)
                .map(MediaItemEntity::toTimelineMedia)
        val folded = assembleViewerWindow(side(ViewerPageSide.Previous), pivot, side(ViewerPageSide.Next), radius)
        return unfoldStacks(folded, stacks(query, folded.items.map { it.key }))
    }

    private suspend fun stacks(query: MediaQuery, keys: List<MediaKey>): List<ViewerStack> =
        stackDao.viewerStackRows(buildViewerStackQuery(query, keys))
            .groupBy { it.viewerStackId }
            .mapNotNull { (id, rows) ->
                val photos = rows.map { it.media.toTimelineMedia() }
                val cover = rows.indexOfFirst { it.viewerStackCover }.coerceAtLeast(0)
                ViewerStack.of(id, photos[cover].key, photos)
            }

    suspend fun window(
        query: MediaQuery,
        anchor: TimelineMedia,
        radius: Int = DefaultRadius,
        servers: Boolean = false,
    ): ViewerMediaWindow {
        require(radius in 1..MaxRadius)
        require(query.scope !is MediaQuery.Scope.Search) {
            "Search viewer windows are resolved by the search result source"
        }
        val previous = page(query, anchor, ViewerPageSide.Previous, radius + 1, servers)
        val next = page(query, anchor, ViewerPageSide.Next, radius + 1, servers)
        return assembleViewerWindow(
            previous = previous.map(MediaItemEntity::toTimelineMedia),
            anchor = anchor,
            next = next.map(MediaItemEntity::toTimelineMedia),
            radius = radius,
        )
    }

    /**
     * Every item of [query] in source order, found by walking windows outward from [anchor] (which
     * is part of the result). Stops after [maxItems] items so a huge library stays bounded.
     */
    suspend fun all(
        query: MediaQuery,
        anchor: TimelineMedia,
        maxItems: Int = DefaultMaxAll,
        servers: Boolean = false,
    ): List<TimelineMedia> {
        val first = window(query, anchor, MaxRadius, servers)
        val after = ArrayList<TimelineMedia>()
        val before = ArrayDeque<TimelineMedia>()
        val anchorIndex = first.items.indexOfFirst { it.key == anchor.key }.coerceAtLeast(0)
        after += first.items.drop(anchorIndex)
        before.addAll(first.items.take(anchorIndex))
        var hasNext = first.hasNext
        var hasPrevious = first.hasPrevious
        while (hasNext && after.size + before.size < maxItems) {
            val cursor = after.last()
            val next = window(query, cursor, MaxRadius, servers)
            val fresh = next.items.dropWhile { it.key != cursor.key }.drop(1)
            if (fresh.isEmpty()) break
            after += fresh
            hasNext = next.hasNext
        }
        while (hasPrevious && after.size + before.size < maxItems) {
            val cursor = before.firstOrNull() ?: after.first()
            val previous = window(query, cursor, MaxRadius, servers)
            val fresh = previous.items.takeWhile { it.key != cursor.key }
            if (fresh.isEmpty()) break
            before.addAll(0, fresh)
            hasPrevious = previous.hasPrevious
        }
        return (before + after).distinctBy { it.key }
    }

    private suspend fun page(
        query: MediaQuery,
        anchor: TimelineMedia,
        side: ViewerPageSide,
        limit: Int,
        servers: Boolean = false,
        foldStacks: Boolean = false,
    ): List<MediaItemEntity> {
        if (!servers || !ServerTimelineQuery.covers(query)) {
            return dao.rawSelectionPage(buildViewerPageQuery(query, anchor, side, limit, foldStacks))
        }
        val near = ServerTimelineQuery.viewerDates(query, anchor, side, limit) { dates ->
            dao.rawSelectionPage(dates).map { it.timelineSortMillis }
        }
        return dao.rawSelectionPage(ServerTimelineQuery.viewerPage(near, anchor, side, limit, foldStacks))
    }

    companion object {
        const val DefaultRadius = 80
        const val MaxRadius = 200
        const val DefaultMaxAll = 5_000
    }
}

internal enum class ViewerPageSide { Previous, Next }

internal fun buildViewerPageQuery(
    query: MediaQuery,
    anchor: TimelineMedia,
    side: ViewerPageSide,
    limit: Int,
    /** Leaves out the photos of a stack that the grid shows only through its main photo. */
    foldStacks: Boolean = false,
): SimpleSQLiteQuery {
    val args = mutableListOf<Any>()
    val from = when (val scope = query.scope) {
        is MediaQuery.Scope.VirtualAlbum -> {
            args += scope.albumId
            "virtual_album_media vm JOIN media_items m ON m.volumeName=vm.volumeName " +
                "AND m.mediaStoreId=vm.mediaStoreId"
        }
        is MediaQuery.Scope.PhysicalAlbum,
        MediaQuery.Scope.Timeline -> "media_items m"
        else -> CleanupScopeSql.from(scope)
            ?: error("Viewer navigation does not support ${scope::class.simpleName}")
    }
    val where = mutableListOf<String>()
    if (query.scope is MediaQuery.Scope.VirtualAlbum) where += "vm.albumId=?"
    (query.scope as? MediaQuery.Scope.PhysicalAlbum)?.let { scope ->
        where += "m.volumeName=?"; args += scope.volumeName
        where += "m.bucketId=?"; args += scope.bucketId
    }
    CleanupScopeSql.addPredicates(query.scope, where, args)
    addListedPredicates(query, "m", where, args)
    if (foldStacks) where += foldedStackPredicate(query, args)

    // The trash grid always lists the soonest expiry first, so the viewer pages the same way.
    val ascendingSource = query.trashedOnly || query.sort == MediaQuery.Sort.OldestFirst
    val beforeInSource = side == ViewerPageSide.Previous
    // In ascending order, rows before/after the anchor have smaller/larger keys.
    // Descending order reverses those comparisons while keeping the assembled
    // viewer window in exactly the same order as the source gallery.
    val useGreaterThan = ascendingSource != beforeInSource
    val comparison = if (useGreaterThan) ">" else "<"
    val order = query.sortField.order
    val sortExpression = order.expression("m.", query.shuffleSeed)
    val sortAnchor = order.value(anchor.orderedRow(), query.shuffleSeed)
    val components = buildList<Pair<String, Any>> {
        if (query.trashedOnly) {
            add("COALESCE(m.dateExpiresSeconds, 9223372036854775807)" to
                (anchor.dateExpiresMillis?.floorDiv(1_000L) ?: Long.MAX_VALUE))
        } else {
            groupComponent(query.grouping, anchor)?.let(::add)
            add(sortExpression to sortAnchor)
        }
        add("m.mediaStoreId" to anchor.key.mediaStoreId)
        add("m.volumeName" to anchor.key.volumeName)
    }
    fun placeholder(index: Int) = if (components[index].first == sortExpression) order.placeholder else "?"
    where += components.indices.joinToString(prefix = "(", postfix = ")", separator = " OR ") { index ->
        buildString {
            append('(')
            for (prefix in 0 until index) {
                if (prefix > 0) append(" AND ")
                append(components[prefix].first).append("=").append(placeholder(prefix))
                args += components[prefix].second
            }
            if (index > 0) append(" AND ")
            append(components[index].first).append(' ').append(comparison).append(' ').append(placeholder(index)).append(')')
            args += components[index].second
        }
    }

    // Previous rows are queried nearest-first and reversed when the window is assembled.
    val queryAscending = if (beforeInSource) !ascendingSource else ascendingSource
    val direction = if (queryAscending) "ASC" else "DESC"
    args += limit
    val ordering = components.joinToString { "${it.first} $direction" }
    return SimpleSQLiteQuery(
        "SELECT m.* FROM $from WHERE ${where.joinToString(" AND ")} " +
            "ORDER BY $ordering LIMIT ?",
        args.toTypedArray(),
    )
}

/** The conditions, beyond its scope, that make a row of [alias] part of [query]. */
internal fun addListedPredicates(query: MediaQuery, alias: String, where: MutableList<String>, args: MutableList<Any>) {
    where += "$alias.isAccessible=1"
    where += "$alias.isTrashed=?"; args += if (query.trashedOnly) 1 else 0
    val archived = "EXISTS (SELECT 1 FROM archived_media am WHERE " +
        "am.volumeName=$alias.volumeName AND am.mediaStoreId=$alias.mediaStoreId)"
    when (query.archiveMode) {
        MediaQuery.ArchiveMode.Exclude -> where += "NOT $archived"
        MediaQuery.ArchiveMode.Include -> Unit
        MediaQuery.ArchiveMode.Only -> where += archived
    }
    if (query.favoriteOnly) where += "$alias.isFavorite=1"
    kindsClause(listOf(query.kindFilter) + query.extraKinds, alias)?.let(where::add)
    FolderSelectionSql.predicate(
        alias = alias,
        defaultSelected = query.folderMode == MediaQuery.FolderMode.AllExceptExcluded,
        rules = query.folderRules,
        args = args,
    )?.let(where::add)
    query.fromTimelineMillisInclusive?.let { where += "$alias.timelineSortMillis>=?"; args += it }
    query.toTimelineMillisExclusive?.let { where += "$alias.timelineSortMillis<?"; args += it }
}

internal val MediaQuery.SortField.order: MediaOrder
    get() = when (this) {
        MediaQuery.SortField.DateTaken -> MediaOrder.DateTaken
        MediaQuery.SortField.DateModified -> MediaOrder.DateModified
        MediaQuery.SortField.Name -> MediaOrder.Name
        MediaQuery.SortField.NameExact -> MediaOrder.NameExact
        MediaQuery.SortField.Path -> MediaOrder.Path
        MediaQuery.SortField.Size -> MediaOrder.Size
        MediaQuery.SortField.Random -> MediaOrder.Random
    }

internal fun groupComponent(
    grouping: MediaQuery.Grouping,
    anchor: TimelineMedia,
): Pair<String, Any>? {
    if (grouping == MediaQuery.Grouping.None) return null
    val pattern = when (grouping) {
        MediaQuery.Grouping.Day -> "yyyy-MM-dd"
        MediaQuery.Grouping.Month -> "yyyy-MM"
        MediaQuery.Grouping.Year -> "yyyy"
        MediaQuery.Grouping.None -> error("Handled above")
    }
    val sqlPattern = when (grouping) {
        MediaQuery.Grouping.Day -> "%Y-%m-%d"
        MediaQuery.Grouping.Month -> "%Y-%m"
        MediaQuery.Grouping.Year -> "%Y"
        MediaQuery.Grouping.None -> error("Handled above")
    }
    val key = Instant.ofEpochMilli(anchor.timelineSortMillis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern))
    return "strftime('$sqlPattern', m.timelineSortMillis/1000, 'unixepoch', 'localtime')" to key
}
