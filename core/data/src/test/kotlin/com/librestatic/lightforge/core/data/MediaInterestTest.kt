package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.InterestRow
import com.librestatic.lightforge.core.model.FeaturedSize
import com.librestatic.lightforge.core.model.MediaKey
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaInterestTest {
    private fun row(
        labels: String? = null, faces: Int? = null, quality: Float? = null, area: Long? = null, detail: Float? = 100f,
        favorite: Boolean = false, width: Int = 4000, height: Int = 3000, path: String = "DCIM/Camera/", animated: Boolean = false,
    ) = InterestRow(
        "external_primary", 1, 1, width, height, 0, favorite, animated, "IMG_1.jpg", "Camera", path, detail, null, labels, faces, quality, area,
    )

    private fun score(row: InterestRow) = MediaInterest.score(row, 100f)

    @Test
    fun peoplePetsAndPlacesStandOut() {
        assertTrue(score(row(labels = "dog:0.92,floor:0.7")) >= MediaInterest.MediumScore)
        assertTrue(score(row(faces = 3, quality = 0.85f, area = 60_000)) >= MediaInterest.MediumScore)
        assertTrue(score(row(labels = "mountain:0.9,sky:0.95", detail = 200f)) >= MediaInterest.MediumScore)
        assertTrue(score(row(labels = "dog:0.92", favorite = true)) >= MediaInterest.LargeScore)
    }

    @Test
    fun everydayObjectsAndPaperworkDoNot() {
        assertTrue(score(row()) < MediaInterest.MediumScore)
        assertTrue(score(row(labels = "food:0.95", detail = 200f)) < MediaInterest.MediumScore)
        assertTrue("a favorite alone", score(row(favorite = true)) < MediaInterest.MediumScore)
        assertEquals(0f, score(row(labels = "dog:0.9,document:0.8")))
        assertEquals(0f, score(row(labels = "dog:0.9", path = "Pictures/Screenshots/")))
        assertEquals(0f, score(row(labels = "beach:0.9", width = 9000, height = 2000)))
        assertEquals(0f, score(row(labels = "dog:0.9", animated = true)))
    }

    @Test
    fun aBlurryTakeLosesToASharpOne() {
        assertTrue(score(row(labels = "cat:0.9", detail = 15f)) < MediaInterest.MediumScore)
        assertTrue(score(row(labels = "cat:0.9", detail = 250f)) > score(row(labels = "cat:0.9", detail = 90f)))
    }

    private fun item(id: Long, score: Float, day: Int = 1, cluster: String? = null) =
        ScoredMedia(MediaKey("external_primary", id), LocalDate.of(2026, 12, day), score, cluster)

    @Test
    fun eachDayShowsItsBestSpacedOut() {
        val day = (0L until 40).map { item(it, if (it in listOf(3L, 5L, 20L)) 0.6f + it / 100f else 0.1f) }
        assertEquals(mapOf(5L to FeaturedSize.Medium, 20L to FeaturedSize.Large), ids(MediaInterest.choose(day)))
    }

    @Test
    fun oneTakePerShotAndNothingOnDaysWithTooLittle() {
        val same = (0L until 40).map { item(it, if (it == 2L || it == 30L) 0.6f else 0.1f, cluster = "a".takeIf { _ -> it == 2L || it == 30L }) }
        assertEquals(1, MediaInterest.choose(same).size)
        assertTrue(MediaInterest.choose((0L until 3).map { item(it, 0.9f) }).isEmpty())
        assertTrue(MediaInterest.choose((0L until 30).map { item(it, 0.4f) }).isEmpty())
        val twoDays = (0L until 20).map { item(it, if (it % 10 == 0L) 0.9f else 0f, day = 20 - (it / 10).toInt()) }
        assertEquals(setOf(0L, 10L), ids(MediaInterest.choose(twoDays)).keys)
    }

    private fun ids(chosen: Map<MediaKey, FeaturedSize>) = chosen.mapKeys { it.key.mediaStoreId }
}
