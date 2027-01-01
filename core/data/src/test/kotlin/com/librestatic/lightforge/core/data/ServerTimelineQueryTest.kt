package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.ServerItemsVolume
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.model.isAudio
import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import android.database.Cursor
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.OrderedRow
import com.librestatic.lightforge.core.database.StackTimelineRow
import com.librestatic.lightforge.core.database.TimelineKeyset
import com.librestatic.lightforge.core.database.nameSortKey
import com.librestatic.lightforge.core.database.orderedRow
import com.librestatic.lightforge.core.database.pathSortKey
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineDayCover
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.preferences.LibraryFilter
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.preferences.LibrarySort
import com.librestatic.lightforge.core.selection.MediaQuery
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerTimelineQueryTest {
    private val database =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java, "server-timeline.db")
            .allowMainThreadQueries().build()
    private val db = database.openHelper.writableDatabase
    private val random = Random(7)
    private val now = 1_790_000_000_000L

    @After fun close() = database.close()

    private fun fill(device: Int, servers: Int) {
        db.beginTransaction()
        // Dates repeat on purpose, between the two sides too.
        fun date() = now - random.nextLong(5L * 365 * 86_400) / 60 * 60_000
        val media = db.compileStatement(
            "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,mimeType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                "isFavorite,isTrashed,isAccessible,lastSeenScanId,nameSortKey,pathSortKey) " +
                "VALUES('external_primary',?,?,'image/jpeg',?,'DCIM/',?,1,1,0,0,1,?,?,1,1,?,?,1,1,?,?)",
        )
        for (id in 1..device) {
            val name = "IMG ${random.nextInt(100_000)}.jpg"
            val date = date()
            media.bindLong(1, id.toLong()); media.bindLong(2, if (id % 9 == 0) 3 else 1); media.bindString(3, name)
            media.bindLong(4, random.nextLong(9_000)); media.bindLong(5, date / 1000); media.bindLong(6, date)
            media.bindLong(7, if (id % 50 == 0) 1 else 0); media.bindLong(8, if (id % 97 == 0) 1 else 0)
            media.bindString(9, nameSortKey(name)); media.bindString(10, pathSortKey("external_primary", "DCIM/", name))
            media.executeInsert()
        }
        for (id in 1..device step 83) db.execSQL("INSERT INTO archived_media VALUES('external_primary',$id,1)")
        for (stack in 1..device / 100) {
            db.execSQL("INSERT INTO photo_stacks (stackId,title,coverVolumeName,coverMediaStoreId,revision,createdAtMillis,updatedAtMillis) VALUES('s$stack',NULL,'external_primary',${stack * 20},'r',1,1)")
            for (n in 0..2) db.execSQL("INSERT INTO photo_stack_members (volumeName,mediaStoreId,stackId,ordinal) VALUES('external_primary',${stack * 20 + n},'s$stack',$n)")
        }
        val server = db.compileStatement(
            "INSERT INTO server_items (connectionId,folder,displayName,mediaType,mimeType,sizeBytes,modifiedMillis,timelineSortMillis,width,height," +
                "durationMillis,isAnimated,isFavorite,archivedAtMillis,firstSeenMillis,missingSinceMillis,nameSortKey,pathSortKey,pictureVersion) " +
                "VALUES('nas',?,?,?,'image/jpeg',?,?,?,0,0,0,0,?,?,1,?,?,?,0)",
        )
        for (id in 1..servers) {
            val folder = "/p/${id % 300}"
            val name = "IMG ${random.nextInt(100_000)}-$id.jpg"
            val date = date()
            server.bindString(1, folder); server.bindString(2, name); server.bindLong(3, if (id % 9 == 0) 3 else 1)
            server.bindLong(4, random.nextLong(9_000)); server.bindLong(5, date); server.bindLong(6, date)
            server.bindLong(7, if (id % 50 == 0) 1 else 0)
            if (id % 83 == 0) server.bindLong(8, 1) else server.bindNull(8)
            if (id % 97 == 0) server.bindLong(9, 1) else server.bindNull(9)
            server.bindString(10, nameSortKey(name)); server.bindString(11, pathSortKey("server", folder.drop(1) + "/", name))
            server.executeInsert()
        }
        db.setTransactionSuccessful()
        db.endTransaction()
        db.execSQL("ANALYZE")
    }

    private fun <T> SupportSQLiteQuery.read(row: (Cursor) -> T): List<T> =
        db.query(this).use { buildList { while (it.moveToNext()) add(row(it)) } }

    private fun Cursor.key() = TimelineKeyset(
        getLong(getColumnIndexOrThrow("timelineSortMillis")), getLong(getColumnIndexOrThrow("mediaStoreId")),
        getString(getColumnIndexOrThrow("volumeName")),
    )

    private fun SupportSQLiteQuery.plan(): List<String> {
        val args = mutableListOf<Any?>()
        bindTo(object : androidx.sqlite.db.SupportSQLiteProgram {
            override fun bindNull(index: Int) { args += null }
            override fun bindLong(index: Int, value: Long) { args += value }
            override fun bindDouble(index: Int, value: Double) { args += value }
            override fun bindString(index: Int, value: String) { args += value }
            override fun bindBlob(index: Int, value: ByteArray) { args += value }
            override fun clearBindings() = Unit
            override fun close() = Unit
        })
        return SimpleSQLiteQuery("EXPLAIN QUERY PLAN " + this.sql, args.toTypedArray()).read { it.getString(3) }
    }

    /** What both tables hold for the timeline, put in order here. */
    private fun expected(collapsed: Boolean): List<TimelineKeyset> {
        val device = (if (collapsed) GalleryTimelineQuery.stacked(LibrarySettings()) else GalleryTimelineQuery.build(LibrarySettings())).read { it.key() }
        val servers = SimpleSQLiteQuery(
            "SELECT timelineSortMillis, itemId AS mediaStoreId, 'server' AS volumeName FROM server_items " +
                "WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NULL",
        ).read { it.key() }
        return (device + servers).sortedWith(
            compareByDescending<TimelineKeyset> { it.timelineSortMillis }.thenByDescending { it.mediaStoreId }.thenByDescending { it.volumeName },
        )
    }

    @Test fun theColumnsAreTheOnesOfTheTable() {
        val columns = SimpleSQLiteQuery("PRAGMA table_info(media_items)").read { it.getString(1) }
        assertEquals(columns.toSet(), ServerTimelineQuery.ColumnNames.toSet())
    }

    @Test fun pagesInBothDirectionsShowEveryRowOnceInOrder() {
        fill(device = 3_000, servers = 5_000)
        for (collapsed in listOf(true, false)) {
            val all = expected(collapsed)
            assertEquals(all, ServerTimelineQuery.list(LibrarySettings(), collapsed).read { it.key() })
            val down = mutableListOf<TimelineKeyset>()
            while (true) {
                val page = ServerTimelineQuery.page(LibrarySettings(), 119, down.lastOrNull()?.place(), collapsed = collapsed).read { it.key() }
                down += page
                if (page.size < 119) break
            }
            assertEquals(all, down)
            val up = mutableListOf(all.last())
            while (true) {
                val page = ServerTimelineQuery.page(LibrarySettings(), 119, up.last().place(), up = true, collapsed = collapsed).read { it.key() }
                up += page
                if (page.size < 119) break
            }
            assertEquals(all.asReversed(), up)
            assertEquals(
                all.count { it.timelineSortMillis >= all[500].timelineSortMillis },
                ServerTimelineQuery.rowsBefore(LibrarySettings(), collapsed, all[500].timelineSortMillis).read { it.getInt(0) }.single(),
            )
        }
    }

    @Test fun theViewerGoesThroughEveryOrderOfTheTimeline() {
        fill(device = 400, servers = 600)
        for (sort in LibrarySort.entries) for (ascending in listOf(false, true)) for (filter in listOf(LibraryFilter.All, LibraryFilter.Videos)) {
            val settings = LibrarySettings(
                sort = sort, ascending = ascending, filter = filter, grouping = LibraryGrouping.Month,
                shuffleSeed = if (sort == LibrarySort.Random) 5 else 0,
            )
            val rows = ServerTimelineQuery.list(settings, collapsed = true).read { it.media() }
            assertTrue(rows.any { it.key.volumeName == "server" } && rows.any { it.key.volumeName != "server" })
            val query = MediaQuery(
                kindFilter = if (filter == LibraryFilter.All) MediaQuery.KindFilter.ImagesAndVideos else MediaQuery.KindFilter.Videos,
                sort = if (ascending) MediaQuery.Sort.OldestFirst else MediaQuery.Sort.NewestFirst,
                sortField = MediaQuery.SortField.valueOf(sort.name), shuffleSeed = settings.shuffleSeed, grouping = MediaQuery.Grouping.Month,
            )
            val name = "$sort $ascending $filter"
            for (at in listOf(0, 1, rows.size / 2, rows.size - 1)) {
                fun page(side: ViewerPageSide) =
                    ServerTimelineQuery.viewerPage(query, rows[at], side, 30, foldStacks = true).read { it.media().key }
                assertEquals(name, rows.drop(at + 1).take(30).map { it.key }, page(ViewerPageSide.Next))
                assertEquals(name, rows.take(at).asReversed().take(30).map { it.key }, page(ViewerPageSide.Previous))
            }
        }
    }

    @Test fun everyOrderAndGroupPagesDownAndUpWithoutAGapOrARepeat() = runBlocking {
        fill(device = 700, servers = 900)
        for (sort in LibrarySort.entries) for (grouping in LibraryGrouping.entries) for (ascending in listOf(false, true)) {
            val settings = LibrarySettings(
                sort = sort, ascending = ascending, grouping = grouping, shuffleSeed = if (sort == LibrarySort.Random) 5 else 0,
            )
            val name = "$sort $grouping $ascending"
            val all = ServerTimelineQuery.list(settings, collapsed = true).read { it.media().key }
            fun source() = ServerTimelinePagingSource(database, settings)
            suspend fun load(params: PagingSource.LoadParams<OrderedRow>) =
                source().load(params) as PagingSource.LoadResult.Page<OrderedRow, StackTimelineRow>
            fun List<StackTimelineRow>.keys() = map { MediaKey(it.media.volumeName, it.media.mediaStoreId) }

            val down = mutableListOf<StackTimelineRow>()
            var next: OrderedRow? = null
            do {
                val page = load(next?.let { PagingSource.LoadParams.Append(it, 301, false) } ?: PagingSource.LoadParams.Refresh(null, 301, false))
                if (next == null) assertNull(name, page.prevKey)
                down += page.data
                next = page.nextKey
            } while (next != null)
            assertEquals(name, all, down.keys())

            val up = mutableListOf<StackTimelineRow>()
            var previous: OrderedRow? = down.last().media.orderedRow()
            while (previous != null) load(PagingSource.LoadParams.Prepend(previous, 301, false)).let { up.addAll(0, it.data); previous = it.prevKey }
            assertEquals(name, all.dropLast(1), up.keys())

            // A list that starts over at the photo on screen has it, and can go on to both sides.
            val state = PagingState(
                listOf(PagingSource.LoadResult.Page(down.subList(500, 700), down[500].media.orderedRow(), down[699].media.orderedRow())),
                150, PagingConfig(120), 0,
            )
            val again = load(PagingSource.LoadParams.Refresh(source().getRefreshKey(state), 50, false))
            assertEquals(name, all.subList(650, 700), again.data.keys())
            assertTrue(again.prevKey != null && again.nextKey != null)
        }
    }

    @Test fun theDaysOfServersAreAddedToTheOnesOfTheDeviceAlsoWhereTheClockChanges() {
        fill(device = 500, servers = 3_000)
        val zone = java.util.TimeZone.getDefault()
        for (id in listOf("America/Argentina/Buenos_Aires", "Europe/Berlin", "Asia/Kathmandu")) {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id))
            try {
                val rows = SimpleSQLiteQuery(
                    "SELECT timelineSortMillis FROM server_items WHERE missingSinceMillis IS NULL AND archivedAtMillis IS NULL ORDER BY 1",
                ).read { it.getLong(0) }
                val offsets = ServerTimelineQuery.offsets(ZoneId.of(id), rows.first(), rows.last())
                val days = ServerTimelineQuery.serverDayCounts(LibrarySettings(), offsets).read {
                    TimelineDayBucket(java.time.LocalDate.parse(it.getString(0)).toEpochDay(), it.getInt(1), TimelineDayCover(MediaKey("server", it.getLong(2)), it.getLong(4)))
                }
                val wanted = rows.groupingBy { java.time.Instant.ofEpochMilli(it).atZone(ZoneId.of(id)).toLocalDate().toEpochDay() }.eachCount()
                val some = TimelineIndex(listOf(TimelineDayBucket(wanted.keys.max(), 7, null)), ascending = false).plus(days)
                assertEquals(id, wanted.toSortedMap(reverseOrder()).mapValues { (day, count) -> if (day == wanted.keys.max()) count + 7 else count }.toList(), some.days.map { it.epochDay to it.count })
            } finally { java.util.TimeZone.setDefault(zone) }
        }
    }

    @Test fun theViewerStaysInTheDatesOfItsGroup() = runBlocking {
        fill(device = 400, servers = 600)
        val source = RoomViewerMediaSource(database)
        for (sort in listOf(LibrarySort.Name, LibrarySort.Size)) for (grouping in LibraryGrouping.entries) {
            val rows = ServerTimelineQuery.list(LibrarySettings(sort = sort, grouping = grouping), collapsed = false).read { it.media() }
            // Without its text to look for stacks: none of these photos is opened from inside of one.
            val query = MediaQuery(
                sortField = MediaQuery.SortField.valueOf(sort.name), grouping = MediaQuery.Grouping.valueOf(grouping.name),
            )
            for (at in listOf(0, 1, 333, rows.size - 1)) {
                val window = source.window(query, rows[at], 40, servers = true)
                assertEquals("$sort $grouping $at", rows.subList(maxOf(0, at - 40), minOf(rows.size, at + 41)).map { it.key }, window.items.map { it.key })
            }
            assertTrue(source.window(query, rows.first { it.key.volumeName != "server" }, 40).items.none { it.key.volumeName == "server" })
        }
    }

    @Test fun favouritesAndTheArchiveIncludeTheOnesOfServers() {
        fill(device = 1_000, servers = 1_000)
        val newest = TimelineMedia(MediaKey("z", Long.MAX_VALUE), MediaKind.Image, 0, Long.MAX_VALUE, 0, 0, 0)
        fun rows(query: MediaQuery) = ServerTimelineQuery.viewerPage(query, newest, ViewerPageSide.Next, 500).read { it.media() }
        val favourites = rows(MediaQuery(favoriteOnly = true))
        assertTrue(favourites.all { it.isFavorite } && favourites.any { it.key.volumeName == "server" })
        val archived = rows(MediaQuery(archiveMode = MediaQuery.ArchiveMode.Only))
        assertEquals((1..1_000).count { it % 83 == 0 && it % 97 != 0 }, archived.count { it.key.volumeName == "server" })
        assertFalse(ServerTimelineQuery.covers(MediaQuery(trashedOnly = true)))
    }

    @Test fun aJoinedListHoldsItsCollectionsAndNothingElse() {
        fill(device = 20, servers = 1_000)
        fun folders(vararg roots: String) =
            ServerTimelineQuery.joined(roots.map { ServerCollection("nas", it) }.toSet(), LibrarySettings()).read { it.media() }
        val one = folders("/p/1")
        assertTrue(one.isNotEmpty() && one.all { it.relativePath == "p/1/" && it.key.volumeName == "server" })
        assertEquals(one.size + folders("/p/2").size, folders("/p/1", "/p/2").size)
        assertEquals(folders("/").map { it.key }, folders("/p").map { it.key })
        assertEquals(folders("/p").sortedWith(compareByDescending<TimelineMedia> { it.timelineSortMillis }.thenByDescending { it.key.mediaStoreId }), folders("/p"))
        assertEquals(0, ServerTimelineQuery.joined(emptySet(), LibrarySettings()).read { 1 }.size)
        val byName = LibrarySettings(sort = LibrarySort.Name, ascending = true, grouping = LibraryGrouping.None)
        val names = ServerTimelineQuery.joined(setOf(ServerCollection("nas", "/p")), byName).read { it.media().displayName!! }
        assertEquals(names.sortedBy(::nameSortKey), names)
        assertEquals(names.size, ServerTimelineQuery.joinedDayCounts(setOf(ServerCollection("nas", "/p")), LibrarySettings()).read { it.getInt(1) }.sum())
    }

    @Test fun aFolderKnowsItsThreeNewestPictures() = runBlocking {
        for ((id, date, mime) in listOf(Triple(1, 10, "image/jpeg"), Triple(2, 40, "image/svg+xml"), Triple(3, 30, "image/jpeg"), Triple(4, 20, "image/jpeg"), Triple(5, 50, "image/jpeg"))) {
            db.execSQL(
                "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,mimeType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                    "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                    "isFavorite,isTrashed,isAccessible,lastSeenScanId) VALUES('external_primary',$id,1,'$mime','$id','${if (id == 5) "A/B/" else "A/"}',1,1,1,0,0,1,1,$date,1,1,0,0,1,1)",
            )
        }
        val tree = buildFolderTree(database.libraryDao().folderSummaries().first())
        val a = tree.find("external_primary", "A/")!!
        assertEquals(listOf(3L, 4L, 1L), a.direct!!.newest.map { it.mediaStoreId })
        assertEquals(listOf(5L, 3L, 4L), tree.totals(a).newest.map { it.mediaStoreId })
    }

    @Test fun thePagingSourceOnlyLooksAtServersWhenItIsTold() = runBlocking {
        fill(device = 50, servers = 50)
        val without = StackTimelinePagingSource(database).load(PagingSource.LoadParams.Refresh(null, 500, false)) as PagingSource.LoadResult.Page
        val with = ServerTimelinePagingSource(database, LibrarySettings()).load(PagingSource.LoadParams.Refresh(null, 500, false)) as PagingSource.LoadResult.Page
        assertTrue(without.data.none { it.media.volumeName == "server" })
        assertEquals(expected(true), with.data.map { TimelineKeyset(it.media.timelineSortMillis, it.media.mediaStoreId, it.media.volumeName) })
        val server = with.data.first { it.media.volumeName == "server" }
        assertNull(server.timelineStackId)
        assertEquals(1, server.timelineStackCount)
        assertTrue(server.media.relativePath!!.matches(Regex("p/\\d+/")))
        for (settings in listOf(LibrarySettings(), LibrarySettings(sort = LibrarySort.Name, filter = LibraryFilter.Raw))) {
            assertFalse(GalleryTimelineQuery.stacked(settings).sql.contains("server_"))
        }
    }

    private fun fillAudio(count: Int) {
        val rows = (1..count).map { id ->
            val date = now - random.nextLong(5L * 365 * 86_400) / 60 * 60_000
            AudioItemEntity(
                if (id % 3 == 0) "server:nas" else "external_primary", 1_000_000L + id, if (id % 5 == 0) "ringtone" else "music", "audio/mpeg",
                "song ${random.nextInt(9_000)}.mp3", null, null, null, null, null, 1, 1, null, 1, date / 1000, date, 1, 1,
                if (id % 2 == 0) 5 else 6, "Music", if (id % 2 == 0) "Music/" else "Other/", false, id % 97 == 0, null, id % 89 != 0, 1,
            )
        }
        runBlocking { rows.chunked(500).forEach { database.audioDao().upsertItems(it) } }
        db.execSQL("ANALYZE")
    }

    private fun timelinePages(settings: LibrarySettings, servers: Boolean, audio: Set<AudioKind>, up: Boolean = false): List<MediaItemEntity> = runBlocking {
        val source = ServerTimelinePagingSource(database, settings, servers, audio)
        buildList {
            var key: OrderedRow? = null
            while (true) {
                val rows = source.load(PagingSource.LoadParams.Refresh(key, 70, false)) as PagingSource.LoadResult.Page
                addAll(rows.data.map { it.media })
                key = rows.nextKey ?: break
            }
        }
    }

    @Test fun audioMergesByDateOnlyWhenItIsAskedFor() {
        fill(device = 300, servers = 200)
        fillAudio(260)
        val music = setOf(AudioKind.Music)
        val settings = LibrarySettings()
        val photos = timelinePages(settings, true, emptySet())
        val mixed = timelinePages(settings, true, music)
        assertTrue(photos.none { it.mediaType == ServerTimelineQuery.AudioType })
        val audio = mixed.filter { it.mediaType == ServerTimelineQuery.AudioType }
        val expectedAudio = (1..260).count { it % 5 != 0 && it % 97 != 0 && it % 89 != 0 }
        assertEquals(expectedAudio, audio.size)
        assertEquals("the photos are the same ones in the same order", photos, mixed - audio.toSet())
        assertEquals(mixed.map { it.timelineSortMillis }.sortedDescending(), mixed.map { it.timelineSortMillis })
        assertTrue(audio.all { it.toTimelineMedia().key.isAudio } && photos.none { it.toTimelineMedia().key.isAudio })

        assertEquals("without servers", expectedAudio, timelinePages(settings, false, music).count { it.mediaType == ServerTimelineQuery.AudioType })
        assertTrue(timelinePages(settings, false, music).none { it.volumeName == ServerItemsVolume })
        val videos = settings.copy(filter = LibraryFilter.Videos)
        assertEquals("a chip for photos leaves audio out", timelinePages(videos, true, emptySet()), timelinePages(videos, true, music))
        for (sort in LibrarySort.entries) {
            val other = settings.copy(sort = sort, ascending = true)
            assertEquals("$sort", mixed.map { it.mediaStoreId }.sorted(), timelinePages(other, true, music).map { it.mediaStoreId }.sorted())
        }
        val rules = settings.copy(folderRules = mapOf(FolderSelectionTarget.Bucket("external_primary", 5) to false))
        assertTrue(timelinePages(rules, true, music).none { it.mediaType == ServerTimelineQuery.AudioType && it.volumeName == "external_primary" && it.bucketId == 5L })
        assertTrue(timelinePages(rules, true, music).any { it.volumeName == "server:nas" && it.bucketId == 5L })

        val offsets = ServerTimelineQuery.offsets(ZoneId.systemDefault(), mixed.last().timelineSortMillis, mixed.first().timelineSortMillis)
        val days = runBlocking { database.audioDao().dayCounts(ServerTimelineQuery.audioDayCounts(settings, music, offsets)) }
        assertEquals(expectedAudio, days.sumOf { it.count })
        assertEquals(
            audio.groupingBy { java.time.Instant.ofEpochMilli(it.timelineSortMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString() }
                .eachCount(),
            days.groupBy { it.day }.mapValues { (_, rows) -> rows.sumOf { it.count } },
        )
    }

    @Test fun audioIsReadInTheOrderOfItsIndex() {
        fill(device = 5_000, servers = 5_000)
        fillAudio(5_000)
        val settings = LibrarySettings()
        val key = expected(true).let { it[it.size / 2] }.place()
        val today = ServerTimelineQuery.page(settings, 120, key).plan()
        val plan = ServerTimelineQuery.page(settings, 120, key, audio = setOf(AudioKind.Music)).plan()
        assertEquals("$plan", today.sorts(), plan.sorts())
        assertTrue("$plan", plan.any { "index_audio_timeline_keyset" in it })
    }

    @Test fun aHundredThousandServerPhotosKeepTheOrderOfTheIndexes() {
        fill(device = 50_000, servers = 100_000)
        val all = expected(true)
        val key = all[all.size * 3 / 4]
        val settings = LibrarySettings()
        fun report(name: String, query: SupportSQLiteQuery): Double {
            query.read { it.getLong(0) }
            val times = List(7) { System.nanoTime().let { start -> query.read { it.key0() }; (System.nanoTime() - start) / 1e6 } }.sorted()
            println("SERVER-TIMELINE %-34s %7.1f ms".format(name, times[3]))
            return times[3]
        }
        report("today: first page", GalleryTimelineQuery.stacked(settings, limit = 120))
        report("today: page at 3/4", GalleryTimelineQuery.stacked(settings, key, 120))
        report("today: day counts", GalleryTimelineQuery.dayCounts(settings, true))
        report("today: by name", GalleryTimelineQuery.stacked(settings.copy(sort = LibrarySort.Name)))
        val pages = mapOf(
            "first page" to ServerTimelineQuery.page(settings, 120),
            "page at 3/4" to ServerTimelineQuery.page(settings, 120, key.place()),
            "page up at 3/4" to ServerTimelineQuery.page(settings, 120, key.place(), up = true),
            "page at 3/4, no stacks" to ServerTimelineQuery.page(settings, 120, key.place(), collapsed = false),
        )
        val stackSorts = GalleryTimelineQuery.stacked(settings, key, 120).plan().sorts()
        val anchor = TimelineMedia(MediaKey(key.volumeName, key.mediaStoreId), MediaKind.Image, 0, key.timelineSortMillis, 0, 0, 0)
        val viewer = mapOf(
            "viewer next" to ServerTimelineQuery.viewerPage(MediaQuery(), anchor, ViewerPageSide.Next, 81, foldStacks = true),
            "viewer previous" to ServerTimelineQuery.viewerPage(MediaQuery(), anchor, ViewerPageSide.Previous, 81, foldStacks = true),
        )
        report("today: viewer next", buildViewerPageQuery(MediaQuery(), anchor, ViewerPageSide.Next, 81, foldStacks = true))
        for ((name, query) in pages + viewer) {
            report(name, query)
            val plan = query.plan()
            println("SERVER-TIMELINE   " + plan.joinToString(" | "))
            // Ranking the photos of a stack sorts them today as well. Nothing else may sort.
            assertEquals("$name: $plan", if ("no stacks" in name || "viewer" in name) 0 else stackSorts, plan.sorts())
            assertTrue("$name: $plan", plan.any { "index_server_items_timeline" in it } && plan.any { "MERGE" in it })
        }
        db.query("SELECT 1").close()
        val folders = System.nanoTime().let { start -> runBlocking { database.libraryDao().folderSummaries().first() }; (System.nanoTime() - start) / 1e6 }
        println("SERVER-TIMELINE folder summaries of one folder of 50,000 %.0f ms".format(folders))
        report("favourites", ServerTimelineQuery.viewerPage(MediaQuery(favoriteOnly = true), anchor, ViewerPageSide.Next, 81))
        report("viewer by name", ServerTimelineQuery.viewerPage(MediaQuery(sortField = MediaQuery.SortField.Name), anchor, ViewerPageSide.Next, 81))
        val offsets = ServerTimelineQuery.offsets(ZoneId.systemDefault(), all.last().timelineSortMillis, all.first().timelineSortMillis)
        report("day counts of servers", ServerTimelineQuery.serverDayCounts(settings, offsets))
        val names = settings.copy(sort = LibrarySort.Name, grouping = LibraryGrouping.None)
        val middle = ServerTimelineQuery.list(names, true).read { it.media() }.let { it[it.size / 2] }.orderedRow()
        for (up in listOf(false, true)) {
            val query = ServerTimelineQuery.page(names, 120, middle, up)
            report("by name, half way, up $up", query)
            println("SERVER-TIMELINE   " + query.plan().joinToString(" | "))
            assertEquals(stackSorts, query.plan().sorts())
            assertTrue(query.plan().any { "index_server_items_name" in it } && query.plan().any { "index_media_name" in it })
        }
        for (grouping in listOf(LibraryGrouping.Day, LibraryGrouping.Month, LibraryGrouping.Year)) {
            val grouped = settings.copy(sort = LibrarySort.Name, grouping = grouping)
            for ((name, place) in listOf("first" to null, "half way" to middle)) {
                val times = List(7) {
                    System.nanoTime().let { start ->
                        runBlocking { ServerTimelinePagingSource(database, grouped).load(PagingSource.LoadParams.Refresh(place, 120, false)) }
                        (System.nanoTime() - start) / 1e6
                    }
                }.sorted()
                println("SERVER-TIMELINE %-34s %7.1f ms".format("by name in each $grouping, $name", times[3]))
            }
        }
        // The new index is for these lists: what the app asks without a server goes on as it was.
        val today = listOf(
            GalleryTimelineQuery.stacked(settings, limit = 120), GalleryTimelineQuery.stacked(settings, key, 120),
            GalleryTimelineQuery.dayCounts(settings, true), GalleryTimelineQuery.stacked(settings.copy(sort = LibrarySort.Name)),
            GalleryTimelineQuery.stacked(settings.copy(sort = LibrarySort.Size, grouping = LibraryGrouping.None)),
            buildViewerPageQuery(MediaQuery(), anchor, ViewerPageSide.Next, 81, foldStacks = true),
            FolderMediaSql.page("external_primary", "DCIM/", false, AlbumMediaFilter.All, AlbumSort.NewestFirst, null, null),
        )
        val withIndex = today.map { it.plan() }
        db.execSQL("DROP INDEX index_media_name")
        assertEquals(today.map { it.plan() }, withIndex)
        report("rows before", ServerTimelineQuery.rowsBefore(settings, true, key.timelineSortMillis))
        report("by name, first 120", limited(ServerTimelineQuery.list(settings.copy(sort = LibrarySort.Name), true)))
        report("today: by name, first 120", limited(GalleryTimelineQuery.stacked(settings.copy(sort = LibrarySort.Name))))
        for (sort in listOf(AlbumSort.NewestFirst, AlbumSort.NameAscending)) {
            val folder = FolderMediaSql.page("external_primary", "DCIM/", false, AlbumMediaFilter.All, sort, null, null)
            report("folder by position, $sort", SimpleSQLiteQuery("SELECT * FROM (${folder.sql}) LIMIT 120 OFFSET 37500", arrayOf("external_primary", "DCIM/")))
        }
        println("SERVER-TIMELINE sqlite " + SimpleSQLiteQuery("SELECT sqlite_version()").read { it.getString(0) } + ", rows " + all.size)
    }

    /** As Room asks for a page by position. */
    private fun limited(query: SupportSQLiteQuery) = SimpleSQLiteQuery("SELECT * FROM (${query.sql}) LIMIT 120 OFFSET 0")

    private fun Cursor.key0() = getLong(0)

    private fun TimelineKeyset.place() = ServerTimelineQuery.place(timelineSortMillis, mediaStoreId, volumeName)

    private fun List<String>.sorts() = count { "ORDER BY" in it }

    private fun Cursor.media(): TimelineMedia {
        val key = key()
        fun long(name: String) = getLong(getColumnIndexOrThrow(name))
        fun text(name: String): String? = getString(getColumnIndexOrThrow(name))
        return TimelineMedia(
            key = MediaKey(key.volumeName, key.mediaStoreId),
            kind = if (long("mediaType") == 3L) MediaKind.Video else MediaKind.Image,
            generationModified = long("generationModified"),
            timelineSortMillis = key.timelineSortMillis,
            width = 0,
            height = 0,
            durationMillis = 0,
            isFavorite = long("isFavorite") == 1L,
            displayName = text("displayName"),
            relativePath = text("relativePath"),
            sizeBytes = long("sizeBytes"),
            dateModifiedSeconds = long("dateModifiedSeconds"),
        )
    }

    /** A photo that is opened by its number has to be found again in the list. */
    @Test fun aRowOfTheListIsTheSameAsItsOwnItem() = runBlocking {
        fill(device = 0, servers = 200)
        db.execSQL("UPDATE server_items SET pictureVersion=itemId%7")
        val newest = TimelineMedia(MediaKey("z", Long.MAX_VALUE), MediaKind.Image, 0, Long.MAX_VALUE, 0, 0, 0)
        val rows = ServerTimelineQuery.viewerPage(MediaQuery(), newest, ViewerPageSide.Next, 500).read { it.media() }
        assertTrue(rows.size > 100)
        val items = ServerItemsRepository(database)
        assertEquals(rows, rows.map { items.shown(it.key.mediaStoreId)!!.toTimelineMedia().copy(detailsPending = false) })
    }
}
