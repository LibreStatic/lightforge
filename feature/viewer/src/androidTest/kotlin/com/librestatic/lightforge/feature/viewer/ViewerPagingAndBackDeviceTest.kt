package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Swipes come from outside the app, as the person's do: the system takes its share of them first. */
@RunWith(AndroidJUnit4::class)
class ViewerPagingAndBackDeviceTest {
    // In real time: the clock of a compose rule stands still while the swipes come from outside.
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)

    private val thumbnails = ThumbnailLoader(
        source = ThumbnailSource { request, _ ->
            Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888)
        },
        maxCacheBytes = 2L * 1_024 * 1_024,
        threadCount = 1,
    )
    private val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics

    @After fun closeLoader() = thumbnails.close()

    @Test fun oneBackGestureLeavesAPhotoThatIsStillLoadingWithTheBarsHidden() {
        val backs = AtomicInteger()
        show { LightforgeTheme { Viewer(media(1), listOf(media(1)), onBack = { backs.incrementAndGet() }) {} } }
        settle(500)
        shell("input tap ${metrics.widthPixels / 2} ${metrics.heightPixels / 3}")
        settle(1_200)
        shell("input swipe 2 ${metrics.heightPixels / 2} ${metrics.widthPixels / 2} ${metrics.heightPixels / 2} 120")
        settle(800)
        assertEquals(1, backs.get())
    }

    @Test fun answersThatComeLateDoNotBringThePageBeforeBack() {
        val items = (1L..12L).map(::media)
        var shown by mutableStateOf(items.first())
        val chosen = mutableListOf<Long>()
        val seen = mutableListOf<Long>()
        show {
            val scope = rememberCoroutineScope()
            LightforgeTheme {
                Viewer(shown, items, onBack = {}) { next ->
                    chosen += (next as TimelineMedia).key.mediaStoreId
                    scope.launch {
                        delay(900)
                        shown = next
                        seen += next.key.mediaStoreId
                    }
                }
            }
        }
        settle(500)
        val y = metrics.heightPixels / 3
        repeat(5) {
            shell("input swipe ${metrics.widthPixels * 8 / 10} $y ${metrics.widthPixels * 2 / 10} $y 80")
            settle(450)
        }
        settle(3_000)
        assertEquals("the pages never went back", chosen.sorted(), chosen)
        assertEquals("each was told once", chosen.distinct(), chosen)
        assertEquals(6L, chosen.last())
        assertEquals(6L, shown.key.mediaStoreId)
    }

    @Test fun hiddenControlsStayHiddenFromFileToFile() {
        val video = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "controls.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("h264.mp4").use { from -> video.outputStream().use(from::copyTo) }
        // photo, photo, video, video, photo
        val items = (1L..5L).map { media(it, if (it in 3L..4L) MediaKind.Video else MediaKind.Image) }
        var shown by mutableStateOf(items.first())
        var open by mutableStateOf(true)
        show {
            LightforgeTheme {
                if (open) {
                    val context = LocalContext.current
                    val player = remember(shown.key) {
                        if (shown.kind != MediaKind.Video) null
                        else VideoViewerController(context, initialLooping = true).also { it.select(Uri.fromFile(video), autoplay = true) }
                    }
                    DisposableEffect(player) { onDispose { player?.close() } }
                    Viewer(shown, items, onBack = {}, video = player) { shown = it as TimelineMedia }
                }
            }
        }
        settle(800)
        assertTrue("seen at first", controlsAreSeen())
        swipe(next = true)
        assertTrue("shown stay shown", controlsAreSeen())
        shell("input tap ${metrics.widthPixels / 2} ${metrics.heightPixels / 3}")
        settle(1_200)
        assertFalse("hidden by a tap", controlsAreSeen())
        listOf(true, true, true, false, false, false).forEach { next ->
            swipe(next)
            assertFalse("still hidden on ${shown.key.mediaStoreId}", controlsAreSeen())
        }
        assertEquals(2L, shown.key.mediaStoreId)
        activity.scenario.moveToState(Lifecycle.State.CREATED)
        activity.scenario.moveToState(Lifecycle.State.RESUMED)
        settle(1_000)
        assertTrue("seen after coming back", controlsAreSeen())
        shell("input tap ${metrics.widthPixels / 2} ${metrics.heightPixels / 3}")
        settle(1_200)
        assertFalse(controlsAreSeen())
        activity.scenario.onActivity { open = false }
        settle(500)
        activity.scenario.onActivity { open = true }
        settle(800)
        assertTrue("seen when something is opened again", controlsAreSeen())
        video.delete()
    }

    @Test fun hiddenControlsStayHiddenWhenTheWindowChangesLayout() {
        var sidePanel by mutableStateOf(false)
        val disposed = AtomicInteger()
        show {
            LightforgeTheme {
                ViewerDetailsScaffold(
                    open = false,
                    onOpen = {},
                    onClose = {},
                    sidePanel = sidePanel,
                    state = rememberViewerDetailsState(),
                    viewer = {
                        // A viewer built anew would pause its video.
                        DisposableEffect(Unit) { onDispose { disposed.incrementAndGet() } }
                        Viewer(media(1), listOf(media(1)), onBack = {}) {}
                    },
                    details = {},
                )
            }
        }
        settle(800)
        shell("input tap ${metrics.widthPixels / 2} ${metrics.heightPixels / 3}")
        settle(1_200)
        assertFalse("hidden by a tap", controlsAreSeen())
        // What turning the device or unfolding it does.
        listOf(true, false).forEach { wide ->
            activity.scenario.onActivity { sidePanel = wide }
            settle(800)
            assertFalse("still hidden, side panel $wide", controlsAreSeen())
        }
        assertEquals("the viewer stayed", 0, disposed.get())
    }

    private fun swipe(next: Boolean) {
        val near = metrics.widthPixels * 2 / 10
        val far = metrics.widthPixels * 8 / 10
        val y = metrics.heightPixels / 3
        shell(if (next) "input swipe $far $y $near $y 100" else "input swipe $near $y $far $y 100")
        settle(1_800)
    }

    private fun controlsAreSeen(): Boolean {
        val share = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.viewer_share)
        fun has(node: AccessibilityNodeInfo?): Boolean = node != null &&
            ((node.isVisibleToUser && (node.text?.toString() == share || node.contentDescription?.toString() == share)) ||
                (0 until node.childCount).any { has(node.getChild(it)) })
        // Just after the activity starts there may be no window to read yet.
        var root: AccessibilityNodeInfo? = null
        for (attempt in 0 until 50) {
            root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
            if (root != null) break
            settle(100)
        }
        return has(checkNotNull(root) { "no window to look at" })
    }

    @androidx.compose.runtime.Composable
    private fun Viewer(media: TimelineMedia, items: List<TimelineMedia>, onBack: () -> Unit, video: VideoViewerController? = null, onSelect: (ViewerMedia) -> Unit) {
        BackHandler(onBack = onBack)
        ViewerContent(
            media = media,
            mediaItems = items,
            photoState = null,
            videoController = video,
            thumbnailLoader = thumbnails,
            isFavorite = false,
            onBack = onBack,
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
            onSelectMedia = onSelect,
        )
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) =
        activity.scenario.onActivity { it.setContent(content = content) }

    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun settle(millis: Long) = SystemClock.sleep(millis)

    private fun media(id: Long, kind: MediaKind = MediaKind.Image) = TimelineMedia(
        key = MediaKey("external_primary", id),
        kind = kind,
        generationModified = 1,
        timelineSortMillis = id,
        width = 100,
        height = 100,
        durationMillis = 0,
    )
}
