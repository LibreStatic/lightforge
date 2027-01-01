package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.ArchivedMediaEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.LabelSuppressionEntity
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaLabelEntity
import com.librestatic.lightforge.core.database.MediaLabelRunEntity
import com.librestatic.lightforge.core.database.MediaOcrEntity
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchMatchReason.Kind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PetSearchTest {
    private val volume = "external_primary"

    private fun media(id: Long, name: String = "IMG_$id.jpg") = MediaItemEntity(
        volume, id, 1, "image/jpeg", name, 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
        1, 1, 99, "Camera", "DCIM/Camera/", false, false, true, 1,
    )

    private fun run(block: suspend (GalleryDatabase) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try { block(database) } finally { database.close() }
    }

    private suspend fun GalleryDatabase.seed(vararg items: MediaItemEntity) = libraryDao().upsertMedia(items.toList())

    /** Records that the recogniser looked at [id] and found [labels]. */
    private suspend fun GalleryDatabase.recognised(id: Long, vararg labels: String) = libraryDao().replaceLabelResult(
        MediaLabelRunEntity(volume, id, 1, "test", 1),
        labels.map { MediaLabelEntity(volume, id, it, it, .9f, "test") },
    )

    private suspend fun GalleryDatabase.ocr(id: Long, text: String) = libraryDao().upsertOcr(
        MediaOcrEntity(volume, id, 1, "test", text, com.librestatic.lightforge.core.search.SearchTextNormalizer.normalize(text), "[]", 1),
    )

    private suspend fun GalleryDatabase.search(vararg words: String, pageSize: Int = 100): List<MediaSearchHit> {
        val cursor = PetSearchCursor(libraryDao(), annotationDao(), "perro", "dog", words.toList(), pageSize)
        return buildList {
            do {
                val page = cursor.nextPage()
                addAll(page.hits)
            } while (!page.isTerminal)
        }
    }

    private fun List<MediaSearchHit>.ids() = map { it.key.mediaStoreId }

    @Test fun `photos the recogniser did not label are never offered`() = run { db ->
        db.seed(media(1), media(2), media(3))
        db.recognised(1, "food")
        db.recognised(2)
        assertTrue(db.search("perro", "perros").isEmpty())
    }

    @Test fun `the collection lists every photo its tile counts, across pages and without repeats`() = run { db ->
        db.seed(*(1L..7L).map { media(it) }.toTypedArray(), media(8, "perro.jpg"))
        (1L..7L).forEach { db.recognised(it, "dog", "grass") }
        val hits = db.search(pageSize = 3)
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L, 2L, 1L), hits.ids())
        assertEquals(db.libraryDao().petCollectionSummaryFlow().first().dogCount, hits.size.toLong())
    }

    @Test fun `photos removed while the results are open do not make later ones disappear`() = run { db ->
        db.seed(*(1L..9L).map { media(it) }.toTypedArray())
        (1L..9L).forEach { db.recognised(it, "dog") }
        val cursor = PetSearchCursor(db.libraryDao(), db.annotationDao(), "perro", "dog", emptyList(), 3)
        assertEquals(listOf(9L, 8L, 7L), cursor.nextPage().hits.ids())
        db.seed(media(9).copy(isTrashed = true), media(8).copy(isTrashed = true))
        assertEquals(listOf(6L, 5L, 4L), cursor.nextPage().hits.ids())
        assertEquals(listOf(3L, 2L, 1L), cursor.nextPage().hits.ids())
        assertTrue(cursor.nextPage().isTerminal)
    }

    @Test fun `photos of the same moment are not lost between pages`() = run { db ->
        db.seed(*(1L..5L).map { media(it).copy(timelineSortMillis = 7) }.toTypedArray())
        (1L..5L).forEach { db.recognised(it, "dog") }
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), db.search(pageSize = 2).ids())
    }

    @Test fun `two readers of the same search get different pages`() = run { db ->
        db.seed(*(1L..8L).map { media(it) }.toTypedArray())
        (1L..8L).forEach { db.recognised(it, "dog") }
        val cursor = PetSearchCursor(db.libraryDao(), db.annotationDao(), "perro", "dog", emptyList(), 2)
        val pages = kotlinx.coroutines.coroutineScope {
            List(4) { async(kotlinx.coroutines.Dispatchers.IO) { cursor.nextPage().hits.ids() } }.awaitAll()
        }
        assertEquals((1L..8L).toList(), pages.flatten().sorted())
    }

    @Test fun `what the person wrote about a photo counts even if the recogniser missed the pet`() = run { db ->
        db.seed(media(1), media(2), media(3, "perro.jpg"), media(4))
        db.annotationDao().insertTag(volume, listOf(1L), "perro", "Perro")
        db.ocr(4, "hot food")
        val hits = listOf(1L, 2L, 3L, 4L).map { id -> db.libraryDao().media(volume, id)!!.toSearchHit("perro en la playa", "test", emptyList()) }
        val kept = keysSayingAnyOf(setOf("perro", "dog"), hits, db.libraryDao(), db.annotationDao())
        assertEquals(setOf(1L, 3L), kept.map { it.mediaStoreId }.toSet())
    }

    @Test fun `a typed search adds the items whose own text says the word`() = run { db ->
        db.seed(
            media(1), media(2, "Mi_perro2.jpg"), media(3), media(4), media(5), media(6, "perrotin.jpg"), media(7, "perro.jpg"),
        )
        db.recognised(1, "dog")
        db.annotationDao().insertTag(volume, listOf(3L), "perros", "Perros")
        db.annotationDao().upsertAnnotation(
            com.librestatic.lightforge.core.database.MediaAnnotationEntity(volume, 4, 0, "Mi Perro, en casa", 1),
        )
        db.ocr(5, "Cuidado con\nel PERRO por favor")
        db.libraryDao().upsertArchived(ArchivedMediaEntity(volume, 7, 1))
        val hits = db.search("perro", "perros")
        assertEquals(listOf(1L, 5L, 4L, 3L, 2L), hits.ids())
        assertEquals(
            listOf(Kind.Tag, Kind.Ocr, Kind.Description, Kind.Tag, Kind.Name),
            hits.map { it.reasons.single().kind },
        )
        val snippet = hits[1].reasons.single()
        assertEquals("PERRO", snippet.snippet!!.substring(snippet.highlights.single()))
        assertTrue('\n' !in snippet.snippet!!)
    }

    @Test fun `only photos already checked without the pet are ruled out`() = run { db ->
        db.seed(media(1), media(2), media(3))
        db.recognised(1, "dog")
        db.recognised(2, "cat")
        assertEquals(listOf(2L), db.libraryDao().idsAnalysedWithoutLabel(volume, listOf(1, 2, 3), "dog"))
        db.libraryDao().suppressLabel(LabelSuppressionEntity("dog", 1))
        assertTrue(db.libraryDao().idsAnalysedWithoutLabel(volume, listOf(1, 2, 3), "dog").isEmpty())
    }

    @Test fun `words match whole words only`() {
        val words = listOf("cat", "cats")
        assertTrue(wordMatchReasons(words, "category.jpg", listOf("location"), "concatenate", "scattered").isEmpty())
        assertEquals(listOf(SearchMatchReason(Kind.Name)), wordMatchReasons(words, "my-cat01.jpg", emptyList(), null, null))
        assertTrue(wordMatchReasons(words, "scan.cat", emptyList(), null, null).isEmpty())
        assertEquals(listOf(SearchMatchReason(Kind.Tag)), wordMatchReasons(words, null, listOf("black cat"), null, null))
        // A longer word before the real one does not hide it.
        val ocr = wordMatchReasons(words, null, emptyList(), null, "Category: cats").single()
        assertEquals("cats", ocr.snippet!!.substring(ocr.highlights.single()))
    }
}
