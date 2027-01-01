package com.librestatic.lightforge

import android.content.Context
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.feature.ownsync.OwnSyncStore
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.afterAcceptedIdentity

/**
 * The person was shown [shown] for [server], the record as it was until then, and accepted it. Every other copy of that
 * same server that still holds the identity accepted until then takes it, and what was waiting for it goes on. A copy
 * with any other identity or address is left alone. Reads and writes the disk.
 *
 * Each copy is written by itself. The saved server goes last: until it has the new identity the app asks again, so an
 * accept cut halfway is finished by the next one.
 */
internal fun acceptServerIdentity(context: Context, server: RemoteProfile, shown: String) {
    val tasks = RemoteBackupProfiles.takeIdentityInTasks(context, server, shown)
    val runs = OwnSyncStore(context).takeIdentity(server, shown)
    (context.applicationContext as? RemoteAlbumsHost)?.remoteAlbums?.takeIdentity(server, shown)
    RemoteBackupProfiles.takeIdentity(context, server, shown)
    resumeScheduledCopies(context, server.id)
    tasks.forEach { GalleryRemoteBackupWorker.schedule(context, it) }
    runs.forEach { GalleryOwnSyncWorker.schedule(context, it) }
}

/** The scheduled copies that stopped for the identity stop saying so, and one that was due starts now. */
private fun resumeScheduledCopies(context: Context, server: String) {
    val stores = ScheduledBackupStores.of(context)
    var waited = false
    stores.status(server).update { status ->
        status.afterAcceptedIdentity()?.also { waited = true } ?: status
    }
    if (!waited) return
    GalleryScheduledBackupWorker.dismissAttention(context, server)
    val schedule = stores.schedule(server).schedule.value
    if (schedule.isPeriodic) ScheduledBackupInstaller.backUpNow(context, server, unmetered = schedule.unmeteredOnly)
}
