package com.librestatic.lightforge

import com.librestatic.lightforge.core.data.GalleryHighlight
import com.librestatic.lightforge.core.data.GalleryHighlightKind
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.TimelineStack
import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.feature.collections.SavedCollections
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchViewCodecTest {
    private val key = MediaKey("external_primary", 42)
    private val photo = TimelineMedia(key, MediaKind.Image, 7, 1_000, 4000, 3000, 0, isFavorite = true, displayName = "a.jpg", sizeBytes = 9)
    private val burst = TimelineMedia(
        MediaKey("1a2b-3c4d", 5), MediaKind.Video, 8, 900, 10, 20, 30, dateExpiresMillis = 77, detailsPending = true,
        stack = TimelineStack("s", "r", 3),
    )
    private val photos = SavedPhotos(
        rows = listOf(TimelineEntry.DayHeader(20_000), TimelineEntry.Media(photo), TimelineEntry.Media(burst)),
        days = listOf(TimelineDayBucket(20_000, 2), TimelineDayBucket(19_000, 4)),
        highlights = listOf(
            GalleryHighlight("years:1:5", GalleryHighlightKind.YearsAgo, photo,
                MediaQuery(fromTimelineMillisInclusive = 5, toTimelineMillisExclusive = 9, grouping = MediaQuery.Grouping.None), 1),
            GalleryHighlight("selfies", GalleryHighlightKind.Selfies, burst, MediaQuery(
                folderMode = MediaQuery.FolderMode.OnlyIncluded, grouping = MediaQuery.Grouping.None,
                folderRules = mapOf(FolderSelectionTarget.Bucket("external_primary", -3) to true),
            )),
        ),
        highlightsDay = 20_001,
    )
    private val collections = SavedCollections(
        folders = listOf(AlbumFolder(1, null, "Viajes", 2, 0, listOf(key))),
        virtualAlbums = listOf(AlbumSummary(AlbumKey.Virtual(3), "Casa", 4, null, null, AlbumAvailability.Available)),
        physicalAlbums = listOf(AlbumSummary(AlbumKey.Physical("v", -9), null, 1, 6, key, AlbumAvailability.VolumeUnavailable, "DCIM")),
        moments = listOf(MomentSummaryRow(MomentEntity("m", "o", "s", "a", 1, 2, null, "t", true, 3, 4), 5, "v", 6)),
        dogCount = 1, dogCover = key, catCount = 2, peopleCount = 3, peopleCover = key,
        documentCount = 4, archiveCount = 5, trashCount = 6, qrPhotos = 7,
    )

    @Test
    fun bothViewsSurviveARoundTrip() {
        assertEquals(photos, LaunchViewCodec.decodePhotos(LaunchViewCodec.encode(photos)))
        assertEquals(collections, LaunchViewCodec.decodeCollections(LaunchViewCodec.encode(collections)))
    }

    @Test
    fun anotherVersionIsIgnoredAndADamagedFileFails() {
        val bytes = LaunchViewCodec.encode(photos)
        assertNull(LaunchViewCodec.decodePhotos(bytes.copyOf().also { it[3] = 99 }))
        assertTrue(runCatching { LaunchViewCodec.decodePhotos(bytes.copyOf(bytes.size / 2)) }.isFailure)
    }

    @Test
    fun savedItemsOfADriveThatIsNotConnectedAreLeftOut() {
        val open = photos.onConnected { setOf("external_primary") }
        assertEquals(listOf(TimelineEntry.DayHeader(20_000), TimelineEntry.Media(photo)), open.rows)
        assertNull(open.days)
        assertEquals(listOf("years:1:5"), open.highlights.map { it.id })

        val onlyDrive = photos.copy(rows = listOf(TimelineEntry.DayHeader(20_000), TimelineEntry.Media(burst)))
        assertTrue(onlyDrive.onConnected { setOf("external_primary") }.rows.isEmpty())
    }

    @Test
    fun savedItemsStayWhenTheirVolumesAreConnectedOrUnknown() {
        assertEquals(photos, photos.onConnected { setOf("external_primary", "1a2b-3c4d") })
        assertEquals(photos, photos.onConnected { emptySet() })
        val phoneOnly = photos.copy(rows = photos.rows.take(2), highlights = photos.highlights.take(1))
        assertEquals(phoneOnly, phoneOnly.onConnected { error("must not be asked") })
    }

    @Test
    fun savedFoldersOfAMissingDriveAreMarkedUnavailable() {
        val drive = AlbumSummary(AlbumKey.Physical("1a2b-3c4d", 1), "USB", 2, 6, key, AlbumAvailability.Available)
        val phone = drive.copy(key = AlbumKey.Physical("external_primary", 1))
        val saved = collections.copy(physicalAlbums = listOf(drive, phone)).onConnected { setOf("external_primary") }
        assertEquals(
            listOf(AlbumAvailability.VolumeUnavailable, AlbumAvailability.Available),
            saved.physicalAlbums.map { it.availability },
        )
    }

    @Test
    fun yearsAgoCardsOnlyOpenOnTheirOwnDay() {
        assertEquals(2, photos.highlightsOn(20_001).size)
        assertEquals(listOf("selfies"), photos.highlightsOn(20_002).map { it.id })
    }

    @Test
    fun aPictureIsFoundAgainByItsFileName() {
        for (volume in listOf("external_primary", "1a2b-3c4d")) {
            val request = ThumbnailRequest(MediaKey(volume, 12), 34, 56, 56)
            val picture = requireNotNull(LaunchPictures.pictureOf(File("/x", LaunchPictures.nameOf('p', request))))
            assertEquals(request.mediaKey, picture.key)
            assertEquals(listOf(34L, 56L), listOf(picture.generation, picture.width.toLong()))
        }
        assertNull(LaunchPictures.pictureOf(File("/x/p-1-2-3-external.pending")))
        assertNull(LaunchPictures.pictureOf(File("/x/other")))
    }

    @Test
    fun contentThatChangesRightAfterLoadingIsShownOnlyOnce() = runBlocking {
        val shown = async { awaitSettled(flow { emit(null); delay(50); emit("old"); delay(150); emit("new"); delay(60_000) }, 400, 30_000) }
        delay(450)
        assertTrue("shown before the new photos arrived", shown.isActive)
        withTimeout(5_000) { shown.await() }
    }

    @Test
    fun aSlowLibraryDoesNotHoldThePage() = runBlocking {
        withTimeout(5_000) { awaitSettled(flow { emit(null); delay(60_000) }, 50, 100) }
    }

    @Test
    fun savedPhotosOfServersStayWhateverIsConnected() {
        val server = photo.copy(key = MediaKey(ServerVolume, 42))
        val onlyServer = photos.copy(rows = listOf(TimelineEntry.DayHeader(20_000), TimelineEntry.Media(server)), highlights = emptyList())
        assertEquals(onlyServer, onlyServer.onConnected { error("must not be asked") })
        val mixed = photos.copy(rows = photos.rows + TimelineEntry.Media(server))
        assertEquals(listOf(photo.key, server.key), mixed.onConnected { setOf("external_primary") }.rows.filterIsInstance<TimelineEntry.Media>().map { it.value.key })
        assertEquals(mixed, LaunchViewCodec.decodePhotos(LaunchViewCodec.encode(mixed)))
    }
}
