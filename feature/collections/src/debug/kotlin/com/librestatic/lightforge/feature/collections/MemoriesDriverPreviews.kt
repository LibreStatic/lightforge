package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import com.librestatic.lightforge.core.data.GallerySmartAlbumRepository
import com.librestatic.lightforge.core.data.MemoryDateRange
import com.librestatic.lightforge.core.data.MemoryExclusionRepository
import com.librestatic.lightforge.core.data.MomentRepository
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import java.time.LocalDate

// Debug-only, zero-argument entry points for tools/compose-driver: the memory screens other than the
// memory itself (MomentDriverPreviews) and its creation (ManualMomentDriverPreviews).

@Composable
private fun Frame(content: @Composable () -> Unit) = LightforgeTheme { Surface(Modifier.fillMaxSize()) { content() } }

/** The driver crops sheets wrongly, so their content is rendered on its own over a sheet's colour. */
@Composable
private fun SheetFrame(content: @Composable () -> Unit) = LightforgeTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) { content() }
}

/** The story, paused on its third photo. */
@Composable
fun MomentStoryPreview() = LightforgeTheme {
    val photos = remember { memoryMembers(6) }
    val state = remember { MomentStoryState().apply { show(photos[2].key) } }
    MomentStory(state, "A weekend in the mountains", photos, remember { fakeThumbnailLoader() })
}

@Composable
fun MomentCoverPickerPreview() = SheetFrame {
    val media = remember { photos(15).associateBy { manualSourceId(it.key) } }
    var cover by remember { mutableStateOf(media.keys.first()) }
    ManualMomentCoverPicker(ManualMomentPhotos(media.keys.toList(), media, enabled = true, loadImage = ::picture, cover = cover,
        onMove = { _, _ -> }, onRemove = {}, onCover = { cover = it }), cover, onDismiss = {})
}

private val people = listOf("Ana", "Luca", null, "Grandma", "Theo").mapIndexed { index, name ->
    PersonCardUi("p$index", name, 12 + index * 7, MediaKey("external_primary", 40L + index))
}

private fun participants(people: List<PersonCardUi>, mode: MomentParticipantsMode) =
    MomentParticipantsSnapshot("preview", 1, mode, setOf("p0", "p1").takeIf { people.isNotEmpty() }.orEmpty(), people,
        setOf("p0").takeIf { people.isNotEmpty() }.orEmpty())

/** Editing a saved memory: everything works except saving; Back asks once something changed. */
@Composable
fun MomentEditPreview() = LightforgeTheme {
    val session = remember { MomentEditSession("preview", photos(9), setOf(MediaKey("external_primary", 4)), 9) }
    val edits = remember { momentEdits("A weekend in the mountains", includeSpecial = true, MediaKey("external_primary", 2)) }
    MomentEditScreen(session, edits, "28 May 2026", busy = false, error = false, notice = null,
        people = participants(people, MomentParticipantsMode.Manual), onPeople = {}, onAdd = {}, onSave = { _, _, _, _ -> }, onCancel = {},
        loadImage = ::picture)
}

/** Editing after picking more photos than a memory can have. */
@Composable
fun MomentEditNoticePreview() = LightforgeTheme {
    val session = remember { MomentEditSession("preview", photos(9), emptySet(), 9) }
    val edits = remember { momentEdits(null, includeSpecial = false, null) }
    MomentEditScreen(session, edits, "28 May 2026", busy = false, error = false,
        notice = "A memory can have up to 120 photos. Some were left out.",
        people = participants(emptyList(), MomentParticipantsMode.Automatic), onPeople = {}, onAdd = {}, onSave = { _, _, _, _ -> }, onCancel = {},
        loadImage = ::picture)
}

@Composable
private fun Participants(people: List<PersonCardUi>, mode: MomentParticipantsMode, thumbnails: () -> ThumbnailLoader = ::fakeThumbnailLoader,
    generations: Map<String, Long> = emptyMap()) = SheetFrame {
    MomentParticipantsContent(participants(people, mode).copy(coverGenerations = generations), onBack = {}, onApply = { MomentParticipantsApplyResult.Saved }, onApplied = {},
        onReload = {}, thumbnailLoader = remember { thumbnails() })
}

@Composable
fun MomentParticipantsPreview() = Participants(people, MomentParticipantsMode.Manual)

/** Damaged photos; the last two people have no photo to show. */
@Composable
fun MomentParticipantsBrokenPreview() = Participants(people, MomentParticipantsMode.Manual, ::brokenThumbnailLoader,
    generations = people.take(3).associate { it.clusterId to 1L })

@Composable
fun MomentParticipantsAutomaticPreview() = Participants(people, MomentParticipantsMode.Automatic)

@Composable
fun MomentParticipantsEmptyPreview() = Participants(emptyList(), MomentParticipantsMode.Manual)

private const val FirstDay = 1_780_000_000_000L
private const val Day = 86_400_000L

private fun photo(id: Long) = MediaItemEntity(
    "external_primary", id, 1, "image/jpeg", "IMG_$id.jpg", 240_000, 1200, 1600, 0, 0,
    FirstDay - id * Day, id, id, FirstDay - id * Day, 1, 1, 1, "Camera", "DCIM/Camera/", false, false, true, 1,
)

@Composable
private fun SeededDatabase(seed: suspend (GalleryDatabase) -> Unit, content: @Composable (GalleryDatabase) -> Unit) {
    val context = LocalContext.current
    val database = remember { Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).allowMainThreadQueries().build() }
    var seeded by remember { mutableStateOf(false) }
    LaunchedEffect(database) { seed(database); seeded = true }
    if (seeded) content(database)
}

@Composable
private fun Browser(saved: Int, suggested: Int, thumbnails: () -> ThumbnailLoader = ::fakeThumbnailLoader) = SeededDatabase(seed = { database ->
    val count = saved + suggested
    database.libraryDao().upsertMediaRows((1L..count * 6L).map(::photo))
    val titles = listOf("A weekend in the mountains", "Birthday dinner", "Beach day", null, "City break")
    repeat(count) { index ->
        val isSaved = index < saved
        database.momentDao().upsertMoment(MomentEntity(
            momentId = "m$index", origin = if (isSaved) "MANUAL" else "AUTO", state = if (isSaved) "SAVED" else "SUGGESTED",
            algorithmVersion = "preview", startMillis = FirstDay - (index + 1) * 6 * Day, endMillis = FirstDay - index * 6 * Day,
            title = titles[index % titles.size].takeIf { isSaved }, titleMode = if (isSaved) "USER" else "AUTO", isUserEdited = isSaved,
            createdAtMillis = 0, updatedAtMillis = 0,
        ))
        database.momentDao().insertMembers(List(6) { MomentMemberEntity("m$index", it, "external_primary", index * 6L + it + 1, 1, "MANUAL", 1f) })
    }
}) { database ->
    Frame {
        MemoriesBrowserContent(remember(database) { MomentRepository(database) }, remember { thumbnails() }, onBack = {},
            onMomentClick = {}, onCreate = {})
    }
}

/** Every memory when none of the covers can be read. */
@Composable
fun MemoriesBrowserBrokenPreview() = Browser(saved = 2, suggested = 3, thumbnails = ::brokenThumbnailLoader)

/** Every memory: the ones kept as large cards and the suggestions after them. */
@Composable
fun MemoriesBrowserPreview() = Browser(saved = 3, suggested = 4)

/** Nothing saved yet, with suggestions to start from. */
@Composable
fun MemoriesBrowserSuggestedPreview() = Browser(saved = 0, suggested = 4)

@Composable
fun MemoriesBrowserEmptyPreview() = Browser(saved = 0, suggested = 0)

/** Hidden dates with their way back. */
@Composable
fun MemoryControlsHiddenPreview() = SeededDatabase(seed = { database ->
    val rules = MemoryExclusionRepository(database)
    rules.addDate(MemoryDateRange(LocalDate.of(2026, 3, 14), LocalDate.of(2026, 3, 14), "UTC"))
    rules.addDate(MemoryDateRange(LocalDate.of(2025, 12, 24), LocalDate.of(2026, 1, 2), "UTC"))
}) { database ->
    Frame {
        MemoryControlsContent(MemoryExclusionRepository(database), GallerySmartAlbumRepository(database),
            thumbnailLoader = remember { fakeThumbnailLoader() }, onBack = {}, onAnalysis = {})
    }
}

/** Nothing has arrived yet: the only thing on the page is the notice. */
@Composable
fun MemoriesBrowserLoadingPreview() {
    val context = LocalContext.current
    // A closed database never answers.
    val database = remember {
        Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java).allowMainThreadQueries().build().also { it.openHelper.writableDatabase; it.close() }
    }
    Frame {
        MemoriesBrowserContent(remember(database) { MomentRepository(database) }, remember { fakeThumbnailLoader() }, onBack = {},
            onMomentClick = {}, onCreate = {})
    }
}
