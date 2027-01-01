package com.librestatic.lightforge.feature.remotealbums

import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosFilter
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTimelineTest {
    private val zone = ZoneOffset.ofHours(-3)

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(zone).toEpochMilli()

    private fun ref(path: String, modified: Long = 0, size: Long = 1): RemoteMediaRef {
        val at = RemotePath.parse(path)
        return RemoteMediaRef("s", at, size, modified, RemoteMediaTypes.kind(at.name) ?: MediaKind.Image)
    }

    private fun date(name: String, modified: Long = at("2025-06-01T10:00:00")) = RemoteDates.of(ref("/$name", modified), zone)

    @Test
    fun readsTheDateInTheName() {
        assertEquals(at("2024-05-12T10:15:30"), date("IMG_20240512_101530.jpg"))
        assertEquals(at("2024-05-12T10:15:30"), date("20240512_101530123.jpg"))
        assertEquals(at("2024-05-12T10:15:30"), date("Screenshot_2024-05-12-10-15-30.png"))
        assertEquals(at("2024-05-12T07:15:30"), date("PXL_20240512_101530123.jpg"))
        assertEquals(at("2024-05-12T12:00:00"), date("IMG-20240512-WA0001.jpg"))
        assertEquals(at("2024-05-12T18:00:00"), date("IMG-20240512-WA0001.jpg", at("2024-05-12T18:00:00")))
    }

    @Test
    fun doesNotTakeOtherNumbersForADate() {
        val modified = at("2025-06-01T10:00:00")
        listOf("DSC01234.jpg", "20241399_1.jpg", "120240512345.jpg", "photo.jpg", "29990101_000000.jpg", "19010101_000000.jpg", "20240231.jpg")
            .forEach { assertEquals(it, modified, date(it)) }
    }

    private val media =
        listOf(
            ref("/a/IMG_20240512_100000.jpg", size = 5),
            ref("/a/IMG_20240512_090000.jpg", size = 9),
            ref("/b/IMG_20240420_100000.jpg", size = 1),
            ref("/b/clip_20230101_100000.mp4", size = 7),
            ref("/b/raw_20230102_100000.dng", size = 3),
        )

    private fun timeline(view: RemoteLibraryView = RemoteLibraryView(), media: List<RemoteMediaRef> = this.media) =
        RemoteTimeline.of(media, view, zone)

    private val tiles =
        object : RemoteTimelineTiles {
            private val refs = mutableListOf<RemoteMediaRef>()

            override fun timeline(ref: RemoteMediaRef, time: Long): TimelineMedia {
                if (ref !in refs) refs += ref
                return TimelineMedia(MediaKey("remote", refs.indexOf(ref).toLong()), ref.kind, 0, time, 0, 0, 0, displayName = ref.name)
            }

            override fun ref(key: MediaKey) = refs.getOrNull(key.mediaStoreId.toInt())
        }

    private fun RemoteTimeline.rows() =
        entries(0, rowCount, tiles::timeline).map {
            when (it) {
                is TimelineEntry.DayHeader -> LocalDate.ofEpochDay(it.epochDay).toString()
                is TimelineEntry.Media -> it.value.displayName!!.substringBeforeLast('_').substringAfterLast('_')
            }
        }

    @Test
    fun groupsAsPhotosDoes() {
        assertEquals(
            listOf("2024-05-12", "20240512", "20240512", "2024-04-20", "20240420", "2023-01-02", "20230102", "2023-01-01", "20230101"),
            timeline().rows(),
        )
        assertEquals(
            listOf("2023-01-01", "20230101", "20230102", "2024-01-01", "20240420", "20240512", "20240512"),
            timeline(RemoteLibraryView(sort = PhotosSort.Oldest, grouping = PhotosGrouping.Year)).rows(),
        )
        assertEquals(5, timeline(RemoteLibraryView(grouping = PhotosGrouping.None)).rowCount)
        val bySize = timeline(RemoteLibraryView(sort = PhotosSort.Largest))
        assertEquals(listOf(9L, 7L, 5L, 3L, 1L), bySize.refs.map { it.size })
        assertEquals(5, bySize.rowCount)
        assertNull(bySize.index)
    }

    @Test
    fun filtersAddUp() {
        fun shown(vararg filters: PhotosFilter) = timeline(RemoteLibraryView(filters.toSet())).refs.map { it.name.substringAfterLast('.') }
        assertEquals(listOf("mp4"), shown(PhotosFilter.Videos))
        assertEquals(listOf("dng"), shown(PhotosFilter.Raw))
        assertEquals(listOf("dng", "mp4"), shown(PhotosFilter.Raw, PhotosFilter.Videos))
        assertEquals(4, shown(PhotosFilter.Photos).size)
    }

    @Test
    fun theScrubberFindsEachDay() {
        val timeline = timeline()
        assertEquals(5, timeline.index!!.total)
        assertEquals(listOf(2, 1, 1, 1), timeline.index!!.days.map { it.count })
        assertEquals(0, timeline.rowOfDay(LocalDate.parse("2024-05-12").toEpochDay()))
        assertEquals(3, timeline.rowOfDay(LocalDate.parse("2024-04-20").toEpochDay()))
        assertEquals(2, timeline.onDay(LocalDate.parse("2024-05-12").toEpochDay()).size)
        val byMonth = timeline(RemoteLibraryView(grouping = PhotosGrouping.Month))
        assertEquals("20230102", byMonth.rows()[byMonth.rowOfDay(LocalDate.parse("2023-01-02").toEpochDay())])
    }

    @Test
    fun pagesCoverEveryRowOnce() = runTest {
        val many = timeline(media = List(500) { ref("/m/$it.jpg", at("2024-01-01T00:00:00") + it * 40_000_000L) })
        val source = RemoteTimelinePages(many, tiles)
        val whole = many.entries(0, many.rowCount, tiles::timeline).map { it.stableKey }
        val middle = source.load(PagingSource.LoadParams.Refresh(200, 60, false)) as PagingSource.LoadResult.Page
        val seen = ArrayDeque(middle.data)
        var next = middle.nextKey
        while (next != null) {
            val page = source.load(PagingSource.LoadParams.Append(next, 60, false)) as PagingSource.LoadResult.Page
            seen.addAll(page.data)
            next = page.nextKey
        }
        var previous = middle.prevKey
        while (previous != null) {
            val page = source.load(PagingSource.LoadParams.Prepend(previous, 60, false)) as PagingSource.LoadResult.Page
            seen.addAll(0, page.data)
            previous = page.prevKey
        }
        assertEquals(whole, seen.map { it.stableKey })
    }

    /** New photos above must not move what the user is looking at. */
    @Test
    fun aNewerTimelineOpensAroundTheSamePhoto() {
        val old = List(1_000) { ref("/m/$it.jpg", at("2024-01-01T00:00:00") + it * 40_000_000L) }
        val before = timeline(media = old)
        val after = timeline(media = old + List(3_000) { ref("/n/$it.jpg", at("2025-06-01T00:00:00") + it * 1_000L) })
        val shown = before.entries(400, 520, tiles::timeline)
        val state = PagingState(listOf(PagingSource.LoadResult.Page(shown, 400, 520)), 60, PagingConfig(120, initialLoadSize = 180), 0)
        val key = RemoteTimelinePages(after, tiles).getRefreshKey(state)!!
        val loaded = after.entries(key, key + 180, tiles::timeline).map { it.stableKey }
        assertTrue(shown[60].stableKey in loaded)
    }

    @Test
    fun theViewerGetsOnlyTheOnesNearby() {
        val many = timeline(media = List(5_000) { ref("/m/$it.jpg", it * 1_000L) })
        val near = many.around(ref("/m/2500.jpg", 2_500_000L), 300)
        assertEquals(601, near.size)
        assertEquals("2500.jpg", near[300].name)
        assertEquals(listOf("gone.jpg"), many.around(ref("/gone.jpg"), 300).map { it.name })
    }
}
