package com.librestatic.lightforge.feature.photos

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A viewer that covers the timeline takes it out of the composition; the caller keeps the grid state. */
class TimelineReturnDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aListThatComesBackStaysWhereItWas() {
        val loader = ThumbnailLoader(
            ThumbnailSource { request, _ -> Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888) },
            4L * 1024 * 1024,
            threadCount = 1,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val rows = List<TimelineEntry>(300) { i ->
            TimelineEntry.Media(TimelineMedia(MediaKey("return", i + 1L), MediaKind.Image, 1, i * 1000L, 100, 100, 0))
        }
        val flow = MutableStateFlow(PagingData.from(rows)).cachedIn(scope)
        val grid = LazyGridState()
        var shown by mutableStateOf(true)
        try {
            compose.setContent {
                LightforgeTheme {
                    if (shown) {
                        PagedPhotosTimeline(
                            flow.collectAsLazyPagingItems(), loader, columns = 3, thumbnailSizePx = 64,
                            modifier = Modifier.fillMaxSize(), state = grid,
                        )
                    }
                }
            }
            compose.waitUntil(10_000) { grid.layoutInfo.totalItemsCount > 0 }
            // The place a person left it at: set while nothing on screen can move it back.
            compose.runOnIdle { shown = false }
            compose.waitForIdle()
            runBlocking(Dispatchers.Main) { grid.requestScrollToItem(150) }
            repeat(3) {
                compose.runOnIdle { shown = true }
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(1_000)
                assertEquals(150, grid.firstVisibleItemIndex)
                compose.runOnIdle { shown = false }
                compose.waitForIdle()
            }
        } finally {
            scope.cancel()
            loader.close()
        }
    }
}
