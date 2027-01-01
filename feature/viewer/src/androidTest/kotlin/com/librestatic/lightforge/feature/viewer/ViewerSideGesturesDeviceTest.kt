package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.SurfaceView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.LayoutDirection
import androidx.media3.common.Effect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Taps at the sides, zoom with one finger and the other gestures that came with them. */
@RunWith(AndroidJUnit4::class)
class ViewerSideGesturesDeviceTest {
    @get:Rule val compose = createComposeRule()

    private val thumbnails = ThumbnailLoader(
        source = ThumbnailSource { request, _ -> Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888) },
        maxCacheBytes = 2L * 1_024 * 1_024,
        threadCount = 1,
    )
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private var current by mutableStateOf<ViewerMedia?>(null)
    private var scale = 1f
    private var closed = 0

    @After fun closeLoader() = thumbnails.close()

    @Test fun aTapAtASideChangesTheItemAndLeavesTheControlsAsTheyAre() {
        show(photos(3))
        tapAt(0.96f)
        waitForItem(2)
        assertTrue(controlsVisible())

        tapAt(0.5f)
        waitForControls(false)
        tapAt(0.96f)
        waitForItem(3)
        assertTrue(!controlsVisible())

        // Nothing after the last one: only the hint.
        tapAt(0.96f)
        compose.waitUntil { compose.onAllNodes(hasTestTag(VIEWER_END_HINT_TEST_TAG)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(3L, shownId())
        assertTrue(!controlsVisible())

        tapAt(0.04f)
        waitForItem(2)
        assertTrue(!controlsVisible())
    }

    @Test fun quickTapsAtASideAreAllCounted() {
        show(photos(12))
        repeat(8) { tapAt(0.96f, wait = false) }
        waitForItem(9)
        compose.waitForIdle()
        assertEquals(9L, shownId())
    }

    @Test fun theSidesFollowTheReadingDirection() {
        show(photos(3), rightToLeft = true)
        tapAt(0.04f)
        waitForItem(2)
        tapAt(0.96f)
        waitForItem(1)
    }

    @Test fun aZoomedPhotoAndTheSwitchKeepTheOldTap() {
        show(photos(3))
        compose.onRoot().performTouchInput { doubleClick(center) }
        compose.waitUntil { scale > 2f }
        compose.waitForIdle()
        tapAt(0.96f)
        waitForControls(false)
        assertEquals(1L, shownId())
    }

    @Test fun withTheSwitchOffASideTapShowsAndHidesTheControls() {
        show(photos(3), GestureSettings(tapSidesToChange = false))
        tapAt(0.96f)
        waitForControls(false)
        assertEquals(1L, shownId())
    }

    @Test fun atTheSideOfAVideoTwoTapsSkipAndOneChangesTheItem() {
        val engine = FakeEngine()
        show(videos(2), controller = ready(engine))
        compose.onRoot().performTouchInput { doubleClick(Offset(width * 0.96f, height * 0.4f)) }
        compose.waitForIdle()
        assertEquals(10_000L, engine.position)
        assertEquals(1L, shownId())

        compose.mainClock.advanceTimeBy(1_500)
        Thread.sleep(800)
        tapAt(0.96f)
        waitForItem(2)
    }

    @Test fun aSecondTapThatMovesZoomsWithOneFinger() {
        show(photos(2))
        compose.onRoot().performTouchInput { tapAndDrag(center, dy = height * 0.2f) }
        compose.waitForIdle()
        assertTrue("zoom $scale", scale > 1.5f)
        assertEquals(1L, shownId())
        assertEquals(0, closed)
        // Zoomed, so a swipe moves the photo and not the pages.
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1L, shownId())

        compose.onRoot().performTouchInput { tapAndDrag(center, dy = -height * 0.35f) }
        compose.waitUntil { scale == 1f }
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeLeft() }
        waitForItem(2)
    }

    @Test fun realSizeHasItsOwnTurnOfDoubleTap() {
        show(photos(1, longSide = 1_000_000), GestureSettings(oneToOneZoom = true))
        fun doubleTap() = compose.onRoot().performTouchInput { doubleClick(center) }
        doubleTap()
        compose.waitForIdle()
        assertEquals(2.5f, scale, 0.01f)
        doubleTap()
        compose.waitForIdle()
        // So large that the limit of the zoom comes first.
        assertEquals(GestureSettings().photoMaxZoom, scale, 0.01f)
        doubleTap()
        compose.waitForIdle()
        assertEquals(1f, scale, 0.01f)
    }

    @Test fun theTimesOfAVideoSkip() {
        val engine = FakeEngine(position = 30_000L)
        show(videos(1), controller = ready(engine))
        compose.onNode(hasTestTag(VIDEO_TIME_FORWARD_TEST_TAG)).performClick()
        compose.waitForIdle()
        assertEquals(40_000L, engine.position)
        compose.onNode(hasTestTag(VIDEO_TIME_BACK_TEST_TAG)).performClick()
        compose.waitForIdle()
        assertEquals(30_000L, engine.position)
    }

    @Test fun aSidewaysDragMovesThroughTheVideoWhenChosen() {
        val engine = FakeEngine()
        show(videos(2), GestureSettings(videoDragToSeek = true), ready(engine))
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.3f, height * 0.4f), Offset(width * 0.8f, height * 0.4f), durationMillis = 600)
        }
        compose.waitForIdle()
        assertEquals(30_000.0, engine.position.toDouble(), 3_000.0)
        assertEquals(1L, shownId())
        assertEquals(listOf(true, false), engine.scrubbing.distinct())
        assertEquals(false, engine.scrubbing.last())
    }

    @Test fun aSideWithNoBrightnessClosesTheViewer() {
        show(photos(1), GestureSettings(photoBrightness = false))
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.2f, height * 0.3f), Offset(width * 0.2f, height * 0.7f), durationMillis = 250)
        }
        compose.waitUntil { closed == 1 }
    }

    private fun TouchInjectionScope.tapAndDrag(at: Offset, dy: Float) {
        click(at)
        advanceEventTime(100)
        down(at)
        repeat(20) { moveBy(Offset(0f, dy / 20)) }
        up()
    }

    private fun tapAt(fraction: Float, wait: Boolean = true) {
        compose.onRoot().performTouchInput { click(Offset(width * fraction, height * 0.4f)) }
        if (wait) compose.waitForIdle()
    }

    private fun shownId(): Long? = current?.mediaKey?.mediaStoreId

    private fun waitForItem(id: Long) {
        compose.waitUntil(5_000) { shownId() == id }
        compose.waitForIdle()
    }

    private fun controlsVisible(): Boolean =
        compose.onAllNodes(hasContentDescription(resources.getString(R.string.viewer_back))).fetchSemanticsNodes().isNotEmpty()

    private fun waitForControls(visible: Boolean) = compose.waitUntil(5_000) { controlsVisible() == visible }

    private fun show(
        items: List<ViewerMedia>,
        settings: GestureSettings = GestureSettings(),
        controller: VideoViewerController? = null,
        rightToLeft: Boolean = false,
    ) {
        current = items.first()
        val photo = PhotoLoadState.Ready(
            drawable = BitmapDrawable(resources, Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)),
            isAnimated = false,
            supportsDeepZoom = false,
            deepZoomUnavailableReason = null,
        )
        compose.setContent {
            LightforgeTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    ViewerContent(
                        media = current!!,
                        mediaItems = items,
                        photoState = photo.takeIf { controller == null },
                        videoController = controller,
                        thumbnailLoader = thumbnails,
                        isFavorite = false,
                        onBack = { closed++ },
                        onToggleFavorite = {},
                        onShare = {},
                        onShareSanitized = {},
                        onDetails = {},
                        onEdit = {},
                        onRename = {},
                        onCopy = {},
                        onMove = {},
                        onOpenWith = {},
                        onSetAs = {},
                        onPrint = {},
                        onRepairDate = {},
                        onTrash = {},
                        onSelectMedia = { current = it },
                        gestureSettings = settings,
                        onPhotoZoomChanged = { scale = it.scale },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun photos(count: Int, longSide: Int = 400) = (1L..count).map { item(it, MediaKind.Image, longSide * 3 / 4, longSide) }
    private fun videos(count: Int) = (1L..count).map { item(it, MediaKind.Video, 1_920, 1_080) }

    private fun item(id: Long, kind: MediaKind, width: Int, height: Int) = TimelineMedia(
        key = MediaKey("external_primary", id),
        kind = kind,
        generationModified = 1,
        timelineSortMillis = id,
        width = width,
        height = height,
        durationMillis = if (kind == MediaKind.Video) DURATION else 0,
    )

    private fun ready(engine: FakeEngine): VideoViewerController {
        val controller = VideoViewerController(engine)
        controller.select(Uri.parse("content://media/external/video/media/1"))
        engine.listener?.onReady(DURATION, false)
        return controller
    }

    private class FakeEngine(var position: Long = 0L) : VideoEngine {
        override var listener: VideoEngine.Listener? = null
        val scrubbing = mutableListOf<Boolean>()
        override fun setMedia(uri: Uri) = Unit
        override fun prepare() = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun setScrubbingModeEnabled(enabled: Boolean) { scrubbing += enabled }
        override fun seekTo(positionMillis: Long) { position = positionMillis }
        override fun stopAndClear() = Unit
        override fun release() = Unit
        override fun attachSurface(surfaceView: SurfaceView?) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun setRepeatEnabled(enabled: Boolean) = Unit
        override fun setVideoEffects(effects: List<Effect>) = Unit
        override fun currentPositionMillis(): Long = position
    }

    private companion object {
        const val DURATION = 60_000L
    }
}
