package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.ArchivedMediaEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.search.FileNameQuery
import com.librestatic.lightforge.core.search.SearchQueryParser
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NameSearchTest {
    private val volume = "external_primary"

    private fun media(id: Long, name: String, trashed: Boolean = false, type: Int = 1) = MediaItemEntity(
        volume, id, type, "image/jpeg", name, 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
        1, 1, 99, "Camera", "DCIM/Camera/", false, trashed, true, 1,
    )

    private fun run(vararg items: MediaItemEntity, block: suspend (GalleryDatabase) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            database.libraryDao().upsertMedia(items.toList())
            block(database)
        } finally { database.close() }
    }

    private suspend fun GalleryDatabase.named(typed: String): List<Long> {
        val parsed = SearchQueryParser(ZoneOffset.UTC).parse(typed)
        return fileNameHits(libraryDao(), fileNameQueryOf(parsed), parsed).map { it.key.mediaStoreId }
    }

    @Test fun `the exact name is found and leads even behind hundreds of newer names that start alike`() = run(
        media(1, "IMG_1.jpg"), *(2L..400L).map { media(it, "IMG_1${it + 1000}.jpg") }.toTypedArray(),
    ) { db ->
        for (typed in listOf("img_1", "IMG_1.jpg", "Img_1.JPG")) assertEquals(typed, 1L, db.named(typed).first())
        val shown = emptyList<com.librestatic.lightforge.core.search.MediaSearchHit>()
            .withFileNamesFirst(db.libraryDao(), FileNameQuery("img_1"))
        assertEquals(listOf(1L, 400L, 399L), shown.take(3).map { it.key.mediaStoreId })
    }

    @Test fun `signs in the typed text are not wildcards`() = run(
        media(1, "IMG_1.jpg"), media(2, "IMGX1.jpg"), media(3, "Trip (1) día.jpg"), media(4, "Playa Ñandú.jpg"), media(5, "日本.jpg"),
    ) { db ->
        assertEquals(listOf(1L), db.named("img_1"))
        assertEquals(listOf(3L), db.named("trip (1) día"))
        assertEquals(listOf(4L), db.named("playa ñandú"))
        assertEquals(listOf(5L), db.named("日本"))
        assertEquals(emptyList<Long>(), db.named("100%"))
    }

    @Test fun `photos in the trash or the archive are not offered`() = run(
        media(1, "lake.jpg", trashed = true), media(2, "lake.jpg"), media(3, "lake_2.jpg"),
    ) { db ->
        db.libraryDao().upsertArchived(ArchivedMediaEntity(volume, 2, 1))
        assertEquals(listOf(3L), db.named("lake"))
    }

    @Test fun `filters hold except for a file named like the whole search`() = run(
        media(1, "Lake 2001.jpg"), media(2, "lake.jpg"), media(3, "lake.mp4", type = 3), media(4, "videos.jpg"), media(5, "videos_1.jpg"),
    ) { db ->
        assertEquals(listOf(1L), db.named("lake 2001"))
        assertEquals(listOf(3L), db.named("type:video lake"))
        assertEquals(listOf(4L), db.named("videos"))
    }
}
