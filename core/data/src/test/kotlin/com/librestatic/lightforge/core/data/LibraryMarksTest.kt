package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.MediaSearchPage
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.core.search.SearchResultCursor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Favourites and archive when the photo is on a server, whose number can also be the one of a photo of the device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMarksTest {
    private val database =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
    private val servers = ServerItemsRepository(database) { 1_700_000_000_000 }
    private val archive = GalleryArchiveRepository(database)
    private val marks = LibraryMarks(archive, servers)

    @After fun close() = database.close()

    private suspend fun fill(): Pair<MediaKey, MediaKey> {
        servers.begin("nas", "/p", "address:1")
        val files = listOf(ServerFile("a.jpg", false, "image/jpeg", 10, 1_600_000_000_000), ServerFile("v.mp4", true, "video/mp4", 10, 1_500_000_000_000))
        servers.saveFolder("nas", "/p", files, whole = true)
        val id = servers.shown("nas", "/p", "a.jpg")!!.itemId
        database.libraryDao().upsertMedia(
            listOf(
                MediaItemEntity(
                    "external_primary", id, 1, "image/jpeg", "a.jpg", 100, 10, 10, 0, 0, 1, 1, 1, 1_000,
                    1, 1, 99, "Camera", "DCIM/", false, false, true, 1,
                ),
            ),
        )
        return MediaKey(ServerVolume, id) to MediaKey("external_primary", id)
    }

    @Test fun archivingOneNeverArchivesTheOtherWithItsNumber() = runBlocking {
        val (server, device) = fill()
        for ((key, other) in listOf(server to device, device to server)) {
            marks.setArchived(listOf(key), true)
            assertTrue(marks.isArchived(key).first())
            assertFalse(marks.isArchived(other).first())
            marks.setArchived(listOf(key, other), true)
            assertTrue(marks.isArchived(key).first() && marks.isArchived(other).first())
            marks.setArchived(listOf(other), false)
            assertTrue(marks.isArchived(key).first())
            assertFalse(marks.isArchived(other).first())
            marks.setArchived(listOf(key), false)
            assertEquals(0, archive.count().first() + servers.archivedCount().first())
        }
    }

    @Test fun aServerFavouriteStaysInTheAppAndNothingOfTheDeviceIsTouched() = runBlocking {
        val (server, device) = fill()
        assertFalse(marks.setServerFavorite(listOf(server, device), true))
        assertFalse("all or nothing", servers.isFavorite(server.mediaStoreId).first())
        assertTrue(marks.setServerFavorite(listOf(server), true))
        assertTrue(servers.isFavorite(server.mediaStoreId).first())
        assertFalse(database.libraryDao().media(device.volumeName, device.mediaStoreId)!!.isFavorite)
        servers.deleted("nas", "/p/a.jpg")
        assertTrue(servers.favorites().isEmpty())
    }

    private fun parsed(change: ParsedSearchQuery.() -> ParsedSearchQuery = { this }) =
        ParsedSearchQuery("is:favorite", emptyList(), favoriteOnly = true).change()

    @Test fun favouritesOfServersOnlyJoinASearchThatAsksForNothingElse() = runBlocking {
        assertTrue(asksForFavorites(parsed()))
        assertTrue(asksForFavorites(parsed { copy(kind = MediaKind.Video, fromMillisInclusive = 1) }))
        assertFalse(asksForFavorites(parsed { copy(favoriteOnly = false) }))
        assertFalse(asksForFavorites(parsed { copy(normalizedTerms = listOf("beach")) }))
        assertFalse(asksForFavorites(parsed { copy(personIds = listOf("p")) }))
        assertFalse(asksForFavorites(parsed { copy(hasQr = true) }))
        fill()
        servers.setFavorite(listOf("a.jpg", "v.mp4").map { servers.shown("nas", "/p", it)!!.itemId }, true)
        assertEquals(listOf("a.jpg", "v.mp4"), servers.favoriteHits(parsed()).map { it.displayName })
        assertEquals(listOf("v.mp4"), servers.favoriteHits(parsed { copy(kind = MediaKind.Video) }).map { it.displayName })
        assertEquals(listOf("a.jpg"), servers.favoriteHits(parsed { copy(fromMillisInclusive = 1_600_000_000_000) }).map { it.displayName })
        assertTrue(servers.favoriteHits(parsed()).all { it.key.volumeName == ServerVolume && it.favorite })
    }

    private fun hit(volume: String, date: Long) =
        MediaSearchHit(MediaKey(volume, date), MediaKind.Image, null, date, 0, true, SearchRankingDebug("", "", 0.0, emptyList()))

    @Test fun favouritesOfServersFallInTheirPlaceAndNoneIsLostOrRepeated() = runBlocking {
        val pages = ArrayDeque(listOf(listOf(90L, 70L), listOf(60L, 40L), listOf(20L)))
        var closed = false
        val device =
            object : SearchResultCursor {
                override suspend fun nextPage() =
                    MediaSearchPage(pages.removeFirst().map { hit("external_primary", it) }, isTerminal = pages.isEmpty())
                override fun close() { closed = true }
            }
        val cursor = ServerFavoritesCursor(device, listOf(10L, 65L, 100L, 80L, 50L).map { hit(ServerVolume, it) })
        val shown = List(3) { cursor.nextPage() }
        assertEquals(
            listOf(listOf(100L, 90L, 80L, 70L), listOf(65L, 60L, 50L, 40L), listOf(20L, 10L)),
            shown.map { page -> page.hits.map { it.timelineSortMillis } },
        )
        assertTrue(shown.last().isTerminal)
        cursor.close()
        assertTrue(closed)
    }
}
