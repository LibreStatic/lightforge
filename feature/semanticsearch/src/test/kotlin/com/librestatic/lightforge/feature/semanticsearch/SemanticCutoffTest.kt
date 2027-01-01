package com.librestatic.lightforge.feature.semanticsearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticCutoffTest {
    private fun kept(model: String, query: String, vararg scores: Pair<String, Float>) =
        SemanticCutoff.matches(model, query, scores.toList()).map { it.first }

    @Test fun unrelatedPhotosDoNotMatchJustBecauseTheyAreAboveZero() {
        // Typical scores of photos without the subject on the balanced model.
        assertEquals(emptyList<String>(), kept("tinyclip-balanced", "guitar", "a" to 0.29f, "b" to 0.27f, "c" to 0.18f))
        assertEquals(emptyList<String>(), kept("tinyclip-quality", "guitar", "a" to 0.18f, "b" to 0.12f))
    }

    @Test fun recordedTrueMatchesAreKeptBestFirst() {
        // Reference scores of docs/evidence/own-sync-offline-packs.
        assertEquals(listOf("cat"), kept("tinyclip-balanced", "cat", "other" to 0.28f, "cat" to 0.374f))
        assertEquals(listOf("cat"), kept("tinyclip-quality", "cat", "other" to 0.17f, "cat" to 0.287f))
        assertEquals(listOf("low"), kept("tinyclip-quality", "burger", "low" to 0.196f, "other" to 0.12f))
        assertEquals(listOf("best", "also"), kept("tinyclip-balanced", "burger", "also" to 0.33f, "best" to 0.374f))
    }

    @Test fun aClearMatchHidesTheLongTail() {
        assertEquals(listOf("true"), kept("tinyclip-balanced", "penguins", "true" to 0.42f, "tail" to 0.33f))
    }

    @Test fun phrasesScoreLowerAndGetALowerLimit() {
        assertEquals(listOf("car"), kept("tinyclip-balanced", "red car on the street", "car" to 0.296f, "other" to 0.22f))
        assertEquals(emptyList<String>(), kept("tinyclip-balanced", "car", "car" to 0.296f))
        // Punctuation is not a second word.
        assertEquals(emptyList<String>(), kept("tinyclip-balanced", "car !", "car" to 0.296f))
    }

    @Test fun anUnknownModelKeepsThePermissiveLimit() {
        assertEquals(listOf("a", "b"), kept("other", "x", "a" to 0.2f, "b" to 0.16f, "c" to 0.15f))
        assertTrue(kept("other", "x").isEmpty())
    }
}
