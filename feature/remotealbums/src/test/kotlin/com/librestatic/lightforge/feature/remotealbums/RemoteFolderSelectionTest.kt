package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderMarkState.Chosen
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderMarkState.Not
import com.librestatic.lightforge.feature.remotealbums.RemoteFolderMarkState.Partly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteFolderSelectionTest {
    private fun path(value: String) = RemotePath.parse(value)

    private fun album(id: String, at: String, vararg out: String) =
        RemoteAlbum(id, "s", path(at), id.uppercase(), out.map(::path).toSet())

    private fun choosing(vararg saved: RemoteAlbum) = RemoteFolderSelection("s", saved.toList())

    private fun RemoteFolderSelection.tap(value: String) = toggle(path(value), path(value).name)

    private fun RemoteFolderSelection.state(value: String) = stateOf(path(value))

    @Test
    fun aChosenFolderBringsEveryFolderInside() {
        val chosen = choosing().tap("/p")
        for (inside in listOf("/p", "/p/a", "/p/a/b/c")) assertEquals(Chosen, chosen.state(inside))
        for (other in listOf("/", "/q", "/pp")) assertEquals(Not, chosen.state(other))
        assertTrue(chosen.hasChosenInside(path("/")))
        val album = chosen.albums.single()
        assertEquals(listOf("s", path("/p"), "p", emptySet<RemotePath>()), album.run { listOf(connectionId, path, name, excluded) })
        assertEquals(1, chosen.added)
    }

    @Test
    fun anAlbumCanBeTakenOutAndComesBackTheSame() {
        val start = choosing(album("a", "/p", "/p/x"), album("b", "/q"))
        assertFalse(start.hasChanges)
        val without = start.tap("/q")
        assertEquals(listOf("a"), without.albums.map { it.id })
        assertEquals(listOf(0, 1, 0), without.run { listOf(added, removed, changed) })
        assertTrue(without.willBeRemoved(path("/q")))
        assertFalse(without.tap("/q").hasChanges)
        // The whole circle of one with something left out ends where it began.
        assertFalse(start.tap("/p").tap("/p").tap("/p").hasChanges)
    }

    @Test
    fun aFolderInsideIsLeftOutAndBroughtBack() {
        val start = choosing(album("a", "/p"))
        val without = start.tap("/p/x")
        assertEquals(setOf(path("/p/x")), without.albums.single().excluded)
        assertEquals(listOf(Partly, Not, Not, Chosen), listOf("/p", "/p/x", "/p/x/y", "/p/z").map { without.state(it) })
        assertEquals(1, without.changed)
        assertEquals("A", without.leftOutOf(path("/p/x"))?.name)
        assertFalse(without.tap("/p/x").hasChanges)
        // A tap on the whole folder brings everything back, and only the next one takes it out.
        assertEquals(Chosen, without.tap("/p").state("/p/x"))
        assertEquals(emptyList<RemoteAlbum>(), without.tap("/p").tap("/p").albums)
    }

    @Test
    fun leavingOutAFolderMakesUpForTheOnesInside() {
        val deep = choosing(album("a", "/p")).tap("/p/x/y")
        assertEquals(listOf(Partly, Partly), listOf("/p", "/p/x").map { deep.state(it) })
        val whole = deep.tap("/p/x").tap("/p/x")
        assertEquals(setOf(path("/p/x")), whole.albums.single().excluded)
    }

    /** Otherwise the box would stay checked, because the folder above still brings it. */
    @Test
    fun anAlbumInsideAnotherIsAlsoLeftOutOfTheOther() {
        val next = choosing(album("a", "/p"), album("b", "/p/x")).tap("/p/x")
        assertEquals(listOf("a"), next.albums.map { it.id })
        assertEquals(setOf(path("/p/x")), next.albums.single().excluded)
        assertEquals(Not, next.state("/p/x"))
        assertFalse(next.tap("/p/x").hasChanges)
    }

    @Test
    fun aFolderInsideOneThatWasLeftOutIsAnAlbumOfItsOwn() {
        val next = choosing(album("a", "/p", "/p/x")).tap("/p/x/y")
        assertEquals(listOf(path("/p"), path("/p/x/y")), next.albums.map { it.path })
        assertEquals(listOf(Not, Chosen, Chosen), listOf("/p/x", "/p/x/y", "/p/x/y/z").map { next.state(it) })
        assertEquals(setOf(path("/p/x")), next.albums.first().excluded)
        // Taking out the one around it does not touch it.
        assertEquals(listOf(path("/p/x/y")), next.tap("/p").tap("/p").albums.map { it.path })
    }

    /** What was left out of an album is not brought back by a tap on a folder around it. */
    @Test
    fun aTapOnAFolderAroundAnAlbumKeepsWhatThatOneLeavesOut() {
        val start = choosing(album("a", "/p", "/p/x"), album("b", "/p/b", "/p/b/z"))
        val whole = start.tap("/p")
        assertEquals(listOf(Chosen, Chosen, Partly, Not), listOf("/p", "/p/x", "/p/b", "/p/b/z").map { whole.state(it) })
        assertEquals(setOf(path("/p/b/z")), whole.albums.last().excluded)
        assertFalse(whole.tap("/p").tap("/p").hasChanges)
        val around = choosing(album("b", "/p/b", "/p/b/z")).tap("/p")
        assertEquals(listOf(Chosen, Not), listOf("/p", "/p/b/z").map { around.state(it) })
    }

    @Test
    fun aTapAlwaysChangesWhatIsSeen() {
        val paths = listOf("/", "/p", "/p/x", "/p/x/y", "/p/x/y/z", "/q")
        var seen = listOf(choosing(album("a", "/p", "/p/x"), album("b", "/p/x/y")))
        repeat(3) {
            seen =
                seen.flatMap { before ->
                    paths.map { path ->
                        before.tap(path).also { after ->
                            assertTrue("$path in ${before.albums}", before.state(path) != after.state(path))
                            for (album in after.albums) assertTrue(album.excluded.all { it != album.path && album.path.contains(it) })
                        }
                    }
                }
        }
    }

    @Test
    fun savingKeepsTheOtherServersAndTheOrder() {
        val other = RemoteAlbum("o", "t", path("/p"), "Other", setOf(path("/p/x")))
        val set = mapOf("s" to RemoteServerOverrides(levels = 1), "t" to RemoteServerOverrides(levels = 2))
        val data = RemoteAlbumsData(listOf(album("a", "/p"), other, album("b", "/q")), overrides = set)
        val next = choosing(album("a", "/p"), album("b", "/q")).tap("/p").tap("/n")
        val saved = data.withAlbumsOf("s", next.albums)
        assertEquals(listOf("o", "b", next.albumAt(path("/n"))!!.id), saved.albums.map { it.id })
        assertEquals(set, saved.overrides)
        assertEquals(RemoteAlbumsData(listOf(other), overrides = set), data.withAlbumsOf("s", emptyList()))
        assertEquals(RemoteAlbumsData(listOf(other), overrides = set - "s"), data.withoutServer("s"))
    }

    @Test
    fun addingAnAlbumAgainFindsTheServerAsItWasSeen() {
        val set = mapOf("s" to RemoteServerOverrides(showHidden = true, levels = 1, allowChanges = true))
        val data = RemoteAlbumsData(listOf(album("a", "/p")), overrides = set)
        // The folder was gone, so its album was taken away and added again later.
        for (without in listOf(data.withAlbumsOf("s", emptyList()), data.withoutAlbum("a"))) {
            val again = without.withAlbums(listOf(album("n", "/p"))).settingsFor("s")
            assertTrue(again.showHidden)
            assertEquals(1, again.levels)
            assertFalse("changing files is allowed anew each time", again.allowChanges)
        }
    }

    @Test
    fun hiddenFoldersHaveOneValueForEachServer() {
        val off = RemoteAlbumsData(listOf(album("a", "/p")))
        val on = off.showingHidden("s", true)
        assertTrue(on.settingsFor("s").showHidden)
        assertFalse("another server keeps the general one", on.settingsFor("t").showHidden)
        assertEquals(off, on.showingHidden("s", false))
        val general = off.copy(settings = off.settings.copy(showHidden = true))
        assertFalse(general.showingHidden("s", false).settingsFor("s").showHidden)
        // Another setting of the server does not touch it.
        assertTrue(on.withOverrides("s") { it.copy(levels = 2) }.settingsFor("s").showHidden)
    }

    @Test
    fun takingAnAlbumAwayNeverShowsWhatItLeftOut() {
        val data = RemoteAlbumsData(listOf(album("a", "/p"), album("b", "/p/x", "/p/x/private")))
        assertFalse(data.shows("s", path("/p/x/private/deep")))
        val next = data.withoutAlbum("b")
        assertEquals(setOf(path("/p/x/private")), next.albums.single().excluded)
        assertFalse(next.shows("s", path("/p/x/private/deep")))
        assertTrue(next.shows("s", path("/p/x")))
    }

    @Test
    fun aRenamedFolderTakesWhatWasLeftOutWithIt() {
        val data = RemoteAlbumsData(listOf(album("a", "/p", "/p/x/private"), RemoteAlbum("o", "t", path("/p/x"), "Other")))
        val next = data.withFolderRenamed("s", path("/p/x"), path("/p/new"))
        assertEquals(setOf(path("/p/new/private")), next.leftOut("s"))
        assertEquals(listOf(path("/p"), path("/p/x")), next.albums.map { it.path })
        assertEquals(listOf(path("/q")), data.withFolderRenamed("s", path("/p"), path("/q")).albums.map { it.path }.take(1))
    }

    @Test
    fun whatIsChosenIsListedFirstOnceTheFolderIsReadAgain() {
        val names = listOf("Trip 10", "beach", "Trip 2", "Árbol", "Work", "cats", "Zoo")
        val listed = names.map { RemoteFolderChoice(it) }.sortedWith(compareBy(NaturalNames) { it.name })
        fun RemoteFolderSelection.at(parent: String) = chosenFirst(path(parent), listed)
        fun List<RemoteFolderChoice>.names() = map { it.name }
        assertEquals("nothing is chosen", listed, choosing().at("/p"))
        // "beach" has a folder left out, so it is chosen in part; "Work" only has a chosen folder inside.
        val start = choosing(album("t", "/p/Trip 10"), album("u", "/p/Trip 2"), album("b", "/p/beach", "/p/beach/x"), album("w", "/p/Work/in"))
        val opened = start.at("/p")
        assertEquals(listOf("beach", "Trip 2", "Trip 10", "Árbol", "cats", "Work", "Zoo"), opened.names())

        // The rows on screen are the ones of when it was opened; only reading it again puts "Zoo" and "Trip 10" in their group.
        val after = start.tap("/p/Zoo").tap("/p/Trip 10")
        assertEquals(listOf("beach", "Trip 2", "Trip 10", "Árbol", "cats", "Work", "Zoo"), opened.names())
        assertEquals(listOf("beach", "Trip 2", "Zoo", "Árbol", "cats", "Trip 10", "Work"), after.at("/p").names())

        // Inside a chosen folder everything is chosen but what was left out.
        val inside = choosing(album("a", "/p", "/p/beach", "/p/Zoo")).at("/p")
        assertEquals(listOf("Árbol", "cats", "Trip 2", "Trip 10", "Work", "beach", "Zoo"), inside.names())
    }

    @Test
    fun aFolderTickedBeforeGoingIntoAnotherIsInTheFirstGroupOnTheWayBack() {
        val listed = listOf("a", "b", "c").map { RemoteFolderChoice(it) }
        val ticked = choosing().tap("/p/c")
        // Into "/p/b", where another one is ticked, and up again; nothing was saved.
        assertEquals(listed, ticked.chosenFirst(path("/p/b"), listed))
        val further = ticked.tap("/p/b/c")
        assertEquals(listOf("c", "a", "b"), further.chosenFirst(path("/p"), listed).map { it.name })
        assertEquals(listOf("c", "a", "b"), further.chosenFirst(path("/p/b"), listed).map { it.name })
    }

    @Test
    fun screensOfFoldersThatAreGoneAreLeft() {
        val data = RemoteAlbumsData(listOf(album("a", "/p", "/p/x")))
        fun folder(value: String, server: String = "s") = RemoteScreen.Folder(server, path(value))
        val settings = RemoteScreen.ServerSettings("s")
        assertEquals(
            listOf(folder("/p"), folder("/p/z"), folder("/p/x", "t"), settings),
            listOf(folder("/p"), folder("/p/x"), folder("/p/z"), folder("/p/x", "t"), settings).within(data, "s"),
        )
        val all = RemoteScreen.AllFiles("s", path("/p"))
        assertEquals(listOf(all), listOf(all, RemoteScreen.AllFiles("s", path("/p/x"))).within(data, "s"))
        assertEquals(listOf(settings), listOf(all, settings).within(RemoteAlbumsData(), "s"))
    }
}
