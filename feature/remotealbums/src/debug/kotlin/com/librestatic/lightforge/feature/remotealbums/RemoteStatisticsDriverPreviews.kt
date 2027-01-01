package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// Debug-only, zero-argument entry points for tools/compose-driver: the real statistics over made-up figures.

private val home = RemoteProfile(id = "home", name = "Home NAS", protocol = RemoteProtocol.SFTP, host = "nas.local", username = "photos", root = "/")
private val trips = RemoteAlbum("trips", home.id, RemotePath(listOf("photos", "Trips")), "Trips")
private val family = RemoteAlbum("family", home.id, RemotePath(listOf("photos", "Family")), "Family")

val StatisticsPreviewToday: LocalDate = LocalDate.of(2026, 12, 30)

private fun mega(received: Double, sent: Double) = RemoteTraffic((received * 1e6).toLong(), (sent * 1e6).toLong())

/** Remembers what was asked of it, for the tests. */
class FakeStatistics(private val work: List<RemoteWork>, private val counted: Boolean = true, private val base: RemoteLiveStatistics? = null) : RemoteStatistics {
    val scopes = mutableListOf<RemoteScope>()
    val resets = mutableListOf<RemoteNetworkKind?>()
    private val gone = MutableStateFlow(emptySet<RemoteNetworkKind>())

    override fun live(scope: RemoteScope): Flow<RemoteLiveStatistics> {
        scopes += scope
        val moving = work.any { it.now > 0 }
        val shown =
            base
                ?: RemoteLiveStatistics(
                    speed = if (moving) mega(18.4, 0.62) else RemoteTraffic(),
                    recent = if (moving) List(48) { mega(12 + 7 * sin(it / 4.0), 1.2 + sin(it / 2.5)) } else emptyList(),
                    network = RemoteNetworkKind.Wifi,
                    connections = if (moving) 3 else 0,
                    sinceOpened = mega(842.0, 31.0),
                )
        return flowOf(shown.copy(work = work.filter { scope.albumId == null || it.albumId == scope.albumId }))
    }

    override fun history(scope: RemoteScope): Flow<RemoteHistory> =
        gone.map { reset ->
            if (!counted) return@map RemoteHistory()
            val totals =
                listOf(trips.id to 1.0, family.id to 0.4, RemoteScope.NoAlbum to 0.02).flatMap { (album, part) ->
                    listOf(RemoteNetworkKind.Wifi to 1.0, RemoteNetworkKind.Mobile to 0.08, RemoteNetworkKind.Ethernet to 0.004).flatMap { (network, share) ->
                        RemoteActivity.entries.mapIndexed { index, activity ->
                            val size = listOf(60.0, 2100.0, 300.0, 4600.0, 3100.0, 900.0, 700.0, 40.0, 90.0, 0.0, 25.0)[index] * part * share
                            val sent = if (activity == RemoteActivity.Changes) size * 9 else size * 0.02
                            RemoteTotal(home.id, album, network, activity, mega(size, sent))
                        }
                    }
                }
            val days =
                List(80) { StatisticsPreviewToday.minusDays((79 - it).toLong()) }
                    .filter { it.dayOfMonth % 9 != 0 }
                    .map { RemoteDay(it, mapOf(RemoteNetworkKind.Wifi to mega(90.0 + it.dayOfMonth * 23 % 400, 12.0), RemoteNetworkKind.Mobile to mega(9.0, 1.0))) }
            val since = LocalDate.of(2026, 10, 12).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            RemoteHistory(
                since = RemoteNetworkKind.entries.associateWith { since },
                totals = totals.filter { it.network !in reset && (scope.albumId == null || it.albumId == scope.albumId) },
                days = days,
            )
        }

    override suspend fun reset(network: RemoteNetworkKind?) {
        resets += network
        gone.value = if (network == null) RemoteNetworkKind.entries.toSet() else gone.value + network
    }
}

private fun work(album: RemoteAlbum, folder: String, activity: RemoteActivity, now: Int, done: Int? = null, total: Int? = null, waiting: RemoteWaiting? = null) =
    RemoteWork(home.id, album.id, if (folder.isEmpty()) album.path else RemotePath(album.path.segments + folder.split("/")), activity, now, done, total, waiting)

private val busy =
    listOf(
        work(trips, "2026/Patagonia/Perito Moreno and the lakes", RemoteActivity.Thumbnails, 4, 1240, 6000),
        work(trips, "2026/Patagonia/Perito Moreno and the lakes", RemoteActivity.VideoStarts, 1, 12, 48),
        work(trips, "", RemoteActivity.Folders, 1),
        work(family, "Birthdays", RemoteActivity.Details, 3, 310, 420),
        RemoteWork(home.id, RemoteScope.NoAlbum, null, RemoteActivity.Backups, 1, 35, 80),
    )
private val waiting =
    listOf(
        work(trips, "2025/Rome", RemoteActivity.Thumbnails, 0, 200, 900, RemoteWaiting.PersonFirst),
        work(trips, "2025/Rome", RemoteActivity.Photos, 1),
        work(trips, "2024", RemoteActivity.VideoStarts, 0, 3, 77, RemoteWaiting.NetworkNotAllowed),
        work(trips, "2023", RemoteActivity.Photos, 0, 10, 40, RemoteWaiting.LimitReached),
    )

@Composable
fun StatisticsPreviewHost(statistics: RemoteStatistics, albumId: String?, openHistory: Boolean = false, onDismiss: () -> Unit = {}) =
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            RemoteStatisticsDialog(statistics, home.id, albumId, listOf(home), listOf(trips, family), onDismiss, StatisticsPreviewToday, openHistory)
        }
    }

fun busyStatistics() = FakeStatistics(busy)

/** A: from an album. */
@Composable
fun StatisticsAlbumPreview() = StatisticsPreviewHost(remember { busyStatistics() }, trips.id)

/** B, C and D: from the settings of the server; C is its other tab and D a wide window. */
@Composable
fun StatisticsServerPreview() = StatisticsPreviewHost(remember { busyStatistics() }, null)

@Composable
fun StatisticsHistoryPreview() = StatisticsPreviewHost(remember { busyStatistics() }, null, openHistory = true)

@Composable
fun StatisticsEmptyPreview() = StatisticsPreviewHost(remember { FakeStatistics(emptyList(), counted = false) }, trips.id)

@Composable
fun StatisticsEmptyHistoryPreview() = StatisticsPreviewHost(remember { FakeStatistics(emptyList(), counted = false) }, trips.id, openHistory = true)

@Composable
fun StatisticsWaitingPreview() =
    StatisticsPreviewHost(
        remember { FakeStatistics(waiting, base = RemoteLiveStatistics(mega(2.1, 0.03), List(20) { mega(2.0 + it % 3, 0.02) }, RemoteNetworkKind.Mobile, 1, slowed = RemoteSlowed.Hot, sinceOpened = mega(12.0, 0.4))) },
        trips.id,
    )

@Composable
fun StatisticsNotAnsweringPreview() =
    StatisticsPreviewHost(
        remember { FakeStatistics(listOf(work(trips, "2026", RemoteActivity.Folders, 0, waiting = RemoteWaiting.NotAnswering)), base = RemoteLiveStatistics(network = null)) },
        trips.id,
    )
