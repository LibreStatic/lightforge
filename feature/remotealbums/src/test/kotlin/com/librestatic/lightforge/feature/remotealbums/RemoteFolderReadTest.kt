package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteFingerprint
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderRead.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteFolderReadTest {
    @get:Rule val folder = TemporaryFolder()

    private val album = RemotePath.parse("/album")
    private var clock = 10_000_000_000L

    /** What is in the folder, in the order that the disk of the server has it. */
    private var items = listOf<RemoteItem>()
    private var sorts = emptySet<RemoteOrder.By>()
    private var time: Long? = null
    private var print: RemoteFingerprint? = null
    /** So many are told before the server sorted them. */
    private var loose: Int? = null
    /** The server does not end until then. */
    private var hold: java.util.concurrent.CountDownLatch? = null
    private val asked = mutableListOf<String>()
    private var failure: RemoteFailure? = null

    private inner class Server(private val rest: RemoteBrowser) : RemoteBrowser by rest {
        override fun orders() = sorts

        override fun folderTime(folder: RemotePath) = time.also { asked += "time" }

        override fun fingerprint(folder: RemotePath, kind: String) = print?.takeIf { it.kind == kind }.also { asked += "fingerprint" }

        override fun read(folder: RemotePath, order: RemoteOrder?, limit: Int, onPart: ((RemoteRows) -> Unit)?): RemoteListing {
            asked += "list"
            failure?.let { throw RemoteStorageException(it) }
            val by = order?.takeIf { it.by in sorts }
            val sorted =
                when (by) {
                    null -> items
                    RemoteOrder(RemoteOrder.By.Modified) -> items.sortedByDescending { it.modifiedMillis }
                    RemoteOrder(RemoteOrder.By.Name) -> items.sortedWith(compareBy(ServerNames.Natural) { it.name })
                    else -> error("not used here")
                }.take(limit)
            loose?.let { onPart?.invoke(RemoteRows.of(items.take(it)).asLoose()) }
            for (end in 1 until sorted.size) if (RemoteBrowser.isPart(end)) onPart?.invoke(RemoteRows.of(sorted.subList(0, end)))
            hold?.await()
            return RemoteListing(RemoteRows.of(sorted), items.size > limit, by, print)
        }
    }

    private val sessions = RemoteSessions { _, _ -> Server(FakeServer().connect()) }

    private val folders by lazy { RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), now = { clock }) }

    private fun photo(number: Int, millis: Long = number * 1000L) = RemoteItem("foto$number.jpg", false, 10L + number, millis)

    /** Not in order, as in a disk. */
    private fun photos(count: Int) = List(count) { photo(((it * 7919L) % count).toInt()) }

    private fun read(sort: RemoteMediaSort = RemoteMediaSort.Newest, full: Boolean = true): List<RemoteFolderRead> =
        mutableListOf<RemoteFolderRead>().also { steps -> folders.read("s", album, sort, full) { steps += it } }

    private fun RemoteFolderRead.numbers() = content.media.map { it.name.filter(Char::isDigit).toInt() }

    @Test
    fun aServerThatSortsShowsTheFirstOnesInTheirPlace() {
        items = photos(23_000)
        sorts = RemoteOrder.By.entries.toSet()
        val steps = read()
        assertEquals(listOf(200, 1_000, 5_000, 10_000, 20_000, 23_000), steps.map { it.entries })
        assertEquals(List(5) { State.Reading } + State.Complete, steps.map { it.state })
        assertTrue(steps.all { it.inOrder })
        assertEquals((22_999 downTo 0).toList(), steps.last().numbers())
        for (step in steps) assertEquals("what came stays where it was", steps.last().numbers().take(step.content.media.size), step.numbers())
        assertNull("nothing to compare with", steps.last().changes)
        assertEquals(RemoteServerSort.Ls, sessions.serverSort("s"))
    }

    @Test
    fun aServerThatDoesNotSortShowsTheFirstOnesAsTheyCome() {
        items = photos(23_000)
        val steps = read(RemoteMediaSort.Name)
        assertEquals(200, steps.first().content.media.size)
        assertTrue(steps.dropLast(1).none { it.inOrder })
        assertEquals(State.Complete, steps.last().state)
        assertEquals((0 until 23_000).toList(), steps.last().numbers())
        assertEquals(RemoteServerSort.None, sessions.serverSort("s"))
    }

    @Test
    fun whileTheServerSortsTheFirstOnesAreShownInNoOrderAndNeverGetFewer() {
        items = photos(23_000)
        sorts = RemoteOrder.By.entries.toSet()
        loose = 3_000
        val steps = read()
        assertEquals(listOf(3_000, 10_000, 20_000, 23_000), steps.map { it.entries })
        assertEquals(listOf(false, true, true, true), steps.map { it.inOrder })
        loose = 7
        items = photos(100)
        assertEquals("a small one too", listOf(7, 100), folders.let { read(it).map { step -> step.entries } })
    }

    private fun read(from: RemoteFolders): List<RemoteFolderRead> =
        mutableListOf<RemoteFolderRead>().also { steps -> from.read("s", RemotePath.parse("/other"), RemoteMediaSort.Newest) { steps += it } }

    @Test
    fun aFolderThatSomethingElseIsReadingShowsWhatCameUntilThen() {
        items = photos(6_000)
        sorts = RemoteOrder.By.entries.toSet()
        hold = java.util.concurrent.CountDownLatch(1)
        val other = kotlin.concurrent.thread { folders.load("s", album) }
        while ("list" !in asked) Thread.sleep(5)
        val steps = java.util.concurrent.CopyOnWriteArrayList<RemoteFolderRead>()
        val person = kotlin.concurrent.thread { folders.read("s", album, RemoteMediaSort.Newest) { steps += it } }
        val end = System.currentTimeMillis() + 5_000
        while (steps.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(5)
        assertEquals("before the other one ends", listOf(State.Reading), steps.map { it.state })
        hold!!.countDown()
        person.join(5_000)
        other.join(5_000)
        assertEquals(State.Complete, steps.last().state)
        assertEquals((5_999 downTo 0).toList(), steps.last().numbers())
        assertEquals("and it is not listed again", 1, asked.count { it == "list" })
    }

    @Test
    fun aVeryLargeFolderIsShownAsItComesAndSortedAtTheEnd() {
        items = photos(150_000)
        val steps = read()
        assertEquals(State.Complete, steps.last().state)
        assertTrue(steps.size > 1)
        for (step in steps.dropLast(1)) {
            assertEquals(State.Reading, step.state)
            assertFalse(step.inOrder)
        }
        assertTrue(steps.last().inOrder)
        assertEquals((149_999 downTo 0).toList(), steps.last().numbers())
    }

    @Test
    fun onlyAFolderWithoutEndIsCut() {
        items = List(RemoteBrowser.MaxRows + 1) { photo(it) }
        val end = read().last()
        assertEquals(State.Cut, end.state)
        assertEquals(RemoteBrowser.MaxRows, end.entries)
    }

    @Test
    fun whatWasSavedComesFirstAndOnlyTheDifferencesAreTold() {
        items = photos(10)
        read()
        items = items.filterNot { it.name == "foto3.jpg" }.map { if (it.name == "foto5.jpg") it.copy(size = 1) else it } + photo(77)
        val steps = read(RemoteMediaSort.Name)
        assertEquals(listOf(State.Saved, State.Complete), steps.map { it.state })
        assertEquals("already in the order of the screen", (0..9).toList(), steps.first().numbers())
        val changes = steps.last().changes!!
        assertEquals(listOf("foto77.jpg"), changes.added.map { it.name })
        assertEquals(listOf("foto3.jpg"), changes.removed.map { it.name })
        assertEquals(listOf("foto5.jpg"), changes.changed.map { it.name })
        assertTrue(read().last().changes!!.isEmpty)
    }

    @Test
    fun theDateOfTheFolderSavesListingItOnlyWhenTheAppAsksByItself() {
        items = photos(10)
        time = clock - 60_000
        read()
        asked.clear()
        clock += 60_000
        assertEquals((9 downTo 0).toList(), read(full = false).last().numbers())
        assertEquals(listOf("time"), asked)
        asked.clear()
        read(full = true)
        assertEquals("the person asked", listOf("time", "list"), asked)
        asked.clear()
        time = clock
        read(full = false)
        assertEquals("something came or went", listOf("time", "list"), asked)
        asked.clear()
        clock += 60_000
        read(full = false)
        assertEquals("it changed in the same second in which it was read", listOf("time", "list"), asked)
        asked.clear()
        clock += 2 * 60 * 60_000
        read(full = false)
        assertEquals("not for ever: a file can change without that", listOf("time", "list"), asked)
        asked.clear()
        time = null
        read(full = false)
        assertEquals("a server that does not tell", listOf("time", "list"), asked)
    }

    @Test
    fun aServerWhoseFolderDatesDoNotMoveIsNotBelievedAgain() {
        val cache = RemoteFolderCache(folder.newFolder())
        val reader = RemoteFolders(sessions, cache, now = { clock })
        fun read(full: Boolean) = reader.read("s", album, RemoteMediaSort.Newest, full).also { clock += 60_000 }
        items = photos(10)
        time = clock - 60_000
        read(true)
        items = items.map { it.copy(size = 7) }
        read(true)
        assertTrue("a file that changed in place never moves it", cache.trustsDates("s"))
        time = time!! + 1_000
        items = items + photo(50)
        read(true)
        assertTrue("this one did move", cache.trustsDates("s"))
        items = items + photo(51)
        read(true)
        assertFalse(cache.trustsDates("s"))
        assertTrue("only that server", cache.trustsDates("other"))
        asked.clear()
        items = items + photo(52)
        assertEquals("the app sees it by itself", 13, read(false).entries)
        cache.trim()
        cache.write("s", album, RemoteListing(items, false), 1)
        assertFalse("remembered", cache.trustsDates("s"))
        cache.forgetConnection("s")
        assertTrue(cache.trustsDates("s"))
    }

    @Test
    fun theOpenFolderIsComparedEveryFewMinutesWhereTheServerHelps() {
        items = photos(10)
        time = clock - 60_000
        print = RemoteFingerprint("ls 1", "aa")
        read()
        clock += 4 * 60_000
        asked.clear()
        read(full = false)
        assertEquals(listOf("time"), asked)
        clock += 2 * 60_000
        asked.clear()
        read(full = false)
        assertEquals(listOf("time", "fingerprint"), asked)
        clock += 6 * 60_000
        asked.clear()
        folders.load("s", album, full = false)
        assertEquals("one that is not open", listOf("time"), asked)
        print = RemoteFingerprint("ls 1", "bb")
        items = items.map { it.copy(size = 7) }
        assertEquals("changed in place, with the same date", 10, read(full = false).last().changes!!.changed.size)
    }

    @Test
    fun whatIsReadForLaterWaitsForEverythingElse() = runBlocking {
        items = photos(3)
        val here = sessions.lease("s", RemoteTurn.Last)
        val later = async(Dispatchers.IO) { folders.loadLast("s", album) }
        delay(500)
        assertEquals("not while something is loaded ahead", emptyList<String>(), asked)
        // Whoever opens that folder meanwhile does not wait for it.
        assertEquals(3, withTimeout(5_000) { withContext(Dispatchers.IO) { folders.read("s", album, RemoteMediaSort.Newest).entries } })
        assertFalse(later.isCompleted)
        here.close()
        assertEquals(3, withTimeout(5_000) { later.await() }.media.size)
        // One after another, it does not wait for itself.
        val start = System.nanoTime()
        repeat(20) { folders.loadLast("s", RemotePath.parse("/album/$it")) }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
        assertEquals("what is known does not wait", 3, sessions.lease("s").use { folders.loadLast("s", album, 60_000) }.media.size)
    }

    @Test
    fun aLargeFolderIsNotSentAgainWhenItsFingerprintIsTheSame() {
        items = photos(2_000)
        print = RemoteFingerprint("ls 1", "aa")
        read()
        asked.clear()
        assertTrue(read(RemoteMediaSort.Name).last().changes!!.isEmpty)
        assertEquals(listOf("time", "fingerprint"), asked)
        for (other in listOf(RemoteFingerprint("ls 1", "bb"), RemoteFingerprint("ls 2", "bb"), null)) {
            asked.clear()
            print = other
            assertEquals("no answer is not an empty folder", 2_000, read().last().entries)
            assertTrue("$other", "list" in asked)
        }
        // A folder that can no longer be read keeps what was there, and the reason is told.
        failure = RemoteFailure.PERMISSION
        val steps = mutableListOf<RemoteFolderRead>()
        val error = assertThrows(RemoteStorageException::class.java) { folders.read("s", album, RemoteMediaSort.Newest) { steps += it } }
        assertEquals(RemoteFailure.PERMISSION, error.failure)
        assertEquals(listOf(State.Saved), steps.map { it.state })
        assertEquals(2_000, folders.saved("s", album)!!.media.size)
    }

    @Test
    fun leavingStopsIt() {
        items = photos(30_000)
        sorts = RemoteOrder.By.entries.toSet()
        var steps = 0
        val error =
            assertThrows(RemoteStorageException::class.java) {
                folders.read("s", album, RemoteMediaSort.Newest, stop = { steps > 0 }) { steps++ }
            }
        assertEquals(RemoteFailure.CANCELLED, error.failure)
        assertNull("half a folder is not remembered", folders.saved("s", album))
    }

    @Test
    fun onlyTheOrdersThatCanBeGivenAreOffered() {
        val taken = setOf(RemoteMediaSort.TakenNewest, RemoteMediaSort.TakenOldest)
        val names = setOf(RemoteMediaSort.Name, RemoteMediaSort.NameDescending)
        val all = RemoteMediaSort.entries.toSet()
        fun offered(sftp: Boolean, server: RemoteServerSort, files: Int) = remoteSorts(sftp, server, files).toSet()
        assertEquals(all, offered(false, RemoteServerSort.None, 10))
        assertEquals(all - taken, offered(false, RemoteServerSort.None, 100_001))
        val sftp = all - RemoteMediaSort.Random
        for (server in RemoteServerSort.entries) assertEquals(sftp, offered(true, server, 100_000))
        assertEquals(sftp - taken, offered(true, RemoteServerSort.Ls, 100_001))
        assertEquals(sftp - taken - names, offered(true, RemoteServerSort.LsNoNatural, 100_001))
        for (sort in all) for (list in listOf(remoteSorts(true, RemoteServerSort.LsNoNatural, 100_001), remoteSorts(true, RemoteServerSort.Ls, 1)))
            assertTrue("$sort", sort.nearest(list) in list)
        assertEquals(RemoteMediaSort.NameExact, RemoteMediaSort.Name.nearest(remoteSorts(true, RemoteServerSort.LsNoNatural, 100_001)))
    }

    @Test
    fun whatIsKnownOfAPhotoComesWithoutReadingItsPicture() {
        val cache = RemoteCache(1_000_000)
        val store = RemoteThumbnailStore(folder.newFolder(), cache)
        cache.measure()
        items = photos(3)
        val media = read().last().content.media
        store.write(media[0], RemoteThumbnail(ByteArray(10), full = true, takenMillis = 500))
        store.write(media[1], RemoteThumbnail(ByteArray(10), full = true))
        assertEquals(500L, store.taken(media[0]))
        assertNull(store.taken(media[1]))
        assertNull(store.taken(media[2]))
        assertNotNull(store.read(media[0]))
        val dated = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()), now = { clock }, taken = store::taken)
        assertEquals(
            "the last one was changed after the second, but taken before", listOf(0, 2, 1),
            dated.read("s", album, RemoteMediaSort.TakenOldest).numbers(),
        )
    }
}
