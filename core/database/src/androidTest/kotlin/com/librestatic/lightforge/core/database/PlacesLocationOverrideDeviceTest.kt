package com.librestatic.lightforge.core.database

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A location edit shows up on the map: videos through the override table, photos through the EXIF cache. */
class PlacesLocationOverrideDeviceTest {
    private val volume = "places-override:fixture"

    private fun media(id: Long, type: Int) = MediaItemEntity(
        volumeName = volume, mediaStoreId = id, mediaType = type, mimeType = if (type == 3) "video/mp4" else "image/jpeg",
        displayName = "M_$id", sizeBytes = 1000, width = 1000, height = 1000, durationMillis = 0, orientationDegrees = 0,
        dateTakenMillis = id * 1000, dateAddedSeconds = id, dateModifiedSeconds = id, timelineSortMillis = id * 1000,
        generationAdded = 1, generationModified = 2, bucketId = 1, bucketDisplayName = "Camera", relativePath = "DCIM/Camera/",
        isFavorite = false, isTrashed = false, isAccessible = true, lastSeenScanId = 1,
    )

    private fun exif(id: Long, latitude: Double?, longitude: Double?, generation: Long = 2) = MediaExifEntity(
        volumeName = volume, mediaStoreId = id, generationModified = generation, orientation = 1, dateTimeOriginal = null,
        offsetTimeOriginal = null, make = null, model = null, lensModel = null, focalLength = null, aperture = null,
        exposureTime = null, iso = null, latitude = latitude, longitude = longitude, locationReadWithPermission = true,
        cachedAtMillis = 1,
    )

    @Test
    fun overridesAndRewrittenExifRowsAreReadByThePlacesQueries() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).build()
        try {
            val library = db.libraryDao()
            library.upsertMedia(listOf(media(1, 1), media(2, 3)))
            library.upsertExif(exif(1, 10.0, 20.0))
            val places = db.placesDao()
            fun count() = runBlocking { places.count(-90.0, 90.0, -180.0, 180.0, null, null) }
            assertEquals(1L, count())

            // A video has no EXIF row: the override puts it on the map, and removing it takes it off again.
            db.portableLocationOverrideDao().put(PortableLocationOverrideEntity(volume, 2, 1, 48.85, 2.35))
            assertEquals(2L, count())
            assertEquals(listOf(48.9), places.placeCells(10).map { it.latitude }.filter { it > 40 })
            db.portableLocationOverrideDao().remove(volume, 2)
            assertEquals(1L, count())

            // A file rewrite bumps the generation: the cache row follows it, and removal clears the coordinate.
            library.upsertMedia(listOf(media(1, 1).copy(generationModified = 3)))
            assertEquals(0L, count())
            assertEquals(1, library.setExifLocation(volume, 1, 3, 30.0, 40.0))
            assertEquals(30.0, places.page(-90.0, 90.0, -180.0, 180.0, null, null, 10).single().latitude, 0.0)
            library.setExifLocation(volume, 1, 3, null, null)
            assertEquals(0L, count())
        } finally {
            db.close()
        }
    }
}
