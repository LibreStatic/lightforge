package com.librestatic.lightforge.feature.places

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Small world basemap (Protomaps build 2026-11-08, zooms 0-5) shipped in the APK so map previews
 * work before any regional map is installed. It is never registered in the controller's journal.
 */
object BundledBasemap {
    private const val AssetPath = "places/basemap/world-z5.pmtiles"
    private const val Directory = "offline-maps-bundled"
    private const val FileName = "world-z5-20261108.pmtiles"
    private val lock = Mutex()

    /** Describes the bundled file; the id is deliberately not a UUID so the journal rejects it. */
    val pack =
        OfflineMapPackage(
            id = "bundled-world-z5",
            name = "World basemap",
            fileName = FileName,
            format = OfflineMapFormat.PMTilesVector,
            bytes = 15_058_983L,
            sha256 = "f2efd477a334da5c627a515d2ad4400d7aa97bfba5f2f34b0d0bb4448375d093",
            bounds = PlaceBounds.World,
            minZoom = 0,
            maxZoom = 5,
            schema = "protomaps-v4",
            attribution =
                "<a href=\"https://www.openstreetmap.org/copyright\" target=\"_blank\">" +
                    "&copy; OpenStreetMap</a>",
            installedAt = 0,
            source = "bundled",
            edition = "protomaps-20261108",
        )

    /** Returns the basemap as a plain file, copying it out of the assets on first use. */
    suspend fun file(context: Context): File =
        lock.withLock {
            withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, Directory).apply { mkdirs() }
                val target = File(dir, FileName)
                if (!target.isFile || target.length() != pack.bytes) {
                    val partial = File(dir, "$FileName.partial")
                    context.assets.open(AssetPath).use { input ->
                        partial.outputStream().use { input.copyTo(it) }
                    }
                    check(partial.length() == pack.bytes) { "BUNDLED_BASEMAP_SIZE" }
                    check(partial.renameTo(target)) { "BUNDLED_BASEMAP_RENAME" }
                }
                dir.listFiles()?.filter { it.name != FileName }?.forEach { it.delete() }
                target
            }
        }
}

/**
 * Picks the installed map to preview [latitude]/[longitude] with: it must cover the point, then the
 * highest max zoom wins, vector beats raster on a tie, then the newest install. Null when none
 * covers the point, so the caller can fall back to [BundledBasemap.pack].
 */
fun bestOfflineMapFor(
    packs: List<OfflineMapPackage>,
    latitude: Double,
    longitude: Double,
): OfflineMapPackage? =
    packs
        .filter { it.bounds.contains(latitude, longitude) }
        .maxWithOrNull(
            compareBy<OfflineMapPackage>(
                { it.maxZoom },
                { it.format.name.endsWith("Vector") },
                { it.installedAt },
            )
        )
