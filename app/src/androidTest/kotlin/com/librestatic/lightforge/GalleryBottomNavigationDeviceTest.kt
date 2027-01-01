package com.librestatic.lightforge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryBottomNavigationDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun navigationPanelHasDestinationsCreateAndSearch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var selected by mutableStateOf(RootTab.Photos)

        compose.setContent {
            LightforgeTheme(darkTheme = false, dynamicColor = false) {
                ShellNavigationPanel(
                    section = selected,
                    expanded = true,
                    onLeft = false,
                    onSection = { selected = it },
                    onCreate = {},
                    onShowNames = {},
                )
            }
        }

        compose.onNodeWithTag("nav-photos").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("nav-collections").assertIsDisplayed()
        compose.onNodeWithTag("nav-create").assertIsDisplayed()
        compose.onNodeWithTag("nav-search").performClick().assertIsSelected()
        compose.onNodeWithTag("nav-photos").assertIsNotSelected()
        compose.onNodeWithText(context.getString(R.string.nav_ask)).assertDoesNotExist()
    }
}
