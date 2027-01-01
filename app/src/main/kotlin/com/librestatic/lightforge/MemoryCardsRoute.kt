package com.librestatic.lightforge

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.data.GalleryHighlight
import com.librestatic.lightforge.core.data.GalleryHighlightKind
import com.librestatic.lightforge.core.data.GalleryHighlightsRepository
import com.librestatic.lightforge.core.data.hideKey
import com.librestatic.lightforge.feature.photos.PhotoHighlightUi
import com.librestatic.lightforge.feature.settings.HiddenMemoryCardsRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

/** The cards above Photos. Not [known] until it is read whether they are on: their room is kept, nothing is drawn. */
internal data class MemoryCards(val cards: List<GalleryHighlight>, val known: Boolean = true)

/**
 * While the cards are off nothing is looked for. Until the library is open they are the [saved] ones of the last time,
 * without the ones hidden since.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun memoryCards(
    shown: Flow<Boolean>,
    hidden: Flow<Set<String>>,
    library: Flow<GalleryHighlightsRepository?>,
    saved: List<GalleryHighlight>,
    scope: CoroutineScope,
    zoneId: ZoneId = ZoneId.systemDefault(),
): StateFlow<MemoryCards> =
    combine(shown.distinctUntilChanged(), hidden, ::Pair).flatMapLatest { (on, away) ->
        if (!on) flowOf(MemoryCards(emptyList()))
        else library.distinctUntilChanged().flatMapLatest { repository ->
            (repository?.highlights(zoneId, away) ?: flowOf(saved.filterNot { it.hideKey(zoneId) in away }))
                .map { MemoryCards(it) }
        }
    }.stateIn(scope, SharingStarted.Eagerly, MemoryCards(saved, known = false))

/** The Settings row that brings back the cards hidden one by one. */
@Composable
internal fun hiddenMemoryRow(viewModel: GalleryViewModel, notices: SnackbarHostState): HiddenMemoryCardsRow {
    val hidden by viewModel.hiddenMemoryCards.collectAsState(emptySet())
    val scope = rememberCoroutineScope()
    val done = stringResource(R.string.memory_cards_shown_again)
    val undo = stringResource(R.string.memory_cards_undo)
    return HiddenMemoryCardsRow(hidden.size) {
        scope.launch {
            val cleared = viewModel.showHiddenMemoryCards()
            val result = notices.showSnackbar(done, actionLabel = undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) viewModel.hideMemoryCards(cleared)
        }
    }
}

/** The cards as Photos draws them, each with what a long press offers. */
@Composable
internal fun memoryCardItems(
    memories: MemoryCards,
    viewModel: GalleryViewModel,
    notices: SnackbarHostState,
    onOpen: () -> Unit,
): List<PhotoHighlightUi> {
    val scope = rememberCoroutineScope()
    val hidden = stringResource(R.string.memory_card_hidden)
    val off = stringResource(R.string.memory_cards_off)
    val undo = stringResource(R.string.memory_cards_undo)
    fun tell(message: String, back: () -> Unit) {
        scope.launch {
            val result = notices.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) back()
        }
    }
    return memories.cards.map { highlight ->
        PhotoHighlightUi(
            id = highlight.id,
            title = when (highlight.kind) {
                GalleryHighlightKind.YearsAgo ->
                    pluralStringResource(R.plurals.highlight_years_ago, highlight.yearsAgo ?: 1, highlight.yearsAgo ?: 1)
                GalleryHighlightKind.Selfies -> stringResource(R.string.highlight_selfies)
            },
            cover = highlight.cover,
            pending = !memories.known,
            onClick = {
                viewModel.openHighlight(highlight)
                onOpen()
            },
            onHide = {
                viewModel.setMemoryCardHidden(highlight, true)
                tell(hidden) { viewModel.setMemoryCardHidden(highlight, false) }
            },
            onHideAll = {
                viewModel.setShowMemories(false)
                tell(off) { viewModel.setShowMemories(true) }
            },
        )
    }
}
