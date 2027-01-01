package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real PeopleContent; thumbnails are flat tinted bitmaps.

/** People before the user opts in: the consent card with the enable button. */
@Composable
fun PeopleConsentPreview() = PeopleFrame(PeopleUiState(consentGranted = false))

/** People after opting in, with analysis still running and nobody found yet. */
@Composable
fun PeopleAnalyzingPreview() = PeopleFrame(
    PeopleUiState(consentGranted = true, running = true, analysisStage = PeopleAnalysisStage.FaceDetection, completedItems = 412),
)

/** People and pets with short, long and missing names: every card of a row is equally tall. */
@Composable
fun PeopleNamesPreview() = PeopleFrame(
    PeopleUiState(consentGranted = true, analysisStage = PeopleAnalysisStage.Complete, completedItems = 412, people = people),
)

/** The photos of one person, square like in Photos. */
@Composable
fun PersonPhotosPreview() = PeopleFrame(personState)

/** The same person with the names of the photos shown. */
@Composable
fun PersonPhotosDetailsPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true),
) { PeopleFrame(personState) }

private val people = listOf("Ana", "Maximiliano Fernández de la Vega y Ortiz", null, "Bo", "Grandmother Josephine from the coast", "Leo").mapIndexed { index, name ->
    PersonCardUi("person-$index", name, memberCount = 3 + index * 211, coverKey = MediaKey("external_primary", 700L + index))
}

private val personState = PeopleUiState(
    consentGranted = true,
    analysisStage = PeopleAnalysisStage.Complete,
    people = people,
    selectedPerson = people[1],
    selectedMembers = List(14) { index ->
        PersonMemberCardUi(
            key = MediaKey("external_primary", 800L + index),
            faceOrdinal = 0,
            displayName = if (index % 3 == 1) "Afternoon at the lake with everybody from the office $index.jpg" else "IMG_$index.jpg",
            kind = if (index % 5 == 2) MediaKind.Video else MediaKind.Image,
            isFavorite = index == 4,
            durationMillis = if (index % 5 == 2) 75_000L else 0L,
            takenMillis = 1_780_000_000_000L - index * 86_400_000L,
        )
    },
)

@Composable
private fun PeopleFrame(state: PeopleUiState) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            PeopleContent(
                state = state,
                thumbnailLoader = remember { fakeThumbnailLoader() },
                onBack = {},
                onEnable = {},
                onPause = {},
                onResume = {},
                onAnalyzeAll = {},
                onDeleteAll = {},
                onPersonClick = {},
                onRenamePerson = { _, _ -> },
                onHidePerson = {},
                onSetSelectedAsMe = {},
                onResetMe = {},
            )
        }
    }
}
