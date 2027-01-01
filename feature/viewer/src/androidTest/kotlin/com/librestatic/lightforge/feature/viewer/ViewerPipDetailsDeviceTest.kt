package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.feature.viewer.pip.LocalViewerPip
import com.librestatic.lightforge.feature.viewer.pip.ViewerPipController
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ViewerPipDetailsDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sheetReturnsAfterPip() = verifyDetails(sidePanel = false)
    @Test fun panelReturnsAfterPip() = verifyDetails(sidePanel = true)

    private fun verifyDetails(sidePanel: Boolean) {
        val pip = ViewerPipController()
        var disposals = 0
        compose.setContent {
            LightforgeTheme {
                CompositionLocalProvider(LocalViewerPip provides pip) {
                    ViewerDetailsScaffold(
                        open = true,
                        onOpen = {},
                        onClose = { error("PiP must not dismiss Details") },
                        sidePanel = sidePanel,
                        state = rememberViewerDetailsState(),
                        viewer = {
                            DisposableEffect(Unit) { onDispose { disposals++ } }
                            Box(Modifier.fillMaxSize().testTag("video"))
                        },
                        details = { Text("Details", Modifier.testTag("details")) },
                    )
                }
            }
        }
        compose.onNodeWithTag("details").assertIsDisplayed()
        compose.runOnIdle { pip.setInPip(true) }
        compose.onNodeWithTag("details").assertDoesNotExist()
        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot,
            compose.onNodeWithTag("video").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { pip.setInPip(false) }
        compose.onNodeWithTag("details").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, disposals) }
    }
}
