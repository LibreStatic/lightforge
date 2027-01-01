package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoScrubberRowDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun loopMarkersDoNotMakeTheSeekRowTaller() {
        var loop by mutableStateOf(AbLoop.None)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    VideoScrubberRow(
                        positionMillis = 1_000,
                        durationMillis = 47_000,
                        abLoop = loop,
                        onScrub = {},
                        onScrubFinished = {},
                        muteButton = {},
                        modifier = Modifier.testTag("row"),
                    )
                }
            }
        }
        val before = compose.onNodeWithTag("row").getUnclippedBoundsInRoot().height
        compose.runOnIdle { loop = AbLoop(7_000, 14_000) }
        assertEquals(before.value, compose.onNodeWithTag("row").getUnclippedBoundsInRoot().height.value, 0.5f)
    }
}
