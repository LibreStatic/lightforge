package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteStatisticsTextTest {
    private val today = LocalDate.of(2026, 12, 30)

    private fun server(id: String) = RemoteProfile(id = id, name = id, protocol = RemoteProtocol.FTP, host = "h", username = "u", root = "/", tls = false)

    private fun album(id: String, server: String) = RemoteAlbum(id, server, RemotePath(listOf("photos", id)), id)

    private fun work(server: String, album: String, folder: String?, activity: RemoteActivity = RemoteActivity.Thumbnails) =
        RemoteWork(server, album, folder?.let { RemotePath(it.split("/")) }, activity, 1)

    @Test
    fun aSizeNeverReachesAThousandOfItsUnit() {
        assertEquals(ByteAmount(0.0, ByteUnit.Kilo, 0), byteAmount(0))
        assertEquals(ByteAmount(1.0, ByteUnit.Kilo, 0), byteAmount(3))
        assertEquals(ByteUnit.Kilo, byteAmount(999_499).unit)
        assertEquals(ByteUnit.Mega, byteAmount(999_500).unit)
        assertEquals(1, byteAmount(99_900_000).decimals)
        assertEquals(0, byteAmount(99_960_000).decimals)
        assertEquals(ByteUnit.Giga, byteAmount(999_500_000).unit)
        assertEquals(ByteUnit.Tera, byteAmount(999_995_000_000).unit)
    }

    @Test
    fun theTopOfTheGraphIsARoundNumber() {
        assertEquals(10_000L, niceTop(0))
        assertEquals(20_000_000L, niceTop(18_400_000))
        assertEquals(50_000_000L, niceTop(20_000_001))
        assertEquals(100_000L, niceTop(100_000))
    }

    @Test
    fun daysWithNothingAreShownToo() {
        val days = listOf(RemoteDay(today.minusDays(2), mapOf(RemoteNetworkKind.Wifi to RemoteTraffic(5, 1), RemoteNetworkKind.Mobile to RemoteTraffic(2, 0))))
        val all = lastDays(days, today, 7, null)
        assertEquals(7, all.size)
        assertEquals(today.minusDays(6), all.first().first)
        assertEquals(today, all.last().first)
        assertEquals(listOf(0L, 0L, 0L, 0L, 8L, 0L, 0L), all.map { it.second.total })
        assertEquals(2L, lastDays(days, today, 7, RemoteNetworkKind.Mobile)[4].second.total)
        assertEquals(0L, lastDays(days, today, 7, RemoteNetworkKind.Ethernet)[4].second.total)
    }

    @Test
    fun workKeepsItsPlaceWhateverComesFirst() {
        val servers = listOf(server("s1"), server("s2"))
        val albums = listOf(album("b", "s1"), album("a", "s1"), album("c", "s2"))
        val all =
            listOf(
                work("s2", "c", "photos/c/1"),
                work("s1", "a", "photos/a/10"),
                work("s1", "a", "photos/a/9", RemoteActivity.Videos),
                work("s1", "a", "photos/a/9", RemoteActivity.Folders),
                work("s1", RemoteScope.NoAlbum, null),
                work("s1", "b", "photos/b"),
            )
        val groups = groupWork(all, servers, albums)
        assertEquals(groups, groupWork(all.reversed(), servers, albums))
        assertEquals(listOf("b", "a", RemoteScope.NoAlbum, "c"), groups.map { it.albumId })
        assertEquals(listOf("9", "10"), groups[1].folders.map { it.folder!!.name })
        assertEquals(listOf(RemoteActivity.Folders, RemoteActivity.Videos), groups[1].folders[0].work.map { it.activity })
    }

    @Test
    fun aFolderIsCalledByItsPathInTheAlbum() {
        val album = album("a", "s1")
        assertEquals("", album.path.below(album))
        assertEquals("2026 / May", RemotePath(listOf("photos", "a", "2026", "May")).below(album))
        assertEquals("other", RemotePath(listOf("other")).below(album))
        assertEquals("photos / a", album.path.below(null))
    }

    private val history =
        RemoteHistory(
            since = mapOf(RemoteNetworkKind.Wifi to 50L, RemoteNetworkKind.Mobile to 20L, RemoteNetworkKind.Ethernet to 1L),
            totals =
                listOf(
                    RemoteTotal("s1", "a", RemoteNetworkKind.Mobile, RemoteActivity.Photos, RemoteTraffic(3, 0)),
                    RemoteTotal("s1", RemoteScope.Removed, RemoteNetworkKind.Wifi, RemoteActivity.Photos, RemoteTraffic(9, 1)),
                    RemoteTotal("s1", RemoteScope.NoAlbum, RemoteNetworkKind.Roaming, RemoteActivity.Photos, RemoteTraffic()),
                ),
        )

    @Test
    fun onlyNetworksThatWereUsedCount() {
        assertEquals(listOf(RemoteNetworkKind.Wifi, RemoteNetworkKind.Mobile), history.usedNetworks().map { it.first })
        assertEquals(20L, history.sinceOf(null))
        assertEquals(50L, history.sinceOf(RemoteNetworkKind.Wifi))
        assertNull(RemoteHistory().sinceOf(null))
    }

    @Test
    fun theChooserHasEveryAlbumAndOnlyTheRestThatWasUsed() {
        val servers = listOf(server("s1"), server("s2"))
        val albums = listOf(album("b", "s1"), album("a", "s1"), album("c", "s2"))
        assertEquals(
            listOf(null, "b", "a", RemoteScope.Removed),
            statisticsChoices("s1", servers, albums, history).map { it.scope.albumId },
        )
        assertEquals(
            listOf(null, "s1", "s1 · b", "s1 · a", "s2", "s2 · c"),
            statisticsChoices(null, servers, albums, history).map { it.name },
        )
    }
}
