package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CastQueueTest {
    private val src = object : CastSource {
        override val mimeType = "image/jpeg"
        override val length: Long? = 1
        override fun openStream(offset: Long, length: Long?): InputStream = ByteArrayInputStream(ByteArray(1))
    }

    private fun item(id: String, private: Boolean = false) = CastItem(id, id, CastKind.Image, src, private)

    @Test fun privateItemsAreRejected() = runTest {
        val q = CastQueue(backgroundScope)
        assertTrue(q.add(item("a")))
        assertFalse(q.add(item("secret", private = true)))
        assertEquals(1, q.setItems(listOf(item("x"), item("p", private = true), item("y"))))
        assertEquals(listOf("x", "y"), q.state.value.items.map { it.id })
    }

    @Test fun navigation() = runTest {
        val q = CastQueue(backgroundScope)
        q.setItems(listOf(item("a"), item("b"), item("c")), startIndex = 1)
        assertEquals("b", q.state.value.current?.id)
        assertTrue(q.next())
        assertFalse(q.next())
        assertTrue(q.previous()); assertTrue(q.previous())
        assertFalse(q.previous())
        assertEquals("a", q.state.value.current?.id)
    }

    @Test fun slideshowAdvancesAndStopsAtEnd() = runTest {
        val q = CastQueue(backgroundScope)
        q.setItems(listOf(item("a"), item("b"), item("c")))
        q.startSlideshow(3_000)
        advanceTimeBy(2_999); runCurrent()
        assertEquals(0, q.state.value.index)
        advanceTimeBy(2); runCurrent()
        assertEquals(1, q.state.value.index)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(2, q.state.value.index)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(2, q.state.value.index)
        assertFalse(q.slideshowRunning)
    }

    @Test fun stopSlideshowCancelsTimer() = runTest {
        val q = CastQueue(backgroundScope)
        q.setItems(listOf(item("a"), item("b")))
        q.startSlideshow(1_000)
        q.stopSlideshow()
        advanceTimeBy(5_000); runCurrent()
        assertEquals(0, q.state.value.index)
    }
}
