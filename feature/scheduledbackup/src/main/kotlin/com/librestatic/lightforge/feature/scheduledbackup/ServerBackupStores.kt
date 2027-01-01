package com.librestatic.lightforge.feature.scheduledbackup

import java.io.File

/**
 * What the automatic backup remembers about each server: when to run, how the last run went, the
 * earlier runs and which photos are already there. One instance per process, so every screen and the
 * worker see the same state.
 */
class ServerBackupStores(private val dir: File) {
    private class Server(
        val schedule: BackupScheduleStore,
        val status: FileBackupStatusStore,
        val history: BackupHistoryStore,
        val unfinished: UnfinishedUploads,
    )

    private val servers = mutableMapOf<String, Server>()
    val ledgers = FileUploadLedgerStore(File(dir, "ledgers"))

    init {
        dir.mkdirs()
        File(dir, "ledgers").mkdirs()
        adoptSingleSchedule()
    }

    fun schedule(serverId: String): BackupScheduleStore = server(serverId).schedule

    fun status(serverId: String): FileBackupStatusStore = server(serverId).status

    fun history(serverId: String): BackupHistoryStore = server(serverId).history

    fun unfinished(serverId: String): UnfinishedUploads = server(serverId).unfinished

    /** Where the name of the settings file that was last sent to it is kept. */
    fun settingsSent(serverId: String): File = File(dir, names(serverId).last())

    /** The copies go to another place from now on: nothing is there yet, and the next run looks again. */
    @Synchronized
    fun startOver(serverId: String) {
        ledgers.delete(serverId)
        status(serverId).update { BackupStatus() }
    }

    /** Forgets a server that was removed from the phone. What it already holds is not touched. */
    @Synchronized
    fun forget(serverId: String) {
        servers.remove(serverId)
        names(serverId).forEach { File(dir, it).delete() }
        ledgers.delete(serverId)
    }

    @Synchronized
    private fun server(serverId: String): Server =
        servers.getOrPut(serverId) {
            val (schedule, status, history, unfinished) = names(serverId).map { File(dir, it) }
            Server(
                BackupScheduleStore(schedule, BackupSchedule(profileId = serverId, chargingOnly = false)),
                FileBackupStatusStore(status),
                BackupHistoryStore(history),
                UnfinishedUploads(unfinished),
            )
        }

    private fun names(serverId: String) =
        listOf("schedule", "status", "history", "unfinished", "settings").map { "$it-${enc(serverId)}.txt" }

    /** Earlier versions kept one schedule for the whole app: it becomes the one of its server. */
    private fun adoptSingleSchedule() {
        val schedule = File(dir, "schedule.txt")
        val status = File(dir, "status.txt")
        if (!schedule.isFile) return
        val server = runCatching { parseSchedule(schedule.readText()).profileId }.getOrNull()
        if (server != null) {
            val (newSchedule, newStatus) = names(server).map { File(dir, it) }
            if (!newSchedule.exists()) {
                atomicWrite(newSchedule, schedule.readText())
                if (status.isFile) atomicWrite(newStatus, status.readText())
            }
        }
        schedule.delete()
        status.delete()
    }
}
