package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.AlbumKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The grid of an album waits for its dates, so the first reading of them must not be held back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlbumDaysFirstReadTest {
    @Test fun theDatesOfAnAlbumArriveWithoutWaitingForTheLibraryToSettle() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            database.libraryDao().upsertMedia(
                listOf(
                    MediaItemEntity(
                        "external_primary", 1, 1, "image/jpeg", "IMG_1.jpg", 100, 10, 10, 0, 0, 1000, 1, 1, 1000,
                        1, 1, 1, "Camera", "DCIM/Camera/", false, false, true, 1,
                    ),
                ),
            )
            val albums = GalleryAlbumRepository(database)
            val days = albums.mediaDays(AlbumKey.Physical("external_primary", 1), AlbumMediaFilter.All, AlbumSort.NewestFirst)
            // The best of several readings, so that a busy machine does not count against it.
            val fastest = (1..5).minOf {
                val start = System.nanoTime()
                assertEquals(1, days.first().size)
                (System.nanoTime() - start) / 1_000_000
            }
            assertTrue("first reading took ${fastest} ms", fastest < IndexDebounceMillis)
        } finally {
            database.close()
        }
    }
}
