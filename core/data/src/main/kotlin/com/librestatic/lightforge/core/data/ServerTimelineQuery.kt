package com.librestatic.lightforge.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.librestatic.lightforge.core.database.MediaItemColumns
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.database.OrderedRow
import com.librestatic.lightforge.core.database.ServerItemAsMediaColumns
import com.librestatic.lightforge.core.database.ServerItemGeneration
import com.librestatic.lightforge.core.database.ServerItemsVolume
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.FolderSelectionMode
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.selection.MediaQuery
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The timeline and the viewer with the photos of server collections among the ones of the device. Only for when a
 * collection is shown in Photos: without one, [GalleryTimelineQuery] and [buildViewerPageQuery] go on as they are.
 *
 * Each table is read in the order of its own index and SQLite takes the next row of either one, so a page costs the
 * same wherever it is. That needs an order that is a plain column of both sides, and a cursor inside each side.
 *
 * The folder rules of Photos are about folders of the device. A collection has its own switch instead.
 */
internal object ServerTimelineQuery {
    /**
     * A page of the timeline from [key] on, or [up] from it with the nearest row first. Only the photos of [dates] are
     * looked at, which has to hold the whole page: see [wholeGroups].
     */
    fun page(
        settings: LibrarySettings,
        limit: Int,
        key: OrderedRow? = null,
        up: Boolean = false,
        dates: Dates = Dates(),
        collapsed: Boolean = true,
        /** Whether the photos of servers take part. */
        servers: Boolean = true,
        /** The kinds of audio that take part, which they do only while Photos shows everything. */
        audio: Set<AudioKind> = emptySet(),
    ): SimpleSQLiteQuery {
        require(limit in 1..500)
        val ascending = settings.ascending != up
        val order = settings.sort.order
        // The day, month or year of a date goes the same way as the date itself.
        val byDate = order == MediaOrder.DateTaken
        val pattern = settings.grouping.pattern?.takeIf { !byDate }
        val columns = if (byDate) ByDate else listOfNotNull(pattern?.let { "groupKey" }, "orderKey", "mediaStoreId", "volumeName")
        val cursor = key?.let {
            Cursor(
                listOfNotNull(
                    pattern?.let { _ -> Part("groupKey", settings.grouping.group(it.timelineSortMillis)) },
                    Part(if (byDate) "timelineSortMillis" else "orderKey", order.value(it, settings.shuffleSeed), order.placeholder),
                    Part("mediaStoreId", it.mediaStoreId),
                    Part("volumeName", it.volumeName),
                ),
                ascending,
            )
        }
        val extra = listOfNotNull(
            pattern?.let { "${localDate(it)} AS groupKey" },
            if (byDate) null else "${order.expression("", settings.shuffleSeed)} AS orderKey",
        ).joinToString("") { ", $it" }
        val args = mutableListOf<Any>()
        val rows = union(settings, collapsed, extra, cursor, args, dates, servers, audio.takeIf { settings.showsEverything() }.orEmpty())
        args += limit
        return SimpleSQLiteQuery("$rows ORDER BY ${columns.direction(ascending)} LIMIT ?", args.toTypedArray())
    }

    private fun LibraryGrouping.group(millis: Long): String {
        val format = when (this) {
            LibraryGrouping.Day -> "yyyy-MM-dd"
            LibraryGrouping.Month -> "yyyy-MM"
            LibraryGrouping.Year -> "yyyy"
            LibraryGrouping.None -> error("No date group requested")
        }
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(format))
    }

    /** From the first one on, and before the second one. */
    data class Dates(val from: Long? = null, val until: Long? = null)

    /**
     * Whole days, months or years that hold the next [limit] photos after [from], or from the start without it. Inside
     * a group the order is another one, for example by name: only with all of its photos is it known which are next, and
     * there is no need to look at the ones of any other group. [byDate] gives the dates of the photos after a place, by
     * date and in the direction of the list.
     */
    suspend fun wholeGroups(
        grouping: LibraryGrouping,
        ascending: Boolean,
        limit: Int,
        from: Long?,
        byDate: suspend (OrderedRow?) -> List<Long>,
    ): Dates {
        val own = from?.let { grouping.dates(it) }
        val edge = own?.let {
            // Beyond every photo of the group, and before any other.
            if (ascending) place(it.until!! - 1, Long.MAX_VALUE, "\uFFFF") else place(it.from!!, 0, "!")
        }
        val last = byDate(edge).takeIf { it.size >= limit }?.last()?.let { grouping.dates(it) }
        return if (ascending) Dates(own?.from, last?.until) else Dates(last?.from, own?.until)
    }

    fun place(millis: Long, id: Long, volumeName: String) = OrderedRow(volumeName, id, millis, 0, null, null, 0)

    private fun LibraryGrouping.dates(millis: Long): Dates {
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val (first, next) = when (this) {
            LibraryGrouping.Day -> day to day.plusDays(1)
            LibraryGrouping.Month -> day.withDayOfMonth(1).let { it to it.plusMonths(1) }
            LibraryGrouping.Year -> day.withDayOfYear(1).let { it to it.plusYears(1) }
            LibraryGrouping.None -> error("No date group requested")
        }
        return Dates(first.atStartOfDay(zone).toInstant().toEpochMilli(), next.atStartOfDay(zone).toInstant().toEpochMilli())
    }

    /** Every row in the order of [settings], for pages by position. */
    fun list(settings: LibrarySettings, collapsed: Boolean): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val order = settings.sort.order
        // The day, month or year of a date goes the same way as the date itself.
        if (order == MediaOrder.DateTaken) {
            return SimpleSQLiteQuery(
                "${union(settings, collapsed, "", null, args)} ORDER BY ${ByDate.direction(settings.ascending)}", args.toTypedArray(),
            )
        }
        val group = settings.grouping.pattern?.let(::localDate)
        val keys = listOfNotNull(group?.let { "groupKey" }, "orderKey", "mediaStoreId", "volumeName")
        val extra = listOfNotNull(group?.let { "$it AS groupKey" }, "${order.expression("", settings.shuffleSeed)} AS orderKey")
        return SimpleSQLiteQuery(
            "${union(settings, collapsed, extra.joinToString("") { ", $it" }, null, args)} ORDER BY ${keys.direction(settings.ascending)}",
            args.toTypedArray(),
        )
    }

    /**
     * How many photos of servers there are each day, to be added to the ones of the device. The days are counted in
     * [offsets], times with one difference to UTC each, because a division takes a fraction of what a calendar does
     * and the index has all it needs. A day in which the clock changed comes twice.
     */
    fun serverDayCounts(settings: LibrarySettings, offsets: List<Offset>): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val kinds = kindsClause(settings.kinds(), alias = null)?.let { " AND $it" }.orEmpty()
        val counts = offsets.joinToString(" UNION ALL ") {
            args.addAll(listOf(it.millis, it.dates.from!!, it.dates.until!!))
            "SELECT (timelineSortMillis+?)/86400000 AS epochDay, COUNT(*) AS count, MIN(timelineSortMillis) AS firstMillis, itemId AS id " +
                "FROM server_items WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NULL " +
                "AND timelineSortMillis>=? AND timelineSortMillis<?$kinds GROUP BY 1"
        }
        return SimpleSQLiteQuery(
            "SELECT DATE(c.epochDay*86400, 'unixepoch') AS day, c.count, c.id AS mediaStoreId, '$ServerItemsVolume' AS volumeName, " +
                "$ServerItemGeneration AS generationModified FROM ($counts) c CROSS JOIN server_items s ON s.itemId=c.id",
            args.toTypedArray(),
        )
    }

    data class Offset(val millis: Long, val dates: Dates)

    /** The differences to UTC of [zone] in these dates, both included. */
    fun offsets(zone: ZoneId, firstMillis: Long, lastMillis: Long): List<Offset> = buildList {
        var from = firstMillis
        while (from <= lastMillis) {
            val instant = Instant.ofEpochMilli(from)
            val next = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: Long.MAX_VALUE
            // SQLite takes 500 parts at most: a wrong date centuries away may be off by an hour.
            val until = if (size == MaxOffsets - 1) lastMillis + 1 else minOf(next, lastMillis + 1)
            add(Offset(zone.rules.getOffset(instant).totalSeconds * 1000L, Dates(from, until)))
            from = until
        }
    }

    private const val MaxOffsets = 400

    private fun dayCounts(rows: String, settings: LibrarySettings, args: List<Any>) =
        SimpleSQLiteQuery(
            "SELECT ${localDate("%Y-%m-%d")} AS day, COUNT(*) AS count, MIN(timelineSortMillis) AS firstMillis, " +
                "mediaStoreId, volumeName, generationModified FROM ($rows) " +
                "GROUP BY day ORDER BY day ${if (settings.ascending) "ASC" else "DESC"}",
            args.toTypedArray(),
        )

    /** Only the photos of these collections, in the order of [settings] and with its filters. */
    fun joined(collections: Set<ServerCollection>, settings: LibrarySettings): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val order = settings.sort.order
        val group = settings.grouping.pattern?.takeIf { order != MediaOrder.DateTaken }?.let(::localDate)
        val keys = listOfNotNull(group, order.expression("", settings.shuffleSeed), "mediaStoreId", "volumeName")
        return SimpleSQLiteQuery(
            "${joinedRows(collections, settings, args)} ORDER BY ${keys.direction(settings.ascending)}", args.toTypedArray(),
        )
    }

    fun joinedDayCounts(collections: Set<ServerCollection>, settings: LibrarySettings): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        return dayCounts(joinedRows(collections, settings, args), settings, args)
    }

    private fun joinedRows(collections: Set<ServerCollection>, settings: LibrarySettings, args: MutableList<Any>): String {
        val places =
            collections.joinToString(" OR ") {
                args += it.connectionId
                if (it.root == "/") return@joinToString "connectionId=?"
                args += it.root
                // Everything that begins with "/folder/": "0" is the character after "/".
                args += it.root + "/"
                args += it.root + "0"
                "(connectionId=? AND (folder=? OR (folder>=? AND folder<?)))"
            }.ifEmpty { "0" }
        val kinds = kindsClause(settings.kinds(), alias = null)?.let { " WHERE $it" }.orEmpty()
        return "SELECT * FROM (${serverRows(MediaQuery.ArchiveMode.Exclude)} AND ($places))$kinds"
    }

    fun rowsBefore(settings: LibrarySettings, collapsed: Boolean, boundaryMillis: Long): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val rows = union(settings, collapsed, "", null, args)
        args += boundaryMillis
        return SimpleSQLiteQuery(
            "SELECT COUNT(*) FROM ($rows) WHERE timelineSortMillis ${if (settings.ascending) "<" else ">="} ?", args.toTypedArray(),
        )
    }

    /** Whether the photos of servers belong in the list that [query] describes. */
    fun covers(query: MediaQuery): Boolean = query.scope == MediaQuery.Scope.Timeline && !query.trashedOnly

    /** The same as [wholeGroups] for the viewer: the photos next to [anchor] can only be in these dates. */
    suspend fun viewerDates(
        query: MediaQuery,
        anchor: TimelineMedia,
        side: ViewerPageSide,
        limit: Int,
        byDate: suspend (SimpleSQLiteQuery) -> List<Long>,
    ): MediaQuery {
        val grouping = LibraryGrouping.valueOf(query.grouping.name)
        if (query.sortField == MediaQuery.SortField.DateTaken || grouping == LibraryGrouping.None) return query
        val ascending = (query.sort == MediaQuery.Sort.OldestFirst) != (side == ViewerPageSide.Previous)
        val dates = wholeGroups(grouping, ascending, limit, anchor.timelineSortMillis) { edge ->
            val from = anchor.copy(key = MediaKey(edge!!.volumeName, edge.mediaStoreId), timelineSortMillis = edge.timelineSortMillis)
            byDate(viewerPage(query.copy(sortField = MediaQuery.SortField.DateTaken), from, side, limit))
        }
        return query.copy(
            fromTimelineMillisInclusive = listOfNotNull(query.fromTimelineMillisInclusive, dates.from).maxOrNull(),
            toTimelineMillisExclusive = listOfNotNull(query.toTimelineMillisExclusive, dates.until).minOrNull(),
        )
    }

    /** What [buildViewerPageQuery] asks, for a list that [covers]. */
    fun viewerPage(
        query: MediaQuery,
        anchor: TimelineMedia,
        side: ViewerPageSide,
        limit: Int,
        foldStacks: Boolean = false,
    ): SimpleSQLiteQuery {
        require(covers(query))
        val order = query.sortField.order
        val ascendingList = query.sort == MediaQuery.Sort.OldestFirst
        val ascending = if (side == ViewerPageSide.Previous) !ascendingList else ascendingList
        val group = if (order == MediaOrder.DateTaken) null else groupComponent(query.grouping, anchor)
        val key = if (order == MediaOrder.DateTaken) "timelineSortMillis" else "orderKey"
        val expression = order.expression("m.", query.shuffleSeed)
        val cursor = Cursor(
            listOfNotNull(
                group?.let { Part("groupKey", it.second) },
                Part(key, order.value(anchor.orderedRow(), query.shuffleSeed), order.placeholder),
                Part("mediaStoreId", anchor.key.mediaStoreId),
                Part("volumeName", anchor.key.volumeName),
            ),
            ascending,
        )
        val extra = listOfNotNull(group?.let { "${it.first} AS groupKey" }, if (key == "orderKey") "$expression AS orderKey" else null)
            .joinToString("") { ", $it" }

        val args = mutableListOf<Any>()
        fun side(from: String, where: List<String>) =
            "SELECT * FROM (SELECT $Columns$extra FROM $from WHERE ${where.joinToString(" AND ")}) WHERE ${cursor.sql(args)}"

        val device = mutableListOf<String>()
        addListedPredicates(query, "m", device, args)
        if (foldStacks) device += foldedStackPredicate(query, args)
        val ofDevice = side("media_items m", device)
        val ofServers = side("(${serverRows(query.archiveMode)}) m", serverConditions(query, args))
        args += limit
        return SimpleSQLiteQuery(
            "$ofDevice UNION ALL $ofServers ORDER BY ${cursor.columns.direction(ascending)} LIMIT ?", args.toTypedArray(),
        )
    }

    private fun serverConditions(query: MediaQuery, args: MutableList<Any>): List<String> {
        val server = mutableListOf("m.isAccessible=1")
        if (query.favoriteOnly) server += "m.isFavorite=1"
        kindsClause(listOf(query.kindFilter) + query.extraKinds, "m")?.let(server::add)
        query.fromTimelineMillisInclusive?.let { server += "m.timelineSortMillis>=?"; args += it }
        query.toTimelineMillisExclusive?.let { server += "m.timelineSortMillis<?"; args += it }
        return server
    }

    /** The numbers of the photos of servers in a list that [covers], newest first, or how many there are. */
    fun serverIds(query: MediaQuery, count: Boolean = false): SimpleSQLiteQuery {
        require(covers(query))
        val args = mutableListOf<Any>()
        val which = "FROM (${serverRows(query.archiveMode)}) m WHERE ${serverConditions(query, args).joinToString(" AND ")}"
        val sql = if (count) "SELECT COUNT(*) $which" else "SELECT m.mediaStoreId $which ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun union(
        settings: LibrarySettings,
        collapsed: Boolean,
        extra: String,
        cursor: Cursor?,
        args: MutableList<Any>,
        dates: Dates = Dates(),
        servers: Boolean = true,
        audio: Set<AudioKind> = emptySet(),
    ): String {
        fun conditions(kinds: String? = null) = listOfNotNull(
            kinds,
            dates.from?.let { args += it; "timelineSortMillis>=?" },
            dates.until?.let { args += it; "timelineSortMillis<?" },
            cursor?.sql(args),
        ).let { if (it.isEmpty()) "" else " WHERE ${it.joinToString(" AND ")}" }
        val columns = if (collapsed) "$Columns, $StackColumns" else Columns
        val device = GalleryTimelineQuery.rows(settings, collapsed, args)
        val ofDevice = "SELECT $columns$extra FROM ($device)" + conditions()
        val stack = if (collapsed) ", NULL AS timelineStackId, NULL AS timelineStackRevision, 1 AS timelineStackCount" else ""
        val parts = mutableListOf(ofDevice)
        if (servers) {
            parts += "SELECT $Columns$stack$extra FROM (${serverRows(MediaQuery.ArchiveMode.Exclude)})" +
                conditions(kindsClause(settings.kinds(), alias = null))
        }
        if (audio.isNotEmpty()) parts += "SELECT $Columns$stack$extra FROM (${audioRows(settings, audio, args)})" + conditions()
        return parts.joinToString(" UNION ALL ")
    }

    /** Audio has no kind of its own among the chips that choose photos, so it is there only when none is chosen. */
    fun LibrarySettings.showsEverything(): Boolean = kinds().all { it == MediaQuery.KindFilter.ImagesAndVideos }

    /** The audio with the columns of media_items. The folder rules of Photos count for the one of the device. */
    private fun audioRows(settings: LibrarySettings, kinds: Set<AudioKind>, args: MutableList<Any>): String {
        val columns = ColumnNames.joinToString { name -> AudioValues[name]?.let { "$it AS $name" } ?: name }
        return "SELECT $columns FROM audio_items WHERE ${audioConditions(settings, kinds, args)}"
    }

    private fun audioConditions(settings: LibrarySettings, kinds: Set<AudioKind>, args: MutableList<Any>): String {
        val chosen = kinds.joinToString(",") { args += it.key; "?" }
        val folders = FolderSelectionSql.predicate(
            "audio_items", settings.folderSelectionMode == FolderSelectionMode.AllExceptExcluded, settings.folderRules, args,
        )?.let { " AND (audio_items.volumeName LIKE 'server:%' OR $it)" }.orEmpty()
        return "isAccessible=1 AND isTrashed=0 AND kind IN ($chosen)$folders"
    }

    /** As [serverDayCounts], for the audio that [page] mixes in. */
    fun audioDayCounts(settings: LibrarySettings, kinds: Set<AudioKind>, offsets: List<Offset>): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val counts = offsets.joinToString(" UNION ALL ") {
            args += it.millis
            val which = audioConditions(settings, kinds, args)
            args.addAll(listOf(it.dates.from!!, it.dates.until!!))
            "SELECT (timelineSortMillis+?)/86400000 AS epochDay, COUNT(*) AS count FROM audio_items " +
                "WHERE $which AND timelineSortMillis>=? AND timelineSortMillis<? GROUP BY 1"
        }
        return SimpleSQLiteQuery(
            "SELECT DATE(epochDay*86400, 'unixepoch') AS day, count, NULL AS mediaStoreId, NULL AS volumeName, NULL AS generationModified " +
                "FROM ($counts)",
            args.toTypedArray(),
        )
    }

    /** The photos of servers with the columns of media_items. */
    private fun serverRows(archive: MediaQuery.ArchiveMode): String {
        val which = when (archive) {
            MediaQuery.ArchiveMode.Exclude -> " AND archivedAtMillis IS NULL"
            MediaQuery.ArchiveMode.Include -> ""
            MediaQuery.ArchiveMode.Only -> " AND archivedAtMillis IS NOT NULL"
        }
        return "SELECT $ServerItemAsMediaColumns FROM server_items WHERE missingSinceMillis IS NULL$which"
    }

    private class Part(val column: String, val value: Any, val placeholder: String = "?")

    /** The rows after a place of a list, going by all of [parts] in one direction. */
    private class Cursor(private val parts: List<Part>, ascending: Boolean) {
        private val comparison = if (ascending) ">" else "<"
        val columns = parts.map { it.column }

        fun sql(args: MutableList<Any>): String {
            // Said apart although the rest implies it: with this SQLite starts at that place of the index.
            args += parts[0].value
            val start = "${parts[0].column}$comparison=${parts[0].placeholder}"
            return parts.indices.joinToString(" OR ", "$start AND (", ")") { index ->
                val equal = parts.take(index).map { args += it.value; "${it.column}=${it.placeholder}" }
                val next = parts[index]
                args += next.value
                (equal + "${next.column}$comparison${next.placeholder}").joinToString(" AND ", "(", ")")
            }
        }
    }

    private val ByDate = listOf("timelineSortMillis", "mediaStoreId", "volumeName")

    private fun List<String>.direction(ascending: Boolean) = joinToString { "$it ${if (ascending) "ASC" else "DESC"}" }

    private fun localDate(pattern: String) = "strftime('$pattern', timelineSortMillis/1000, 'unixepoch', 'localtime')"

    private val LibraryGrouping.pattern: String?
        get() = when (this) {
            LibraryGrouping.Day -> "%Y-%m-%d"
            LibraryGrouping.Month -> "%Y-%m"
            LibraryGrouping.Year -> "%Y"
            LibraryGrouping.None -> null
        }

    /** Every column of media_items; both sides name them, because they go by position and a library that was updated has another. */
    internal val ColumnNames = MediaItemColumns.split(",")
    private val Columns = ColumnNames.joinToString()

    /** What MediaStore calls an audio file in mediaType; media_items never has one. */
    const val AudioType = 2

    /** What audio_items does not have. The volume stays as it is, or the index would no longer give the order. */
    private val AudioValues = mapOf(
        "mediaType" to "$AudioType",
        "width" to "0",
        "height" to "0",
        "orientationDegrees" to "0",
        "isAnimated" to "0",
        "needsProbe" to "0",
    )
    private const val StackColumns = "timelineStackId, timelineStackRevision, timelineStackCount"
}
