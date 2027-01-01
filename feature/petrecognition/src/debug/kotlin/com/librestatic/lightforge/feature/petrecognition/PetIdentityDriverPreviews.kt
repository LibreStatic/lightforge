package com.librestatic.lightforge.feature.petrecognition

import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.work.Configuration
import androidx.work.WorkManager
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.FakeThumbnailSource
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.flow.MutableStateFlow

// Debug-only, zero-argument entry point for tools/compose-driver. It runs the real
// PetIdentityContent on an in-memory repository: unassigned observations (three cats that look
// alike, so a "Possible pets" suggestion shows), one group, analysis counts and an undo token, so the
// tabs, the top-bar actions and the selection bar can all be exercised. [PetIdentityEmptyPreview]
// has no groups or suggestions, to show the explanatory empty state.
// Photos do not decode (empty URI), so cards use fake gradient images through LocalPetObservationBitmap.

/** Pet groups with analysis enabled and the models installed. Open "Review unassigned" and tick a card to see the selection bar. */
@Composable
fun PetIdentityPreview() = PetIdentityPreviewHost(installed = true, repository = { PreviewPetRepository() })

/** No photo of the pets can be read. */
@Composable
fun PetIdentityBrokenPreview() = PetIdentityPreviewHost(installed = true, repository = { PreviewPetRepository() }, picture = { null })

/** Groups tab with nothing grouped and nothing to suggest: the empty state explains what to do next. */
@Composable
fun PetIdentityEmptyPreview() = PetIdentityPreviewHost(installed = true, repository = { PreviewPetRepository(grouped = false) })

/** Analysis enabled but the models are not installed: Analyze explains why it is disabled. */
@Composable
fun PetIdentityNoModelsPreview() = PetIdentityPreviewHost(installed = false, repository = { PreviewPetRepository(grouped = false) })

/** Many groups, so the Groups grid can be checked for column count and long names. */
@Composable
fun PetIdentityManyGroupsPreview() = PetIdentityPreviewHost(installed = true, repository = { PreviewPetRepository(extraGroups = 7) })

/** The detailed view: open "All pet photos" to see names and dates under the tiles. */
@Composable
fun PetIdentityDetailsPreview() = CompositionLocalProvider(LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true)) {
    PetIdentityPreviewHost(installed = true, repository = { PreviewPetRepository(extraGroups = 7) })
}

@Composable
private fun PetIdentityPreviewHost(
    installed: Boolean,
    repository: () -> PetIdentityRepository,
    picture: (PetObservationCard) -> android.graphics.Bitmap? = ::fakePetBitmap,
) {
    val context = LocalContext.current
    val repo = remember {
        // The screen observes WorkManager for model downloads; Robolectric does not initialize it.
        if (!WorkManager.isInitialized()) WorkManager.initialize(context.applicationContext, Configuration.Builder().build())
        setModelsInstalled(context, installed)
        repository()
    }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalPetObservationBitmap provides picture) {
                PetIdentityContent(repository = repo, onBack = {})
            }
        }
    }
}

/** The screen only checks the model file sizes, so sparse files of the pinned lengths stand in for the models. */
private fun setModelsInstalled(context: android.content.Context, installed: Boolean) {
    val directory = File(File(context.applicationContext.filesDir, "pet-models"), PetModelCatalog.Fingerprint)
    if (installed) {
        directory.mkdirs()
        RandomAccessFile(File(directory, "detector.tflite"), "rw").use { it.setLength(PetModelCatalog.DetectorBytes) }
        RandomAccessFile(File(directory, "recognition.tflite"), "rw").use { it.setLength(PetModelCatalog.RecognitionBytes) }
    } else directory.deleteRecursively()
}

private fun fakePetBitmap(observation: PetObservationCard) =
    FakeThumbnailSource.load(ThumbnailRequest(observation.source.key, 0, 256, 192), android.os.CancellationSignal())

private class PreviewPetRepository(private val grouped: Boolean = true, extraGroups: Int = 0) : PetIdentityRepository {
    private val source = { id: Long -> PetMediaSource(MediaKey("external", id), 1, Uri.EMPTY) }
    private val observations = listOf(
        PetObservationCard("a", source(1), PetBox(0f, 0f, .45f, 1f), PetSpecies.Uncertain, .8f, null, false, PetModelCatalog.Fingerprint),
        PetObservationCard("b", source(2), PetBox(.5f, 0f, 1f, 1f), PetSpecies.Cat, .9f, null, false, PetModelCatalog.Fingerprint),
        PetObservationCard("c", source(3), PetBox(0f, 0f, 1f, 1f), PetSpecies.Dog, .85f, "rex", false, PetModelCatalog.Fingerprint),
        PetObservationCard("d", source(4), PetBox(0f, 0f, 1f, 1f), PetSpecies.Cat, .88f, null, false, PetModelCatalog.Fingerprint),
        PetObservationCard("e", source(5), PetBox(0f, 0f, 1f, 1f), PetSpecies.Cat, .92f, null, false, PetModelCatalog.Fingerprint),
    ).filter { grouped || it.identityId == null }
    private val groups = if (grouped) {
        listOf(PetIdentityCard("rex", PetSpecies.Dog, "Rex", 1, observations.first { it.id == "c" })) +
            List(extraGroups) { PetIdentityCard("g$it", if (it % 2 == 0) PetSpecies.Cat else PetSpecies.Dog, if (it == 1) null else if (it == 2) "Sir Reginald Fluffington the Third" else "Pet $it", 3L + it * 40, observations.first { o -> o.id == "d" }) }
    } else emptyList()
    override val summary = MutableStateFlow(PetSummary(1, true, PetModelCatalog.Fingerprint, groups.size.toLong(), observations.size.toLong(), observations.count { it.identityId == null }.toLong(), 0, "undo-1"))
    override val progress = MutableStateFlow(PetIdentityProgress(processed = 1_200, total = 8_400))
    override suspend fun currentSummary() = summary.value
    override suspend fun setAnalysisEnabled(expectedRevision: Long, enabled: Boolean, modelFingerprint: String?) = true
    override suspend fun identitiesPage(afterId: String?, limit: Int) = PetPage(groups, null)
    override suspend fun observationsPage(identityId: String?, filter: PetObservationFilter, afterId: String?, limit: Int) =
        PetPage(
            observations.filter {
                (identityId == null || it.identityId == identityId) && when (filter) {
                    PetObservationFilter.All -> !it.excluded
                    PetObservationFilter.Unassigned -> !it.excluded && it.identityId == null
                    PetObservationFilter.Excluded -> it.excluded
                }
            },
            null,
        )
    override suspend fun eligibleSources(afterKey: MediaKey?, limit: Int) = PetSourcePage(emptyList(), null)
    override suspend fun isCurrent(source: PetMediaSource) = false
    override suspend fun isAnalyzed(source: PetMediaSource, modelFingerprint: String) = false
    override suspend fun commitAnalysis(source: PetMediaSource, modelFingerprint: String, observations: List<PetAnalyzedObservation>) = false
    override suspend fun observationEmbedding(observationId: String, modelFingerprint: String) = FloatArray(512).apply { this[0] = 1f }
    override suspend fun referenceEmbeddingsPage(species: PetSpecies, modelFingerprint: String, afterId: String?, limit: Int) =
        PetPage(emptyList<PetReferenceEmbedding>(), null)
    // The cats share one embedding direction, so grouping suggests them as one possible pet.
    override suspend fun unassignedEmbeddingsPage(species: PetSpecies, modelFingerprint: String, afterId: String?, limit: Int) =
        PetPage(
            if (grouped && species == PetSpecies.Cat) observations.filter { it.species == PetSpecies.Cat && it.identityId == null }.map { PetUnassignedEmbedding(it, FloatArray(512).apply { this[0] = 1f }) }
            else emptyList(),
            null,
        )
    override suspend fun edit(expectedRevision: Long, edit: PetEdit) = PetEditResult(true, expectedRevision + 1, "undo-${expectedRevision + 1}")
    override suspend fun undo(expectedRevision: Long, token: String) = PetEditResult(true, expectedRevision + 1)
}
