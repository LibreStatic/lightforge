package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The real panel and the real modifier, in short windows of several sizes and two text sizes. */
class NavigationPanelClearanceDeviceTest {
    @get:Rule val compose = createComposeRule()

    private data class Window(val width: Int, val height: Int, val fontScale: Float, val below: Int)

    @Test
    fun headerActionsAreNeverUnderThePanel() {
        val windows = listOf(640 to 360, 732 to 360, 851 to 393, 914 to 411, 800 to 479, 600 to 480)
            .flatMap { (width, height) ->
                listOf(1f, 1.3f).flatMap { scale -> listOf(0, 20, 60).map { Window(width, height, scale, it) } }
            }
        var window by mutableStateOf(windows.first())
        var panel = Rect.Zero
        compose.setContent {
            val screen = LocalContext.current.resources.displayMetrics
            val density = minOf(screen.widthPixels * 0.9f / window.width, screen.heightPixels * 0.9f / window.height)
            CompositionLocalProvider(LocalDensity provides Density(density, window.fontScale)) {
                key(window) {
                    var resting by remember { mutableStateOf<Rect?>(null) }
                    Box(Modifier.requiredSize(window.width.dp, window.height.dp)) {
                        CompositionLocalProvider(LocalNavigationPanelSpace provides NavigationPanelSpace(panel = resting)) {
                            Column(Modifier.fillMaxSize()) {
                                Spacer(Modifier.weight(1f))
                                Row(Modifier.fillMaxWidth().clearOfNavigationPanel(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Device folders", Modifier.weight(1f))
                                    TextButton(onClick = {}, Modifier.testTag("action")) { Text("See all") }
                                }
                                Spacer(Modifier.height(window.below.dp))
                            }
                        }
                        val items = listOf("Photos", "Collections", "Create").map {
                            GalleryNavItem(label = it, icon = GalleryIcons.Image, selected = false, testTag = it) {}
                        }
                        GalleryNavigationPanel(
                            items = items,
                            search = GalleryNavItem(label = "Search", icon = GalleryIcons.Image, selected = false, testTag = "Search") {},
                            expanded = false,
                            onShowNames = {},
                            inRow = window.height.dp < GalleryNavigationPanelDefaults.ShortWindowHeight,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).onGloballyPositioned {
                                resting = it.boundsInRoot()
                                panel = it.boundsInRoot()
                            },
                        )
                    }
                }
            }
        }
        windows.forEach {
            window = it
            compose.waitForIdle()
            val action = compose.onNodeWithTag("action").fetchSemanticsNode().boundsInRoot
            assertTrue("$it: $action under $panel", !action.overlaps(panel) && action.width > 0f)
        }
    }
}
