package com.librestatic.lightforge

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class ExternalVideoAccessBarDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowBarWrapsLargeTitleAndKeepsBackAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var backs = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                LightforgeTheme {
                    ExternalVideoAccessContent(
                        onBack = { backs++ },
                        onRetry = {},
                        modifier = Modifier.width(360.dp),
                    )
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(context.getString(R.string.external_video_access_title)))
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNode(hasTestTag("external-video-access-back")).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }
}
