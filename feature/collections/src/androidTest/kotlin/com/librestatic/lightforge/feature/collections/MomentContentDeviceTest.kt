package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MomentContentDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aMemoryShowsItsCoverPlayAndPhotosWithTheRestInTheMenu() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val moment = MomentEntity(
            momentId = "moment-ui",
            origin = "heuristic",
            state = "SUGGESTED",
            algorithmVersion = "moments-v1",
            startMillis = 1_700_000_000_000,
            endMillis = 1_700_086_400_000,
            title = "Weekend trip",
            titleMode = "generated",
            isUserEdited = false,
            createdAtMillis = 1_700_000_000_000,
            updatedAtMillis = 1_700_000_000_000,
        )
        val members = (0 until 3).map { ordinal ->
            MomentMemberUi(
                member = MomentMemberEntity(
                    momentId = moment.momentId,
                    ordinal = ordinal,
                    volumeName = "external_primary",
                    mediaStoreId = ordinal.toLong() + 1,
                    generationModifiedAtSelection = 1,
                    origin = "heuristic",
                    score = 1f,
                ),
                key = MediaKey("external_primary", ordinal.toLong() + 1),
            )
        }

        var edits = 0
        var saves = 0
        compose.setContent {
            LightforgeTheme(darkTheme = false) {
                MomentContent(
                    moment = moment,
                    members = members,
                    thumbnailLoader = null,
                    dateLabel = "Nov 14–15, 2023",
                    onBack = {},
                    onEdit = { edits++ },
                    onSave = { saves++ },
                    onDelete = {},
                    onMakeVideo = {},
                    onMemoryControls = {},
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                )
            }
        }

        compose.onNode(hasText("Weekend trip")).assertIsDisplayed()
        compose.onNodeWithTag("moment-play").assertIsDisplayed()
        // Only a suggestion offers to be saved.
        compose.onNodeWithTag("moment-save").performClick()
        assertEquals(1, saves)
        compose.onNodeWithTag("moment-list").performScrollToNode(hasTestTag("moment-photo-2"))
        compose.onNodeWithTag("moment-photo-2").assertExists()
        compose.onNodeWithTag("moment-edit").performClick()
        assertEquals(1, edits)
        compose.onNodeWithTag("moment-more").performClick()
        listOf("moment-menu-edit", "moment-make-video", "moment-memory-controls", "moment-delete").forEach {
            compose.onNodeWithTag(it).assertIsDisplayed().assertIsEnabled()
        }
        compose.onNodeWithTag("moment-delete").performClick()
        compose.onNodeWithText(context.getString(R.string.memory_delete_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.moment_cancel)).performClick()
        compose.onRoot().captureToImage().also { image ->
            assertTrue(image.width > 0)
            assertTrue(image.height > 0)
        }
    }
}
