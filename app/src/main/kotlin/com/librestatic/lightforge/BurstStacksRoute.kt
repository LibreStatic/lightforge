package com.librestatic.lightforge

import android.util.Log
import com.librestatic.lightforge.core.data.GalleryPhotoStackRepository
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.withContext

/**
 * Keeps camera-burst stacks in step with the library. A pass runs when the library finished syncing
 * ([requestSync]), when the stack repository first becomes available and when the "group bursts
 * automatically" setting changes. Failures are logged; the next trigger retries.
 */
internal class BurstStackSync(
    scope: CoroutineScope,
    repository: Flow<GalleryPhotoStackRepository?>,
    settings: GallerySettingsRepository,
) {
    private val ticks = MutableStateFlow(0)

    init {
        scope.launch {
            combine(
                repository,
                settings.settings.map { it.library.groupBurstsAutomatically }.distinctUntilChanged(),
                ticks,
            ) { repo, enabled, _ -> repo to enabled }
                .collectLatestPass()
        }
    }

    fun requestSync() = ticks.update { it + 1 }

    private suspend fun Flow<Pair<GalleryPhotoStackRepository?, Boolean>>.collectLatestPass() =
        collectLatest { (repo, enabled) ->
            if (repo == null) return@collectLatest
            try {
                withContext(Dispatchers.IO) { repo.syncBursts(enabled) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Log.w("BurstStacks", "Burst grouping failed", failure)
            }
        }
}

/** The Stacks screen with the "Group bursts automatically" switch bound to the library setting. */
@androidx.compose.runtime.Composable
internal fun BurstAwarePhotoStacks(
    viewModel: GalleryViewModel,
    repository: GalleryPhotoStackRepository,
    thumbnailLoader: com.librestatic.lightforge.core.thumbnail.ThumbnailLoader?,
    initialStackId: String?,
    onBack: () -> Unit,
    onAnalysis: () -> Unit,
) {
    val settings by viewModel.gallerySettings.collectAsState()
    com.librestatic.lightforge.feature.collections.PhotoStacksContent(
        repository = repository,
        thumbnailLoader = thumbnailLoader,
        initialStackId = initialStackId,
        onBack = onBack,
        onAnalysis = onAnalysis,
        groupBursts = settings.library.groupBurstsAutomatically,
        onGroupBurstsChange = viewModel::setGroupBurstsAutomatically,
    )
}
