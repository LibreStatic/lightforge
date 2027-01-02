package com.librestatic.lightforge.feature.collections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageUsageMathTest {
    @Test
    fun percentsAddUpToOneHundred() {
        val p = storagePercents(listOf(1, 1, 1))
        assertEquals(100, p.sum())
        assertEquals(listOf(34, 33, 33), p)
    }

    @Test
    fun percentsOfNothingAreZero() {
        assertEquals(listOf(0, 0), storagePercents(listOf(0, 0)))
        assertEquals(emptyList<Int>(), storagePercents(emptyList()))
    }

    @Test
    fun aSingleCategoryIsEverything() {
        assertEquals(listOf(100, 0), storagePercents(listOf(500, 0)))
    }

    @Test
    fun tinySegmentKeepsAVisibleWidthAndWeightsStayNormalised() {
        val w = storageBarWeights(listOf(1_000_000, 1, 0, 1_000_000))
        assertEquals(0.02f, w[1], 1e-6f)
        assertEquals(0f, w[2], 0f)
        assertEquals(1f, w.sum(), 1e-4f)
        assertEquals(w[0], w[3], 1e-6f)
    }

    @Test
    fun weightsWithoutTinySegmentsAreProportional() {
        assertEquals(listOf(0.75f, 0.25f), storageBarWeights(listOf(3, 1)))
        assertTrue(storageBarWeights(listOf(0, 0)).all { it == 0f })
    }

    @Test
    fun folderFractionsAreRelativeToTheBiggest() {
        assertEquals(listOf(1f, 0.5f, 0.25f), storageFolderFractions(listOf(8, 4, 2)))
        assertEquals(listOf(0f), storageFolderFractions(listOf(0)))
    }

    @Test
    fun onlyFoldersWithABucketCanBeOpened() {
        assertTrue(StorageFolderUi("external_primary", "DCIM/Camera/", 42, "Camera", 10, 3).openable)
        assertFalse(StorageFolderUi("external_primary", "X/", null, "X", 10, 3).openable)
    }
}
