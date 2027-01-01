package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCapabilities
import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteEntry
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeRemote {
    val files = mutableMapOf<String, ByteArray>()
    val created = mutableListOf<String>()
    val published = mutableListOf<Triple<String, String, RemoteDigest>>()
    var atomic = true
    /** Throws on the n-th (1-based) publish call when set. */
    var publishFailures = mutableMapOf<Int, Exception>()
    var publishCalls = 0
    var connectFailure: Exception? = null

    val factory = RemoteConnectionFactory { _, creds, _ ->
        creds.close()
        connectFailure?.let { throw it }
        object : RemoteConnection {
            override val capabilities = RemoteCapabilities(atomic, false, false)
            override val identity = "fake"
            override fun list(limit: Int) = emptyList<RemoteEntry>()
            override fun stat(name: String): RemoteEntry? =
                files[name]?.let { RemoteEntry(name, it.size.toLong(), 0, true) }
            override fun openRead(name: String, offset: Long): InputStream = openRead(name)
            override fun createExclusive(name: String): OutputStream {
                check(name !in files)
                created += name
                val bos = ByteArrayOutputStream()
                return object : OutputStream() {
                    override fun write(b: Int) = bos.write(b)
                    override fun write(b: ByteArray, off: Int, len: Int) = bos.write(b, off, len)
                    override fun close() {
                        files[name] = bos.toByteArray()
                    }
                }
            }
            override fun publishNoReplace(staging: String, destination: String, expected: RemoteDigest) {
                publishCalls++
                publishFailures[publishCalls]?.let { throw it }
                published += Triple(staging, destination, expected)
                files[destination] = files.getValue(staging)
            }
            override fun close() {}
        }
    }
}

private class FakeSource(
    val items: List<BackupCandidate>,
    val data: MutableMap<Long, ByteArray>,
    /** True while the location permission is missing: the source can only give the redacted copy. */
    val stripped: () -> Boolean = { false },
) : BackupMediaSource {
    override suspend fun candidates() = items
    override fun open(candidate: BackupCandidate): OpenedBackupMedia =
        OpenedBackupMedia(
            ByteArrayInputStream(data[candidate.mediaStoreId] ?: throw FileNotFoundException()),
            stripped(),
        )
}

private class MemLedgers : UploadLedgerStore {
    val map = mutableMapOf<String, UploadLedger>()
    var saves = 0
    override fun load(profileId: String) = map[profileId] ?: UploadLedger()
    override fun save(profileId: String, ledger: UploadLedger) {
        saves++
        map[profileId] = ledger
    }
}

class ScheduledBackupEngineTest {
    private val profile =
        RemoteProfile(
            id = "11111111-1111-1111-1111-111111111111",
            name = "nas",
            protocol = RemoteProtocol.SFTP,
            host = "h",
            username = "u",
            root = "/b",
        )
    private val schedule = BackupSchedule(enabled = true, frequency = BackupFrequency.Daily, profileId = profile.id)
    private val remote = FakeRemote()
    private val ledgers = MemLedgers()
    private val status = InMemoryBackupStatusStore()
    private var network = true
    private var hasCreds = true
    private val vault =
        object : RemoteCredentialVault {
            override fun save(profileId: String, credentials: RemoteCredentials) {}
            override fun load(profileId: String): RemoteCredentials? =
                if (hasCreds) RemoteCredentials.Password("pw".toCharArray()) else null
            override fun delete(profileId: String) {}
        }

    private fun cand(id: Long, gen: Long = 1, size: Long = 0) =
        BackupCandidate(id, "external", gen, "p$id.jpg", size, 1, false, "image/jpeg")

    private fun bytesFor(id: Long) = ByteArray(100_000) { (it + id).toByte() }

    private var granted = false

    private fun engine(items: List<BackupCandidate>, data: MutableMap<Long, ByteArray>? = null): ScheduledBackupEngine {
        val d = data ?: items.associate { it.mediaStoreId to bytesFor(it.mediaStoreId) }.toMutableMap()
        return ScheduledBackupEngine(
            remote.factory, vault, { listOf(profile) }, FakeSource(items, d) { !granted }, ledgers, status,
            { network }, { 1000L }, { granted },
        )
    }

    private fun run(e: ScheduledBackupEngine, attempt: Int = 0, p: (Int, Int, String?) -> Unit = { _, _, _ -> }) =
        runBlocking { e.run(schedule, attempt, onProgress = p) }

    private fun sha(b: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun firstRunUploadsAllThenSecondRunNothing() {
        val items = listOf(cand(1), cand(2), cand(3))
        val e = engine(items)
        assertEquals(EngineOutcome.Success(3, 0, 300_000), run(e))
        assertEquals(3, remote.published.size)
        assertEquals(EngineOutcome.Success(0, 0, 0), run(e))
        assertEquals(3, remote.published.size)
    }

    @Test fun changedGenerationUploadsNewVersion() {
        run(engine(listOf(cand(1, 1))))
        val out = run(engine(listOf(cand(1, 2)), mutableMapOf(1L to bytesFor(1))))
        assertEquals(EngineOutcome.Success(1, 0, 100_000), out)
        assertEquals(2, remote.published.map { it.second }.toSet().size)
    }

    @Test fun resumeAfterConnectionFailureKeepsProgress() {
        val items = listOf(cand(1), cand(2), cand(3))
        remote.publishFailures[2] = RemoteStorageException(RemoteFailure.CONNECTION)
        assertEquals(EngineOutcome.Retry, run(engine(items)))
        assertEquals(1, ledgers.load(profile.id).size)
        assertEquals(BackupRunState.Failed, status.status.value.state)
        assertEquals(EngineOutcome.Success(2, 0, 200_000), run(engine(items), attempt = 1))
        assertEquals(3, ledgers.load(profile.id).size)
    }

    @Test fun existingSameSizeRemoteIsSkipped() {
        val c = cand(1, size = 100_000)
        remote.files[remoteName(c)] = bytesFor(1)
        assertEquals(EngineOutcome.Success(0, 0, 0), run(engine(listOf(c))))
        assertTrue(remote.created.isEmpty())
        assertEquals(1, ledgers.load(profile.id).size)
    }

    @Test fun missingCredentialsNeedsAttention() {
        hasCreds = false
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Credentials), run(engine(listOf(cand(1)))))
        assertEquals(BackupRunState.NeedsAttention, status.status.value.state)
        assertEquals(BackupAttentionReason.Credentials, status.status.value.attention)
    }

    @Test fun unsupportedCapability() {
        remote.atomic = false
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Unsupported), run(engine(listOf(cand(1)))))
    }

    @Test fun networkNotAllowedAndMissingProfile() {
        network = false
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Permission), run(engine(listOf(cand(1)))))
        network = true
        val e = engine(listOf(cand(1)))
        val out = runBlocking { e.run(schedule.copy(profileId = "other"), 0) }
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Unsupported), out)
    }

    @Test fun perItemFailuresContinueAndAreCounted() {
        val items = listOf(cand(1), cand(2), cand(3))
        remote.publishFailures[1] = IOException("x")
        val data = mutableMapOf(1L to bytesFor(1), 3L to bytesFor(3)) // 2 is missing from the source
        val out = run(engine(items, data))
        assertEquals(EngineOutcome.Success(1, 2, 100_000), out)
        val s = status.status.value
        assertEquals(2, s.itemsFailed)
        assertEquals(2, s.pending)
        assertEquals(1, ledgers.load(profile.id).size)
    }

    @Test fun attemptCapGivesUp() {
        remote.connectFailure = RemoteStorageException(RemoteFailure.CONNECTION)
        assertEquals(EngineOutcome.Retry, run(engine(listOf(cand(1))), attempt = 0))
        assertEquals(EngineOutcome.GiveUp, run(engine(listOf(cand(1))), attempt = MAX_ATTEMPTS_PER_WINDOW - 1))
        assertEquals(BackupRunState.Failed, status.status.value.state)
    }

    @Test fun authFailureOnItemNeedsAttention() {
        remote.publishFailures[1] = RemoteStorageException(RemoteFailure.PERMISSION)
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Refused), run(engine(listOf(cand(1)))))
    }

    @Test fun aFullServerStopsTheCopyAndCountsOnlyWhatWasPublished() {
        val items = listOf(cand(1), cand(2), cand(3))
        remote.publishFailures[2] = RemoteStorageException(RemoteFailure.NO_SPACE)
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Full), run(engine(items)))
        assertEquals(1, ledgers.load(profile.id).size)
        assertEquals(BackupAttentionReason.Full, status.status.value.attention)
        assertEquals(CopyClaim.Missing, status.status.value.claim(missing = 2))
        // Room was made: the next run sends what was missing, including the file that was cut.
        assertEquals(EngineOutcome.Success(2, 0, 200_000), run(engine(items)))
    }

    @Test fun cancellationMidRunKeepsEarlierItems() {
        val items = listOf(cand(1), cand(2), cand(3))
        val e = engine(items)
        val out = run(e) { done, _, _ -> if (done == 2) e.cancel() }
        assertEquals(EngineOutcome.Cancelled(2), out)
        assertEquals(2, ledgers.load(profile.id).size)
        assertEquals(BackupRunState.Stopped, status.status.value.state)
        assertEquals(1, status.status.value.pending)
    }

    /** A copy that the person cancelled must not be taken for a finished one, even after an earlier full copy. */
    @Test fun aCancelledCopyAfterAFullOneIsNotUpToDate() {
        run(engine(listOf(cand(1))))
        val e = engine(listOf(cand(1), cand(2), cand(3)))
        run(e) { done, _, _ -> if (done == 1) e.cancel() }
        assertEquals(CopyClaim.Missing, status.status.value.claim(missing = 1))
        assertEquals(BackupRunState.Stopped, status.status.value.state)
    }

    @Test fun aRunThatBreaksDownIsNotLeftAsFinished() {
        run(engine(listOf(cand(1))))
        val broken = object : BackupMediaSource {
            override suspend fun candidates(): List<BackupCandidate> = throw IllegalStateException("database")
            override fun open(candidate: BackupCandidate): OpenedBackupMedia = error("unused")
        }
        val e = ScheduledBackupEngine(remote.factory, vault, { listOf(profile) }, broken, ledgers, status, { true }, { 2000L })
        runCatching { run(e) }
        assertEquals(BackupRunState.Failed, status.status.value.state)
    }

    @Test fun onlyNothingLeftCountsAsUpToDate() {
        val done = BackupStatus(lastSuccessAt = 1)
        assertEquals(CopyClaim.UpToDate, done.claim(missing = 0))
        assertEquals(CopyClaim.Missing, done.claim(missing = 4))
        assertEquals(CopyClaim.Missing, done.copy(itemsFailed = 1).claim(missing = 0))
        assertEquals(CopyClaim.Counting, done.claim(missing = null))
    }

    @Test fun anAcceptedIdentityClearsOnlyThatProblem() {
        val waiting = BackupStatus(BackupRunState.NeedsAttention, lastSuccessAt = 1, attention = BackupAttentionReason.HostKey)
        assertEquals(BackupRunState.Idle, waiting.afterAcceptedIdentity()!!.state)
        assertEquals(null, waiting.afterAcceptedIdentity()!!.attention)
        assertEquals(null, waiting.copy(attention = BackupAttentionReason.Credentials).afterAcceptedIdentity())
        assertEquals(null, BackupStatus().afterAcceptedIdentity())
    }

    @Test fun stagingNameAndDigest() {
        val c = cand(7)
        run(engine(listOf(c)))
        val (staging, dest, digest) = remote.published.single()
        assertTrue(Regex("\\.lightforge-bk-[0-9a-f-]{36}\\.partial").matches(staging))
        assertEquals(remoteName(c), dest)
        assertEquals(RemoteDigest(100_000, sha(bytesFor(7))), digest)
        assertEquals(listOf(staging), remote.created)
    }

    @Test fun cancelledUploadIsTakenAwayFromTheServer() {
        val file = java.io.File.createTempFile("unfinished", ".txt").also { it.delete() }
        val asked = mutableListOf<List<String>>()
        fun cleaning(items: List<BackupCandidate>, works: Boolean) =
            ScheduledBackupEngine(
                remote.factory, vault, { listOf(profile) },
                FakeSource(items, items.associate { it.mediaStoreId to bytesFor(it.mediaStoreId) }.toMutableMap()),
                ledgers, status, { network }, { 1000L }, { granted },
                unfinished = UnfinishedUploads(file),
                remover = { _, names ->
                    asked += names
                    if (!works) throw RemoteStorageException(RemoteFailure.CONNECTION)
                    remote.files -= names.toSet()
                    names
                },
            )
        // The publication fails once, so the half-made file stays on the server.
        remote.publishFailures[1] = RemoteStorageException(RemoteFailure.CONFLICT)
        run(cleaning(listOf(cand(1)), works = false))
        val left = remote.files.keys.single { it.endsWith(".partial") }
        assertEquals(listOf(listOf(left)), asked)
        assertEquals(listOf(left), UnfinishedUploads(file).names)
        // Another process finds it noted and takes away only that one.
        remote.files["somebody-else.partial"] = ByteArray(1)
        assertEquals(EngineOutcome.Success(1, 0, 100_000), run(cleaning(listOf(cand(1)), works = true)))
        assertTrue(left !in remote.files)
        assertTrue("somebody-else.partial" in remote.files)
        assertEquals(emptyList<String>(), UnfinishedUploads(file).names)
    }

    @Test fun missingFolderIsSaidAndNotRetried() {
        remote.connectFailure = RemoteStorageException(RemoteFailure.NOT_FOUND)
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Folder), run(engine(listOf(cand(1)))))
        remote.connectFailure = RemoteStorageException(RemoteFailure.INVALID_PATH)
        assertEquals(EngineOutcome.NeedsAttention(BackupAttentionReason.Folder), run(engine(listOf(cand(1)))))
    }

    @Test fun statusAfterSuccess() {
        run(engine(listOf(cand(1), cand(2))))
        val s = status.status.value
        assertEquals(BackupRunState.Idle, s.state)
        assertEquals(1000L, s.lastSuccessAt)
        assertEquals(1000L, s.lastRunAt)
        assertEquals(2, s.itemsCopied)
        assertEquals(0, s.itemsFailed)
        assertEquals(200_000L, s.bytesCopied)
        assertEquals(0, s.pending)
        assertNotNull(s.progressTotal)
        assertEquals(null, s.attention)
    }

    @Test fun strippedUploadIsRecordedAndNotRepeatedWhileNotGranted() {
        val c = cand(1)
        val e = engine(listOf(c))
        run(e)
        assertTrue(ledgers.load(profile.id)[c.ledgerKey()]!!.locationStripped)
        assertEquals(1, ledgers.load(profile.id).strippedCount)
        assertEquals(EngineOutcome.Success(0, 0, 0), run(e))
        assertEquals(1, remote.published.size)
    }

    @Test fun grantedUploadIsNotStripped() {
        granted = true
        val c = cand(1)
        run(engine(listOf(c)))
        assertEquals(false, ledgers.load(profile.id)[c.ledgerKey()]!!.locationStripped)
        assertEquals(remoteName(c), remote.published.single().second)
    }

    @Test fun reuploadsUnderLflNameAfterGrantAndKeepsOldFile() {
        val c = cand(1)
        run(engine(listOf(c)))
        val old = remoteName(c)
        granted = true
        assertEquals(EngineOutcome.Success(1, 0, 100_000), run(engine(listOf(c))))
        val entry = ledgers.load(profile.id)[c.ledgerKey()]!!
        assertEquals(remoteName(c, withLocation = true), entry.remoteName)
        assertTrue(entry.remoteName.startsWith("LFL-"))
        assertEquals(false, entry.locationStripped)
        assertEquals(0, ledgers.load(profile.id).strippedCount)
        assertTrue(old in remote.files)
        assertTrue(entry.remoteName in remote.files)
        // Done now: nothing more to upload.
        assertEquals(EngineOutcome.Success(0, 0, 0), run(engine(listOf(c))))
    }

    @Test fun lflNameSizeSkipStillWorks() {
        val c = cand(1, size = 100_000)
        run(engine(listOf(c)))
        remote.files[remoteName(c, withLocation = true)] = bytesFor(1)
        granted = true
        assertEquals(EngineOutcome.Success(0, 0, 0), run(engine(listOf(c))))
        assertEquals(false, ledgers.load(profile.id)[c.ledgerKey()]!!.locationStripped)
    }

    @Test fun theSettingsFileIsSentAgainOnlyWhenItChanges() {
        var content = "{\"a\":1}".toByteArray()
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val unfinished = UnfinishedUploads(java.io.File(dir, "unfinished.txt"))
        val removed = mutableListOf<String>()
        fun runWithSettings() =
            run(
                ScheduledBackupEngine(
                    remote.factory, vault, { listOf(profile) }, FakeSource(emptyList(), mutableMapOf()) { false }, ledgers, status,
                    { network }, { 1000L }, unfinished = unfinished,
                    remover = { _, names -> removed += names; names.forEach { remote.files.remove(it) }; names },
                    settings = ServerSettingsUpload(java.io.File(dir, "settings.txt")) { content },
                )
            )
        val first = ServerSettingsFile.name(content)

        runWithSettings()
        runWithSettings()

        assertEquals(listOf(first), remote.published.map { it.second })
        assertTrue(ServerSettingsFile.isOne(first))
        assertEquals(null, ServerCopy.of(first, 7, 0))

        content = "{\"a\":2}".toByteArray()
        runWithSettings()

        val second = ServerSettingsFile.name(content)
        assertEquals(listOf(first, second), remote.published.map { it.second })
        assertEquals(listOf(first), removed)
        assertEquals(setOf(second), remote.files.keys.filter(ServerSettingsFile::isOne).toSet())
        dir.deleteRecursively()
    }

    @Test fun aSettingsFileThatCannotBeSentDoesNotFailTheCopies() {
        val e =
            ScheduledBackupEngine(
                remote.factory, vault, { listOf(profile) }, FakeSource(listOf(cand(1)), mutableMapOf(1L to bytesFor(1))) { false },
                ledgers, status, { network }, { 1000L },
                settings = ServerSettingsUpload(java.io.File("unused")) { error("no settings") },
            )

        assertEquals(EngineOutcome.Success(1, 0, 100_000), run(e))
    }
}
