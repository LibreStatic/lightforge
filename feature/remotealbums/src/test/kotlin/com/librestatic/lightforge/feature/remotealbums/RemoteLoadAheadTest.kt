package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteLoadAheadTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = FakeServer()
    /** Copied by the tests while the workers add to it. */
    private val made = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var allowed = true
    private var thumbnailBytes = 10

    @After fun stop() = scope.cancel()

    private val maker =
        object : RemoteThumbnailMaker {
            override fun fromFile(file: java.io.File, ref: RemoteMediaRef, turn: RemoteTurn) = RemoteThumbnail(ByteArray(1), full = true)

            override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null

            override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                browser.open(ref.path).close()
                made += ref.path.toString()
                return RemoteThumbnail(ByteArray(thumbnailBytes), full = true)
            }
        }

    private fun loadAhead(limit: Long = 1_000_000, limits: RemoteLibrary.Limits = RemoteLibrary.Limits(), workers: Int = 2): RemoteLoadAhead {
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        val cache = RemoteCache(limit)
        val store = RemoteThumbnailStore(folder.newFolder(), cache)
        cache.measure()
        return RemoteLoadAhead(scope, Dispatchers.IO, folders, RemoteThumbnails(sessions, store, maker), { allowed }, workers = workers, cache = cache, limits = limits)
    }

    private fun RemoteLoadAhead.finish() = runBlocking {
        withTimeout(10_000) { state.first { it != null && it.status != RemoteLoadAheadState.Status.Running } }!!
    }

    @Test
    fun loadsAsManyLevelsAsAskedStartingWithTheOpenFolder() {
        server.file("/a/1.jpg")
        server.file("/a/b/2.jpg")
        server.file("/a/b/c/3.jpg")
        server.file("/z/other.jpg")
        val loadAhead = loadAhead()
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 2)
        val end = loadAhead.finish()
        assertEquals(RemoteLoadAheadState.Status.Done, end.status)
        assertEquals(2, end.done)
        assertEquals(2, end.total)
        assertEquals(listOf("/a/1.jpg", "/a/b/2.jpg"), made)

        // Going in moves the window down and only makes what was missing.
        loadAhead.enter("s", RemotePath.parse("/a/b"), levels = 2)
        assertEquals(2, loadAhead.finish().done)
        assertEquals(listOf("/a/1.jpg", "/a/b/2.jpg", "/a/b/c/3.jpg"), made)
        assertEquals("the folder read before is not asked for again", 1, server.lists.count { it == "/a/b" })
    }

    @Test
    fun bothEndsOfAFolderGoFirst() {
        assertEquals(listOf(0 until 1_000, 4_000 until 5_000, 1_000 until 4_000), RemoteLoadAhead.endsFirst(5_000))
        assertEquals(listOf(0 until 1_000, 1_000 until 1_500), RemoteLoadAhead.endsFirst(1_500))
        assertEquals(listOf(0 until 7), RemoteLoadAhead.endsFirst(7))
        assertEquals(emptyList<IntRange>(), RemoteLoadAhead.endsFirst(0))
        assertEquals(100_000, RemoteLoadAhead.endsFirst(100_000).sumOf { it.count() })
        assertEquals("of one too large, only the first", listOf(0 until 1_000), RemoteLoadAhead.endsFirst(100_001))
        assertEquals(listOf(0 until 1_000, 4_000 until 4_200), RemoteLoadAhead.endsFirst(5_000, room = 1_200))
    }

    @Test
    fun goesInTheOrderOfTheScreen() {
        repeat(2_300) { server.file("/a/%04d.jpg".format(it)) }
        // One at a time: of two, either can finish first, and one that the computer held up much later.
        val loadAhead = loadAhead(workers = 1)
        fun first(sort: RemoteMediaSort): List<Int> {
            made.clear()
            loadAhead.enter("s", RemotePath.parse("/a"), levels = 1, sort = sort)
            assertEquals(2_300, loadAhead.finish().done)
            return made.map { it.filter(Char::isDigit).toInt() }
        }
        val saved = first(RemoteMediaSort.NameDescending)
        assertEquals((1_300..2_299).toSet(), saved.take(1_000).toSet())
        assertEquals("then the other end", (0..999).toSet(), saved.drop(1_002).take(996).toSet() + saved.take(2_002).filter { it < 1_000 })
        assertEquals("nothing twice", emptyList<Int>(), first(RemoteMediaSort.Name))
    }

    @Test
    fun doesNotFollowLinks() {
        server.file("/a/1.jpg")
        server.file("/z/other.jpg")
        server.entries["/a/link"] = null
        server.links["/a/link"] = "/z"
        server.tellsLinks = true
        val loadAhead = loadAhead()
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 3)
        assertEquals(1, loadAhead.finish().total)
        assertEquals(listOf("/a"), server.lists)
    }

    @Test
    fun doesNothingWhereTheNetworkIsNotAllowed() {
        allowed = false
        server.file("/a/1.jpg")
        val loadAhead = loadAhead()
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 2)
        assertNull(loadAhead.state.value)
        assertTrue(server.lists.isEmpty())
    }

    @Test
    fun stopsBeforeThrowingAwayItsOwnWork() {
        thumbnailBytes = 1_000
        repeat(50) { server.file("/a/$it.jpg") }
        val loadAhead = loadAhead(limit = 10_000)
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 1)
        assertEquals(RemoteLoadAheadState.Status.Full, loadAhead.finish().status)
        assertTrue("${made.size}", made.size in 8..11)
    }

    /** Fills 80% of the limit with the first folder; the other one was waiting behind it. */
    private fun fullWithTwoFolders(cache: RemoteCache, saved: java.io.File, on: CoroutineScope = scope, store: java.io.File = folder.newFolder()): RemoteLoadAhead {
        thumbnailBytes = 1_000
        repeat(10) { server.file("/first/$it.jpg", date = it + 1L) }
        repeat(20) { server.file("/last/$it.jpg", date = it + 1L) }
        val sessions = quick()
        val thumbnails = RemoteThumbnails(sessions, RemoteThumbnailStore(store, cache), maker)
        cache.measure()
        return RemoteLoadAhead(on, Dispatchers.IO, RemoteFolders(sessions, RemoteFolderCache(folder.newFolder())), thumbnails, { allowed }, cache = cache, pendingFile = saved)
    }

    private fun RemoteLoadAhead.openBoth() {
        enter("s", RemotePath.parse("/first"), levels = 1)
        enter("s", RemotePath.parse("/last"), levels = 1)
        until { state.value?.status == RemoteLoadAheadState.Status.Full }
    }

    @Test
    fun withoutRoomWhatIsLeftWaitsAndALargerLimitGoesOnWithIt() {
        val cache = RemoteCache(10_000)
        val ahead = fullWithTwoFolders(cache, folder.newFolder().resolve("ahead"))
        ahead.openBoth()
        val then = made.size
        assertTrue("$then", then < 30)
        ahead.changed()
        Thread.sleep(200)
        assertEquals("nothing goes on without room", then, made.size)
        assertEquals("the notice stays", RemoteLoadAheadState.Status.Full, ahead.state.value!!.status)

        scope.launch { cache.room.collect { ahead.changed() } }
        cache.setLimit(1_000_000)
        until { made.toSet().size == 30 }
        until { ahead.state.value!!.status == RemoteLoadAheadState.Status.Done }
        assertTrue("only what was halfway when the other folder was opened is made again: ${made.size}", made.size <= 32)
    }

    @Test
    fun withoutRoomItGoesOnWhenWhatWasSavedIsRemoved() {
        val cache = RemoteCache(10_000)
        val ahead = fullWithTwoFolders(cache, folder.newFolder().resolve("ahead"))
        ahead.openBoth()
        val then = made.size
        scope.launch { cache.room.collect { ahead.changed() } }
        cache.clear()
        until { made.size > then + 5 }
    }

    @Test
    fun whatWaitsForRoomStillDoesTheNextTimeThatTheAppIsOpened() {
        val cache = RemoteCache(10_000)
        val saved = folder.newFolder().resolve("ahead")
        val closed = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = folder.newFolder()
        fullWithTwoFolders(cache, saved, closed, store).openBoth()
        Thread.sleep(200)
        closed.cancel()
        val then = made.size

        val again = fullWithTwoFolders(cache, saved, store = store)
        again.resume()
        again.changed()
        Thread.sleep(200)
        assertEquals("it would throw away what it saved then", then, made.size)
        cache.setLimit(1_000_000)
        again.changed()
        until { made.toSet().size == 30 }
        until { !saved.exists() }
    }

    @Test
    fun withoutRoomAFolderOpenedThenGoesAloneAndTheOthersStillWait() {
        val cache = RemoteCache(10_000)
        val ahead = fullWithTwoFolders(cache, folder.newFolder().resolve("ahead"))
        ahead.openBoth()
        server.file("/new/1.jpg")
        val then = made.size
        ahead.enter("s", RemotePath.parse("/new"), levels = 1)
        until { ahead.state.value!!.run { folder.name == "new" && status == RemoteLoadAheadState.Status.Done } }
        Thread.sleep(200)
        assertEquals(then + 1, made.size)
        runBlocking { withTimeout(1_000) { ahead.awaitDone("s", RemotePath.parse("/last")) } }
    }

    @Test
    fun almostWithoutSpaceOnThePhoneItWaitsAndGoesOnByItself() {
        repeat(40) { server.file("/a/$it.jpg", date = it + 1L) }
        var free = 5_000_000_000
        val cache = RemoteCache(null, freeBytes = { free })
        val saved = folder.newFolder().resolve("ahead")
        val sessions = quick()
        val thumbnails = RemoteThumbnails(sessions, RemoteThumbnailStore(folder.newFolder(), cache), maker)
        val ahead = RemoteLoadAhead(scope, Dispatchers.IO, RemoteFolders(sessions, RemoteFolderCache(folder.newFolder())), thumbnails, { allowed }, cache = cache, pendingFile = saved)
        val inUse = RemoteInUse()
        server.before = { if (made.size >= 10) free = 900_000_000 }
        ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        until { ahead.state.value?.status == RemoteLoadAheadState.Status.Paused }
        assertTrue("for the red notice", cache.paused.value)
        // Another folder that is opened meanwhile waits as well.
        server.before = {}
        server.file("/b/1.jpg")
        ahead.enter("s", RemotePath.parse("/b"), levels = 1)
        val then = made.size
        assertTrue("$then", then < 40)

        scope.launch { cache.watch(inUse, everyMillis = 20) }
        scope.launch { cache.paused.collect { ahead.changed() } }
        Thread.sleep(200)
        assertEquals(then, made.size)
        inUse.set(false)
        Thread.sleep(50)
        free = 2_000_000_000
        Thread.sleep(200)
        assertTrue("nobody looks while the app is not in use", cache.paused.value)
        inUse.set(true)
        until { made.toSet().size == 41 }
        assertTrue("only what was halfway when the space ended is made again: ${made.size}", made.size <= 43)
    }

    @Test
    fun theFirstOnesOfAFolderThatIsStillArrivingAreMadeAtOnce() {
        repeat(300) { server.file("/a/$it.jpg", date = it + 1L) }
        server.file("/a/in/1.jpg")
        val own = Ahead()
        val all = List(300) { RemoteMediaRef("s", RemotePath.parse("/a/$it.jpg"), "/a/$it.jpg".length.toLong(), it + 1L, com.librestatic.lightforge.core.model.MediaKind.Image) }.asReversed()
        val path = RemotePath.parse("/a")
        own.ahead.arriving("s", path, 2, RemoteMediaSort.Newest, all.takeLast(40))
        until { made.size == 40 }
        assertEquals("it did not have to read the folder", emptyList<String>(), server.lists.toList())
        assertEquals(RemoteLoadAheadState.Status.Running, own.ahead.state.value!!.status)
        own.ahead.arriving("s", path, 2, RemoteMediaSort.Newest, all.takeLast(100))
        until { made.size == 100 }
        own.ahead.enter("s", path, 2, media = all)
        val end = own.ahead.finish()
        assertEquals(RemoteLoadAheadState.Status.Done, end.status)
        assertEquals("with the folder inside", 301 to 301, end.done to end.total)
        assertEquals("nothing twice", 301, made.size)
    }

    @Test
    fun whenTheFolderStopsArrivingItIsReadAgainAndFinished() {
        repeat(60) { server.file("/a/$it.jpg", date = it + 1L) }
        val own = Ahead()
        val path = RemotePath.parse("/a")
        val part = List(10) { RemoteMediaRef("s", RemotePath.parse("/a/$it.jpg"), "/a/$it.jpg".length.toLong(), it + 1L, com.librestatic.lightforge.core.model.MediaKind.Image) }
        own.ahead.arriving("s", path, 1, RemoteMediaSort.Newest, part)
        until { made.size == 10 }
        own.ahead.notArriving("s", path)
        assertEquals(60 to 60, own.ahead.finish().let { it.done to it.total })
        assertEquals(60, made.size)
    }

    @Test
    fun itFollowsTheScreen() {
        repeat(5_000) { server.file("/a/%04d.jpg".format(it), date = 10_000L - it) }
        val held = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>()
        server.before = { if (it.endsWith(".jpg")) { Thread.sleep(1); held.get()?.await() } }
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        until { made.size > 20 }
        fun ref(number: Int) = "/a/%04d.jpg".format(number).let { RemoteMediaRef("s", RemotePath.parse(it), it.length.toLong(), 10_000L - number, com.librestatic.lightforge.core.model.MediaKind.Image) }
        // Nothing is read while the screen moves, so that what was made until then is known.
        val moved = java.util.concurrent.CountDownLatch(1)
        held.set(moved)
        own.ahead.look(RemoteInView(visible = List(12) { ref(2_500 + it) }))
        val then = made.size
        moved.countDown()
        until { made.size > then + 60 }
        val near = made.drop(then + 4).take(50).map { it.filter(Char::isDigit).toInt() }
        assertTrue("$near", near.all { it in 2_450..2_600 })
    }

    @Test
    fun whatIsOnScreenGoesBeforeWhatComesByItself() {
        repeat(200) { server.file("/a/$it.jpg", ByteArray(300_000)) }
        val sessions = quick()
        val cache = RemoteCache(1_000_000_000).also { it.measure() }
        val reading = java.util.concurrent.atomic.AtomicInteger()
        val whole =
            object : RemoteThumbnailMaker by maker {
                override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                    browser.open(ref.path).use { file ->
                        repeat(if (turn == RemoteTurn.Last) 3 else 40) {
                            file.read(0, ByteArray(1_000), 0, 1_000)
                            if (turn == RemoteTurn.Last) reading.incrementAndGet() else Thread.sleep(5)
                        }
                    }
                    return RemoteThumbnail(ByteArray(10), full = true)
                }
            }
        val thumbnails = RemoteThumbnails(sessions, RemoteThumbnailStore(folder.newFolder(), cache), whole)
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        val ahead = RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { true }, workers = 12, cache = cache)
        server.before = { Thread.sleep(3) }
        ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        until { reading.get() > 20 }
        val last = folders.saved("s", RemotePath.parse("/a"))!!.media.last()
        val screen = Thread { thumbnails.obtain(last, needFull = true, RemoteThumbnailEffort(embedded = false, full = true)) }.apply { start() }
        Thread.sleep(60)
        val then = reading.get()
        Thread.sleep(80)
        assertTrue("it was still on its way", screen.isAlive)
        assertEquals("nothing else is read meanwhile", then, reading.get())
        assertEquals(200, ahead.finish().done)
    }

    /** Waits a hundredth of what the app does. */
    private fun quick(connect: () -> RemoteBrowser = server::connect) =
        RemoteSessions(waits = listOf(10, 30, 100, 300), patience = listOf(10, 30)) { _, _ -> connect() }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what()) {
            assertTrue("it never happened", System.currentTimeMillis() < end)
            Thread.sleep(5)
        }
    }

    private inner class Ahead(
        val sessions: RemoteSessions = quick(),
        saved: java.io.File = folder.newFolder(),
        wanted: (RemotePath) -> Boolean = { true },
        levels: () -> Int = { RemoteAlbumSettings.NoLevelLimit },
        busy: kotlinx.coroutines.flow.StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false),
        on: CoroutineScope = scope,
        workers: Int = 2,
    ) {
        val folders = RemoteFolders(sessions, RemoteFolderCache(saved.resolve("folders")))
        private val cache = RemoteCache(1_000_000)
        val store = RemoteThumbnailStore(saved.resolve("thumbnails"), cache).also { cache.measure() }
        val ahead =
            RemoteLoadAhead(
                on, Dispatchers.IO, folders, RemoteThumbnails(sessions, store, maker), { allowed }, workers = workers, cache = cache,
                wanted = { _, path -> wanted(path) }, levels = { levels() }, busy = busy, pendingFile = saved.resolve("ahead"),
            )

        fun made(count: Int) = made.size >= count
    }

    @Test
    fun aServerThatStopsAnsweringIsWaitedForWithoutAWord() {
        repeat(20) { server.file("/a/$it.jpg") }
        server.failConnect = RemoteFailure.CONNECTION
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 2)
        Thread.sleep(300)
        assertEquals(RemoteLoadAheadState.Status.Running, own.ahead.state.value!!.status)
        server.failConnect = null
        assertEquals(20, own.ahead.finish().done)
        assertEquals(RemoteLoadAheadState.Status.Done, own.ahead.state.value!!.status)
    }

    @Test
    fun tenCutsSayNothingAndLoseNothing() {
        repeat(200) { server.file("/a/$it.jpg") }
        server.before = { if (it.endsWith(".jpg")) Thread.sleep(3) }
        val own = Ahead()
        val told = Collections.synchronizedList(mutableListOf<RemoteFailure>())
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        until { own.made(5) }
        val screen = Thread {
            while (own.ahead.state.value!!.status == RemoteLoadAheadState.Status.Running) {
                try {
                    own.folders.read("s", RemotePath.parse("/a"), RemoteMediaSort.Newest)
                } catch (error: com.librestatic.lightforge.core.remotestorage.RemoteStorageException) {
                    told += error.failure
                }
                Thread.sleep(5)
            }
        }.apply { start() }
        repeat(10) { time ->
            // Every other time the network takes a moment to be back.
            if (time % 2 == 1) server.failConnect = RemoteFailure.CONNECTION
            server.generation++
            Thread.sleep(15)
            server.failConnect = null
            Thread.sleep(15)
        }
        val end = own.ahead.finish()
        screen.join()
        assertEquals(RemoteLoadAheadState.Status.Done, end.status)
        assertEquals(200, end.done)
        assertEquals(200, made.toSet().size)
        assertEquals("nobody is told", emptyList<RemoteFailure>(), told)
    }

    @Test
    fun aFileThatAlwaysCutsTheConnectionIsLeftForTheEnd() {
        val asked = cutEveryTime("/a/3.jpg")
        // One at a time: with two, the last one can still be on its way when this one is tried again.
        val own = Ahead(workers = 1)
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        val end = own.ahead.finish()
        assertEquals(RemoteLoadAheadState.Status.Done, end.status)
        assertEquals(9, made.toSet().size)
        val first = (0 until 10).filter { it != 3 }.maxOf { asked.indexOf("/a/$it.jpg") }
        assertTrue("and tried once more there", asked.lastIndexOf("/a/3.jpg") > first)
    }

    @Test
    fun whatIsCutTogetherWithSuchAFileIsStillDone() {
        cutEveryTime("/a/3.jpg")
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        val end = own.ahead.finish()
        assertEquals(RemoteLoadAheadState.Status.Done, end.status)
        assertEquals(9, made.toSet().size)
    }

    /** Ten files, of which [cut] takes every connection down with it. Returns what was asked for, in order. */
    private fun cutEveryTime(cut: String): List<String> {
        repeat(10) { server.file("/a/$it.jpg", date = 100L - it) }
        val asked = Collections.synchronizedList(mutableListOf<String>())
        server.before = {
            if (it.endsWith(".jpg")) asked += it
            if (it == cut) {
                server.generation++
                throw com.librestatic.lightforge.core.remotestorage.RemoteStorageException(RemoteFailure.CONNECTION)
            }
        }
        return asked
    }

    @Test
    fun aWrongPasswordStopsItAtOnce() {
        server.file("/a/1.jpg")
        var tries = 0
        val own = Ahead(quick { tries++; throw com.librestatic.lightforge.core.remotestorage.RemoteStorageException(RemoteFailure.AUTHENTICATION) })
        own.ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        assertEquals(RemoteLoadAheadState.Status.Paused, own.ahead.finish().status)
        own.ahead.changed()
        Thread.sleep(200)
        assertEquals(1, tries)
    }

    // After the folder is closed

    private fun album() {
        repeat(3) { server.file("/a/$it.jpg") }
        repeat(60) { server.file("/a/b/$it.jpg") }
        repeat(10) { server.file("/z/$it.jpg") }
        server.before = { if (it.endsWith(".jpg")) Thread.sleep(5) }
    }

    @Test
    fun theFolderOpenedLastGoesFirstAndTheOneBeforeGoesOnWhereItWas() {
        album()
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(10) }
        own.ahead.enter("s", RemotePath.parse("/z"), levels = 1)
        val before = made.size
        until { own.ahead.state.value!!.folder == RemotePath.parse("/a") }
        assertTrue("the other one was finished first", made.count { it.startsWith("/z") } == 10 && made.size <= before + 14)
        assertTrue("it does not count from nothing", own.ahead.state.value!!.done >= 8)
        val end = own.ahead.finish()
        assertEquals(63, end.done)
        assertEquals("nothing twice", 73, made.toSet().size)
        assertTrue("only the ones that were half done: ${made.size}", made.size <= 75)
    }

    @Test
    fun aFolderInsideOneThatIsWaitingGoesFirstAndIsNotDoneTwice() {
        album()
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a/b"), levels = 1)
        until { own.made(5) }
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        runBlocking { own.ahead.awaitDone("s", RemotePath.parse("/a/b")) }
        assertTrue("it is part of the other", own.ahead.state.value!!.folder == RemotePath.parse("/a"))
        assertEquals(63, own.ahead.finish().done)
        assertEquals(63, made.toSet().size)
    }

    @Test
    fun openingManyFoldersDoesNotGrowWithoutEnd() {
        repeat(60) { server.file("/m/$it/1.jpg") }
        val saved = folder.newFolder()
        val own = Ahead(saved = saved)
        repeat(60) { own.ahead.enter("s", RemotePath.parse("/m/$it"), levels = 1) }
        until { !saved.resolve("ahead").exists() && own.ahead.state.value!!.status == RemoteLoadAheadState.Status.Done }
        assertTrue("${made.size}", made.toSet().size in 20..40)
        assertTrue(server.connections.get() <= 2)
    }

    @Test
    fun turnedOffOrWithoutItsAlbumItStopsForGood() {
        album()
        var wanted = true
        val saved = folder.newFolder()
        val own = Ahead(saved = saved, wanted = { wanted })
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(5) }
        wanted = false
        own.ahead.changed()
        Thread.sleep(50)
        val then = made.size
        Thread.sleep(200)
        assertEquals(then, made.size)
        assertNull(own.ahead.state.value)
        wanted = true
        own.ahead.changed()
        Thread.sleep(100)
        assertEquals(then, made.size)
        until { !saved.resolve("ahead").exists() }
    }

    @Test
    fun fewerLevelsAreEnoughFromThenOn() {
        album()
        var levels = RemoteAlbumSettings.NoLevelLimit
        val own = Ahead(levels = { levels })
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(10) }
        levels = 1
        own.ahead.changed()
        assertEquals(RemoteLoadAheadState.Status.Done, own.ahead.finish().status)
        assertTrue("${made.size}", made.size < 20)
    }

    @Test
    fun anotherNetworkMakesItWaitAndComingBackGoesOn() {
        album()
        val own = Ahead()
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(5) }
        allowed = false
        own.ahead.changed()
        assertEquals(RemoteLoadAheadState.Status.Paused, own.ahead.finish().status)
        allowed = true
        own.ahead.changed()
        until { own.ahead.state.value!!.status == RemoteLoadAheadState.Status.Done }
        assertEquals(63, made.toSet().size)
    }

    @Test
    fun whatIsPlayedGoesBefore() {
        album()
        val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
        val own = Ahead(busy = busy)
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(5) }
        busy.value = true
        Thread.sleep(50)
        val then = made.size
        Thread.sleep(150)
        assertEquals(then, made.size)
        busy.value = false
        assertEquals(63, own.ahead.finish().done)
    }

    @Test
    fun itGoesOnTheNextTimeThatTheAppIsOpened() {
        album()
        val saved = folder.newFolder()
        val closed = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val own = Ahead(saved = saved, on = closed)
        own.ahead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        until { own.made(10) && saved.resolve("ahead").exists() }
        closed.cancel()
        Thread.sleep(100)
        val then = made.size
        server.lists.clear()

        val again = Ahead(saved = saved)
        again.ahead.resume()
        assertEquals(63, again.ahead.finish().done)
        assertEquals("what was saved is only checked", 63, made.toSet().size)
        assertTrue("${made.size} $then", made.size <= 65)
        assertEquals("folders read a moment ago are not listed again", emptyList<String>(), server.lists.toList())
        until { !saved.resolve("ahead").exists() }
    }

    @Test
    fun withoutALevelLimitItGoesPastTheOldMaximumAndStopsAtTheLastFolderAllowed() {
        var path = "/a"
        repeat(12) {
            server.file("$path/$it.jpg", byteArrayOf(it.toByte()), date = it + 1L)
            path += "/n$it"
        }
        val all = loadAhead()
        all.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        assertEquals(12, all.finish().done)

        val deep = loadAhead(limits = RemoteLibrary.Limits(depth = 8))
        deep.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        assertEquals("/a is the first of eight", 8, deep.finish().done)

        val folders = loadAhead(limits = RemoteLibrary.Limits(folders = 5))
        folders.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        assertEquals(5, folders.finish().done)

        val files = loadAhead(limits = RemoteLibrary.Limits(files = 3))
        files.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        assertEquals(3, files.finish().done)
    }

    @Test
    fun aFolderThatHoldsItselfEnds() {
        repeat(4) { server.file("/a/$it.jpg", date = it + 1L) }
        server.entries["/a/again"] = null
        server.links["/a/again"] = "/a"
        val loadAhead = loadAhead()
        loadAhead.enter("s", RemotePath.parse("/a"), RemoteAlbumSettings.NoLevelLimit)
        assertEquals(4, loadAhead.finish().total)
        assertTrue(server.lists.size <= 3)
    }

    @Test
    fun itDoesNotStartWhileThePhoneIsAlmostFull() {
        server.file("/a/1.jpg")
        val full = RemoteCache(null, freeBytes = { 900_000_000 })
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        val thumbnails = RemoteThumbnails(sessions, RemoteThumbnailStore(folder.newFolder(), full), maker)
        val loadAhead = RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { allowed }, cache = full)
        loadAhead.enter("s", RemotePath.parse("/a"), levels = 1)
        assertNull(loadAhead.state.value)
        assertEquals(emptyList<String>(), made)
    }

    @Test
    fun aHotPhoneWorksWithTwoAndGoesOnWithAllWhenItCools() {
        repeat(300) { server.file("/a/$it.jpg", ByteArray(300_000)) }
        val sessions = quick()
        val cache = RemoteCache(1_000_000_000).also { it.measure() }
        val now = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        val counted =
            object : RemoteThumbnailMaker by maker {
                override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                    most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                    Thread.sleep(5)
                    now.decrementAndGet()
                    made += ref.path.toString()
                    return RemoteThumbnail(ByteArray(10), full = true)
                }
            }
        val thumbnails = RemoteThumbnails(sessions, RemoteThumbnailStore(folder.newFolder(), cache), counted)
        val pace = RemotePace(12)
        val ahead =
            RemoteLoadAhead(
                scope, Dispatchers.IO, RemoteFolders(sessions, RemoteFolderCache(folder.newFolder())), thumbnails, { true },
                workers = 12, pace = pace.workers, cache = cache,
            )
        pace.heat(android.os.PowerManager.THERMAL_STATUS_MODERATE)
        ahead.enter("s", RemotePath.parse("/a"), levels = 1)
        until { made.size >= 40 }
        assertEquals("hot", 2, most.get())
        pace.heat(android.os.PowerManager.THERMAL_STATUS_NONE)
        until { made.size >= 100 }
        assertTrue("cool: ${most.get()}", most.get() > 2)
        pace.saving(true)
        // The ones under way end first.
        Thread.sleep(60)
        most.set(0)
        // The ones that wait do not keep it from ending.
        assertEquals(300, ahead.finish().done)
        assertTrue("saving battery: ${most.get()}", most.get() <= 2)
        assertEquals("each one once", 300, made.toSet().size)
    }
}
