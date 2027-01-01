package com.librestatic.lightforge.feature.scheduledbackup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerBackupLogicTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun theDateOfThePhoneTravelsInTheName() {
        val candidate = BackupCandidate(7, "external", 3, "IMG_1.jpg", 10, 1, false, "image/jpeg", modifiedSeconds = 1_796_119_200)
        val name = remoteName(candidate)
        assertEquals("LF-7-3-20261201T100000Z-IMG_1.jpg", name)
        val copy = ServerCopy.of(name, 10, 20)!!
        assertEquals("IMG_1.jpg", copy.name)
        assertEquals(1_796_119_200L, copy.modifiedSeconds)
        // Same photo as the copy made before the date was kept.
        assertEquals(ServerCopy.of("LF-7-2-IMG_1.jpg", 10, 20)!!.identity, copy.identity)
        assertNull(ServerCopy.of("LF-7-3-IMG_1.jpg", 10, 20)!!.modifiedSeconds)
        assertEquals("20261201_a.jpg", ServerCopy.of("LF-7-3-20261201_a.jpg", 10, 20)!!.name)
    }

    @Test
    fun theOldSingleScheduleBecomesTheOneOfItsServer() {
        val dir = folder.root
        val old = BackupSchedule(true, BackupFrequency.Weekly, "server a", chargingOnly = true)
        File(dir, "schedule.txt").writeText(serializeSchedule(old))
        File(dir, "status.txt").writeText(serializeStatus(BackupStatus(lastSuccessAt = 5)))
        val stores = ServerBackupStores(dir)
        assertEquals(old, stores.schedule("server a").schedule.value)
        assertEquals(5L, stores.status("server a").status.value.lastSuccessAt)
        assertFalse(File(dir, "schedule.txt").exists())
        assertFalse(stores.schedule("server b").schedule.value.enabled)
    }

    @Test
    fun serversAreKeptApartAndForgotten() {
        val stores = ServerBackupStores(folder.root)
        stores.schedule("a").update { it.copy(enabled = true, frequency = BackupFrequency.Daily) }
        stores.history("a").add(BackupRun(1, BackupRunEnd.Completed, 3))
        stores.ledgers.save("a", UploadLedger(mapOf("1:1" to LedgerEntry("LF-1-1-a.jpg", 1, 1))))
        assertTrue(stores.history("b").runs.value.isEmpty())
        val again = ServerBackupStores(folder.root)
        assertTrue(again.schedule("a").schedule.value.isPeriodic)
        assertEquals(3, again.history("a").runs.value.single().copied)
        again.forget("a")
        assertFalse(again.schedule("a").schedule.value.enabled)
        assertTrue(again.history("a").runs.value.isEmpty())
        assertEquals(0, again.ledgers.load("a").size)
    }

    @Test
    fun historySurvivesAndSkipsBrokenLines() {
        val run = BackupRun(9, BackupRunEnd.NeedsAttention, 2, 7, BackupAttentionReason.Credentials)
        assertEquals(listOf(run), parseRuns(serializeRuns(listOf(run)) + "broken\n"))
        assertTrue(parseRuns("something else").isEmpty())
    }

    @Test
    fun onlyFilesFromABackupAreCopies() {
        val copy = ServerCopy.of("LF-7-3-IMG - 1.jpg", 10, 20)!!
        assertEquals("IMG - 1.jpg", copy.name)
        assertEquals(7L, copy.mediaStoreId)
        assertTrue(ServerCopy.of("LF-7-3-clip.MP4", 1, 1)!!.isVideo)
        assertNull(ServerCopy.of("holiday.jpg", 1, 1))
        assertNull(ServerCopy.of(".lightforge-bk-x.partial", 1, 1))
    }

    @Test
    fun eachDayHoldsWhatWasThereByThenInItsLatestVersion() {
        val days =
            copyDays(
                listOf(
                    ServerCopy.of("LF-1-1-a.jpg", 1, 100)!!,
                    ServerCopy.of("LF-2-1-b.jpg", 1, 110)!!,
                    ServerCopy.of("LF-1-4-a.jpg", 2, 210)!!,
                    ServerCopy.of("LFL-2-1-b.jpg", 2, 220)!!,
                    ServerCopy.of("LF-3-5-c.jpg", 1, 230)!!,
                )
            ) {
                it / 100
            }
        assertEquals(listOf(2L, 1L), days.map { it.epochDay })
        assertEquals(listOf("LF-3-5-c.jpg", "LFL-2-1-b.jpg", "LF-1-4-a.jpg"), days[0].copies.map { it.remoteName })
        assertEquals(listOf("LF-2-1-b.jpg", "LF-1-1-a.jpg"), days[1].copies.map { it.remoteName })
    }
}
