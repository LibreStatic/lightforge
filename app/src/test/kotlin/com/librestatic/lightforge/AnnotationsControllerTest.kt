package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.normalizeMediaTag
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.photos.TagsRatingRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationsControllerTest {
    private fun key(id: Long) = MediaKey("external_primary", id)

    private class FakeStore(val state: MutableMap<MediaKey, ItemAnnotationState>) : AnnotationsStore {
        override suspend fun snapshot(keys: Collection<MediaKey>) = keys.associateWith { state[it] ?: ItemAnnotationState(emptyList(), 0) }
        override suspend fun addTags(keys: Collection<MediaKey>, tags: Collection<String>) {
            keys.forEach { k ->
                val cur = state[k] ?: ItemAnnotationState(emptyList(), 0)
                val have = cur.tags.map(::normalizeMediaTag).toSet()
                state[k] = cur.copy(tags = cur.tags + tags.filter { normalizeMediaTag(it) !in have })
            }
        }
        override suspend fun removeTags(keys: Collection<MediaKey>, tags: Collection<String>) {
            val gone = tags.map(::normalizeMediaTag).toSet()
            keys.forEach { k -> state[k]?.let { state[k] = it.copy(tags = it.tags.filter { t -> normalizeMediaTag(t) !in gone }) } }
        }
        override suspend fun setRating(keys: Collection<MediaKey>, rating: Int) {
            keys.forEach { k -> state[k] = (state[k] ?: ItemAnnotationState(emptyList(), 0)).copy(rating = rating) }
        }
        override suspend fun setDescription(key: MediaKey, description: String) = Unit
        override fun observeItem(key: MediaKey): Flow<ItemAnnotationDetail> = emptyFlow()
        override fun observeTagSuggestions(): Flow<List<String>> = emptyFlow()
    }

    private fun request(add: List<String> = emptyList(), remove: List<String> = emptyList(), rating: Int? = null) =
        TagsRatingRequest(add, remove, rating)

    // --- planning ---

    @Test
    fun planSkipsItemsThatAlreadyMatch() {
        val before = mapOf(key(1) to ItemAnnotationState(listOf("Sun"), 4), key(2) to ItemAnnotationState(emptyList(), 0))
        val plan = planAnnotationBatch(request(add = listOf("sun"), rating = 4), listOf(key(1), key(2)), before)
        assertEquals(listOf(key(2)), plan.steps.single().keys)
        assertEquals(listOf("sun"), plan.steps.single().addedTags)
        assertEquals(0, plan.steps.single().previousRating)
        assertEquals(1, plan.changedItems)
    }

    @Test
    fun planRecordsRemovedTagsInTheirOldDisplayForm() {
        val before = mapOf(key(1) to ItemAnnotationState(listOf("Café", "Sun"), 0))
        val step = planAnnotationBatch(request(remove = listOf("cafe")), listOf(key(1)), before).steps.single()
        assertEquals(listOf("Café"), step.removedTags)
        assertTrue(step.addedTags.isEmpty())
        assertNull(step.previousRating)
    }

    @Test
    fun planGroupsItemsWithTheSameInverse() {
        val before = mapOf(
            key(1) to ItemAnnotationState(emptyList(), 2),
            key(2) to ItemAnnotationState(emptyList(), 2),
            key(3) to ItemAnnotationState(emptyList(), 5),
        )
        val plan = planAnnotationBatch(request(add = listOf("A"), rating = 1), listOf(key(1), key(2), key(3)), before)
        assertEquals(2, plan.steps.size)
        assertEquals(listOf(key(1), key(2)), plan.steps[0].keys)
        assertEquals(3, plan.changedItems)
    }

    @Test
    fun planTreatsKeysWithoutStateAsEmptyAndClearingAsARatingChange() {
        val plan = planAnnotationBatch(request(rating = 0), listOf(key(9)), emptyMap())
        assertTrue(plan.steps.isEmpty())
        val rated = planAnnotationBatch(request(rating = 0), listOf(key(1)), mapOf(key(1) to ItemAnnotationState(emptyList(), 3)))
        assertEquals(3, rated.steps.single().previousRating)
    }

    @Test
    fun unionKeepsOneDisplayFormPerTagSorted() {
        val union = unionOfTags(listOf(ItemAnnotationState(listOf("Beach", "sun"), 0), ItemAnnotationState(listOf("beach", "Álbum"), 0)))
        assertEquals(listOf("Álbum", "Beach", "sun"), union)
    }

    // --- controller ---

    private fun controller(store: FakeStore, cleared: () -> Unit = {}) =
        AnnotationsController(CoroutineScope(Dispatchers.Unconfined), store, { listOf(key(1), key(2)) }, cleared)

    @Test
    fun applyWritesAndUndoRestoresTagsAndRatings() = runBlocking {
        val store = FakeStore(mutableMapOf(
            key(1) to ItemAnnotationState(listOf("Old", "Keep"), 2),
            key(2) to ItemAnnotationState(listOf("Keep"), 0),
        ))
        var cleared = 0
        val controller = controller(store) { cleared++ }
        controller.open(listOf(key(1), key(2)))
        assertEquals(listOf("Keep", "Old"), controller.sheet.value?.existingTags)

        controller.apply(request(add = listOf("New"), remove = listOf("old"), rating = 5))
        assertEquals(ItemAnnotationState(listOf("Keep", "New"), 5), store.state[key(1)])
        assertEquals(ItemAnnotationState(listOf("Keep", "New"), 5), store.state[key(2)])
        val outcome = controller.outcome.value!!
        assertEquals(AnnotationsOutcomeKind.Applied, outcome.kind)
        assertEquals(2, outcome.changed)
        assertTrue(outcome.canUndo)
        assertNull(controller.sheet.value)
        assertEquals(1, cleared)

        controller.undo(outcome.id)
        assertEquals(setOf("Old", "Keep"), store.state[key(1)]!!.tags.toSet())
        assertEquals(2, store.state[key(1)]!!.rating)
        assertEquals(listOf("Keep"), store.state[key(2)]!!.tags)
        assertEquals(0, store.state[key(2)]!!.rating)
        assertEquals(AnnotationsOutcomeKind.Undone, controller.outcome.value!!.kind)
    }

    @Test
    fun anUndoOfAnOlderBatchIsIgnored() = runBlocking {
        val store = FakeStore(mutableMapOf())
        val controller = controller(store)
        controller.open(listOf(key(1), key(2)))
        controller.apply(request(add = listOf("A")))
        val first = controller.outcome.value!!
        controller.open(listOf(key(1), key(2)))
        controller.apply(request(add = listOf("B")))
        controller.undo(first.id)
        assertEquals(listOf("A", "B"), store.state[key(1)]!!.tags)
    }

    @Test
    fun nothingChangingOffersNoUndo() = runBlocking {
        val store = FakeStore(mutableMapOf(key(1) to ItemAnnotationState(listOf("A"), 0)))
        val controller = controller(store)
        controller.open(listOf(key(1)))
        controller.apply(request(add = listOf("a")))
        val outcome = controller.outcome.value!!
        assertEquals(0, outcome.changed)
        assertTrue(!outcome.canUndo)
    }

    @Test
    fun emptyRequestOnlyClosesTheSheet() = runBlocking {
        val controller = controller(FakeStore(mutableMapOf()))
        controller.open(listOf(key(1)))
        assertNotNull(controller.sheet.value)
        controller.apply(request())
        assertNull(controller.sheet.value)
        assertNull(controller.outcome.value)
    }

    @Test
    fun singleItemEditsWriteThrough() = runBlocking {
        val store = FakeStore(mutableMapOf())
        val controller = controller(store)
        controller.addTag(key(1), "Trip")
        controller.setRating(key(1), 3)
        controller.removeTag(key(1), "trip")
        assertEquals(ItemAnnotationState(emptyList(), 3), store.state[key(1)])
    }
}
