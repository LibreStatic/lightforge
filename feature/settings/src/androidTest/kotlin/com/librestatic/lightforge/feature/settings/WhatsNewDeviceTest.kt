package com.librestatic.lightforge.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WhatsNewDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun click(id: Int) {
        compose.onNodeWithText(context.getString(id)).performScrollTo().performClick()
    }

    @Test fun skipOnlyDismissesThisEdition() {
        var result: Boolean? = null
        compose.setContent { LightforgeTheme { WhatsNewDialog { result = it } } }
        click(R.string.news_skip)
        compose.runOnIdle { assertEquals(false, result) }
    }

    @Test fun optOutSurvivesNavigationAndLastFixIsReachable() {
        var result: Boolean? = null
        compose.setContent { LightforgeTheme(darkTheme = true) { WhatsNewDialog { result = it } } }
        compose.onNodeWithTag("release-never").performClick()
        click(R.string.news_next)
        click(R.string.news_back)
        compose.onNodeWithTag("release-never").assertIsOn()
        // Back on the first page: one Next for each later highlight, then the button that opens the fixes.
        repeat(Highlight.entries.size - 1) { click(R.string.news_next) }
        click(R.string.news_fixes_action)
        compose.onNodeWithText(context.getString(Highlight.entries.last().title)).assertDoesNotExist()
        val groups = listOf(R.array.news_fixes_library, R.array.news_fixes_photo, R.array.news_fixes_video,
            R.array.news_fixes_viewer, R.array.news_fixes_large).map(context.resources::getStringArray)
        val total = groups.sumOf { it.size }
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.news_total, total, total)).assertIsDisplayed()
        val first = compose.onNodeWithText(groups.first().first())
        val last = compose.onNodeWithText(groups.last().last())
        first.assertIsDisplayed()
        last.assertDoesNotExist()
        click(R.string.news_group_library)
        first.assertDoesNotExist()
        click(R.string.news_group_large)
        last.performScrollTo().assertIsDisplayed()
        click(R.string.news_group_library)
        first.performScrollTo().assertIsDisplayed()
        last.performScrollTo().assertIsDisplayed()
        click(R.string.news_done)
        compose.runOnIdle { assertEquals(true, result) }
    }
}
