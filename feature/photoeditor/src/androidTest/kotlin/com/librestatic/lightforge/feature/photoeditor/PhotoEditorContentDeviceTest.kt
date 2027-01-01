package com.librestatic.lightforge.feature.photoeditor

import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.CompositionLocalProvider
import android.graphics.Bitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.pinch
import com.librestatic.lightforge.core.designsystem.InMemoryMediaEditorLayoutStore
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import com.librestatic.lightforge.core.editing.image.PhotoAutoEnhancementSuggestions
import com.librestatic.lightforge.core.model.AdjustKey
import com.librestatic.lightforge.core.model.ColorMixHue
import com.librestatic.lightforge.core.model.EditOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoEditorContentDeviceTest {
    @get:Rule val compose = createComposeRule()


    /** Tabs and tool carousels are lazy rows, so off-screen items must be scrolled into view first. */
    private fun scrolledTo(tag: String): SemanticsNodeInteraction {
        val target = hasTestTag(tag)
        val containers = compose.onAllNodes(hasScrollToNodeAction())
        for (index in containers.fetchSemanticsNodes().indices) {
            if (runCatching { containers[index].performScrollToNode(target) }.isSuccess) return compose.onNode(target)
        }
        // Not inside a lazy list: scroll the panel's plain vertical scroll instead.
        return compose.onNode(target).performScrollTo()
    }

    @Test
    fun copyCannotBeSavedWithoutADecodedPhoto() {
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                )
            }
        }
        compose.onNode(hasText("Save copy")).assertIsNotEnabled()
    }

    @Test
    fun filtersHistoryAndCopyActionAreExposed() {
        var applied: EditOperation.Look? = null
        var undoCount = 0
        var saveCount = 0
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    // Saving needs a decoded photo.
                    state = PhotoEditorContentState(canUndo = true, preview = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)),
                    onBack = {},
                    onSaveCopy = { saveCount++ },
                    onApply = {},
                    onUndo = { undoCount++ },
                    onRedo = {},
                    onLookPreview = { applied = it },
                )
            }
        }
        compose.onNode(hasText("Save copy")).assertIsDisplayed().performClick()
        scrolledTo("photo-editor-tab-filters").performClick()
        scrolledTo("photo-look-builtin:natural").performClick()
        compose.onNode(hasContentDescription("Undo")).performClick()
        assertEquals(1, saveCount)
        assertEquals(EditOperation.Look("builtin:natural", 1f), applied)
        assertEquals(1, undoCount)
    }

    @Test
    fun automaticLandingShowsCalculatedSuggestionsAndKeepsCropAdjacent() {
        val preview = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        val enhance = EditOperation.Tone(brightness = 0.05f, contrast = 1.1f, saturation = 1.05f)
        val dynamic = EditOperation.Tone(brightness = 0.04f, contrast = 1.25f, saturation = 1.2f)
        var selected: EditOperation.Tone? = null
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(
                        preview = preview,
                        originalPreview = preview,
                        autoEnhancementSuggestions = PhotoAutoEnhancementSuggestions(enhance, dynamic),
                    ),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onApplyAutoSuggestion = { selected = it },
                )
            }
        }

        val automaticBounds = compose.onNode(hasTestTag("photo-editor-tab-automatic")).assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val cropBounds = compose.onNode(hasTestTag("photo-editor-tab-crop")).assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        compose.onNode(hasText("Original")).assertIsDisplayed()
        compose.onNode(hasText("Enhance")).assertIsDisplayed()
        compose.onNode(hasText("Dynamic")).assertIsDisplayed()
        compose.onNode(hasTestTag("photo-editor-auto-enhance")).assertIsDisplayed().performClick()

        compose.runOnIdle {
            assertTrue("Crop must be immediately after Automatic", cropBounds.left >= automaticBounds.right)
            assertEquals(enhance, selected)
        }
    }

    @Test
    fun cropActionsRemainHorizontalOnExpandedLayouts() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 700.dp))) {
                LightforgeTheme {
                    PhotoEditorContent(
                        state = PhotoEditorContentState(),
                        onBack = {},
                        onSaveCopy = {},
                        onApply = {},
                        onUndo = {},
                        onRedo = {},
                    )
                }
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-crop")).performClick()
        val applyBounds = compose.onNode(hasText("Apply")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("Apply must not collapse into a vertical pill", applyBounds.width > applyBounds.height)
    }

    @Test
    fun sideBySideAdjustReachesEverySlider() {
        var adjust: EditOperation.Adjust? = null
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 900.dp))) {
                LightforgeTheme {
                    PhotoEditorContent(
                        state = PhotoEditorContentState(),
                        onBack = {},
                        onSaveCopy = {},
                        onApply = {},
                        onUndo = {},
                        onRedo = {},
                        onAdjustPreview = { adjust = it },
                    )
                }
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()
        scrolledTo("photo-adjust-slider-vignette")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(-40f) }
        scrolledTo("photo-colormix-blue").assertIsDisplayed()

        compose.runOnIdle { assertEquals(-0.4f, adjust!![AdjustKey.Vignette], 0.011f) }
    }

    @Test
    fun saveCopyCommitsActiveCropBeforeSaving() {
        val events = mutableListOf<String>()
        val operations = mutableListOf<EditOperation>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(preview = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)),
                    onBack = {},
                    onSaveCopy = { events += "save" },
                    onApply = {
                        operations += it
                        events += "apply"
                    },
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-crop")).assertIsDisplayed().performClick()
        compose.onNode(hasText("Save copy")).performClick()

        compose.runOnIdle {
            assertEquals(listOf("apply", "apply", "save"), events)
            assertTrue(operations[0] is EditOperation.Crop)
            assertTrue(operations[1] is EditOperation.Straighten)
        }
    }

    @Test
    fun leavingCropCommitsDraftAndGeometryActionsStayInsideCrop() {
        val operations = mutableListOf<EditOperation>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = { operations += it },
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-crop")).performClick()
        compose.onNode(hasTestTag("photo-crop-rotate")).assertIsDisplayed()
        scrolledTo("photo-crop-flip").assertIsDisplayed()
        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()

        compose.runOnIdle {
            assertTrue(operations[0] is EditOperation.Crop)
            assertTrue(operations[1] is EditOperation.Straighten)
        }
    }

    @Test
    fun backCancelsCropWithoutLeavingTheEditor() {
        var backCount = 0
        val operations = mutableListOf<EditOperation>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = { backCount++ },
                    onSaveCopy = {},
                    onApply = { operations += it },
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-crop")).performClick()
        compose.onNode(hasContentDescription("Cancel")).performClick()
        compose.runOnIdle {
            assertEquals(0, backCount)
            assertTrue(operations.isEmpty())
        }
    }

    @Test
    fun nearSquareWindowPutsTheToolsInARailOverAFullScreenPhoto() {
        val preview = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 1_000.dp))) {
                LightforgeTheme {
                    PhotoEditorContent(
                        state = PhotoEditorContentState(preview = preview, originalPreview = preview),
                        onBack = {},
                        onSaveCopy = {},
                        onApply = {},
                        onUndo = {},
                        onRedo = {},
                    )
                }
            }
        }

        fun bounds(tag: String) = compose.onNode(hasTestTag(tag)).fetchSemanticsNode().boundsInRoot
        val stage = bounds("photo-editor-preview")
        val automatic = bounds("photo-editor-tab-automatic")
        val crop = bounds("photo-editor-tab-crop")
        val options = bounds("photo-editor-options")
        assertTrue("The tools must be stacked in a rail", crop.top >= automatic.bottom)
        assertTrue("The rail must be at the end side", crop.left > stage.center.x)
        assertTrue("The options must be beside the rail", options.right <= crop.left)
        assertTrue("The photo must keep the whole window", stage.right >= crop.right)
    }

    @Test
    fun toolsFoldInTwoStepsAndComeBack() {
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-options")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Hide options")).performClick()
        compose.onNode(hasTestTag("photo-editor-options")).assertDoesNotExist()
        compose.onNode(hasTestTag("photo-editor-tab-crop")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Hide tools")).performClick()
        compose.onNode(hasTestTag("photo-editor-tab-crop")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Undo")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Show tools")).performClick()
        compose.onNode(hasTestTag("photo-editor-options")).assertIsDisplayed()
    }

    @Test
    fun choosingFillAfterAPinchGoesToItsPositionAndResetKeepsIt() {
        val preview = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(preview = preview, originalPreview = preview),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    layoutStore = InMemoryMediaEditorLayoutStore(),
                )
            }
        }
        fun pinch() = compose.onNode(hasTestTag("photo-editor-preview")).performTouchInput {
            val middle = Offset(centerX, height * 0.35f)
            pinch(middle - Offset(40f, 0f), middle - Offset(200f, 0f), middle + Offset(40f, 0f), middle + Offset(200f, 0f))
        }

        compose.onNode(hasTestTag("photo-editor-zoom-reset")).assertIsNotEnabled()
        pinch()
        compose.onNode(hasTestTag("photo-editor-zoom-reset")).assertIsEnabled()
        compose.onNode(hasTestTag("photo-editor-fill-toggle")).performClick()
        compose.onNode(hasTestTag("photo-editor-zoom-reset")).assertIsNotEnabled()
        pinch()
        compose.onNode(hasTestTag("photo-editor-zoom-reset")).performClick()
        compose.onNode(hasTestTag("photo-editor-zoom-reset")).assertIsNotEnabled()
        compose.onNode(hasTestTag("photo-editor-fill-toggle")).assertIsSelected()
    }

    @Test
    fun withoutFreeMovementThePhotoStopsAtItsEdgesInEveryToolAndTheMoreTabTurnsItBackOn() {
        val preview = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val setting = mutableStateOf(false)
        compose.setContent {
            LightforgeTheme {
                CompositionLocalProvider(LocalPhotoFreeMove provides PhotoFreeMove(setting)) {
                    PhotoEditorContent(
                        state = PhotoEditorContentState(preview = preview, originalPreview = preview),
                        onBack = {},
                        onSaveCopy = {},
                        onApply = {},
                        onUndo = {},
                        onRedo = {},
                        onOpenWith = {},
                        layoutStore = InMemoryMediaEditorLayoutStore(),
                    )
                }
            }
        }
        val description = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.photo_editor_preview_description)
        fun photoLeft(): Float {
            compose.waitForIdle()
            return compose.onNode(hasContentDescription(description)).fetchSemanticsNode().positionInRoot.x
        }
        fun drag() = compose.onNode(hasTestTag("photo-editor-preview")).performTouchInput {
            val start = Offset(width * 0.3f, height * 0.25f)
            val travel = Offset(width * 0.25f, 0f)
            val apart = Offset(120f, 0f)
            pinch(start, start + travel, start + apart, start + apart + travel)
        }
        for (tab in listOf("automatic", "adjust", "draw", "more")) {
            scrolledTo("photo-editor-tab-$tab").performClick()
            val before = photoLeft()
            drag()
            assertEquals("$tab must keep the photo at its edges", before, photoLeft(), 2f)
        }
        val before = photoLeft()
        scrolledTo("photo-editor-free-move").performClick()
        assertTrue(setting.value)
        drag()
        assertTrue(photoLeft() > before + 50f)
        // Off again: the photo comes back by itself.
        compose.onNode(hasTestTag("photo-editor-free-move")).performClick()
        assertEquals(before, photoLeft(), 2f)
    }

    @Test
    fun whileDrawingTwoFingersTakeTheCornerToTheMiddleAndOneFingerDrawsThere() {
        val preview = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        var layers by mutableStateOf(emptyList<DrawLayer>())
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(preview = preview, originalPreview = preview, drawLayers = layers),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = { if (it is EditOperation.Draw) layers = it.layers },
                    onUndo = {},
                    onRedo = {},
                    layoutStore = InMemoryMediaEditorLayoutStore(),
                )
            }
        }
        scrolledTo("photo-editor-tab-draw").performClick()
        // The options would cover the middle of the screen, where the stroke below starts.
        compose.onNode(hasContentDescription("Hide options")).performClick()
        val stage = compose.onNode(hasTestTag("photo-editor-preview"))
        // Both fingers go down and right together: the photo's top left corner moves to the middle of the screen.
        repeat(3) {
            stage.performTouchInput {
                val start = Offset(width * 0.3f, height * 0.25f)
                val travel = Offset(width * 0.4f, height * 0.2f)
                val apart = Offset(120f, 0f)
                pinch(start, start + travel, start + apart, start + apart + travel)
            }
        }
        compose.waitForIdle()
        assertTrue("Two fingers must not draw", layers.isEmpty())
        // Left of the middle there is no photo any more.
        stage.performTouchInput { swipe(Offset(width * 0.1f, height * 0.45f), Offset(width * 0.3f, height * 0.45f), 200) }
        compose.waitForIdle()
        assertTrue("Drawing must only start on the photo", layers.isEmpty())
        stage.performTouchInput { swipe(Offset(width * 0.6f, height * 0.52f), Offset(width * 0.8f, height * 0.54f), 200) }
        compose.waitForIdle()
        assertEquals(1, layers.size)
        val first = (layers.single() as DrawLayer.Stroke).points.first()
        assertTrue("The stroke must start near the top left corner: $first", first.x < 0.35f && first.y < 0.35f)
    }

    @Test
    fun theOptionsTurnSeeThroughWhileAStrokeGoesUnderThemAndComeBack() {
        val preview = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        compose.setContent {
            LightforgeTheme(darkTheme = false) {
                PhotoEditorContent(
                    state = PhotoEditorContentState(preview = preview, originalPreview = preview),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    layoutStore = InMemoryMediaEditorLayoutStore(),
                )
            }
        }
        scrolledTo("photo-editor-tab-draw").performClick()
        val options = compose.onNode(hasTestTag("photo-editor-options"))
        // How much of the red photo comes through the panel's plain start edge.
        fun redness(): Float {
            val pixels = options.captureToImage().toPixelMap()
            return pixels[12, pixels.height / 2].let { it.red - it.green }
        }
        val atRest = redness()
        val panel = options.fetchSemanticsNode().boundsInRoot
        val stage = compose.onNode(hasTestTag("photo-editor-preview"))
        stage.performTouchInput {
            down(Offset(centerX, panel.top - 300f))
            moveTo(Offset(centerX, panel.top - 150f))
            moveTo(Offset(centerX, panel.top + 60f))
        }
        val under = redness()
        stage.performTouchInput { up() }
        val after = redness()
        assertTrue("rest=$atRest under=$under", atRest < 0.15f && under > atRest + 0.3f)
        assertEquals(atRest, after, 0.02f)
    }

    @Test
    fun adjustSliderDispatchesPreviewBeforeCommit() {
        var adjust by mutableStateOf(EditOperation.Adjust(emptyMap()))
        var previewCount = 0
        var commitCount = 0
        val events = mutableListOf<String>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(adjust = adjust),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onAdjustPreview = {
                        previewCount++
                        events += "preview"
                        adjust = it
                    },
                    onAdjustChangeFinished = {
                        commitCount++
                        events += "commit"
                    },
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()
        val slider = compose.onNode(hasContentDescription("Brightness"))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }

        compose.runOnIdle {
            assertEquals(1, previewCount)
            assertEquals(1, commitCount)
            assertEquals("preview", events.first())
            assertEquals("commit", events.last())
            assertEquals(0.4f, adjust[AdjustKey.Brightness], 0.011f)
        }
    }

    @Test
    fun adjustStacksEverySliderAndShowsEditedValues() {
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(
                        adjust = EditOperation.Adjust(mapOf(AdjustKey.Contrast to 0.3f)),
                    ),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()
        compose.onNode(hasTestTag("photo-adjust-contrast")).assertDoesNotExist()
        scrolledTo("photo-adjust-slider-contrast").assertIsDisplayed()
        compose.onNode(hasTestTag("photo-adjust-slider-contrast") and hasStateDescription("+30")).assertExists()
        compose.onNode(hasTestTag("photo-adjust-slider-brightness") and hasStateDescription("0")).assertExists()
    }

    @Test
    fun verticalSwipeOverASliderScrollsTheListWithoutChangingIt() {
        val previews = mutableListOf<EditOperation.Adjust>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onAdjustPreview = { previews += it },
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()
        val slider = compose.onNode(hasTestTag("photo-adjust-slider-contrast"))
        val before = slider.fetchSemanticsNode().boundsInRoot.top
        // Start a little off the thumb, as a thumb resting on a slider while scrolling would.
        slider.performTouchInput { swipe(Offset(width * 0.8f, centerY), Offset(width * 0.8f, centerY - 600f), 300) }
        compose.waitForIdle()

        val after = slider.fetchSemanticsNode().boundsInRoot.top
        assertTrue("list must scroll: before=$before after=$after", after < before - 200f)
        assertTrue("slider must not change while scrolling: $previews", previews.isEmpty())
    }

    @Test
    fun colorMixSwatchesEditTheSelectedBand() {
        var mix: EditOperation.ColorMix? = null
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onColorMixPreview = { mix = it },
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-adjust")).performClick()
        scrolledTo("photo-colormix-blue").performClick()
        scrolledTo("photo-colormix-saturation")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }

        compose.runOnIdle {
            assertEquals(0.5f, mix!![ColorMixHue.Blue].saturation, 0.011f)
            assertTrue(mix!![ColorMixHue.Red].isNeutral)
        }
    }

    @Test
    fun toolSearchFiltersByNameAndNavigatesToTheTool() {
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-tool-search")).performClick()
        compose.onNode(hasTestTag("photo-tool-search-field")).performTextInput("vign")
        compose.onNode(hasTestTag("photo-tool-result-adjust-vignette")).assertIsDisplayed()
        compose.onNode(hasTestTag("photo-tool-result-adjust-contrast")).assertDoesNotExist()
        compose.onNode(hasTestTag("photo-tool-result-adjust-vignette")).performClick()

        compose.onNode(hasContentDescription("Vignette")).assertIsDisplayed()
        compose.onNode(hasTestTag("photo-tool-search-sheet")).assertDoesNotExist()
    }

    @Test
    fun filtersOfferNoneIntensityAndMyFiltersActions() {
        val previews = mutableListOf<EditOperation.Look?>()
        var created = 0
        var renamed: Pair<String, String>? = null
        var deleted: String? = null
        val custom = "custom:123e4567-e89b-12d3-a456-426614174000"
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(
                        look = EditOperation.Look("builtin:vivid", 0.6f),
                        customLooks = listOf(PhotoCustomLook(custom, "Sunset")),
                    ),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onLookPreview = { previews += it },
                    onCreateCustomLook = { created++ },
                    onRenameCustomLook = { id, name -> renamed = id to name },
                    onDeleteCustomLook = { deleted = it },
                )
            }
        }

        scrolledTo("photo-editor-tab-filters").performClick()
        compose.onNode(hasTestTag("photo-look-intensity")).assertIsDisplayed()
        scrolledTo("photo-look-none").performClick()
        compose.onNode(hasTestTag("photo-looks-tab-mine")).performClick()
        compose.onNode(hasTestTag("photo-look-create")).performClick()
        compose.onNode(hasTestTag("photo-look-menu-$custom")).performClick()
        compose.onNode(hasTestTag("photo-look-rename")).performClick()
        compose.onNode(hasTestTag("photo-look-name-field")).performTextReplacement("Dusk")
        compose.onNode(hasTestTag("photo-look-rename-confirm")).performClick()
        compose.onNode(hasTestTag("photo-look-menu-$custom")).performClick()
        compose.onNode(hasTestTag("photo-look-delete")).performClick()
        compose.onNode(hasTestTag("photo-look-delete-confirm")).performClick()

        compose.runOnIdle {
            assertEquals(listOf<EditOperation.Look?>(null), previews)
            assertEquals(1, created)
            assertEquals(custom to "Dusk", renamed)
            assertEquals(custom, deleted)
        }
    }

    @Test
    fun cropOffersEveryToolAndPerspectiveSlidersMoveTheCorners() {
        val operations = mutableListOf<EditOperation>()
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(preview = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = { operations += it },
                    onUndo = {},
                    onRedo = {},
                )
            }
        }

        compose.onNode(hasTestTag("photo-editor-tab-crop")).performClick()
        listOf("crop", "straighten", "rotate", "perspective", "flip").forEach {
            scrolledTo("photo-crop-$it").assertIsDisplayed()
        }
        scrolledTo("photo-crop-perspective").performClick()
        compose.onNode(hasContentDescription("Vertical"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        // Apply stays pinned below the scrolling panel even with both keystone sliders showing.
        compose.onNode(hasText("Apply")).assertIsDisplayed().performClick()

        compose.runOnIdle {
            val perspective = operations.filterIsInstance<EditOperation.Perspective>().single()
            assertTrue(perspective.corners[0].x > 0f)
            assertTrue(operations.indexOf(perspective) < operations.indexOfFirst { it is EditOperation.Crop })
        }
    }

    @Test
    fun moreTabOffersOpenWithOnlyWhenTheHostProvidesIt() {
        var opened = 0
        var withHost by mutableStateOf(false)
        compose.setContent {
            LightforgeTheme {
                PhotoEditorContent(
                    state = PhotoEditorContentState(),
                    onBack = {},
                    onSaveCopy = {},
                    onApply = {},
                    onUndo = {},
                    onRedo = {},
                    onOpenWith = if (withHost) ({ opened++ }) else null,
                )
            }
        }

        scrolledTo("photo-editor-tab-filters").assertIsDisplayed()
        compose.onNode(hasTestTag("photo-editor-tab-more")).assertDoesNotExist()
        withHost = true
        scrolledTo("photo-editor-tab-more").performClick()
        compose.onNode(hasTestTag("photo-editor-open-with")).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
