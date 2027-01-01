package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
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
import com.librestatic.lightforge.core.designsystem.rememberPreviewThumbnailLoader
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only, zero-argument entry points for tools/compose-driver. They run the real screens on an
// empty in-memory database to inspect their full-screen empty and missing states.

@Composable
private fun emptyDatabase(): GalleryDatabase {
    val context = LocalContext.current
    val database = remember {
        Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).allowMainThreadQueries().build()
    }
    DisposableEffect(database) { onDispose { database.close() } }
    return database
}

/** Photo stacks with nothing saved: Back and the title in the top bar, the empty state centered. */
@Composable
fun PhotoStacksEmptyPreview() {
    val repository = GalleryPhotoStackRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PhotoStacksContent(repository, thumbnailLoader = rememberPreviewThumbnailLoader(), onBack = {}, onAnalysis = {})
        }
    }
}

/** A saved stack that no longer exists: an explanatory state with the way back to Saved. */
@Composable
fun PhotoStacksMissingPreview() {
    val repository = GalleryPhotoStackRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PhotoStacksContent(repository, thumbnailLoader = rememberPreviewThumbnailLoader(), onBack = {}, onAnalysis = {}, initialStackId = "gone")
        }
    }
}

/** Documents with no documents and analysis not started: a centered hero with a start action, no controls. */
@Composable
@Preview
fun DocumentsEmptyPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.NotStarted)

/** No documents while analysis is running: status text only, no action. */
@Composable
@Preview
fun DocumentsEmptyRunningPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.Running)

/** No documents while analysis is paused: status text with a resume action. */
@Composable
@Preview
fun DocumentsEmptyPausedPreview() = DocumentsNoneContent(DocumentsAnalysisStatus.Paused)

@Composable
private fun DocumentsNoneContent(status: DocumentsAnalysisStatus) {
    val database = emptyDatabase()
    val repository = remember(database) { GalleryDocumentRepository(database) }
    var analysis by remember { mutableStateOf(status) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            DocumentsContent(
                repository, thumbnailLoader = rememberPreviewThumbnailLoader(), onPdf = {}, onPdfStudio = {}, onBack = {},
                analysis = analysis,
                resumesOtherAnalysis = analysis == DocumentsAnalysisStatus.Paused,
                onStartAnalysis = { analysis = DocumentsAnalysisStatus.Running },
                onResumeAnalysis = { analysis = DocumentsAnalysisStatus.Running },
            )
        }
    }
}

/** Documents with a mix of categories: fake thumbnails fill the grid so the hierarchy can be judged. */
@Composable
fun DocumentsPopulatedPreview() = DocumentsSeededContent(listOf("Receipt", "Ticket", "Note", "Other"))

@Composable
@Preview
fun DocumentsExcludedOnlyPreview() = DocumentsSeededContent(listOf("Excluded"))

@Composable
private fun DocumentsSeededContent(categories: List<String>) {
    val database = emptyDatabase()
    var seeded by remember(database) { mutableStateOf(false) }
    LaunchedEffect(database) {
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
            DocumentsContent(repository, thumbnailLoader = rememberPreviewThumbnailLoader(), onPdf = {}, onPdfStudio = {}, onBack = {})
        }
    }
}

/** Smart albums home: Create (+) and the overflow live in the top bar, no stacked buttons in the list. */
@Composable
fun SmartAlbumsHomePreview() {
    val repository = GallerySmartAlbumRepository(emptyDatabase())
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            SmartAlbumsContent(repository, thumbnailLoader = rememberPreviewThumbnailLoader(), onBack = {}, onAnalysis = {})
        }
    }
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
            DocumentAutoArchiveContent(DocumentAutoArchiveRepository(database), thumbnailLoader = rememberPreviewThumbnailLoader(), onBack = {})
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
                thumbnailLoader = rememberPreviewThumbnailLoader(),
                onBack = {},
                onAnalysis = {},
            )
        }
    }
}
