package com.librestatic.lightforge

import android.content.ContentResolver
import android.content.SharedPreferences
import android.provider.MediaStore
import com.librestatic.lightforge.core.data.IncrementalMediaSynchronizer
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.PortableLocationOverrideEntity
import com.librestatic.lightforge.core.mediastore.ExifGpsWriter
import com.librestatic.lightforge.core.mediastore.GeoEditBatch
import com.librestatic.lightforge.core.mediastore.GeoEditFailReason
import com.librestatic.lightforge.core.mediastore.GeoEditJournal
import com.librestatic.lightforge.core.mediastore.GeoEditWriteResult
import com.librestatic.lightforge.core.mediastore.GpsSnapshot
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.PlaceCell
import com.librestatic.lightforge.core.search.ResolvedPlace
import com.librestatic.lightforge.core.search.aggregatePlaces
import com.librestatic.lightforge.feature.places.LibraryPlace
import com.librestatic.lightforge.feature.places.RecentPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** The location picker's "recent" chips: the last few picked points, newest first, kept in preferences. */
internal class RecentPlacesPreferences(private val preferences: SharedPreferences) {
    fun read(): List<RecentPlace> = RecentPlacesCodec.decode(preferences.getString(Key, null))

    fun remember(place: RecentPlace) {
        preferences.edit().putString(Key, RecentPlacesCodec.encode(RecentPlacesCodec.push(read(), place))).apply()
    }

    private companion object {
        const val Key = "recent_places"
    }
}

/** Plain-text storage of the recents, so it needs no Android to test. */
internal object RecentPlacesCodec {
    const val MaxRecents = 5

    /** [place] first; a point within about 100 m of an existing one replaces it instead of duplicating it. */
    fun push(current: List<RecentPlace>, place: RecentPlace): List<RecentPlace> =
        (listOf(place) + current.filterNot { near(it, place) }).take(MaxRecents)

    private fun near(a: RecentPlace, b: RecentPlace) =
        kotlin.math.abs(a.lat - b.lat) < 0.001 && kotlin.math.abs(a.lon - b.lon) < 0.001

    fun encode(places: List<RecentPlace>): String =
        places.joinToString("\n") { "${it.lat}\t${it.lon}\t${it.label.replace('\t', ' ').replace('\n', ' ')}" }

    fun decode(text: String?): List<RecentPlace> = text.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t', limit = 3)
        val lat = parts.getOrNull(0)?.toDoubleOrNull()
        val lon = parts.getOrNull(1)?.toDoubleOrNull()
        val label = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
        if (lat == null || lon == null || label == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) null else RecentPlace(label, lat, lon)
    }.take(MaxRecents).toList()
}

/**
 * Room-backed [GeoEditStore]. The database and synchronizer are looked up per call: they are replaced when
 * access changes. Photos keep their position in the EXIF cache (the file holds it too); videos, whose file is
 * never written, keep it in the library's location overrides.
 */
internal class RoomGeoEditStore(
    private val database: () -> GalleryDatabase?,
    private val synchronizer: () -> IncrementalMediaSynchronizer?,
    private val recentPlaces: RecentPlacesPreferences,
    private val locationAllowed: () -> Boolean,
    private val resolve: (latitude: Double, longitude: Double) -> ResolvedPlace?,
) : GeoEditStore {
    override suspend fun sources(keys: List<MediaKey>): List<GeoEditSource> = withContext(Dispatchers.IO) {
        val db = database() ?: return@withContext emptyList()
        keys.mapNotNull { key ->
            val row = db.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@mapNotNull null
            val override = db.portableLocationOverrideDao().get(key.volumeName, key.mediaStoreId)
            val exif = db.libraryDao().exif(key.volumeName, key.mediaStoreId)
                ?.takeIf { it.locationReadWithPermission && it.generationModified == row.generationModified }
            val latitude = override?.latitude ?: exif?.latitude
            val longitude = override?.longitude ?: exif?.longitude
            GeoEditSource(
                key = key,
                kind = if (row.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
                mimeType = row.mimeType.orEmpty(),
                displayName = row.displayName,
                location = if (latitude != null && longitude != null) GeoCoordinate(latitude, longitude) else null,
            )
        }
    }

    override suspend fun setLocation(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?, fileWritten: Boolean) {
        // MediaStore bumps the generation of a rewritten file; the cache row must carry the new one.
        if (fileWritten) synchronizer()?.applyRowHint(key)
        withContext(Dispatchers.IO) {
            val db = database() ?: return@withContext
            val row = db.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@withContext
            val overrides = db.portableLocationOverrideDao()
            when {
                kind == MediaKind.Video -> putOrRemoveOverride(db, row.volumeName, row.mediaStoreId, row.generationAdded, coordinate)
                else -> {
                    overrides.remove(key.volumeName, key.mediaStoreId)
                    val updated = db.libraryDao().setExifLocation(
                        key.volumeName, key.mediaStoreId, row.generationModified, coordinate?.latitude, coordinate?.longitude,
                    )
                    // A photo the scanner has not read yet has no cache row: the override carries it until then.
                    if (updated == 0 && coordinate != null) putOrRemoveOverride(db, row.volumeName, row.mediaStoreId, row.generationAdded, coordinate)
                }
            }
        }
    }

    private suspend fun putOrRemoveOverride(db: GalleryDatabase, volume: String, id: Long, generationAdded: Long, coordinate: GeoCoordinate?) {
        if (coordinate == null) {
            db.portableLocationOverrideDao().remove(volume, id)
        } else {
            db.portableLocationOverrideDao().put(PortableLocationOverrideEntity(volume, id, generationAdded, coordinate.latitude, coordinate.longitude))
        }
    }

    override suspend fun libraryPlaces(): List<LibraryPlace> = withContext(Dispatchers.IO) {
        val db = database()
        if (db == null || !locationAllowed()) return@withContext emptyList()
        val cells = db.placesDao().placeCells(MaxPlaceCells).map { PlaceCell(it.latitude, it.longitude, it.itemCount) }
        aggregatePlaces(cells, resolve).map { LibraryPlace(it.label, it.latitude, it.longitude, it.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }
    }

    /** Named again from their position: the stored name is in the language the app had when the place was picked. */
    override fun recents(): List<RecentPlace> =
        recentPlaces.read().map { it.copy(label = cityAt(it.lat, it.lon) ?: it.label) }

    private fun cityAt(latitude: Double, longitude: Double): String? =
        resolve(latitude, longitude)?.takeIf { it.distanceKm <= 25.0 }?.city

    override suspend fun rememberRecent(coordinate: GeoCoordinate) = withContext(Dispatchers.IO) {
        val label = cityAt(coordinate.latitude, coordinate.longitude) ?: String.format(Locale.ROOT, "%.3f, %.3f", coordinate.latitude, coordinate.longitude)
        recentPlaces.remember(RecentPlace(label, coordinate.latitude, coordinate.longitude))
    }

    private companion object {
        const val MaxPlaceCells = 400
    }
}

/** Writes EXIF locations through the app's content resolver; every file must already be covered by a write grant. */
internal class ResolverGeoEditFiles(
    private val resolver: ContentResolver,
    private val cacheDir: File,
) : GeoEditFiles {
    override suspend fun apply(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?): GeoEditWriteResult = guarded {
        ExifGpsWriter.applyToUri(resolver, mediaUri(key, kind), coordinate, cacheDir)
    }

    override suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: GpsSnapshot): GeoEditWriteResult = guarded {
        ExifGpsWriter.restoreToUri(resolver, mediaUri(key, kind), snapshot, cacheDir)
    }

    private suspend fun guarded(block: suspend () -> GeoEditWriteResult): GeoEditWriteResult = try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: SecurityException) {
        GeoEditWriteResult.Failed(GeoEditFailReason.ReadOnly, failure)
    } catch (failure: Exception) {
        GeoEditWriteResult.Failed(GeoEditFailReason.IoError, failure)
    }
}

internal class FileGeoEditJournal(private val journal: GeoEditJournal) : GeoEditJournalPort {
    override fun write(batch: GeoEditBatch) = journal.write(batch)
    override fun read(id: String): GeoEditBatch? = journal.read(id)
    override fun latest(): GeoEditBatch? = journal.latest()
    override fun delete(id: String) = journal.delete(id)
}
