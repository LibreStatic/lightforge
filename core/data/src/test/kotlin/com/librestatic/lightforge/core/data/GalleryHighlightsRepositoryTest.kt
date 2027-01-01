package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.*
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GalleryHighlightsRepositoryTest {
    private val today = LocalDate.of(2026, 10, 31)

    private fun millis(date: LocalDate, hour: Int = 12) = date.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun media(id: Long, date: LocalDate, hour: Int = 12, folder: String = "Camera") =
        millis(date, hour).let { at ->
            MediaItemEntity(
                "external_primary", id, 1, "image/jpeg", "$id.jpg", 100, 10, 10, 0, 0, at, id, id, at,
                1, 1, if (folder == "Camera") 99 else 77, folder, "DCIM/$folder/", false, false, true, 1,
            )
        }

    private fun run(block: suspend (GalleryDatabase, GalleryHighlightsRepository) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try { block(database, GalleryHighlightsRepository(database) { millis(today) }) } finally { database.close() }
    }

    private suspend fun GalleryHighlightsRepository.cards(hidden: Set<String> = emptySet()) =
        highlights(ZoneOffset.UTC, hidden).first()

    private fun List<GalleryHighlight>.covers() = map { it.cover.key.mediaStoreId }

    private suspend fun GalleryDatabase.seedYears() =
        libraryDao().upsertMedia((1L..3L).map { media(it, today.minusYears(it)) })

    private suspend fun GalleryDatabase.hide(date: LocalDate) =
        MemoryExclusionRepository(this) { 1 }.addDate(MemoryDateRange(date, date, "UTC"))

    /** The person rule and one photo known to show them. */
    private suspend fun GalleryDatabase.hidePersonOf(mediaStoreId: Long) {
        memoryExclusionDao().insertPerson(MemoryPersonExclusionEntity("rule", "someone", "v1", null, 1))
        openHelper.writableDatabase.execSQL(
            "INSERT INTO memory_person_sources (ruleId,volumeName,mediaStoreId) VALUES ('rule','external_primary',$mediaStoreId)",
        )
    }

    @Test fun aHiddenDayGivesItsPlaceToTheNextOne() = run { database, repository ->
        database.seedYears()
        val cards = repository.cards()
        assertEquals(listOf(1L, 2L), cards.covers())

        val hidden = setOf(cards.first().hideKey(ZoneOffset.UTC))
        assertEquals(listOf(2L, 3L), repository.cards(hidden).covers())
    }

    @Test fun aHiddenDateHasNoCard() = run { database, repository ->
        database.seedYears()
        database.hide(today.minusYears(1))

        assertEquals(listOf(2L, 3L), repository.cards().covers())
        assertNull(database.libraryDao().widgetHighlightCoverId(millis(today.minusYears(1), 0), millis(today.minusYears(1), 23)))
    }

    @Test fun aHiddenPersonIsNotOnACover() = run { database, repository ->
        val day = today.minusYears(1)
        database.libraryDao().upsertMedia(listOf(media(10, day, hour = 9), media(11, day, hour = 18)))
        assertEquals(listOf(11L), repository.cards().covers())

        database.hidePersonOf(11)
        assertEquals(listOf(10L), repository.cards().covers())
        assertEquals(10L, database.libraryDao().widgetHighlightCoverId(millis(day, 0), millis(day, 23)))

        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO memory_person_sources (ruleId,volumeName,mediaStoreId) VALUES ('rule','external_primary',10)",
        )
        assertTrue(repository.cards().isEmpty())
    }

    @Test fun widgetsHearOfWhatIsHiddenAndThePersonWidgetLeavesItOut() = run { database, _ ->
        database.seedYears()
        database.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys=OFF")
        (1L..2L).forEach {
            database.openHelper.writableDatabase.execSQL(
                "INSERT INTO person_memberships (volumeName,mediaStoreId,faceOrdinal,clusterId,algorithmVersion," +
                    "assignmentSource,similarity,assignedAtMillis) VALUES ('external_primary',$it,0,'ana','v1','auto',1,1)",
            )
        }
        suspend fun hidden() = database.libraryDao().observeHiddenFromMemories().first()
        val before = hidden()
        assertEquals(setOf(1L, 2L), database.personDao().widgetPersonMediaIds("ana", 10).toSet())

        database.hide(today.minusYears(1))

        assertNotEquals(before, hidden())
        assertEquals(listOf(2L), database.personDao().widgetPersonMediaIds("ana", 10))
        val dated = hidden()
        database.hidePersonOf(2)
        assertNotEquals(dated, hidden())
        assertTrue(database.personDao().widgetPersonMediaIds("ana", 10).isEmpty())
    }

    @Test fun theSelfiesCardFollowsTheSameChoices() = run { database, repository ->
        val recent = today.minusDays(3)
        database.libraryDao().upsertMedia(
            listOf(media(20, recent.minusDays(1), folder = "Selfies"), media(21, recent, folder = "Selfies")),
        )
        assertEquals(listOf(21L), repository.cards().covers())
        database.hide(recent)
        assertEquals(listOf(20L), repository.cards().covers())
        assertTrue(repository.cards(setOf("selfies")).isEmpty())
    }
}
