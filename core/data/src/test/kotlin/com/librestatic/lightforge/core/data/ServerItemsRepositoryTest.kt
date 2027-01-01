package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.selection.MediaQuery
import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.ServerItemEntity
import com.librestatic.lightforge.core.model.PortableOrganizationCodec
import com.librestatic.lightforge.core.model.PortableServerMark
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerItemsRepositoryTest {
    private var time = 1_700_000_000_000L
    private val databases = mutableListOf<GalleryDatabase>()
    private val database = newDatabase()
    private val dao = database.serverItemsDao()
    private val items = ServerItemsRepository(database) { time }

    private fun newDatabase() =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build().also { databases += it }

    @After fun close() = databases.forEach { it.close() }

    private fun file(name: String, size: Long = 10, modified: Long = 1_600_000_000_000, mime: String = "image/jpeg") =
        ServerFile(name, false, mime, size, modified)

    private suspend fun item(name: String, folder: String = "/p", connection: String = "nas"): ServerItemEntity? =
        dao.item(connection, folder, name)

    private suspend fun begin(connection: String = "nas", address: String = "address:1") = items.begin(connection, "/p", address)

    @Test fun marksSurviveANewDateADisappearanceAndComingBack() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("b.jpg")), whole = true)
        val id = item("a.jpg")!!.itemId
        items.setFavorite(listOf(id), true)
        assertFalse(items.isArchived(id).first())
        items.setArchived(listOf(id), true)
        assertTrue(items.isArchived(id).first() && items.isFavorite(id).first())
        assertFalse("not in the app any more", items.isFavorite(id + 100).first())
        val archivedAt = item("a.jpg")!!.archivedAtMillis
        time += 1_000
        items.setArchived(listOf(id), true)

        items.saveFolder("nas", "/p", listOf(file("a.jpg", size = 99, modified = 1_650_000_000_000)), whole = true)
        item("a.jpg")!!.let {
            assertEquals(id, it.itemId)
            assertEquals(99, it.sizeBytes)
            assertTrue(it.isFavorite)
            assertEquals(archivedAt, it.archivedAtMillis)
            assertEquals(1_650_000_000_000, it.timelineSortMillis)
        }
        assertNotNull(item("b.jpg")!!.missingSinceMillis)

        items.saveFolder("nas", "/p", emptyList(), whole = true)
        time += ServerItemsRepository.KeptMissingMillis * 2
        items.finish("nas", "/p", "r", seen = setOf("/p"), unread = emptySet())
        assertNull("nothing was decided about it", item("b.jpg"))
        assertNotNull(item("a.jpg")!!.missingSinceMillis)

        items.saveFolder("nas", "/p", listOf(file("a.jpg")), whole = true)
        item("a.jpg")!!.let {
            assertEquals(id, it.itemId)
            assertNull(it.missingSinceMillis)
            assertTrue(it.isFavorite)
        }
    }

    @Test fun anIdIsNeverGivenToAnotherPhoto() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg")), whole = true)
        val first = item("a.jpg")!!.itemId
        dao.delete(first)
        items.saveFolder("nas", "/p", listOf(file("b.jpg")), whole = true)
        assertTrue(item("b.jpg")!!.itemId > first)
    }

    @Test fun aFolderCutShortHidesNothingAndOneThatCouldNotBeReadKeepsWhatIsBelow() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("b.jpg")), whole = true)
        items.saveFolder("nas", "/p/x/y", listOf(file("c.jpg")), whole = true)
        items.saveFolder("nas", "/p/gone", listOf(file("d.jpg")), whole = true)
        items.saveFolder("nas", "/p2", listOf(file("e.jpg")), whole = true)
        items.saveFolder("nas", "/p", listOf(file("a.jpg")), whole = false)
        assertNull(item("b.jpg")!!.missingSinceMillis)
        items.finish("nas", "/p", "r", seen = setOf("/p"), unread = setOf("/p/x"))
        assertNull(item("c.jpg", "/p/x/y")!!.missingSinceMillis)
        assertNotNull(item("d.jpg", "/p/gone")!!.missingSinceMillis)
        assertNull("of another collection", item("e.jpg", "/p2")!!.missingSinceMillis)
        assertEquals(time, items.completedAt("nas", "/p", "r"))
        assertEquals(0, items.completedAt("nas", "/p", "other rules"))
    }

    @Test fun datesComeFromTheFileUntilThePhotoSaysAndOnlyForThatVersion() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("old.jpg", modified = 0)), whole = true)
        assertEquals(time, item("old.jpg")!!.timelineSortMillis)
        items.learn("nas", "/p", "a.jpg", 11, 1_600_000_000_000, 4, 3, 0, 1_500_000_000_000)
        assertNull(item("a.jpg")!!.dateTakenMillis)
        items.learn("nas", "/p", "a.jpg", 10, 1_600_000_000_000, 4, 3, 0, 1_500_000_000_000)
        assertEquals(1_500_000_000_000, item("a.jpg")!!.timelineSortMillis)
        assertEquals(4, item("a.jpg")!!.width)
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("old.jpg", modified = 0)), whole = true)
        assertEquals("a re-read keeps it", 1_500_000_000_000, item("a.jpg")!!.timelineSortMillis)
    }

    @Test fun marksFollowARenamedFolderAndAMovedFile() = runBlocking {
        begin()
        items.saveFolder("nas", "/p/trip", listOf(file("a.jpg")), whole = true)
        items.saveFolder("nas", "/p/trip/day", listOf(file("b.jpg")), whole = true)
        items.saveFolder("nas", "/p/tripod", listOf(file("c.jpg")), whole = true)
        val b = item("b.jpg", "/p/trip/day")!!.itemId
        items.setFavorite(listOf(b), true)
        items.moved("nas", "/p/trip", "/p/2024")
        assertEquals(b, item("b.jpg", "/p/2024/day")!!.itemId)
        assertNotNull(item("a.jpg", "/p/2024"))
        assertNotNull("another folder", item("c.jpg", "/p/tripod"))
        items.moved("nas", "/p/2024/day/b.jpg", "/p/z.jpg")
        assertTrue(item("z.jpg")!!.let { it.itemId == b && it.isFavorite })
    }

    @Test fun marksWaitForAServerThatLeftAndCameBackWithAnotherId() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("b.jpg")), whole = true)
        items.setFavorite(listOf(item("a.jpg")!!.itemId), true)
        items.keepServers(emptySet())
        assertNull(item("a.jpg"))
        begin("new", "address:1")
        items.saveFolder("new", "/p", listOf(file("a.jpg"), file("b.jpg")), whole = true)
        assertTrue(item("a.jpg", connection = "new")!!.isFavorite)
        assertFalse(item("b.jpg", connection = "new")!!.isFavorite)
        assertNull(item("a.jpg", connection = "new")!!.missingSinceMillis)
    }

    @Test fun aBackupBringsTheMarksToAnotherInstallBeforeOrAfterItsServer() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("b.jpg"), file("c.jpg")), whole = true)
        items.setFavorite(listOf(item("a.jpg")!!.itemId), true)
        items.setArchived(listOf(item("b.jpg")!!.itemId), true)
        val (marks, omitted) = items.exportMarks()
        assertEquals(0, omitted)
        assertEquals(
            listOf(
                PortableServerMark("address:1", "/p", "a.jpg", true, null),
                PortableServerMark("address:1", "/p", "b.jpg", false, time),
            ),
            marks,
        )
        for (serverFirst in listOf(true, false)) {
            val other = newDatabase()
            val restored = ServerItemsRepository(other) { time }
            if (serverFirst) restored.begin("phone2", "/p", "address:1")
            restored.importMarks(marks)
            assertTrue(other.serverItemsDao().shownFolders("phone2").isEmpty())
            if (!serverFirst) {
                assertEquals("still in the next backup", marks, restored.exportMarks().first)
                restored.begin("phone2", "/p", "address:1")
            }
            restored.saveFolder("phone2", "/p", listOf(file("a.jpg"), file("b.jpg")), whole = true)
            val a = other.serverItemsDao().item("phone2", "/p", "a.jpg")!!
            assertTrue(a.isFavorite && a.missingSinceMillis == null && a.mimeType == "image/jpeg" && a.timelineSortMillis == 1_600_000_000_000)
            assertEquals(time, other.serverItemsDao().item("phone2", "/p", "b.jpg")!!.archivedAtMillis)
        }
    }

    @Test fun theAppsOwnBackupCarriesTheMarksInItsFile() = runBlocking {
        assertTrue("an old file while there is nothing to add", PortableOrganizationRepository(database).export(emptyList()).schemaVersion < 7)
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg")), whole = true)
        items.setFavorite(listOf(item("a.jpg")!!.itemId), true)
        val bytes = PortableOrganizationCodec.encode(PortableOrganizationRepository(database).export(emptyList()))
        val other = newDatabase()
        val options = PortableImportOptions(allowPartial = true)
        repeat(2) {
            PortableOrganizationRepository(other).importSnapshot(PortableOrganizationCodec.decode(bytes), emptyList(), options, UUID.randomUUID())
        }
        val restored = ServerItemsRepository(other) { time }
        assertEquals(items.exportMarks(), restored.exportMarks())
        restored.begin("phone2", "/p", "address:1")
        restored.saveFolder("phone2", "/p", listOf(file("a.jpg")), whole = true)
        assertTrue(other.serverItemsDao().item("phone2", "/p", "a.jpg")!!.isFavorite)
    }

    @Test fun turningACollectionOffHidesItsPhotosAtOnceAndForgetsThatItWasRead() = runBlocking {
        begin()
        items.saveFolder("nas", "/p/x", listOf(file("a.jpg")), whole = true)
        items.finish("nas", "/p", "r", setOf("/p", "/p/x"), emptySet())
        val id = item("a.jpg", "/p/x")!!.itemId
        items.keepOnly("nas") { false }
        items.keepSources(emptySet())
        assertTrue(dao.shownFolders("nas").isEmpty())
        assertEquals(0, items.completedAt("nas", "/p", "r"))
        items.saveFolder("nas", "/p/x", listOf(file("a.jpg")), whole = true)
        assertEquals(id, item("a.jpg", "/p/x")!!.itemId)
        assertNull(item("a.jpg", "/p/x")!!.missingSinceMillis)
    }

    @Test fun whatTheAppDeletedOnTheServerIsHiddenAtOnceAndNothingElse() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), file("trip")), whole = true)
        items.saveFolder("nas", "/p/trip/day", listOf(file("b.jpg")), whole = true)
        items.saveFolder("nas", "/p/tripod", listOf(file("c.jpg")), whole = true)
        items.deleted("nas", "/p/a.jpg")
        items.deleted("other", "/p/trip")
        assertNull(items.shown("nas", "/p", "a.jpg"))
        assertNotNull(items.shown("nas", "/p/trip/day", "b.jpg"))
        items.deleted("nas", "/p/trip")
        assertNull(items.shown("nas", "/p/trip/day", "b.jpg"))
        assertNotNull(items.shown("nas", "/p/tripod", "c.jpg"))
    }

    @Test fun aCollectionThatDoesNotFitSaysSoUntilItFitsOrIsNotShown() = runBlocking {
        begin()
        assertTrue(items.cut.first().isEmpty())
        items.finish("nas", "/p", "r", setOf("/p"), emptySet(), cut = true)
        assertEquals(setOf("nas" to "/p"), items.cut.first())
        items.keepSources(emptySet())
        assertTrue(items.cut.first().isEmpty())
        items.finish("nas", "/p", "r", setOf("/p"), emptySet(), cut = true)
        items.finish("nas", "/p", "r", setOf("/p"), emptySet())
        assertTrue(items.cut.first().isEmpty())
    }

    @Test fun aBetterPictureIsAnotherVersionAndKeepsBeingTheGoodOne() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg", modified = 1_600_000_000_999)), whole = true)
        val id = item("a.jpg")!!.itemId
        val versions = mutableListOf(item("a.jpg")!!.toTimelineMedia().generationModified)
        assertEquals(1_600_000_000_000, versions.single())
        for (better in listOf(false, true, false)) {
            items.newPictures(listOf(id), better)
            versions += item("a.jpg")!!.toTimelineMedia().generationModified
        }
        assertEquals(listOf(0L, 0L, 1L, 1L), versions.map { it % 2 })
        assertEquals(versions.sorted().distinct(), versions)
        items.newPictures(listOf(id), better = true)
        assertEquals("already good", versions.last(), item("a.jpg")!!.toTimelineMedia().generationModified)
    }

    @Test fun selectingEverythingFindsWhatTheListShows() = runBlocking {
        begin()
        items.saveFolder("nas", "/p", listOf(file("a.jpg"), ServerFile("b.mp4", true, "video/mp4", 10, 1_600_000_000_000), file("c.jpg", modified = 1_650_000_000_000), file("d.jpg")), whole = true)
        items.setArchived(listOf(item("d.jpg")!!.itemId), true)
        items.setFavorite(listOf(item("a.jpg")!!.itemId), true)
        suspend fun found(query: MediaQuery): Set<String> {
            val keys = items.keysOf(query)
            assertEquals(items.countOf(query), keys.size.toLong())
            return keys.map { items.shown(it)!!.displayName }.toSet()
        }
        val all = MediaQuery()
        assertEquals(setOf("a.jpg", "b.mp4", "c.jpg"), found(all))
        assertEquals(setOf("a.jpg", "c.jpg"), found(all.copy(kindFilter = MediaQuery.KindFilter.Images)))
        assertEquals(setOf("a.jpg"), found(all.copy(favoriteOnly = true)))
        assertEquals(setOf("c.jpg"), found(all.copy(fromTimelineMillisInclusive = 1_640_000_000_000)))
        assertFalse(items.belongIn(all.copy(trashedOnly = true)))
    }
}
