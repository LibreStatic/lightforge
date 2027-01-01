package com.librestatic.lightforge.feature.remotebackup

import android.content.Context
import com.librestatic.lightforge.core.remotestorage.RemoteProfile

/** Shared metadata reader; credentials remain exclusively in the encrypted vault. */
object RemoteBackupProfiles {
    fun read(context: Context): List<RemoteProfile> = RemoteBackupStore(context).profiles()

    /** For a server that another part of the app kept on its own. Its password is already in the vault. */
    fun add(context: Context, profile: RemoteProfile) = RemoteBackupStore(context).addProfile(profile)

    /** See [RemoteBackupStore.takeIdentity]. */
    fun takeIdentity(context: Context, server: RemoteProfile, shown: String) =
        RemoteBackupStore(context).takeIdentity(server, shown)

    /** See [RemoteBackupStore.takeIdentityInTasks]. */
    fun takeIdentityInTasks(context: Context, server: RemoteProfile, shown: String): List<String> =
        RemoteBackupStore(context).takeIdentityInTasks(server, shown)

    /** Writes over the one with the same id, keeping its place. */
    fun update(context: Context, profile: RemoteProfile) = RemoteBackupStore(context).saveProfile(profile)
}
