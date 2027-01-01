package com.librestatic.lightforge.tools.composedriver

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.feature.remotealbums.FakeStatistics
import com.librestatic.lightforge.feature.remotealbums.RemoteNetworkKind
import com.librestatic.lightforge.feature.remotealbums.RemoteScope
import com.librestatic.lightforge.feature.remotealbums.StatisticsPreviewHost
import com.librestatic.lightforge.feature.remotealbums.busyStatistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The statistics of a server, with made-up figures. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-w411dp-h891dp-420dpi")
class RemoteStatisticsTest {
    private val statistics: FakeStatistics = busyStatistics()
    private var closed = 0

    @Test
    fun theChooserShowsOneAlbumAndGoesBackToAll() = shown(null) {
        assertEquals(RemoteScope("home"), statistics.scopes.last())
        onNodeWithTag("statistics-choose").performClick()
        onAllNodesWithTag("statistics-folder").assertCountEquals(4)
        onAllNodes(hasText("Family") and hasClickAction()).assertCountEquals(1)[0].performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        assertEquals(RemoteScope("home", "family"), statistics.scopes.last())
        onAllNodesWithTag("statistics-folder").assertCountEquals(1)
    }

    @Test
    fun anAlbumHasNothingToChoose() = shown("trips") {
        onNodeWithTag("statistics-choose").assertDoesNotExist()
        assertTrue(statistics.scopes.all { it == RemoteScope("home", "trips") })
        onNodeWithText("1,240 of 6,000", substring = true).assertExists()
    }

    @Test
    fun resettingAsksFirstAndSaysWhichNetwork() = shown(null) {
        onNodeWithContentDescription("History").performClick()
        onNodeWithText("Mobile data", substring = true).performScrollTo().performClick()
        onNodeWithTag("statistics-reset").performScrollTo().performClick()
        onNodeWithText("“Mobile data”", substring = true).assertIsDisplayed()
        assertTrue(statistics.resets.isEmpty())
        onNodeWithText("Cancel").performClick()
        assertTrue(statistics.resets.isEmpty())
        onNodeWithTag("statistics-reset").performClick()
        onNodeWithText("Reset").performClick()
        assertEquals(listOf<RemoteNetworkKind?>(RemoteNetworkKind.Mobile), statistics.resets)
        onNodeWithText("Mobile data", substring = true).assertDoesNotExist()
    }

    @Test
    fun aDayIsChosenWithoutSeeingTheBars() = shown(null) {
        onNodeWithContentDescription("History").performClick()
        onNodeWithTag("statistics-days").performScrollTo()
        onNodeWithText("Today, so far", substring = true).assertExists()
        onNodeWithTag("statistics-days").performSemanticsAction(SemanticsActions.SetProgress) { it(4f) }
        onNodeWithText("Monday, December 28", substring = true).assertExists()
    }

    @Test
    fun theCrossCloses() = shown(null) {
        onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closed)
    }

    private fun shown(albumId: String?, test: AndroidComposeUiTest<ComponentActivity>.() -> Unit) =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { StatisticsPreviewHost(statistics, albumId) { closed++ } }
            waitForIdle()
            test()
        }
}
