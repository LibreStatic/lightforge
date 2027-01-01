package com.librestatic.lightforge

import com.librestatic.lightforge.core.data.GalleryHighlight
import com.librestatic.lightforge.core.data.GalleryHighlightKind
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.model.TimelineMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MemoryCardsRouteTest {
    private val saved = GalleryHighlight(
        "selfies",
        GalleryHighlightKind.Selfies,
        TimelineMedia(MediaKey("external_primary", 1), MediaKind.Image, 1, 1_000, 10, 10, 0),
        MediaQuery(),
    )

    @Test fun savedCardsAreNotKnownUntilTheSwitchIsReadAndNeverShowWhenItIsOff() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val shown = MutableSharedFlow<Boolean>(replay = 1)
            val state = memoryCards(shown, flowOf(emptySet()), flowOf(null), listOf(saved), scope)
            assertFalse(state.value.known)

            shown.emit(false)

            assertEquals(MemoryCards(emptyList()), state.first { it.known })
        } finally {
            scope.cancel()
        }
    }
}
