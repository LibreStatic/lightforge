package com.librestatic.lightforge.feature.settings

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PhotosOnlyRestoreSessionTest {
    private val operation = UUID.randomUUID().toString()
    private val entries = List(2) {
        BackupManifest.Entry(BackupManifest.path(it), "same.jpg", "image/jpeg", 3, "a".repeat(64))
    }

    private class Session : LocalRestoreGallerySession {
        val staged = mutableListOf<BackupManifest.Entry>()
        val verified = mutableListOf<BackupManifest.Entry>()
        var paused = 0
        var aborted = 0

        override suspend fun stage(entry: BackupManifest.Entry, input: InputStream) {
            staged += entry
        }

        override suspend fun commit() = LocalRestoreGalleryResult(staged.size, 0)

        override suspend fun abort() {
            aborted++
        }

        override suspend fun verifyBeforeAbort(entry: BackupManifest.Entry, input: InputStream) {
            verified += entry
        }

        override suspend fun pause() {
            paused++
        }
    }

    private class Port : LocalBackupDurableOrganizationPort {
        val photos = mutableListOf<String>()
        val organized = mutableListOf<ByteArray>()

        override suspend fun export(sources: List<LocalBackupSourceRef>): LocalBackupSidecar =
            error("unused")

        override suspend fun review(
            sidecar: ByteArray,
            manifest: BackupManifest,
        ): LocalBackupOrganizationReview = error("unused")

        override suspend fun beginRestore(
            sidecar: ByteArray,
            manifest: BackupManifest,
            options: LocalRestoreOrganizationOptions,
        ): LocalRestoreGallerySession = error("unused")

        override suspend fun committedResult(operationId: String): LocalRestoreGalleryResult? = null

        override suspend fun resumeRestore(
            operationId: String,
            sidecar: ByteArray,
            manifest: BackupManifest,
            options: LocalRestoreOrganizationOptions,
        ): LocalRestoreGallerySession = Session().also { organized += sidecar }

        override suspend fun resumePhotosRestore(
            operationId: String,
            manifest: BackupManifest,
        ): LocalRestoreGallerySession = Session().also { photos += operationId }
    }

    @Test
    fun idsAreUuidsThatSurviveAResumeAndDifferPerFileAndOperation() {
        val first = entries.map { it.forGalleryRestore(operation) }
        first.forEach { assertEquals(it.sourceId, UUID.fromString(it.sourceId).toString()) }
        assertEquals(first, entries.map { it.forGalleryRestore(operation) })
        assertEquals(2, first.map { it.sourceId }.toSet().size)
        val other = entries[0].forGalleryRestore(UUID.randomUUID().toString())
        assertNotEquals(first[0].sourceId, other.sourceId)
        assertEquals(entries[0], first[0].copy(sourceId = entries[0].sourceId))
    }

    @Test
    fun stagingAndCleanupUseTheSameIdsAndTheRestIsForwarded() = runBlocking {
        val inner = Session()
        val session = PhotosOnlyRestoreSession(operation, inner)
        entries.forEach { session.stage(it, ByteArrayInputStream(byteArrayOf(1, 2, 3))) }
        entries.forEach { session.verifyBeforeAbort(it, ByteArrayInputStream(byteArrayOf(1, 2, 3))) }
        assertEquals(entries.map { it.forGalleryRestore(operation) }, inner.staged)
        assertEquals(inner.staged, inner.verified)
        assertEquals(2, session.commit().files)
        session.pause()
        assertEquals(1, inner.paused)
        assertEquals(0, inner.aborted)
    }

    @Test
    fun onlyBackupsWithOrganizationReadIt() = runBlocking {
        val port = Port()
        val options = LocalRestoreOrganizationOptions()
        port.resumeGalleryRestore(operation, BackupManifest(entries), options) { error("Nothing to read") }
        assertEquals(listOf(operation), port.photos)
        val organized = BackupManifest(entries, BackupManifest.Organization(1, 1, "b".repeat(64)))
        port.resumeGalleryRestore(operation, organized, options) { byteArrayOf(7) }
        assertArrayEquals(byteArrayOf(7), port.organized.single())
        assertEquals(1, port.photos.size)
    }
}
