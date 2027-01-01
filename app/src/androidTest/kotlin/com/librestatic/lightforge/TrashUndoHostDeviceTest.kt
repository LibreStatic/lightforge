package com.librestatic.lightforge

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrashUndoHostDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun queuedOfferStartsOnlyWhenDisplayedAndCanBeUndone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = SnackbarHostState()
        val offers = MutableStateFlow<TrashUndoOffer?>(null)
        val target = MediaActionTarget(MediaKey("external", 1L), MediaKind.Image)
        var shown: Long? = null
        var undone: Long? = null
        compose.setContent {
            LaunchedEffect(Unit) {
                state.showSnackbar("Export", duration = SnackbarDuration.Indefinite)
            }
            TrashUndoHost(offers, state) { undone = it }
            GallerySnackbarHost(state) { shown = it }
        }
        compose.onNode(hasText("Export")).assertIsDisplayed()
        compose.runOnIdle { offers.value = TrashUndoOffer(7L, listOf(target)) }
        compose.mainClock.advanceTimeBy(TrashUndoController.DefaultWindowMillis + 1000)
        compose.runOnIdle {
            assertNull(shown)
            state.currentSnackbarData!!.dismiss()
        }
        compose.onNode(hasText(context.getString(R.string.trash_undo_action))).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(7L, shown)
            assertEquals(7L, undone)
        }
    }
}
