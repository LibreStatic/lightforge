package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.LabelSuppressionEntity
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaLabelEntity
import com.librestatic.lightforge.core.database.MediaLabelRunEntity
import com.librestatic.lightforge.core.search.SearchMatchReason
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Photos that lost their second animal are analysed again, and nothing disappears while they wait. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LabelRecheckTest {
    private val volume = "external_primary"
    private val model = "labels-1.2.3"

    private fun run(block: suspend (GalleryDatabase) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try { block(database) } finally { database.close() }
    }

    private suspend fun GalleryDatabase.photo(id: Long, vararg labels: String) {
        libraryDao().upsertMedia(
            listOf(
                MediaItemEntity(
                    volume, id, 1, "image/jpeg", "IMG_$id.jpg", 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
                    1, 1, 99, "Camera", "DCIM/Camera/", false, false, true, 1,
                ),
            ),
        )
        relabel(id, *labels)
    }

    private suspend fun GalleryDatabase.relabel(id: Long, vararg labels: String) = libraryDao().replaceLabelResult(
        MediaLabelRunEntity(volume, id, 1, model, 1), labels.map { MediaLabelEntity(volume, id, it, it, .9f, model) },
    )

    private suspend fun GalleryDatabase.pending() = libraryDao().pendingLabelCandidates(model, 50).map { it.mediaStoreId }.toSet()

    private fun GalleryDatabase.update() = GalleryDatabaseFactory.Migration43To44.migrate(openHelper.writableDatabase)

    @Test fun `the update queues only photos with a dog or a cat`() = run { db ->
        db.photo(1, "dog", "grass"); db.photo(2, "cat"); db.photo(3, "bird"); db.photo(4); db.photo(5, "beach", "food")
        assertFalse(db.libraryDao().hasLabelRechecks())
        db.update()
        assertEquals(setOf(1L, 2L), db.pending())
        assertTrue(db.libraryDao().hasLabelRechecks())
        // Running it again changes nothing.
        db.update()
        assertEquals(model + ":recheck", db.libraryDao().labels(volume, 2).single().modelVersion)
    }

    @Test fun `labels keep serving until the new ones replace them`() = run { db ->
        db.photo(1, "dog", "grass")
        db.libraryDao().suppressLabel(LabelSuppressionEntity("cat", 1))
        db.update()
        assertEquals(1L, db.libraryDao().petCollectionSummaryFlow().first().dogCount)
        val labels = db.libraryDao().labels(volume, 1)
        assertEquals(setOf("dog", "grass"), labels.map { it.canonicalLabel }.toSet())
        assertEquals(listOf("cat"), db.libraryDao().suppressedLabels())
        // Smart albums and documents join labels to a run of the same version.
        assertEquals(setOf(model + ":recheck"), labels.map { it.modelVersion }.toSet())

        db.relabel(1, "dog", "cat", "grass")
        assertFalse(db.libraryDao().hasLabelRechecks())
        assertTrue(db.pending().isEmpty())
        // The person's choice about cats still holds.
        assertEquals(0L, db.libraryDao().petCollectionSummaryFlow().first().catCount)
        db.libraryDao().unsuppressLabel("cat")
        assertEquals(1L, db.libraryDao().petCollectionSummaryFlow().first().catCount)
    }

    @Test fun `a photo with both animals is in both collections and found by both searches`() = run { db ->
        db.photo(1, "dog", "cat")
        for (label in listOf("dog", "cat")) {
            val hits = PetSearchCursor(db.libraryDao(), db.annotationDao(), label, label, emptyList()).nextPage().hits
            assertEquals(listOf(1L), hits.map { it.key.mediaStoreId })
            assertEquals(SearchMatchReason.Kind.Tag, hits.single().reasons.single().kind)
        }
        assertEquals(setOf("dog", "cat"), db.libraryDao().searchRebuildRow(volume, 1)?.canonicalLabelsCsv?.split(',')?.toSet())
    }

    @Test fun `collection covers prefer a photo with that animal alone`() = run { db ->
        db.photo(1, "dog"); db.photo(2, "cat"); db.photo(3, "dog", "cat")
        db.libraryDao().petCollectionSummaryFlow().first().let {
            assertEquals(2L to 2L, it.dogCount to it.catCount)
            assertEquals(1L to 2L, it.dogCoverMediaStoreId to it.catCoverMediaStoreId)
        }
        db.photo(4, "dog")
        assertEquals(4L, db.libraryDao().petCollectionSummaryFlow().first().dogCoverMediaStoreId)
        db.relabel(2)
        assertEquals(3L, db.libraryDao().petCollectionSummaryFlow().first().catCoverMediaStoreId)
    }
}
