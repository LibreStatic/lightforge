package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.search.SearchQueryParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A category word ("playa") is searched under the category's name too, never instead of what was typed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CategoryWordOwnTextSearchTest {
    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
        .allowMainThreadQueries().build()

    @Before fun seed() = runBlocking {
        database.libraryDao().upsertMedia(
            (1L..5L).map { id ->
                MediaItemEntity(
                    "external_primary", id, 1, "image/jpeg", "$id.jpg", 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
                    id, id, 1, "Pictures", "Pictures/", id == 2L, false, true, 1,
                )
            },
        )
        val annotations = database.annotationDao()
        tag(1, "playa")
        tag(2, "beach")
        annotations.setAnnotation(MediaKey("external_primary", 3), 0, "Día de playa", 1)
        tag(4, "receta")
        tag(4, "playa")
        tag(5, "receta")
    }

    private suspend fun tag(id: Long, tag: String) =
        database.annotationDao().addTags(listOf(MediaKey("external_primary", id)), listOf(tag))

    @After fun close() = database.close()

    private suspend fun found(query: String): List<Long> = LibraryTypeSearchCursor(
        database.libraryDao(), query, rawOnly = false, selfieOnly = false, folderLikePattern = null,
        annotation = annotationTextFilterOf(SearchQueryParser().parse(query)),
    ).nextPage().hits.map { it.key.mediaStoreId }.sorted()

    @Test fun `a tag with the typed word is found, and so is one with the category name`() = runBlocking<Unit> {
        assertEquals(listOf(1L, 2L, 4L), found("playa").filter { it != 3L })
        assertEquals(listOf(2L), found("playa favoritos"))
    }

    @Test fun `a description with the typed word is found`() = runBlocking<Unit> {
        assertEquals(listOf(3L), found("playa").filter { it == 3L })
    }

    @Test fun `several words must all match, each as typed or as its category`() = runBlocking<Unit> {
        assertEquals(listOf(4L), found("receta playa"))
    }
}
