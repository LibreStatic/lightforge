package com.librestatic.lightforge.feature.remotealbums

import android.net.NetworkCapabilities
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteTrafficBookTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "statistics") }
    private var network: RemoteNetworkKind? = RemoteNetworkKind.Wifi
    private var now = LocalDate.of(2026, 12, 31).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private var nanos = 0L
    private val inUse = RemoteInUse()

    private fun book() =
        RemoteTrafficBook(file, { network }, inUse, { now }, { ZoneOffset.UTC }, { nanos }).also { book ->
            book.albumOf = { _, folder -> folder.segments.firstOrNull() ?: RemoteScope.NoAlbum }
        }

    private fun task(activity: RemoteActivity, folder: String) = RemoteTask(activity, RemotePath.parse(folder))

    private fun RemoteTrafficBook.seen(scope: RemoteScope = RemoteScope()) = runBlocking { withTimeout(5_000) { history(scope).first() } }

    /** [bytes] received for one thing, from beginning to end. */
    private fun RemoteTrafficBook.used(server: String, activity: RemoteActivity, folder: String, bytes: Long, sent: Long = 0) {
        val meter = meter(server)
        val use = begin(server, task(activity, folder))
        use.attach(meter)
        meter.count.received(bytes)
        meter.count.sent(sent)
        use.end()
    }

    @Test
    fun everyByteIsOfOneThingAndTogetherTheyAreAllOfThem() {
        val book = book()
        val meter = book.meter("s").also { it.count.opened() }
        val list = book.begin("s", task(RemoteActivity.Folders, "/a")).apply { attach(meter) }
        meter.count.received(500)
        val photo = book.begin("s", task(RemoteActivity.Thumbnails, "/b/c")).apply { attach(meter) }
        photo.received.addAndGet(1_000)
        meter.count.received(1_300)
        meter.count.sent(11)
        list.end()
        photo.received.addAndGet(2_000)
        meter.count.received(2_100)
        photo.end()
        // Only to keep it open.
        meter.count.sent(40)
        val seen = book.seen()
        assertEquals("500 before the photo, and what it did not use of the rest", 800L, seen.byActivity[RemoteActivity.Folders]?.received)
        assertEquals(3_100L, seen.byActivity[RemoteActivity.Thumbnails]?.received)
        assertEquals(RemoteTraffic(0, 40), seen.byActivity[RemoteActivity.Other])
        assertEquals(RemoteTraffic(meter.count.receivedBytes, meter.count.sentBytes), seen.traffic)
        assertEquals(setOf("a", "b", RemoteScope.NoAlbum), seen.byAlbum.keys)
        assertEquals(3_100L, book.seen(RemoteScope("s", "b")).traffic.received)
        assertEquals(seen.traffic, book.seen(RemoteScope("s")).traffic)
        assertEquals(RemoteTraffic(), book.seen(RemoteScope("other")).traffic)
        assertEquals(seen.traffic, seen.days.single().traffic)
    }

    @Test
    fun whatIsSharedOutAddsUp() {
        fun share(bytes: Long, claims: List<Long>, vararg untold: Int) =
            RemoteTrafficBook.share(bytes, claims.toLongArray(), BooleanArray(claims.size) { it in untold })
        assertArrayEquals(longArrayOf(100, 50, 25, 25), share(200, listOf(100, 50, 0, 0), 2, 3))
        assertArrayEquals("what the connection takes", longArrayOf(110, 55), share(165, listOf(100, 50)))
        assertArrayEquals("read a moment before", longArrayOf(7, 3), share(10, listOf(70, 30)))
        assertArrayEquals(longArrayOf(4, 3, 3), share(10, listOf(0, 0, 0)))
        for (bytes in listOf(1L, 7L, 1_000_003L)) for (claims in listOf(listOf(3L, 3L, 3L), listOf(0L, 1L, 999L), listOf(5L, 0L, 0L)))
            for (untold in listOf(intArrayOf(), intArrayOf(1, 2))) assertEquals(bytes, share(bytes, claims, *untold).sum())
    }

    @Test
    fun aNetworkThatChangesHalfwayCountsFromThenOn() {
        val book = book()
        val meter = book.meter("s")
        val use = book.begin("s", task(RemoteActivity.Videos, "/a")).apply { attach(meter) }
        meter.count.received(1_000)
        network = RemoteNetworkKind.Roaming
        book.networkChanged()
        meter.count.received(200)
        // Lost for a moment: what still comes is of the last one.
        network = null
        book.networkChanged()
        meter.count.received(30)
        use.end()
        assertEquals(
            mapOf(RemoteNetworkKind.Wifi to RemoteTraffic(1_000), RemoteNetworkKind.Roaming to RemoteTraffic(230)), book.seen().byNetwork,
        )
        // Nobody said that it changed, as while the app is not on screen.
        network = RemoteNetworkKind.Ethernet
        nanos += 10_000_000_000
        book.used("s", RemoteActivity.Videos, "/a", 7)
        assertEquals(7L, book.seen().byNetwork[RemoteNetworkKind.Ethernet]?.received)
    }

    @Test
    fun whatWasWrittenIsThereAfterTheAppDies() {
        val book = book()
        book.used("s", RemoteActivity.Photos, "/a", 1_000, sent = 10)
        assertFalse("not for each thing", file.exists())
        nanos += 31_000_000_000
        book.used("s", RemoteActivity.Photos, "/a", 500)
        assertTrue("every half a minute", file.exists())
        book.used("s", RemoteActivity.Photos, "/a", 3)
        inUse.set(false)
        val then = book.seen()
        assertEquals(RemoteTraffic(1_503, 10), then.traffic)
        val again = book().seen()
        assertEquals(then.totals.toSet(), again.totals.toSet())
        assertEquals(then.days, again.days)
        assertEquals(then.since, again.since)
    }

    @Test
    fun aFileThatWasCutBeginsAgainAndAnUnfinishedOneDoesNotCount() {
        book().run {
            used("s", RemoteActivity.Photos, "/a", 1_000)
            save()
        }
        File(folder.root, "statistics.new").writeBytes(ByteArray(5))
        assertEquals(1_000L, book().seen().traffic.received)
        val whole = file.readBytes()
        now += 1_000
        for (cut in listOf(whole.copyOf(whole.size / 2), ByteArray(3), whole.also { it[whole.size / 2] = (it[whole.size / 2] + 1).toByte() })) {
            file.writeBytes(cut)
            val seen = book().seen()
            assertEquals(RemoteTraffic(), seen.traffic)
            assertEquals(now, seen.since[RemoteNetworkKind.Wifi])
        }
    }

    @Test
    fun oneNetworkOrAllCanStartAgain() {
        val book = book()
        val started = now
        book.used("s", RemoteActivity.Photos, "/a", 1_000)
        network = RemoteNetworkKind.Mobile
        book.networkChanged()
        book.used("s", RemoteActivity.Photos, "/a", 50)
        now += 60_000
        runBlocking { book.reset(RemoteNetworkKind.Mobile) }
        val one = book.seen()
        assertEquals(mapOf(RemoteNetworkKind.Wifi to RemoteTraffic(1_000)), one.byNetwork)
        assertEquals(RemoteTraffic(1_000), one.days.single().traffic)
        assertEquals(listOf(started, now), listOf(RemoteNetworkKind.Wifi, RemoteNetworkKind.Mobile).map(one.since::get))
        assertEquals("and it stays so", one, book().seen())
        runBlocking { book.reset() }
        assertEquals(emptyList<RemoteTotal>(), book.seen().totals)
        assertEquals(emptyList<RemoteDay>(), book.seen().days)
        assertEquals(setOf(now), book.seen().since.values.toSet())
        assertEquals("the app was not opened again", RemoteTraffic(1_050), runBlocking { book.live().first().sinceOpened })
    }

    @Test
    fun midnightStartsAnotherDayAndNinetyAreKept() {
        val book = book()
        val meter = book.meter("s")
        val use = book.begin("s", task(RemoteActivity.Videos, "/a")).apply { attach(meter) }
        meter.count.received(10)
        book.seen()
        now += 12 * 3_600_000
        meter.count.received(20)
        use.end()
        assertEquals(
            listOf(LocalDate.of(2026, 12, 31) to 10L, LocalDate.of(2027, 1, 1) to 20L), book.seen().days.map { it.day to it.traffic.received },
        )
        now += 89L * 24 * 3_600_000
        book.used("s", RemoteActivity.Videos, "/a", 5)
        assertEquals("the first one is too old", listOf(20L, 5L), book.seen().days.map { it.traffic.received })
        assertEquals("the totals keep it", 35L, book.seen().traffic.received)
        book.save()
        assertEquals(2, book().seen().days.size)
    }

    @Test
    fun whatLeavesTheAppStaysInTheTotal() {
        val book = book()
        book.albums(setOf("a", "b"))
        book.used("s", RemoteActivity.Photos, "/a", 100)
        book.used("s", RemoteActivity.Photos, "/b", 20)
        book.used("t", RemoteActivity.Photos, "/b", 3)
        val meter = book.meter("s")
        val late = book.begin("s", task(RemoteActivity.Photos, "/a")).apply { attach(meter) }
        book.albums(setOf("b"))
        meter.count.received(7)
        late.end()
        assertEquals(mapOf(RemoteScope.Removed to RemoteTraffic(107), "b" to RemoteTraffic(20)), book.seen(RemoteScope("s")).byAlbum)
        book.forgetServer("s")
        assertEquals(mapOf(RemoteScope.Removed to RemoteTraffic(127), "t" to RemoteTraffic(3)), book.seen().byServer)
        assertEquals(130L, book.seen().days.single().traffic.received)
        assertEquals("without anything else happening", 130L, book().seen().traffic.received)
        assertFalse("its id is gone", String(file.readBytes(), Charsets.ISO_8859_1).contains("\u0000\u0001s"))
    }

    @Test
    fun aBackupCountsWithoutAnyScreen() {
        inUse.set(false)
        val book = book()
        val count = book.backup("s")
        count.sent(9_000)
        val live = runBlocking { book.live(RemoteScope("s")).first() }
        assertEquals(RemoteTraffic(0, 9_000), live.sinceOpened)
        assertEquals(RemoteActivity.Backups to RemoteTraffic(0, 9_000), book.seen(RemoteScope("s", RemoteScope.NoAlbum)).byActivity.entries.single().toPair())
    }

    @Test
    fun severalFilesOfAFolderAreOneRowAndWhatWaitsSaysWhy() {
        val book = book()
        val meter = book.meter("s")
        val uses = List(3) { book.begin("s", task(RemoteActivity.Thumbnails, "/a/b")) }
        uses.take(2).forEach { it.attach(meter) }
        book.begin("t", task(RemoteActivity.Folders, "/x"))
        book.progress =
            object : RemoteProgress {
                override fun connections(connectionId: String?) = 2

                override fun isGone(connectionId: String) = connectionId == "t"

                override fun work() =
                    listOf(
                        RemoteWork("s", "a", RemotePath.parse("/a/b"), RemoteActivity.Thumbnails, 0, 40, 100, RemoteWaiting.PersonFirst),
                        RemoteWork("s", "c", RemotePath.parse("/c"), RemoteActivity.Photos, 0, 1, 2, RemoteWaiting.NetworkNotAllowed),
                    )

                override fun transfer(): RemoteTransferState? = null

                override val slowed = RemoteSlowed.Hot
            }
        val all = book.work(RemoteScope()).associateBy { it.connectionId to it.activity }
        assertEquals(3, all.size)
        val made = all.getValue("s" to RemoteActivity.Thumbnails)
        assertEquals(listOf(2, 40, 100), listOf(made.now, made.done, made.total))
        assertNull("it goes on", made.waiting)
        assertEquals(RemoteWaiting.NetworkNotAllowed, all.getValue("s" to RemoteActivity.Photos).waiting)
        assertEquals(RemoteWaiting.NotAnswering, all.getValue("t" to RemoteActivity.Folders).waiting)
        assertEquals(1, book.work(RemoteScope("s", "c")).size)
        uses.forEach { it.end() }
        assertEquals("nobody looks, so nothing is remembered", RemoteWaiting.PersonFirst, book.work(RemoteScope("s", "a")).single().waiting)
    }

    @Test
    fun theThingsOfTheAppSayWhatTheyAreFor() {
        val server = FakeServer()
        server.file("/a/1.jpg", ByteArray(5_000))
        val book = book()
        val sessions = RemoteSessions(traffic = book) { _, cancellation ->
            // What a socket would say.
            cancellation.traffic!!.received(700)
            server.connect()
        }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        val ref = folders.load("s", RemotePath.parse("/a")).media.single()
        val seen = mutableListOf<RemoteWork>()
        RemoteOriginals(folder.newFolder(), sessions, freeBytes = { Long.MAX_VALUE }).fetch(ref) { seen += book.work(RemoteScope()) }
        assertEquals(RemoteWork("s", "a", RemotePath.parse("/a"), RemoteActivity.Photos, 1), seen.first())
        assertEquals("the connection was opened for the folder", mapOf(RemoteActivity.Folders to RemoteTraffic(700)), book.seen().byActivity)
        assertEquals("all was given back", emptyList<RemoteWork>(), book.work(RemoteScope()))
        assertEquals(1, sessions.open("s"))
        server.failConnect = com.librestatic.lightforge.core.remotestorage.RemoteFailure.AUTHENTICATION
        runCatching { sessions.use("t", task = task(RemoteActivity.Folders, "/x")) {} }
        assertEquals("also when it fails", emptyList<RemoteWork>(), book.work(RemoteScope()))
    }

    @Test
    fun theNetworkUnderAVpnIsTheOneThatCounts() {
        fun kind(vararg transports: Int, home: Boolean = true) = RemoteTrafficBook.kindOf({ it in transports }, home)
        assertEquals(RemoteNetworkKind.Wifi, kind(NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_WIFI))
        assertEquals(RemoteNetworkKind.Mobile, kind(NetworkCapabilities.TRANSPORT_CELLULAR))
        assertEquals(RemoteNetworkKind.Roaming, kind(NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR, home = false))
        assertEquals(RemoteNetworkKind.Ethernet, kind(NetworkCapabilities.TRANSPORT_ETHERNET))
        assertEquals("it does not say", RemoteNetworkKind.Other, kind(NetworkCapabilities.TRANSPORT_VPN))
    }

    @Test
    fun theCheckOfAServerThatIsBeingAddedIsNotABackup() {
        val book = book()
        val count = book.setup("s")
        count.received(6_000)
        count.sent(2_000)
        val seen = book.seen(RemoteScope("s"))
        assertEquals(mapOf(RemoteActivity.Other to RemoteTraffic(6_000, 2_000)), seen.byActivity)
        assertEquals(setOf(RemoteScope.NoAlbum), seen.byAlbum.keys)
    }

    @Test
    fun aServerThatDoesNotAnswerIsSaidAlsoWhileATryIsUnderWay() {
        val book = book()
        var gone = false
        book.progress =
            object : RemoteProgress {
                override fun connections(connectionId: String?) = 0

                override fun isGone(connectionId: String) = gone

                override fun work() = emptyList<RemoteWork>()

                override fun transfer(): RemoteTransferState? = null

                override val slowed: RemoteSlowed? = null
            }
        // Going through, with the connection that it is opening.
        val use = book.begin("s", task(RemoteActivity.Search, "/a"))
        use.attach(book.meter("s"))
        assertNull(book.work(RemoteScope()).single().waiting)
        gone = true
        assertEquals(RemoteWaiting.NotAnswering, book.work(RemoteScope()).single().waiting)
        use.end()
    }
}
