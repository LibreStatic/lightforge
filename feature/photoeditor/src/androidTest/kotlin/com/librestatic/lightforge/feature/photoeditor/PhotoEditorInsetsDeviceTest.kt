package com.librestatic.lightforge.feature.photoeditor

import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.core.designsystem.InMemoryMediaEditorLayoutStore
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The editor in an edge-to-edge window with real system bars and keyboard, the way the app hosts it. */
@RunWith(AndroidJUnit4::class)
class PhotoEditorInsetsDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun insets(type: Int) = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)!!.getInsets(type)

    private fun bounds(tag: String): Rect = compose.onNode(hasTestTag(tag)).fetchSemanticsNode().layoutInfo.coordinates.boundsInWindow()

    private fun showEditor(preview: Bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)) {
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            compose.activity.setContent {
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
        }
        compose.waitForIdle()
    }

    @Test
    fun thePhotoTakesTheWholeWindowAndTheControlsStayOutOfTheSystemBars() {
        showEditor()
        val decor = compose.activity.window.decorView
        val bars = insets(WindowInsetsCompat.Type.systemBars())
        assertTrue("This check needs a visible status bar", bars.top > 0)
        assertEquals(Rect(0f, 0f, decor.width.toFloat(), decor.height.toFloat()), bounds("photo-editor-preview"))
        val density = compose.activity.resources.displayMetrics.density
        val cancel = bounds("media-editor-cancel")
        // Below the status bar, once: not pushed down by a second inset.
        assertTrue("$cancel, bars $bars", cancel.top >= bars.top && cancel.bottom <= bars.top + 64 * density + 1)
        assertTrue(bounds("photo-tools-fold").bottom <= decor.height - bars.bottom)
    }

    @Test
    fun theSearchFieldStaysAboveTheKeyboard() {
        showEditor()
        compose.onNode(hasTestTag("photo-tool-search")).performClick()
        compose.waitUntil(10_000) { insets(WindowInsetsCompat.Type.ime()).bottom > 0 }
        Thread.sleep(700)
        compose.waitForIdle()
        val field = compose.onNode(hasTestTag("photo-tool-search-field")).fetchSemanticsNode()
        val screenTop = field.layoutInfo.coordinates.positionOnScreen().y
        val height = compose.activity.window.decorView.height
        val keyboard = insets(WindowInsetsCompat.Type.ime()).bottom
        val strip = bounds("photo-tool-search")
        assertEquals("The window must not be shifted", bounds("photo-tool-search-field").top, screenTop, 1f)
        assertTrue("field=$screenTop height=${field.size.height} keyboard=$keyboard", screenTop > 0 && screenTop + field.size.height <= height - keyboard)
        assertTrue("strip=$strip keyboard=$keyboard", strip.bottom <= height - keyboard)
    }

    @Test
    fun aWhitePhotoUnderTheStatusBarLeavesTheLightIconsReadable() {
        showEditor(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) })
        compose.onNode(hasTestTag("photo-editor-fill-toggle")).performClick()
        compose.waitForIdle()
        Thread.sleep(500)
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val bar = insets(WindowInsetsCompat.Type.statusBars()).top
        // A column between the clock and the camera or the icons, and one well below the bar as a control.
        val behindIcons = screen.getPixel((screen.width * 0.4f).toInt(), bar / 2)
        val contrast = ColorUtils.calculateContrast(android.graphics.Color.WHITE, behindIcons)
        assertTrue("contrast $contrast on ${Integer.toHexString(behindIcons)}", contrast >= 4.5)
        assertEquals(android.graphics.Color.WHITE, screen.getPixel((screen.width * 0.6f).toInt(), screen.height * 3 / 5))
    }

    @Test
    fun theBarIconsAreLightInTheEditorAndTheThemesOwnEverywhereElse() {
        var screen by mutableStateOf("timeline")
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            compose.activity.setContent {
                LightforgeTheme(darkTheme = false) {
                    PhotoEditorSystemBars(active = screen == "editor")
                    AnimatedContent(screen, label = "screens", transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) }) { shown ->
                        if (shown == "viewer") RestoringViewer()
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        fun assertDarkIcons(expected: Boolean) {
            compose.waitForIdle()
            compose.runOnUiThread {
                val window = compose.activity.window
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                assertEquals("status bar on $screen", expected, bars.isAppearanceLightStatusBars)
                assertEquals("navigation bar on $screen", expected, bars.isAppearanceLightNavigationBars)
            }
        }
        assertDarkIcons(true)
        for ((next, dark) in listOf("viewer" to false, "editor" to false, "viewer" to false, "timeline" to true, "editor" to false, "timeline" to true)) {
            compose.runOnUiThread { screen = next }
            assertDarkIcons(dark)
        }
    }

    /** What the photo viewer does with the icons: light while it is there, then what it found. */
    @Composable
    private fun RestoringViewer() {
        DisposableEffect(Unit) {
            val window = compose.activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val found = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
            onDispose {
                bars.isAppearanceLightStatusBars = found.first
                bars.isAppearanceLightNavigationBars = found.second
            }
        }
    }
}
