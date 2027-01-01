package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import com.librestatic.lightforge.core.security.PrivateKeyLoss
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Deleting an album is only possible once its key is proven gone, and never loses files silently. */
class PrivateAlbumStartOverDeviceTest {
    private val base get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val token = UUID.randomUUID().toString()
    private val name = "private-start-over-$token.db"
    private val master = "lightforge.privatealbum.start-over.$token"
    private val source = "lightforge.privatealbum.start-over-source.$token"
    private lateinit var root: File
    private lateinit var context: Context
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val album get() = File(context.filesDir, "private-album")
    private val index get() = PrivateIndexKey(context, name)

    @Before fun setUp() {
        root = File(base.cacheDir, "private-start-over-$token").apply { check(mkdirs()) }
        context = IsolatedContext(base, root)
        PrivateAlbumCrypto.getOrCreateMasterKey(master)
        seed { it.metadataDao().upsert(PrivateAlbumMetadataEntity(isSetup = true, keyAlias = master)) }
    }

    @After fun tearDown() {
        listOf(master, source, index.alias).forEach { store.deleteEntry(it) }
        root.deleteRecursively()
    }

    @Test fun aWorkingKeyIsNeverLostAndNothingCanBeDeleted() {
        val file = container()
        assertFalse(PrivateKeyLoss.isPermanentlyLost(master))
        assertEquals(PrivateAlbumLoss.NotLost, startOver().assess())
        assertTrue(runCatching { startOver().run(confirmed = true) }.isFailure)
        assertTrue(file.exists())
        assertTrue(index.exists())
        assertTrue(store.containsAlias(master))
    }

    @Test fun aLostAlbumWithFilesNeedsConfirmationAndThenOpensEmpty(): Unit = runBlocking {
        val file = container()
        store.deleteEntry(master)
        assertTrue(PrivateKeyLoss.isPermanentlyLost(master))
        val repository = PrivateAlbumRepository.sessionBacked(context, name)
        try {
            assertTrue(runCatching { repository.openSession() }.isFailure)
            assertEquals(PrivateIndexAccessState.Unavailable, repository.accessState.value)
            assertEquals(PrivateAlbumLoss.NeedsConfirmation, repository.assessLoss())
            assertTrue(runCatching { repository.startOver(confirmed = false) }.isFailure)
            assertTrue("Files stay until the person confirms", file.exists())
            assertEquals(PrivateAlbumLoss.NeedsConfirmation, repository.assessLoss())

            repository.startOver(confirmed = true)
            assertFalse(file.exists())
            assertFalse(PrivateAlbumStartOver.markerFile(context, name).exists())
            repository.openSession()
            assertFalse(repository.isSetup())
            assertEquals(0, repository.count())
        } finally {
            repository.disposeSession()
            repository.awaitSessionClosed()
        }
    }

    @Test fun aLostAlbumWithoutFilesHasNothingToLose(): Unit = runBlocking {
        store.deleteEntry(master)
        assertEquals(PrivateAlbumLoss.NothingToLose, startOver().assess())
        startOver().run(confirmed = false)
        seed { assertNull(it.metadataDao().get()) }
    }

    @Test fun aLostIndexKeyIsLostButAMissingRecordIsNot() {
        container()
        val record = index.file
        val held = File(root, "held")
        check(record.renameTo(held))
        assertEquals(PrivateAlbumLoss.NotLost, startOver().assess())
        check(held.renameTo(record))
        store.deleteEntry(index.alias)
        assertEquals(PrivateAlbumLoss.NeedsConfirmation, startOver().assess())
    }

    @Test fun anUnfinishedKeyChangeStillOpensWithThePreviousKey() {
        container()
        PrivateAlbumCrypto.getOrCreateMasterKey(source)
        seed {
            it.keyProtectionDao().insertJob(PrivateKeyProtectionJob(migrationId = token, sourceAlias = source,
                targetAlias = master, initialized = true, committed = true))
        }
        store.deleteEntry(master)
        assertEquals(PrivateAlbumLoss.NotLost, startOver().assess())
        store.deleteEntry(source)
        assertEquals(PrivateAlbumLoss.NeedsConfirmation, startOver().assess())
    }

    @Test fun aKeyLostRightAfterTheSwitchGoesBackToThePreviousOne(): Unit = runBlocking {
        PrivateAlbumCrypto.getOrCreateMasterKey(source)
        val dataKey = PrivateAlbumCrypto.generateDataKey()
        val old = PrivateAlbumCrypto.encryptDataKey(dataKey, PrivateAlbumCrypto.requireExistingMasterKey(source))
        val new = PrivateAlbumCrypto.encryptDataKey(dataKey, PrivateAlbumCrypto.requireExistingMasterKey(master))
        seed {
            val id = it.privateMediaDao().insert(PrivateMediaEntity(originalMediaKey = "k", originalMimeType = "image/jpeg",
                originalDisplayName = "a.jpg", containerPath = container().path, containerSizeBytes = 9,
                encryptedDataKey = new.encryptedKey, dataKeyIv = new.iv, chunkSize = 1, totalChunks = 1,
                ivBase = ByteArray(12), sha256 = ByteArray(32), addedAtMillis = 1, mediaKind = "image"))
            it.keyProtectionDao().insertJob(PrivateKeyProtectionJob(migrationId = token, sourceAlias = source,
                targetAlias = master, initialized = true, committed = true))
            it.keyProtectionDao().stage(PrivateKeyRewrapEntity(id, token, old.encryptedKey, old.iv, new.encryptedKey, new.iv))
        }
        store.deleteEntry(master)
        val repository = PrivateAlbumRepository.sessionBacked(context, name)
        try {
            repository.openSession() // Also decrypts the item's key with the key in use.
            assertEquals(1, repository.count())
        } finally {
            repository.disposeSession()
            repository.awaitSessionClosed()
        }
        seed { assertEquals(source, it.metadataDao().get()?.keyAlias); assertNull(it.keyProtectionDao().job()) }
    }

    @Test fun anInterruptedDeletionResumesAndBlocksANewAlbumUntilItEnds(): Unit = runBlocking {
        val file = container()
        store.deleteEntry(master)
        check(PrivateAlbumStartOver.markerFile(context, name).createNewFile())
        check(context.getDatabasePath(name).delete())
        assertTrue(runCatching { seed { it.metadataDao().get() } }.isFailure)
        assertFalse(context.getDatabasePath(name).exists())
        assertEquals(PrivateAlbumLoss.NothingToLose, startOver().assess())
        startOver().run(confirmed = false)
        assertFalse(file.exists())
        seed { assertNull(it.metadataDao().get()) }
    }

    @Test fun anAbandonedSetupWithALostKeyStartsAgain(): Unit = runBlocking {
        val lost = PrivateAlbumCrypto.AUTHENTICATED_MASTER_PREFIX + token
        seed {
            it.metadataDao().delete()
            it.keyProtectionDao().insertJob(PrivateKeyProtectionJob(migrationId = token, sourceAlias = null,
                targetAlias = lost, initialized = true))
            // Creating the new key needs a screen lock, which this test does not set.
            runCatching { PrivateMasterKeyProtection(context, it).begin("$lost.next") }
            store.deleteEntry("$lost.next")
            assertNotEquals("The attempt that could never finish is gone", token, it.keyProtectionDao().job()?.migrationId)
        }
    }

    private fun startOver() = PrivateAlbumStartOver(context, name)
    private fun container() = File(album.apply { mkdirs() }, "private_$token.ugpc").apply { writeText("encrypted") }
    private fun seed(block: suspend (PrivateAlbumDatabase) -> Unit) = runBlocking {
        val database = PrivateAlbumDatabase.open(context, name)
        try { block(database) } finally { database.close() }
    }

    private class IsolatedContext(base: Context, private val root: File) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        override fun getNoBackupFilesDir() = File(root, "no-backup").apply { mkdirs() }
        override fun getDatabasePath(name: String) = File(File(root, "databases").apply { mkdirs() }, name)
    }
}
