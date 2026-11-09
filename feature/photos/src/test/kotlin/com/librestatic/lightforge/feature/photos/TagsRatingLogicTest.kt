package com.librestatic.lightforge.feature.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagsRatingLogicTest {
    @Test
    fun emptyRequestHasNothingToApply() {
        val request = buildTagsRatingRequest(emptyList(), emptyList(), null)
        assertTrue(request.isEmpty)
        assertNull(request.rating)
    }

    @Test
    fun clearingTheRatingIsARequest() {
        assertFalse(buildTagsRatingRequest(emptyList(), emptyList(), 0).isEmpty)
    }

    @Test
    fun tagsAreTrimmedAndDeduplicatedByKey() {
        val request = buildTagsRatingRequest(listOf(" Beach ", "beach", "Café", "cafe", "  "), listOf("Old", " old"), 3)
        assertEquals(listOf("Beach", "Café"), request.addTags)
        assertEquals(listOf("Old"), request.removeTags)
        assertEquals(3, request.rating)
    }

    @Test
    fun aTagBothAddedAndRemovedIsOnlyAdded() {
        val request = buildTagsRatingRequest(listOf("Sun"), listOf("sun", "rain"), null)
        assertEquals(listOf("Sun"), request.addTags)
        assertEquals(listOf("rain"), request.removeTags)
    }

    @Test
    fun ratingIsClamped() {
        assertEquals(5, buildTagsRatingRequest(emptyList(), emptyList(), 9).rating)
    }
}
