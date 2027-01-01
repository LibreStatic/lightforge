package com.librestatic.lightforge.feature.remotealbums

import androidx.paging.PagingData
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "All files" while the viewer covers it: nobody looks at its rows, and they must be there when the person comes back. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteTimelineReturnTest {
    private class Tiles : RemoteTimelineTiles {
        private val refs = ConcurrentHashMap<MediaKey, RemoteMediaRef>()
        override val changes = MutableStateFlow(0)

        override fun timeline(ref: RemoteMediaRef, time: Long): TimelineMedia {
            val key = MediaKey("r", ref.modifiedMillis).also { refs[it] = ref }
            return TimelineMedia(key, ref.kind, 0, time, 0, 0, 0, displayName = ref.name)
        }

        override fun ref(key: MediaKey) = refs[key]
    }

    /** What the screen does with the rows: it starts with the ones that are ready, before the first frame. */
    private class Screen(rows: Flow<PagingData<TimelineEntry>>, main: CoroutineContext) :
        PagingDataPresenter<TimelineEntry>(main, (rows as? SharedFlow)?.replayCache?.firstOrNull()) {
        override suspend fun presentPagingDataEvent(event: PagingDataEvent<TimelineEntry>) = Unit
    }

    private fun timeline(photos: Int) =
        RemoteTimeline.of(
            List(photos) { RemoteMediaRef("s", RemotePath.parse("/m/$it.jpg"), 1, 1 + it * 40_000_000L, MediaKind.Image) },
            RemoteLibraryView(),
            ZoneOffset.UTC,
        )

    private var looked = ""

    private fun TestScope.leftWhile(away: (RemoteTimelinePager, Tiles) -> Unit): Pair<List<String>, List<String>> {
        val tiles = Tiles()
        val main = coroutineContext[ContinuationInterceptor]!!
        val pager =
            RemoteTimelinePager("s", RemotePath.Root, timeline(3_000), tiles, backgroundScope, newTimelineDensityState())
        val first = Screen(pager.entries, main)
        val shown = backgroundScope.launch { pager.entries.collectLatest(first::collectFrom) }
        advanceTimeBy(1_000)
        repeat(6) {
            looked = first[first.size - 1]!!.stableKey
            advanceTimeBy(1_000)
        }
        val before = first.snapshot().items.map { it.stableKey }
        assertTrue(before.size > 400)
        shown.cancel()
        advanceTimeBy(100)
        away(pager, tiles)
        advanceTimeBy(2_000)
        return before to Screen(pager.entries, main).snapshot().items.map { it.stableKey }
    }

    @Test
    fun theRowsAreReadyWhenNothingChanged() = runTest {
        val (before, now) = leftWhile { _, _ -> }
        assertEquals(before, now)
    }

    @Test
    fun theRowsAreReadyWhenAPictureChangedMeanwhile() = runTest {
        val (before, now) = leftWhile { _, tiles -> tiles.changes.value++ }
        assertEquals(before, now)
    }

    @Test
    fun theRowsAreReadyWhenTheAlbumWasReadAgainMeanwhile() = runTest {
        val (before, now) = leftWhile { pager, _ -> pager.update(timeline(3_100)) }
        assertTrue(now.size >= 100)
        assertTrue("$looked in ${now.first()} to ${now.last()}, before ${before.first()} to ${before.last()}", looked in now)
    }
}
