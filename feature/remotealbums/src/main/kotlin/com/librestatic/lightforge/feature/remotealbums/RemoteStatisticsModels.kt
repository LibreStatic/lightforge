package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** What the app is doing with a server. The order is not saved anywhere, the names are. */
enum class RemoteActivity {
    /** Reading what is in a folder that the person opened, or for thumbnails ahead of time. */
    Folders,
    Thumbnails,
    /** What kind of file each one is. */
    Details,
    /** Whole photos, opened or got ready. */
    Photos,
    /** Playing videos and audio. */
    Videos,
    /** The first seconds of videos, saved ahead. */
    VideoStarts,
    /** Saving to the device, sharing, editing and casting. */
    Downloads,
    /** Sending files, and renaming, moving or deleting them. */
    Changes,
    /** Going through whole collections for "All files", Photos and search. */
    Search,
    Backups,
    /** Keeping connections open, and what cannot be told apart. */
    Other,
}

enum class RemoteNetworkKind { Wifi, Mobile, Roaming, Ethernet, Other }

/** Bytes, or bytes per second where it says speed. With everything that the connection itself takes. */
data class RemoteTraffic(val received: Long = 0, val sent: Long = 0) {
    val total: Long
        get() = received + sent

    operator fun plus(other: RemoteTraffic) = RemoteTraffic(received + other.received, sent + other.sent)
}

/** Which part is looked at. Everything when both are null. */
data class RemoteScope(val connectionId: String? = null, val albumId: String? = null) {
    companion object {
        /** In place of the id of an album: not of any collection, as backups or choosing a folder. */
        const val NoAlbum = ""

        /** In place of the id of a server or an album that is not in the app any more. */
        const val Removed = "-"
    }
}

/** Why something that is wanted does not go on. */
enum class RemoteWaiting {
    NetworkNotAllowed,
    /** The device is almost full. */
    NoSpace,
    /** The limit for what is saved from servers was reached. */
    LimitReached,
    /** Something that the person opened, sends or saves goes first. */
    PersonFirst,
    NotAnswering,
}

/** Why the app does fewer things at once by itself. */
enum class RemoteSlowed { Hot, SavingBattery }

/** Everything of one kind that is under way in one folder. Never names of files. */
data class RemoteWork(
    val connectionId: String,
    /** [RemoteScope.NoAlbum] when it is of none. */
    val albumId: String,
    /** Null for what is not about one folder. */
    val folder: RemotePath?,
    val activity: RemoteActivity,
    /** How many files or requests at this moment; 0 while it only waits. */
    val now: Int,
    /** Null when it is not known. */
    val done: Int? = null,
    val total: Int? = null,
    val waiting: RemoteWaiting? = null,
)

data class RemoteLiveStatistics(
    /** Bytes per second, smoothed over the last few seconds. */
    val speed: RemoteTraffic = RemoteTraffic(),
    /** Bytes in each of the last seconds, the oldest first, 60 at most. It begins when somebody starts looking. */
    val recent: List<RemoteTraffic> = emptyList(),
    /** Null without a connection. */
    val network: RemoteNetworkKind? = null,
    /** Open to the server, whatever the album: they are shared. */
    val connections: Int = 0,
    val work: List<RemoteWork> = emptyList(),
    /** Why fewer things go at once, or null when all of them do. It only goes slower: nothing waits because of it. */
    val slowed: RemoteSlowed? = null,
    /** Since the app was started, in the same scope. Resetting the history does not change it. */
    val sinceOpened: RemoteTraffic = RemoteTraffic(),
)

/** One counter. Every byte is in exactly one of them. */
data class RemoteTotal(
    val connectionId: String,
    val albumId: String,
    val network: RemoteNetworkKind,
    val activity: RemoteActivity,
    val traffic: RemoteTraffic,
)

data class RemoteDay(val day: LocalDate, val networks: Map<RemoteNetworkKind, RemoteTraffic>) {
    val traffic: RemoteTraffic
        get() = networks.values.sum()
}

data class RemoteHistory(
    /** When each network began to be counted: the first time, or the last time it was reset. */
    val since: Map<RemoteNetworkKind, Long> = emptyMap(),
    /** Only of the scope that was asked for. */
    val totals: List<RemoteTotal> = emptyList(),
    /** The last 90 of the same scope, the oldest first, without the days when there was nothing. */
    val days: List<RemoteDay> = emptyList(),
) {
    val traffic: RemoteTraffic
        get() = totals.map { it.traffic }.sum()

    val byNetwork: Map<RemoteNetworkKind, RemoteTraffic>
        get() = by { it.network }

    val byActivity: Map<RemoteActivity, RemoteTraffic>
        get() = by { it.activity }

    /** With [RemoteScope.Removed] and [RemoteScope.NoAlbum] too. */
    val byAlbum: Map<String, RemoteTraffic>
        get() = by { it.albumId }

    val byServer: Map<String, RemoteTraffic>
        get() = by { it.connectionId }

    fun of(network: RemoteNetworkKind) = copy(totals = totals.filter { it.network == network })

    private fun <K> by(key: (RemoteTotal) -> K): Map<K, RemoteTraffic> = totals.groupBy(key).mapValues { (_, all) -> all.map { it.traffic }.sum() }
}

internal fun Iterable<RemoteTraffic>.sum() = fold(RemoteTraffic(), RemoteTraffic::plus)

/** What goes to and from the servers: now, and since it began to be counted. */
interface RemoteStatistics {
    /** Two new ones a second, and only while somebody collects it. */
    fun live(scope: RemoteScope = RemoteScope()): Flow<RemoteLiveStatistics>

    /** The one of the moment, and a new one each second that something changed while it is collected. */
    fun history(scope: RemoteScope = RemoteScope()): Flow<RemoteHistory>

    /** Starts counting again for one [network], or for all of them, of every server and album. */
    suspend fun reset(network: RemoteNetworkKind? = null)
}
