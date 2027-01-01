package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BurstStackIndexerTest {
    private fun key(id: Long) = MediaKey("external_primary", id)

    private fun media(id: Long, name: String, path: String = "DCIM/Camera/") =
        MediaItemEntity(
            "external_primary", id, 1, "image/jpeg", name, 100, 10, 10, 0, 0, id * 1000, id, id, id * 1000,
            1, 1, 99, "Camera", path, false, false, true, 1,
        )

    private fun samsung(id: Long, n: Int) = media(id, "20240101_120000_%03d.jpg".format(n))

    private fun run(block: suspend (GalleryDatabase, GalleryPhotoStackRepository) -> Unit) = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
            .allowMainThreadQueries().build()
        try { block(database, GalleryPhotoStackRepository(database) { 12345L }) } finally { database.close() }
    }

    private suspend fun GalleryDatabase.seed(vararg items: MediaItemEntity) = libraryDao().upsertMedia(items.toList())

    private suspend fun GalleryDatabase.stacks(): List<PhotoStackEntity> =
        query("SELECT stackId FROM photo_stacks ORDER BY stackId", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }.map { photoStackDao().get(it)!! }

    private suspend fun GalleryDatabase.members(id: String) = photoStackDao().rawMembers(id).map { it.mediaStoreId }

    @Test fun createsBurstStackInShootingOrderWithCover() = run { db, repo ->
        db.seed(
            media(3, "00000IMG_00003_BURST20240101120000123.jpg"),
            media(2, "00000IMG_00002_BURST20240101120000123_COVER.jpg"),
            media(1, "00000IMG_00001_BURST20240101120000123.jpg"),
            media(9, "IMG_plain.jpg"),
        )
        repo.syncBursts(true)
        val stack = db.stacks().single()
        assertEquals(PhotoStackOriginBurst, stack.origin)
        assertNotNull(stack.burstKey)
        assertEquals(listOf(1L, 2L, 3L), db.members(stack.stackId))
        assertEquals(2L, stack.coverMediaStoreId)
        repo.syncBursts(true) // idempotent
        assertEquals(1, db.stacks().size)
        assertEquals(stack.revision, db.stacks().single().revision)
    }

    @Test fun openCineCamBurstIsStacked() = run { db, repo ->
        val name = "OCC_0f8fad5b-d9cb-469f-a165-70867728950e"
        val folder = "DCIM/OpenCineCam/$name/"
        db.seed(media(1, "${name}_01.jpg", folder), media(2, "${name}_02.jpg", folder), media(3, "OCC_other.jpg", folder))
        repo.syncBursts(true)
        assertEquals(listOf(1L, 2L), db.members(db.stacks().single().stackId))
    }

    @Test fun lonePhotoIsNotABurst() = run { db, repo ->
        db.seed(samsung(1, 1), media(2, "IMG_plain.jpg"))
        repo.syncBursts(true)
        assertTrue(db.stacks().isEmpty())
    }

    @Test fun userStackWinsAndOnlyRemainingFreeMembersAreStacked() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3), samsung(4, 4))
        val userStack = repo.create(listOf(key(1), key(9).copy(mediaStoreId = 2)))
        repo.syncBursts(true)
        assertEquals(listOf(userStack), db.stacks().filter { it.origin == PhotoStackOriginUser }.map { it.stackId })
        assertEquals(listOf(1L, 2L), db.members(userStack))
        val burst = db.stacks().single { it.origin == PhotoStackOriginBurst }
        assertEquals(listOf(3L, 4L), db.members(burst.stackId))
    }

    @Test fun singleFreeMemberLeftByUserStackIsSkipped() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3))
        repo.create(listOf(key(1), key(2)))
        repo.syncBursts(true)
        assertTrue(db.stacks().none { it.origin == PhotoStackOriginBurst })
    }

    @Test fun separatedPhotosAreNeverRegrouped() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3))
        db.photoStackDao().exclude(PhotoStackExclusionEntity("external_primary", 3, 1))
        repo.syncBursts(true)
        val stack = db.stacks().single()
        assertEquals(listOf(1L, 2L), db.members(stack.stackId))
    }

    @Test fun lateArrivalsJoinKeepingCoverAndBumpRevision() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2))
        repo.syncBursts(true)
        val before = db.stacks().single()
        db.seed(samsung(3, 3))
        repo.syncBursts(true)
        val after = db.stacks().single()
        assertEquals(before.stackId, after.stackId)
        assertEquals(listOf(1L, 2L, 3L), db.members(after.stackId))
        assertEquals(before.coverMediaStoreId, after.coverMediaStoreId)
        assertNotEquals(before.revision, after.revision)
    }

    @Test fun userEditsFlipOriginToUserAndStopLateArrivals() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3))
        repo.syncBursts(true)
        var stack = db.stacks().single()
        repo.setCover(stack.stackId, stack.revision, key(2))
        stack = db.stacks().single()
        assertEquals(PhotoStackOriginUser, stack.origin)
        db.seed(samsung(4, 4))
        repo.syncBursts(true)
        assertEquals(listOf(1L, 2L, 3L), db.members(db.stacks().single().stackId))

        db.seed(samsung(5, 5)) // a second burst-like frame alone must not recreate a stack either
        repo.syncBursts(true)
        assertEquals(1, db.stacks().size)
    }

    @Test fun renameAndSeparateFlipOrigin() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3))
        repo.syncBursts(true)
        var stack = db.stacks().single()
        repo.rename(stack.stackId, stack.revision, "Trip")
        stack = db.stacks().single()
        assertEquals(PhotoStackOriginUser, stack.origin)

        db.stacks().forEach { repo.dissolve(it.stackId, it.revision) }
        repo.syncBursts(true)
        assertTrue("dissolved burst must not come back", db.stacks().isEmpty())
    }

    @Test fun separateFlipsOriginAndExcludes() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), samsung(3, 3))
        repo.syncBursts(true)
        val stack = db.stacks().single()
        assertTrue(repo.separate(stack.stackId, stack.revision, key(3)))
        assertEquals(PhotoStackOriginUser, db.stacks().single().origin)
        repo.syncBursts(true)
        assertEquals(listOf(1L, 2L), db.members(db.stacks().single().stackId))
    }

    @Test fun disablingDissolvesOnlyBurstStacksWithoutExclusions() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), media(7, "a.jpg"), media(8, "b.jpg"))
        val user = repo.create(listOf(key(7), key(8)))
        repo.syncBursts(true)
        assertEquals(2, db.stacks().size)
        repo.syncBursts(false)
        assertEquals(listOf(user), db.stacks().map { it.stackId })
        db.query("SELECT COUNT(*) FROM photo_stack_exclusions", null).use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        repo.syncBursts(true) // re-enabling regroups
        assertEquals(2, db.stacks().size)
    }

    @Test fun burstsInDifferentFoldersStaySeparate() = run { db, repo ->
        db.seed(samsung(1, 1), samsung(2, 2), media(3, "20240101_120000_001.jpg", "Pictures/Other/"))
        repo.syncBursts(true)
        assertEquals(listOf(1L, 2L), db.members(db.stacks().single().stackId))
    }
}
