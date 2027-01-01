package com.librestatic.lightforge.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.paging.PagingSource
import androidx.room.Room
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumPagingSource
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AlbumTarget
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.database.OrderedRow
import com.librestatic.lightforge.core.database.orderedRow
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySettings
import com.librestatic.lightforge.core.preferences.LibrarySort
import com.librestatic.lightforge.core.selection.MediaQuery
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Every order gives the same list in the album, folder and library queries, in the viewer and in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaOrderQueryTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val names = listOf(
        "IMG 10.jpg", "IMG 2.jpg", "img 002.jpg", "IMG 1.jpg", "Árbol.jpg", "arbol 3.jpg", "ñandú.jpg", "nube.jpg", null, "",
        "😀 1.jpg", "～.jpg", "2024.jpg", "12000.jpg", "_x.jpg", "IMG 100000000000.jpg", "IMG 99999999999.jpg", "Zeta.jpg",
    )
    private val folders = listOf("DCIM/Trip 10/", "DCIM/Trip 2/", "DCIM/Trip/", "DCIM/Trip/a/", null)

    private fun rows() = names.flatMapIndexed { n, name ->
        folders.mapIndexed { f, folder ->
            val id = n * 10L + f + 1
            MediaItemEntity(
                "external_primary", id, 1, "image/jpeg", name, (id * 7919) % 13, 10, 10, 0, 0, null, id, (id * 31) % 11,
                (id * 104_729) % 17 * 86_400_000, 1, 1, 99, "Camera", folder, false, false, true, 1,
            )
        }
    }

    private fun run(block: suspend (GalleryDatabase) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).allowMainThreadQueries().build()
        try { block(database) } finally { database.close() }
    }

    private fun expected(rows: List<MediaItemEntity>, order: MediaOrder, ascending: Boolean, seed: Long): List<Long> {
        val byField = order.comparator(seed)
        val all = Comparator<MediaItemEntity> { a, b -> byField.compare(a.orderedRow(), b.orderedRow()) }.thenBy { it.mediaStoreId }
        return rows.sortedWith(if (ascending) all else all.reversed()).map { it.mediaStoreId }
    }

    private suspend fun PagingSource<OrderedRow, MediaItemEntity>.ids(): List<Long> {
        val out = mutableListOf<Long>()
        var key: OrderedRow? = null
        do {
            val params = key?.let { PagingSource.LoadParams.Append(it, 7, false) } ?: PagingSource.LoadParams.Refresh<OrderedRow>(null, 7, false)
            val page = load(params) as PagingSource.LoadResult.Page<OrderedRow, MediaItemEntity>
            out += page.data.map { it.mediaStoreId }
            key = page.nextKey
        } while (key != null)
        return out
    }

    @Test fun `albums and folders page through every order without a gap or a repeat`() = run { db ->
        val rows = rows()
        db.libraryDao().upsertMedia(rows)
        for (sort in AlbumSort.entries) {
            val wanted = expected(rows, sort.order, sort.ascending, 5)
            val album = AlbumPagingSource(db, AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, sort, seed = 5)
            assertEquals("album $sort", wanted, album.ids())
            val inFolder = rows.filter { it.relativePath?.startsWith("DCIM/") == true }
            val folder = FolderMediaPagingSource(db, "external_primary", "DCIM/", true, sort = sort, seed = 5)
            assertEquals("folder $sort", expected(inFolder, sort.order, sort.ascending, 5), folder.ids())
        }
    }

    @Test fun `a page can be asked by its position and says how many are around it`() = run { db ->
        val rows = rows()
        val dao = db.libraryDao()
        dao.upsertMedia(rows)
        for (sort in AlbumSort.entries) {
            val sources = listOf(
                expected(rows, sort.order, sort.ascending, 5) to
                    AlbumPagingSource.query(AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, sort, 5),
                expected(rows.filter { it.relativePath?.startsWith("DCIM/") == true }, sort.order, sort.ascending, 5) to
                    FolderMediaSql.page("external_primary", "DCIM/", true, AlbumMediaFilter.All, sort, null, null, 5),
            )
            for ((wanted, query) in sources) {
                val source = dao.rawAlbumPagingSource(query)
                assertEquals(true, source.jumpingSupported)
                val page = source.load(PagingSource.LoadParams.Refresh(40, 9, true)) as PagingSource.LoadResult.Page
                assertEquals("$sort", wanted.subList(page.itemsBefore, page.itemsBefore + 9), page.data.map { it.mediaStoreId })
                assertEquals(wanted.size, page.itemsBefore + page.data.size + page.itemsAfter)
                assertEquals("around the place asked for", true, 40 in page.itemsBefore..page.itemsBefore + 9)
            }
        }
    }

    @Test fun `names count numbers by value and exact names do not`() = run { db ->
        val rows = rows().filter { it.relativePath == "DCIM/Trip/" && it.displayName?.startsWith("IMG", ignoreCase = true) == true }
        db.libraryDao().upsertMedia(rows)
        suspend fun names(sort: AlbumSort) =
            AlbumPagingSource(db, AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, sort).ids()
                .map { id -> rows.first { it.mediaStoreId == id }.displayName }
        assertEquals(
            listOf("IMG 1.jpg", "IMG 2.jpg", "img 002.jpg", "IMG 10.jpg", "IMG 99999999999.jpg", "IMG 100000000000.jpg"),
            names(AlbumSort.NameAscending),
        )
        assertEquals(
            listOf("img 002.jpg", "IMG 1.jpg", "IMG 10.jpg", "IMG 100000000000.jpg", "IMG 2.jpg", "IMG 99999999999.jpg"),
            names(AlbumSort.NameExactAscending),
        )
    }

    @Test fun `the library and the viewer agree on every order`() = run { db ->
        val rows = rows()
        db.libraryDao().upsertMedia(rows)
        for (sort in LibrarySort.entries) for (ascending in listOf(true, false)) {
            val settings = LibrarySettings(sort = sort, ascending = ascending, grouping = LibraryGrouping.None, shuffleSeed = 9)
            val wanted = expected(rows, sort.order, ascending, 9)
            val stored = db.libraryDao().rawSelectionPage(GalleryTimelineQuery.build(settings))
            assertEquals("library $sort $ascending", wanted, stored.map { it.mediaStoreId })
            assertEquals("hidden $sort $ascending", wanted, stored.map { it.toTimelineMedia() }.shuffled().sortedWith(hiddenOrder(settings)).map { it.key.mediaStoreId })

            val query = MediaQuery(
                sort = if (ascending) MediaQuery.Sort.OldestFirst else MediaQuery.Sort.NewestFirst,
                sortField = MediaQuery.SortField.valueOf(sort.name),
                shuffleSeed = 9,
                grouping = MediaQuery.Grouping.None,
            )
            for (at in listOf(0, 1, 40, wanted.lastIndex)) {
                val window = RoomViewerMediaSource(db).window(query, stored[at].toTimelineMedia(), radius = 6)
                assertEquals(
                    "viewer $sort $ascending $at",
                    wanted.subList(maxOf(0, at - 6), minOf(wanted.size, at + 7)), window.items.map { it.key.mediaStoreId },
                )
            }
        }
    }

    @Test fun `another seed is another random order`() = run { db ->
        db.libraryDao().upsertMedia(rows())
        suspend fun ids(seed: Long) =
            AlbumPagingSource(db, AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, AlbumSort.Random, seed = seed).ids()
        assertEquals(ids(1), ids(1))
        assertNotEquals(ids(1), ids(2))
        assertEquals(ids(1).toSet(), ids(2).toSet())
    }

    @Test fun `a renamed file moves to the place of its new name`() = run { db ->
        val rows = rows().filter { it.relativePath == "DCIM/Trip/" }
        db.libraryDao().upsertMedia(rows)
        // A copy keeps the sort keys of the old name; storing it must not.
        db.libraryDao().upsertMedia(listOf(rows.first { it.displayName == "IMG 2.jpg" }.copy(displayName = "zz 1.jpg")))
        val ids = AlbumPagingSource(db, AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, AlbumSort.NameDescending).ids()
        assertEquals(rows.first { it.displayName == "IMG 2.jpg" }.mediaStoreId, ids.dropWhile { id -> rows.first { it.mediaStoreId == id }.displayName in setOf("😀 1.jpg", "～.jpg") }.first())
    }

    @Test fun `an existing library gets its sort keys when the app is updated`() {
        val name = "sort-keys-migration.db"
        val schema = JSONObject(
            File("../database/schemas/com.librestatic.lightforge.core.database.GalleryDatabase/45.json").readText(),
        ).getJSONObject("database")
        val old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile!!.mkdirs() }, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            fun sql(text: String) = text.replace("\${TABLE_NAME}", entity.getString("tableName"))
            old.execSQL(sql(entity.getString("createSql")))
            entity.optJSONArray("indices")?.let { for (k in 0 until it.length()) old.execSQL(sql(it.getJSONObject(k).getString("createSql"))) }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
        // More than one block of the migration.
        old.beginTransaction()
        for (id in 1..2_500) {
            old.execSQL(
                "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                    "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                    "bucketId,isFavorite,isTrashed,isAccessible,lastSeenScanId) VALUES('external_primary',?,1,?,?,1,1,1,0,0,1,1,1,1,1,99,0,0,1,1)",
                arrayOf<Any?>(id, if (id == 7) null else "Foto ${2_501 - id}.jpg", if (id == 8) null else "DCIM/Trip ${id % 12}/"),
            )
        }
        old.setTransactionSuccessful()
        old.endTransaction()
        old.version = 45
        old.close()

        val database = GalleryDatabaseFactory.open(context, name)
        try {
            runBlocking {
                val stored = database.libraryDao().scheduledBackupCandidates()
                assertEquals(2_500, stored.size)
                // The keys of a row built today, by the same rules as a new photo.
                stored.forEach { assertEquals(it, it.copy(nameSortKey = freshName(it), pathSortKey = freshPath(it))) }
                for (sort in listOf(AlbumSort.NameAscending, AlbumSort.PathDescending)) {
                    val ids = AlbumPagingSource(database, AlbumTarget.Physical("external_primary", 99), AlbumMediaFilter.All, sort).ids()
                    assertEquals(expected(stored, sort.order, sort.ascending, 0), ids)
                }
            }
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private fun fresh(row: MediaItemEntity) = MediaItemEntity(
        row.volumeName, row.mediaStoreId, 1, null, row.displayName, 1, 1, 1, 0, 0, null, 1, 1, 1, 1, 1, 99, null, row.relativePath,
        false, false, true, 1,
    )
    private fun freshName(row: MediaItemEntity) = fresh(row).nameSortKey
    private fun freshPath(row: MediaItemEntity) = fresh(row).pathSortKey
}
