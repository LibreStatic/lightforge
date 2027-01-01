package com.librestatic.lightforge.tools.composedriver

import com.librestatic.lightforge.feature.remotealbums.RemotePlacesPreview
import org.junit.Assert.assertEquals
import androidx.compose.foundation.layout.width
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasContentDescription
import com.librestatic.lightforge.core.designsystem.MediaTileBadges
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.librestatic.lightforge.feature.remotealbums.RemoteSwitchingListPreview
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import com.librestatic.lightforge.feature.remotealbums.RemoteEmptyAnswerPreview
import com.librestatic.lightforge.feature.remotealbums.RemoteOrderPreview
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.librestatic.lightforge.feature.remotealbums.RemoteLargeFolderPreview
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import com.librestatic.lightforge.feature.photos.ReturningHeader
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.feature.photos.FolderGrid
import com.librestatic.lightforge.feature.photos.FolderGridPlaces
import com.librestatic.lightforge.feature.photos.GridDays
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A foldable or a rotation gives the window another size while a grid is on screen. The grid is measured from inside
 * its parent, so moving it back to its photo must not measure it again there: that throws and closes the app.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1000dp-h1000dp-160dpi")
class GridResizeTest {
    /**
     * The size comes from the window, as on a device, and the effects run at once, inside the measure pass that
     * launched them. That is when it threw.
     */
    @Test
    fun aScrolledGridKeepsItsPhotoThroughManySizes() = keepsItsPhoto(days = null)

    /** With titles among them the photos are not in the same place of the grid with other columns. */
    @Test
    fun aGridWithDatesKeepsItsPhotoToo() =
        keepsItsPhoto(GridDays.of(1_000, PhotosGrouping.Day) { 1_700_000_000_000L - it / 7 * 86_400_000L })

    private fun keepsItsPhoto(days: GridDays?) =
        runAndroidComposeUiTest<ComponentActivity>(effectContext = UnconfinedTestDispatcher()) {
            val grid = LazyGridState(firstVisibleItemIndex = 200)
            val density = newTimelineDensityState()
            val places = FolderGridPlaces()
            setContent {
                FolderGrid(grid, density, tileCount = 1_000, places = places) {
                    tiles(1_000, key = { it }, media = true, days = days) { Box(Modifier.aspectRatio(1f)) }
                }
            }
            fun resize(width: Int, height: Int) {
                runOnUiThread {
                    val view = activity!!.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                    view.layoutParams = view.layoutParams.apply {
                        this.width = width
                        this.height = height
                    }
                }
                waitForIdle()
            }
            resize(411, 860)
            val photo = grid.layoutInfo.visibleItemsInfo.map { places.mediaAt(it.index) }.first { it >= 0 }
            val columns = HashSet<Int>()
            repeat(10) { round ->
                for ((width, height) in listOf(860 to 411, 790 to 820, 320 to 700, 411 to 860)) {
                    resize(width, height)
                    val seen = grid.layoutInfo.visibleItemsInfo
                    columns += seen.maxOf { it.column } + 1
                    assertTrue("round $round, $width x $height: $photo is not in ${seen.first().index}..${seen.last().index}", seen.any { places.mediaAt(it.index) == photo })
                }
            }
            assertTrue("The columns never changed: $columns", columns.size > 1)
        }

    /** With days that begin and end in the middle of a row, in a list as long as the ones of a server. */
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun aFingerGoesThroughALongGridWithDates() =
        runAndroidComposeUiTest<ComponentActivity> {
            val days = GridDays.of(6_000, PhotosGrouping.Day) { 1_766_000_000_000L - it * 17_280_000L }
            val grid = LazyGridState()
            val density = newTimelineDensityState()
            setContent {
                ReturningHeader(grid, "folder", header = { Box(Modifier.fillMaxWidth().height(180.dp)) }) { top ->
                    FolderGrid(grid, density, tileCount = 6_000, topPadding = top, scrollLabel = { null }) {
                        tiles(6_000, key = { it }, media = true, days = days) { Box(Modifier.aspectRatio(1f)) }
                    }
                }
            }
            var before = 0
            repeat(4) { round ->
                onNodeWithTag("folder-grid").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.3f, durationMillis = 400) }
                waitForIdle()
                val now = grid.firstVisibleItemIndex
                assertTrue("swipe $round: from $before to $now", now > before + 3)
                before = now
            }
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun aFingerGoesThroughALargeFolderOfAServer() =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { RemoteLargeFolderPreview() }
            onNodeWithText("Large").performClick()
            mainClock.advanceTimeBy(3_000)
            waitForIdle()
            fun first() =
                onAllNodesWithTag("remote-grid").onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            var before = first()
            repeat(4) { round ->
                onNodeWithTag("remote-grid").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.3f, durationMillis = 400) }
                waitForIdle()
                val now = first()
                assertTrue("swipe $round: from $before to $now", now > before + 100)
                before = now
            }
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun filesOfAFolderAreWhereTheyWereLeft() = comesBack(subfolders = false)

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun subfoldersOfAFolderAreWhereTheyWereLeft() = comesBack(subfolders = true)

    @Test
    fun theFileTypeGivesWayOnASliverInsteadOfBreakingInTwo() =
        runAndroidComposeUiTest<ComponentActivity> {
            var width by mutableStateOf(80.dp)
            setContent { LightforgeTheme { MediaTileBadges(isFavorite = false, displayName = "tall.png", isVideo = false, modifier = Modifier.width(width)) } }
            val badge = hasContentDescription("PNG", substring = true)
            onNode(badge).assertExists()
            // Robolectric draws one pixel per letter here, so the word is only 14 wide.
            width = 10.dp
            waitForIdle()
            onNode(badge).assertIsNotDisplayed()
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun filesAsAListAreWhereTheyWereLeft() = comesBack(subfolders = false, list = true)

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun changingBetweenGridAndListKeepsThePlaceAndTheSelection() =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { RemoteSwitchingListPreview() }
            fun settle() {
                waitForIdle()
                mainClock.advanceTimeBy(3_000)
                waitForIdle()
            }
            fun swipe() {
                onNodeWithTag("remote-grid").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.2f, durationMillis = 300) }
                settle()
            }
            /** The files in sight under the header, from the top, with their widths. */
            fun files() =
                onAllNodes(hasAnyAncestor(hasTestTag("remote-grid")) and hasClickAction()).fetchSemanticsNodes()
                    .filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("remote-media-") == true && it.boundsInRoot.top > 500f }
                    .sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left }))
                    .map { it.config[SemanticsProperties.TestTag] to it.boundsInRoot.width }
            fun toggle() {
                onNodeWithTag("remote-folder-menu").performClick()
                settle()
                onNodeWithTag("folder-file-view-list").performClick()
                settle()
            }
            settle()
            repeat(4) { swipe() }
            val inGrid = files()
            assertTrue("$inGrid", inGrid.size > 6)
            val tile = inGrid.first().second
            toggle()
            val inList = files()
            assertTrue("a list has one wide row each: $inList", inList.first().second > tile * 2)
            assertTrue("\${inGrid.first().first} is still in sight: $inList", inList.any { it.first == inGrid.first().first })
            val chosen = inList[1].first
            onNodeWithTag(chosen).performSemanticsAction(SemanticsActions.OnLongClick)
            settle()
            fun isChosen() = onNodeWithTag(chosen).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)
            assertEquals(true, isChosen())
            toggle()
            val back = files()
            assertTrue("$chosen is still in sight: $back", back.any { it.first == chosen })
            assertEquals(tile, back.first().second, 1f)
            assertEquals(true, isChosen())
            toggle()
            fun at() = onAllNodesWithTag("remote-grid").onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            var before = at()
            repeat(6) { round ->
                swipe()
                assertTrue("swipe $round of the list: from $before to \${at()}", at() > before + 100)
                before = at()
            }
        }

    /** To the same list of another folder and back, while what is in each one is found in parts. */
    private fun comesBack(subfolders: Boolean, list: Boolean = false) =
        runAndroidComposeUiTest<ComponentActivity> {
            var other by mutableStateOf(false)
            setContent { RemotePlacesPreview(other, subfolders, list) }
            fun settle() {
                // First the change itself, whose effects then wait on the clock.
                waitForIdle()
                mainClock.advanceTimeBy(5_000)
                waitForIdle()
            }
            val grid = if (subfolders) "remote-folders-grid" else "timeline_grid"
            fun swipe() {
                onNodeWithTag(grid).performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.3f, durationMillis = 400) }
                settle()
            }
            /** What is on screen and where, without the header that comes and goes over it. */
            fun seen() =
                onAllNodes(hasAnyAncestor(hasTestTag(grid)) and hasClickAction()).fetchSemanticsNodes()
                    .filter { it.boundsInRoot.top > 700f }
                    .associate { it.config.getOrNull(SemanticsProperties.ContentDescription).toString() + it.config.getOrNull(SemanticsProperties.TestTag) to it.boundsInRoot.top.toInt() }
            settle()
            val top = seen()
            repeat(4) { swipe() }
            val left = seen()
            assertTrue("$left", left.size > 5 && left != top)
            other = true
            settle()
            assertTrue("the other folder begins at its top: ${seen()} after $left", seen().isNotEmpty() && seen().keys.none { it in left })
            swipe()
            val there = seen()
            other = false
            settle()
            assertEquals(left, seen())
            other = true
            settle()
            assertEquals(there, seen())
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun theOrderOfALargeFolderArrivesWithoutMovingWhatIsInSight() =
        runAndroidComposeUiTest<ComponentActivity> {
            var arrived by mutableStateOf(false)
            setContent { RemoteOrderPreview(arrived) }
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag("remote-arriving")).fetchSemanticsNodes().isNotEmpty() }
            repeat(4) { onNodeWithTag("remote-grid").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.3f, durationMillis = 400) } }
            waitForIdle()
            fun seen() =
                onAllNodes(hasAnyAncestor(hasTestTag("remote-grid")) and hasClickAction()).fetchSemanticsNodes()
                    .filter { it.boundsInRoot.top > 300f }
                    .associate { it.config.getOrNull(SemanticsProperties.ContentDescription).toString().substringBefore(", no thumbnail").removeSuffix("]") to it.boundsInRoot.top.toInt() }
            val before = seen()
            // A finger that rests on the grid after moving it: nothing changes under it.
            onNodeWithTag("remote-grid").performTouchInput {
                down(center)
                repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(0f, -40f)) }
            }
            waitForIdle()
            val held = seen()
            assertTrue("$held", held != before && held.size > 5)
            arrived = true
            waitForIdle()
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            assertEquals(held, seen())
            onNodeWithTag("remote-grid").performTouchInput {
                advanceEventTime(500)
                up()
            }
            waitUntil(timeoutMillis = 10_000) { seen().keys != held.keys }
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            val after = seen()
            val kept = after.keys.filter { it in held }
            assertTrue("one of $held is still there: $after", kept.isNotEmpty())
            assertTrue("$held $after", kept.any { held[it] == after[it] })
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun emptyFoldersAreNeverDrawnBeforeTheAnswer() =
        runAndroidComposeUiTest<ComponentActivity> {
            var empty by mutableStateOf<Set<String>?>(null)
            mainClock.autoAdvance = false
            setContent { RemoteEmptyAnswerPreview(empty) }
            fun folders() = listOf("Full", "Nothing here").filter { onAllNodes(hasText(it, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            mainClock.advanceTimeBy(100)
            assertEquals(emptyList<String>(), folders())
            empty = setOf("Nothing here")
            repeat(5) {
                mainClock.advanceTimeByFrame()
                assertTrue("${folders()}", "Nothing here" !in folders())
            }
            assertEquals(listOf("Full"), folders())
        }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h960dp-420dpi")
    fun foldersShowWhenTheAnswerDoesNotCome() =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { RemoteEmptyAnswerPreview(null) }
            waitForIdle()
            mainClock.advanceTimeBy(1_500)
            waitForIdle()
            onAllNodes(hasText("Nothing here", substring = true))[0].assertExists()
        }
}
