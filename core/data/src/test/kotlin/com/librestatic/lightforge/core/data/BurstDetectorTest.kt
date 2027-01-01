package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.*
import org.junit.Test

class BurstDetectorTest {
    private var nextId = 1L

    private fun photo(name: String, folder: String = "DCIM/Camera/", taken: Long? = null, burstId: String? = null) =
        BurstCandidate(MediaKey("external_primary", nextId++), name, folder, taken, burstId)

    private fun names(group: BurstGroup) = group.members.map { it.displayName }

    @Test
    fun pixelBurstUsesTheCoverFile() {
        val frames = listOf(
            photo("00000IMG_00000_BURST20240101123456789.jpg"),
            photo("00001IMG_00001_BURST20240101123456789.jpg"),
            photo("00002IMG_00002_BURST20240101123456789_COVER.jpg"),
            photo("00000IMG_00000_BURST20240101130000000_COVER.jpg"),
        )
        val groups = BurstDetector.detect(frames)
        assertEquals(1, groups.size)
        assertEquals(3, groups[0].members.size)
        assertEquals("00002IMG_00002_BURST20240101123456789_COVER.jpg", groups[0].cover.displayName)
        assertEquals("00000IMG_00000_BURST20240101123456789.jpg", groups[0].members.first().displayName)
    }

    @Test
    fun motorolaAndXiaomiSuffixBurstsGroupByStem() {
        val frames = listOf(
            photo("IMG_20240101_120000_BURST001.jpg"),
            photo("IMG_20240101_120000_BURST002.jpg"),
            photo("IMG_20240101_120000_BURST003_COVER.jpg"),
            photo("IMG_20240101_130000_BURST001.jpg"),
            photo("IMG_20240101_130000_BURST002.jpg"),
        )
        val groups = BurstDetector.detect(frames)
        assertEquals(2, groups.size)
        assertEquals("IMG_20240101_120000_BURST003_COVER.jpg", groups[0].cover.displayName)
        assertEquals("IMG_20240101_130000_BURST001.jpg", groups[1].cover.displayName)
    }

    @Test
    fun bareBurstNamesGroupBySharedTimestamp() {
        val groups = BurstDetector.detect(
            listOf(photo("BURST20200101123456789_1.jpg"), photo("BURST20200101123456789_2.jpg"))
        )
        assertEquals(1, groups.size)
        assertEquals("BURST20200101123456789_1.jpg", groups[0].cover.displayName)
    }

    @Test
    fun samsungNumberedRunIsABurstButALoneShotIsNot() {
        val base = 1_700_000_000_000L
        val groups = BurstDetector.detect(
            listOf(
                photo("20240101_123456_001.jpg", taken = base),
                photo("20240101_123456_002.jpg", taken = base + 400),
                photo("20240101_123456_003.jpg", taken = base + 800),
                photo("20240101_130000_001.jpg", taken = base + 60_000),
            )
        )
        assertEquals(1, groups.size)
        assertEquals(3, groups[0].members.size)
        assertEquals("20240101_123456_001.jpg", groups[0].cover.displayName)
    }

    @Test
    fun samsungGapsAndLongSpansSplitTheRun() {
        val base = 1_700_000_000_000L
        val groups = BurstDetector.detect(
            listOf(
                photo("20240101_123456_001.jpg", taken = base),
                photo("20240101_123456_002.jpg", taken = base + 100),
                photo("20240101_123456_007.jpg", taken = base + 200),
            )
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].members.size)
        val far = BurstDetector.detect(
            listOf(
                photo("20240101_123456_001.jpg", taken = base),
                photo("20240101_123456_002.jpg", taken = base + 60_000),
            )
        )
        assertTrue(far.isEmpty())
    }

    @Test
    fun sameNameInDifferentFoldersNeverMerges() {
        val groups = BurstDetector.detect(
            listOf(
                photo("IMG_1_BURST001.jpg", folder = "DCIM/Camera/"),
                photo("IMG_1_BURST002.jpg", folder = "DCIM/Other/"),
            )
        )
        assertTrue(groups.isEmpty())
    }

    @Test
    fun cameraBurstIdGroupsAcrossNamesAndFolders() {
        val groups = BurstDetector.detect(
            listOf(
                photo("IMG_0001.HEIC", burstId = "uuid-1", taken = 1),
                photo("IMG_0002.HEIC", folder = "Pictures/", burstId = "uuid-1", taken = 2),
                photo("IMG_0003.HEIC", burstId = "uuid-2", taken = 3),
            )
        )
        assertEquals(1, groups.size)
        assertEquals(listOf("IMG_0001.HEIC", "IMG_0002.HEIC"), names(groups[0]))
    }

    @Test
    fun openCineCamShotsWithTheSameIdAreABurst() {
        val first = "OCC_0f8fad5b-d9cb-469f-a165-70867728950e"
        val second = "OCC_7c9e6679-7425-40de-944b-e07fc1f90ae7"
        val groups = BurstDetector.detect(
            listOf(
                photo("${first}_02.jpg"), photo("${first}_01.jpg"), photo("${first}_03.jpg"),
                photo("${second}_01.jpg"), photo("${second}_01.dng"),
            )
        )
        assertEquals(1, groups.size)
        assertEquals(listOf("${first}_01.jpg", "${first}_02.jpg", "${first}_03.jpg"), names(groups[0]))
        assertTrue(BurstDetector.mightBeBurst("${first}_01.jpg"))
        assertFalse(BurstDetector.mightBeBurst("$first.mp4"))
    }

    @Test
    fun motorolaPhotosTakenOneAfterAnotherAreNotABurst() {
        val names = listOf("IMG_20261228_103930805_HDR.jpg", "IMG_20261228_103930958_HDR.jpg", "IMG_20261228_103931117_HDR.jpg")
        assertTrue(BurstDetector.detect(names.map { photo(it) }).isEmpty())
    }

    @Test
    fun ordinaryNamesAreIgnored() {
        assertTrue(BurstDetector.detect(listOf(photo("IMG_20240101_120000.jpg"), photo("IMG_20240101_120001.jpg"))).isEmpty())
        assertFalse(BurstDetector.mightBeBurst("IMG_20240101_120000.jpg"))
        assertFalse(BurstDetector.mightBeBurst(null))
        assertTrue(BurstDetector.mightBeBurst("IMG_x_burst001.jpg"))
        assertTrue(BurstDetector.mightBeBurst("20240101_123456_001.jpg"))
    }

    @Test
    fun oversizedBurstIsSplitAtTheCapAndNeverLeavesASingleton() {
        val frames = (1..BurstDetector.MaxBurstSize + 1).map { photo("IMG_9_BURST%04d.jpg".format(it)) }
        assertTrue(BurstDetector.detect(frames).all { it.members.size in 2..BurstDetector.MaxBurstSize })
        assertEquals(1, BurstDetector.detect(frames).size)
        val more = (1..BurstDetector.MaxBurstSize + 2).map { photo("IMG_8_BURST%04d.jpg".format(it)) }
        assertEquals(listOf(BurstDetector.MaxBurstSize, 2), BurstDetector.detect(more).map { it.members.size })
    }
}
