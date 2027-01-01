package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/** A card to bring into view. One that only [appeared] matters if it landed before what the row is showing. */
internal data class CardToReveal(val index: Int, val cameBack: Boolean)

/** The first card that was [gone] and is back, else the first one that was not there [before], else null. */
internal fun cardToReveal(before: List<String>, now: List<String>, gone: List<String>): CardToReveal? {
    now.indexOfFirst { it in gone }.let { if (it >= 0) return CardToReveal(it, cameBack = true) }
    return now.indexOfFirst { it !in before }.takeIf { it >= 0 }?.let { CardToReveal(it, cameBack = false) }
}

/**
 * The row keeps the card it was showing in place, so one that comes back before it (Undo, hidden cards shown again)
 * would be left outside. A new card further along does not move the row. Saved with the screen, because cards can
 * come back while Photos is not shown.
 */
@Composable
internal fun RevealReturningCards(row: LazyListState, ids: List<String>) {
    var seen by rememberSaveable { mutableStateOf(ids) }
    var gone by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(ids) {
        val card = cardToReveal(seen, ids, gone)
        gone = (gone + seen).distinct().filterNot { it in ids }.takeLast(GoneRemembered)
        seen = ids
        if (card == null) return@LaunchedEffect
        // Once the row is laid out with them.
        withFrameNanos {}
        if (row.isScrollInProgress) return@LaunchedEffect
        if (!card.cameBack && card.index > row.firstVisibleItemIndex) return@LaunchedEffect
        val layout = row.layoutInfo
        val whole = layout.visibleItemsInfo.any {
            it.index == card.index && it.offset >= 0 &&
                it.offset + it.size <= layout.viewportEndOffset - layout.afterContentPadding
        }
        if (!whole) row.animateScrollToItem(card.index)
    }
}

private const val GoneRemembered = 20
