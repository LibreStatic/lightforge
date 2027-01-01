package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import com.librestatic.lightforge.core.data.DocumentAutoArchiveRepository
import com.librestatic.lightforge.core.data.GalleryDocumentRepository
import com.librestatic.lightforge.core.data.GalleryPhotoStackRepository
import com.librestatic.lightforge.core.data.GallerySmartAlbumRepository
import com.librestatic.lightforge.core.data.MemoryExclusionRepository
import com.librestatic.lightforge.core.database.DocumentArchiveRuleEntity
import com.librestatic.lightforge.core.database.DocumentAnnotationEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.data.SmartAlbumRule
import com.librestatic.lightforge.core.data.SmartMediaKind

// Debug-only, zero-argument entry points for tools/compose-driver. They run the real screens on an
// empty in-memory database to inspect their full-screen empty and missing states.

@Composable
private fun emptyDatabase(): GalleryDatabase {
    val context = LocalContext.current
    return remember {
        Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).allowMainThreadQueries().build()
    }
}

/** Photo stacks with nothing saved: Back and the title in the top bar, the empty state centered. */
@Composable
fun PhotoStacksEmptyPreview() {
    val repository = GalleryPhotoStackRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PhotoStacksContent(repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {})
        }
    }
}

/** A saved stack that no longer exists: an explanatory state with the way back to Saved. */
@Composable
fun PhotoStacksMissingPreview() {
    val repository = GalleryPhotoStackRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PhotoStacksContent(repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {}, initialStackId = "gone")
        }
    }
}

/** Documents with no documents and analysis not started: a centered hero with a start action, no controls. */
@Composable
fun DocumentsEmptyPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.NotStarted)

/** No documents while analysis is running: status text only, no action. */
@Composable
fun DocumentsEmptyRunningPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.Running)

/** No documents while analysis is paused: status text with a resume action. */
@Composable
fun DocumentsEmptyPausedPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.Paused)

@Composable
private fun DocumentsNoneContent(status: DocumentsAnalysisStatus) {
    val repository = GalleryDocumentRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            DocumentsContent(
                repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onPdf = {}, onPdfStudio = {}, onBack = {},
                analysis = status, onStartAnalysis = {}, onResumeAnalysis = {},
            )
        }
    }
}

/** Documents with a mix of categories: fake thumbnails fill the grid so the hierarchy can be judged. */
@Composable
fun DocumentsPopulatedPreview() {
    val database = emptyDatabase()
    var seeded by remember(database) { mutableStateOf(false) }
    LaunchedEffect(database) {
        val categories = listOf("Receipt", "Ticket", "Note", "Other")
        val rows = (1L..24L).map { id ->
            MediaItemEntity(
                "external_primary", id, 1, "image/jpeg", "scan-$id.jpg", 240_000, 1200, 1600, 0, 0,
                1_760_000_000_000L - id * 86_400_000L, id, id, 1_760_000_000_000L - id * 86_400_000L, 1, 1,
                99, "Scans", "DCIM/Scans/", false, false, true, 1,
            )
        }
        database.libraryDao().upsertMediaRows(rows)
        rows.forEach { row ->
            database.documentDao().put(
                DocumentAnnotationEntity(row.volumeName, row.mediaStoreId, categories[(row.mediaStoreId % categories.size).toInt()], 1L)
            )
        }
        seeded = true
    }
    if (!seeded) return
    val repository = GalleryDocumentRepository(database)
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            DocumentsContent(repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onPdf = {}, onPdfStudio = {}, onBack = {})
        }
    }
}

/** Saved stacks where the library sync grouped Pixel-style bursts: "Burst" label and the automatic-grouping switch. */
@Composable
fun PhotoStacksBurstPreview() {
    val database = emptyDatabase()
    var seeded by remember(database) { mutableStateOf(false) }
    var groupBursts by remember { mutableStateOf(true) }
    val repository = remember(database) { GalleryPhotoStackRepository(database) }
    LaunchedEffect(database) {
        val names = listOf(
            "00000IMG_00000_BURST20260101123456789.jpg", "00001IMG_00001_BURST20260101123456789.jpg",
            "00002IMG_00002_BURST20260101123456789_COVER.jpg", "IMG_20260102_090000_BURST001.jpg",
            "IMG_20260102_090000_BURST002.jpg", "IMG_20260103_100000.jpg", "IMG_20260103_100001.jpg",
        )
        val rows = names.mapIndexed { i, name ->
            val id = i + 1L
            MediaItemEntity(
                "external_primary", id, 1, "image/jpeg", name, 2_400_000, 4000, 3000, 0, 0,
                1_760_000_000_000L - id * 1000L, id, id, 1_760_000_000_000L - id * 1000L, 1, 1,
                1, "Camera", "DCIM/Camera/", false, false, true, 1,
            )
        }
        database.libraryDao().upsertMediaRows(rows)
        repository.syncBursts(true)
        repository.create(listOf(MediaKey("external_primary", 6), MediaKey("external_primary", 7)), title = "Beach")
        seeded = true
    }
    if (!seeded) return
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PhotoStacksContent(
                repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {},
                groupBursts = groupBursts, onGroupBurstsChange = { groupBursts = it },
            )
        }
    }
}

/** Smart albums home: Create (+) and the overflow live in the top bar, no stacked buttons in the list. */
@Composable
fun SmartAlbumsHomePreview() {
    val repository = GallerySmartAlbumRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            SmartAlbumsContent(repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {})
        }
    }
}

/** One smart album over photos with short and long names: tap it to see its photo grid. */
@Composable
fun SmartAlbumPhotosPreview() {
    val database = emptyDatabase()
    var seeded by remember(database) { mutableStateOf(false) }
    val repository = remember(database) { GallerySmartAlbumRepository(database) }
    LaunchedEffect(database) {
        val rows = (1L..20L).map { id ->
            val name = if (id % 3 == 0L) "Afternoon at the lake with everybody $id.jpg" else "IMG_$id.jpg"
            MediaItemEntity(
                "external_primary", id, 1, "image/jpeg", name, 240_000, 1200, 1600, 0, 0,
                1_760_000_000_000L - id * 86_400_000L, id, id, 1_760_000_000_000L - id * 86_400_000L, 1, 1,
                1, "Camera", "DCIM/Camera/", id % 5 == 0L, false, true, 1,
            )
        }
        database.libraryDao().upsertMediaRows(rows)
        repository.create("All photos", SmartAlbumRule(mediaKind = SmartMediaKind.Photos))
        seeded = true
    }
    if (!seeded) return
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            SmartAlbumsContent(repository, thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {})
        }
    }
}

/** The same album in the detailed view. */
@Composable
fun SmartAlbumPhotosDetailsPreview() = CompositionLocalProvider(LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true)) {
    SmartAlbumPhotosPreview()
}

/** Automatic archive with an active rule and a past run: Review is primary, Pause and Undo are in the overflow. */
@Composable
fun DocumentAutoArchivePreview() {
    val database = emptyDatabase()
    LaunchedEffect(database) {
        database.documentArchiveDao().putRule(
            DocumentArchiveRuleEntity(enabled = true, lastRunId = "run", lastRunMillis = 1L, lastRunCount = 3)
        )
    }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            DocumentAutoArchiveContent(DocumentAutoArchiveRepository(database), thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {})
        }
    }
}

/** Memory controls: the two hide actions are ListItem rows with an explanation each. */
@Composable
fun MemoryControlsPreview() {
    val database = emptyDatabase()
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            MemoryControlsContent(
                MemoryExclusionRepository(database),
                GallerySmartAlbumRepository(database),
                thumbnailLoader = remember { fakeThumbnailLoader() },
                onBack = {},
                onAnalysis = {},
            )
        }
    }
}
