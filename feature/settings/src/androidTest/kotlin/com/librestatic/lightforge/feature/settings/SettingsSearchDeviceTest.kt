package com.librestatic.lightforge.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.preferences.GallerySettings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsSearchDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var settings by mutableStateOf(GallerySettings())

    private fun show() = compose.setContent {
        LightforgeTheme(darkTheme = false, dynamicColor = false) {
            RecognitionSettingsContent(
                state = FaceAnalysisUiState(),
                onEnable = {},
                onPause = {},
                onResume = {},
                onAnalyzeAll = {},
                onDelete = {},
                petCollectionsEnabled = false,
                onPetCollectionsEnabledChange = {},
                onHideDogResults = {},
                onHideCatResults = {},
                onRestorePetResults = {},
                settings = settings,
                onSettingsChange = { transform -> settings = transform(settings) },
            )
        }
    }

    @Test
    fun aSettingCanBeChangedFromTheResults() {
        show()
        compose.onNodeWithTag("settings_search").performTextInput("bucle")
        compose.onNode(hasText(context.getString(R.string.settings_loop_videos))).performClick()
        compose.waitForIdle()
        assertTrue(settings.playback.loopVideos)
    }

    @Test
    fun noResultsExplainsItAndClearingBringsTheListBack() {
        show()
        compose.onNodeWithTag("settings_search").performTextInput("zznonexistentzz")
        compose.onNodeWithTag("settings_search_empty").assertIsDisplayed()
        compose.onNodeWithTag("settings_search_clear").performClick()
        compose.onNodeWithTag("settings_playback_row").assertIsDisplayed()
    }
}
