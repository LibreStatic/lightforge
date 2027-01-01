package com.librestatic.lightforge.core.data

import androidx.paging.PagingSource
import androidx.room.Room
import com.librestatic.lightforge.core.database.AnalysedPhotos
import com.librestatic.lightforge.core.database.DetectedFaceEntity
import com.librestatic.lightforge.core.database.DocumentRow
import com.librestatic.lightforge.core.database.FaceDetectionRunEntity
import com.librestatic.lightforge.core.database.FaceEmbeddingEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaLabelEntity
import com.librestatic.lightforge.core.database.MediaLabelRunEntity
import com.librestatic.lightforge.core.database.MediaQrCodeEntity
import com.librestatic.lightforge.core.database.MediaQrRunEntity
import com.librestatic.lightforge.core.database.PersonClusterEntity
import com.librestatic.lightforge.core.database.PersonMembershipEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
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

/** What the analysis found in photos of servers, where the person sees it: Documents, codes, People and Memories. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerDocumentsTest {
    private var time = 1_700_000_000_000L
    private val day = 1_600_000_000_000L
    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
        .addCallback(AnalysedPhotos.Callback).allowMainThreadQueries().build()
    private val items = ServerItemsRepository(database) { time }
    private val documents = GalleryDocumentRepository(database) { time }
    private val moments = MomentRepository(database) { time }

    @After fun close() = database.close()

    /** Photos 1 to 4 of the device and of the server, one of each at the same moment. */
    private suspend fun photos(count: Int = 4) {
        database.libraryDao().upsertMedia(
            (1L..count).map {
                MediaItemEntity("external_primary", it, 1, "image/jpeg", "IMG_$it.jpg", 100, 4000, 3000, 0, 0, day + it * Hour, 1, 1,
                    day + it * Hour, 1, 1, 99, "Camera", "DCIM/Camera/", false, false, true, 1)
            },
        )
        items.begin("nas", "/p", "address:1")
        items.saveFolder("nas", "/p", (1..count).map { ServerFile("s$it.jpg", false, "image/jpeg", 10, day) }, whole = false)
        for (n in 1..count) database.openHelper.writableDatabase.execSQL(
            "UPDATE server_items SET dateTakenMillis=?,timelineSortMillis=? WHERE displayName=?",
            arrayOf<Any>(day + n * Hour, day + n * Hour, "s$n.jpg"),
        )
    }

    private fun device(id: Long) = MediaKey("external_primary", id)

    private suspend fun server(n: Int) = MediaKey(ServerVolume, database.serverItemsDao().item("nas", "/p", "s$n.jpg")!!.itemId)

    private suspend fun isDocument(key: MediaKey, label: String = "document") = database.libraryDao().replaceLabelResult(
        MediaLabelRunEntity(key.volumeName, key.mediaStoreId, 1, "v", 1),
        listOf(MediaLabelEntity(key.volumeName, key.mediaStoreId, label, label, 0.9f, "v")),
    )

    private suspend fun hasCode(key: MediaKey) = database.libraryDao().replaceQrResult(
        MediaQrRunEntity(key.volumeName, key.mediaStoreId, 1, "v", 1),
        listOf(MediaQrCodeEntity(key.volumeName, key.mediaStoreId, 0, "URL", "https://example.org", "QR", 0f, 0f, 1f, 1f)),
    )

    private suspend fun isAna(vararg keys: MediaKey) {
        database.personDao().upsertCluster(PersonClusterEntity("ana", "v", ByteArray(128), keys.size, "Ana", false, true, 1, 1))
        for (key in keys) {
            database.libraryDao().replaceFaceDetection(
                FaceDetectionRunEntity(key.volumeName, key.mediaStoreId, 1, "v", 1, 1),
                listOf(DetectedFaceEntity(key.volumeName, key.mediaStoreId, 0, "v", 1, 1, 2, 2, 1, 1, 2, 2, 0f, 0f, 0f, 0.9f, "[]")),
            )
            database.libraryDao().upsertFaceEmbeddings(
                listOf(FaceEmbeddingEntity(key.volumeName, key.mediaStoreId, 0, "v", "v", ByteArray(128), 1)),
            )
            database.personDao().upsertMembership(PersonMembershipEntity(key.volumeName, key.mediaStoreId, 0, "ana", "v", "AUTO", 1f, 1))
        }
    }

    private suspend fun page(category: DocumentCategory = DocumentCategory.All, query: String = ""): List<DocumentRow> {
        val result = database.documentDao().page(category.name, GalleryDocumentRepository.searchPattern(query))
            .load(PagingSource.LoadParams.Refresh(null, 100, false))
        return (result as PagingSource.LoadResult.Page).data
    }

    private fun DocumentRow.key() = MediaKey(media.volumeName, media.mediaStoreId)

    private suspend fun codes(): List<MediaKey> {
        val cursor = LibraryTypeSearchCursor(database.libraryDao(), "has:qr", false, false, null, pageSize = 2, qrOnly = true)
        return buildList { do { val page = cursor.nextPage(); addAll(page.hits) } while (!page.isTerminal) }.map { it.key }
    }

    @Test fun documentsOfBothKindsAreInOneListFromNewestToOldest() = runBlocking {
        photos()
        isDocument(device(1)); isDocument(device(3)); isDocument(server(2)); isDocument(server(4))
        assertEquals(listOf(server(4), device(3), server(2), device(1)), page().map { it.key() })
        assertEquals(4L, documents.count().first())
        assertEquals(listOf(server(2)), page(query = "s2").map { it.key() })
        // The columns of both tables end in the same places.
        page().first().media.let {
            assertEquals("s4.jpg", it.displayName)
            assertEquals(day + 4 * Hour, it.timelineSortMillis)
            assertTrue(it.isAccessible)
        }
        assertEquals("s2.jpg", documents.observe(server(2)).first()!!.media.displayName)
        // The panel that makes a PDF only gets files of the device.
        assertEquals(listOf(device(3), device(1)), documents.recent().map { it.key() })
    }

    /** The labels never say "document", and there is no text of a photo of a server to go by. */
    @Test fun paperAndReceiptsOfAServerAreDocuments() = runBlocking {
        photos()
        isDocument(server(1), "paper")
        isDocument(server(2), "receipt")
        isDocument(server(3), "dog")
        isDocument(device(1), "paper")
        assertEquals(setOf(server(1), server(2)), page().map { it.key() }.toSet())
    }

    @Test fun whatThePersonSaysAboutADocumentOfAServerIsKept() = runBlocking {
        photos()
        isDocument(server(1)); isDocument(server(2))
        documents.classify(listOf(server(1), device(1)), DocumentCategory.Receipt)
        assertEquals(setOf(server(1), device(1)), page(DocumentCategory.Receipt).map { it.key() }.toSet())
        assertEquals(listOf(server(2)), page(DocumentCategory.Suggested).map { it.key() })
        documents.classify(listOf(server(2)), DocumentCategory.Excluded)
        assertFalse(server(2) in page().map { it.key() })
        assertEquals(listOf(server(2)), page(DocumentCategory.Excluded).map { it.key() })
        documents.clearClassification(server(2))
        assertTrue(server(2) in page().map { it.key() })

        // Another file under the same name: what was found goes, what the person said does not.
        val id = server(1).mediaStoreId
        database.serverItemsDao().replaceVersion(id, 1, "image/jpeg", 11, day + 5_000, day, false)
        assertEquals("Receipt", documents.observe(MediaKey(ServerVolume, id)).first()!!.category)
        // Forgetting a server keeps what the person decided about, as with favourites.
        assertEquals(3, database.serverItemsDao().deleteUnmarked("nas"))
        assertEquals("Receipt", documents.observe(MediaKey(ServerVolume, id)).first()!!.category)
        database.serverItemsDao().delete(id)
        assertEquals(listOf(device(1)), page(DocumentCategory.Receipt).map { it.key() })
    }

    @Test fun archivingADocumentOfAServerCanBeUndone() = runBlocking {
        photos()
        val key = server(1)
        isDocument(key)
        val undo = documents.archive(key, true)
        assertTrue(page().single().archived)
        assertEquals(time, items.shown(key)!!.archivedAtMillis)
        assertNull(database.documentDao().archivedAt(key.volumeName, key.mediaStoreId))
        // A better picture came meanwhile: it is the same photo.
        items.newPictures(listOf(key.mediaStoreId), better = true)
        assertTrue(documents.undo(undo))
        assertNull(items.shown(key)!!.archivedAtMillis)
        assertFalse(documents.undo(undo))
    }

    @Test fun aPdfNeverGetsAPhotoOfAServer() = runBlocking {
        photos()
        isDocument(server(1)); isDocument(device(1))
        assertEquals(listOf(device(1)), documents.pdfKeys(listOf(device(1))))
        assertTrue(runCatching { documents.pdfKeys(listOf(device(1), server(1))) }.isFailure)
    }

    @Test fun automaticArchivingLeavesServersAlone() = runBlocking {
        photos()
        isDocument(server(1)); isDocument(device(1))
        val found = database.documentArchiveDao().candidates("All", Long.MAX_VALUE)
        assertEquals(listOf("external_primary"), found.map { it.volumeName })
    }

    @Test fun photosWithCodesOfBothKindsAreInOneCollection() = runBlocking {
        photos()
        for (n in 1..4) hasCode(server(n))
        hasCode(device(2)); hasCode(device(4))
        items.setArchived(listOf(server(3).mediaStoreId), true)
        assertEquals(listOf(server(4), device(4), server(2), device(2), server(1)).map { it.volumeName to it.mediaStoreId }.toSet(),
            codes().map { it.volumeName to it.mediaStoreId }.toSet())
        assertEquals(5, codes().size)
        assertEquals(5L, database.libraryDao().observeQrPhotoCount().first())
        // In a folder of the device there is nothing of a server.
        val folder = LibraryTypeSearchCursor(database.libraryDao(), "q", false, false, "DCIM/%", qrOnly = true).nextPage().hits
        assertEquals(listOf(device(4), device(2)), folder.map { it.key })
    }

    @Test fun aCollectionHiddenFromPhotosIsNowhere() = runBlocking {
        photos(8)
        for (n in 1..8) { isDocument(server(n)); hasCode(server(n)) }
        isAna(server(1), server(2))
        moments.generate()
        val memory = moments.summaries().first().single().moment.momentId
        suspend fun ofServers() = listOf(
            moments.members(memory).count { it.media.volumeName == ServerVolume },
            database.personDao().visibleClusterMembers("ana", 10).size,
            database.personDao().visiblePersonSummaries("v", 10).first().size,
            page().size, documents.count().first().toInt(),
            codes().size, database.libraryDao().observeQrPhotoCount().first().toInt(),
        )
        assertEquals(listOf(8, 2, 1, 8, 8, 8, 8), ofServers())
        items.show(setOf("nas"), emptySet()) { _, _ -> false }
        assertEquals(List(7) { 0 }, ofServers())
        assertEquals(8, moments.members(memory).size)
        val hidden = database.serverItemsDao().item("nas", "/p", "s1.jpg")!!.itemId
        assertNull(documents.observe(MediaKey(ServerVolume, hidden)).first())
    }

    @Test fun aPersonLeftOutOfMemoriesStaysOutInPhotosOfServers() = runBlocking {
        photos(8)
        isAna(server(1), server(2), device(1))
        moments.generate()
        val memory = moments.summaries().first().single().moment.momentId
        assertEquals(16, moments.members(memory).size)
        val rules = MemoryExclusionRepository(database) { time }
        val rule = rules.addPerson("ana", "v").rule
        val withoutAna = moments.members(memory).map { MediaKey(it.media.volumeName, it.media.mediaStoreId) }
        assertEquals(13, withoutAna.size)
        assertFalse(server(1) in withoutAna || server(2) in withoutAna || device(1) in withoutAna)

        // Turning the analysis off deletes who is in each photo. It must not bring them back.
        database.libraryDao().purgeFaceDetections()
        assertEquals(13, moments.members(memory).size)
        assertEquals(3L, rules.knownSourceCount(rule.ruleId).first())

        // Another file under the same name says nothing about Ana.
        database.serverItemsDao().replaceVersion(server(1).mediaStoreId, 1, "image/jpeg", 11, day, day, false)
        assertEquals(2L, rules.knownSourceCount(rule.ruleId).first())
        assertTrue(rules.removePerson(rule.ruleId))
        assertEquals(16, moments.members(memory).size)
    }

    private companion object {
        const val Hour = 3_600_000L
    }
}
