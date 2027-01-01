package com.librestatic.lightforge.feature.collections

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** Knows how many items came before, to be able to go to one that is not on screen. */
internal class CountingListScope(private val list: LazyListScope) : LazyListScope by list {
    var count = 0
        private set

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        count++
        list.item(key, contentType, content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        this.count += count
        list.items(count, key, contentType, itemContent)
    }
}

/** Lights up twice the cards that were just added. */
internal open class ArrivalLight {
    val glow = Animatable(0f)
    var lit by mutableStateOf(emptySet<String>())

    /** With [calm] the light stays still for a moment instead. */
    suspend fun shine(cards: Set<String>, calm: Boolean) {
        lit = cards
        try {
            if (calm) {
                glow.snapTo(1f)
                delay(StillMillis)
            } else {
                repeat(2) {
                    glow.animateTo(1f, tween(PulseMillis, easing = FastOutSlowInEasing))
                    glow.animateTo(0f, tween(PulseMillis, easing = FastOutSlowInEasing))
                }
            }
        } finally {
            lit = emptySet()
            glow.snapTo(0f)
        }
    }
}

/** Shows at home which albums were just added: goes to them and lights them up, once in their life. */
internal class CollectionArrival(val list: LazyListState, val row: LazyListState) : ArrivalLight() {
    /** Where the header of the section is in [list]; set each time the list is laid out. */
    var sectionIndex = -1
}

/** Whether the whole item is between the edges, without what floats over the end. */
internal fun LazyListState.showsWhole(key: Any): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    return item.offset >= info.viewportStartOffset + info.beforeContentPadding &&
        item.offset + item.size <= info.viewportEndOffset - info.afterContentPadding
}

@Composable
internal fun CollectionArrivalEffect(arrival: CollectionArrival, section: RemoteAlbumSection, hidden: Boolean) {
    val still = rememberGalleryReducedMotion()
    val now by rememberUpdatedState(section)
    val calm by rememberUpdatedState(still)
    val away by rememberUpdatedState(hidden)
    LaunchedEffect(arrival) {
        snapshotFlow { now.added }.collect { added ->
            if (added.isEmpty()) return@collect
            // Without the section here, the page of the albums from servers shows them.
            if (away) return@collect
            // The cards are read from the disk after the album is saved, and the screen is still coming in.
            snapshotFlow { now.albums.any { it.id in added } }.first { it }
            delay(ArrivalDelayMillis)
            val index = now.albums.indexOfFirst { it.id in added }
            val card = "remote:${now.albums[index].id}"
            suspend fun LazyListState.bring(index: Int, key: Any) {
                if (index < 0 || showsWhole(key)) return
                try {
                    if (calm) scrollToItem(index) else animateScrollToItem(index)
                } catch (_: CancellationException) {
                    // The person is moving the list: it is theirs. The light waits until the card is seen.
                    coroutineContext.ensureActive()
                }
            }
            arrival.list.bring(arrival.sectionIndex, "remote-preview")
            snapshotFlow { arrival.list.layoutInfo.visibleItemsInfo.any { it.key == "remote-preview" } }.first { it }
            arrival.row.bring(index, card)
            snapshotFlow { arrival.list.showsWhole("remote-preview") && arrival.row.showsWhole(card) }.first { it }
            // From here it is shown, whatever happens to the screen.
            now.onAddedShown()
            arrival.shine(added, calm)
        }
    }
}

/** The light of a card that was just added, which is also said aloud. */
@Composable
internal fun Modifier.arrivalLight(arrival: ArrivalLight, id: String): Modifier {
    if (id !in arrival.lit) return this
    val color = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.large
    val still = rememberGalleryReducedMotion()
    val justAdded = stringResource(R.string.collections_remote_albums_added)
    return semantics {
        stateDescription = justAdded
        liveRegion = LiveRegionMode.Polite
    }
        // The row cuts what goes past its edge, so the card gets smaller and the line stays inside it.
        .graphicsLayer {
            if (!still) {
                scaleX = 1f - 0.03f * arrival.glow.value
                scaleY = scaleX
            }
        }
        .drawWithContent {
            drawContent()
            val line = 3.dp.toPx()
            inset(line / 2) {
                drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha = arrival.glow.value, style = Stroke(line))
            }
        }
}

internal const val ArrivalDelayMillis = 350L
private const val PulseMillis = 420
private const val StillMillis = 2_500L
