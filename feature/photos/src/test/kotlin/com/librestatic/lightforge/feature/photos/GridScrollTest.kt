package com.librestatic.lightforge.feature.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridScrollTest {
    private fun travel(tiles: Int, columns: Int, rowPx: Float = 100f, viewportPx: Int = 1_000, placed: PlacedDays? = null, folders: Int = 0) =
        GridTravel(placed, folders, tiles, columns, titlePx = 40f, rowPx, viewportPx)

    private fun days(count: Int, grouping: PhotosGrouping = PhotosGrouping.Day, perDay: Int) =
        GridDays.of(count, grouping, java.time.ZoneOffset.UTC) { (20_000L - it / perDay) * 86_400_000L }!!

    @Test
    fun theHandleGoesFromTheFirstRowToTheLastScreen() {
        val travel = travel(tiles = 1_000, columns = 4)
        assertEquals(24_000f, travel.reach, 0.01f)
        assertEquals(0f, travel.fraction(0f), 0f)
        assertEquals(1f, travel.fraction(24_000f), 0f)
        assertEquals(480, travel.tileOf(travel.at(0.5f).first))
        val (place, px) = travel.at(1_750f / 24_000f)
        assertEquals(68, place.at)
        assertEquals(50f, px.toFloat(), 1f)
        assertEquals(1_700f, travel.topOf(place), 0f)
    }

    @Test
    fun theHandleIsThereWheneverTheGridScrollsAsInPhotos() {
        assertEquals("all in sight", 0f, travel(tiles = 30, columns = 3).reach, 0f)
        // A folder of 117 on the inner screen of a foldable: little more than two screens.
        assertTrue(travel(tiles = 117, columns = 8, viewportPx = 700).reach > 0f)
        assertEquals("nothing was measured yet", 0f, travel(tiles = 9_000, columns = 3, rowPx = 0f).reach, 0f)
        assertEquals(0f, travel(tiles = 2, columns = 3).fraction(1f), 0f)
    }

    @Test
    fun theHandleCountsTheTitlesAndTheFoldersToo() {
        // 5 folders and 100 photos of ten days with 4 columns; the days flow, so no row is left short in a month.
        val placed = PlacedDays(days(100, perDay = 10), columns = 4)
        val travel = travel(tiles = 105, columns = 4, placed = placed, folders = 5)
        val titles = (0 until placed.lines).count { placed.isTitle(placed.startOf(it)) }
        assertEquals(200f + titles * 40f + (placed.lines - titles) * 100f - 1_000f, travel.reach, 0.01f)
        for (line in 0 until placed.lines) {
            val top = travel.topOf(GridTravel.Place(placed.startOf(line), dated = true))
            if (top >= travel.reach) break
            val (place, px) = travel.at((top + 1f) / travel.reach)
            assertEquals(placed.startOf(line), place.at)
            assertTrue("line $line: $px", px in 0..1)
        }
        assertEquals("the folders come first", 4, travel.tileOf(travel.at(120f / travel.reach).first))
        assertEquals(5, travel.tileOf(GridTravel.Place(0, dated = true)))
    }

    @Test
    fun eachPhotoHasOnePlaceBelowTheTitleOfItsDay() {
        for (grouping in PhotosGrouping.entries) for (columns in 1..9) for (flows in listOf(true, false)) {
            val days = days(137, grouping, perDay = 6)
            val placed = PlacedDays(days, columns, flows)
            val shown = (0 until placed.size).map(placed::mediaAt).filter { it >= 0 }
            assertEquals("$grouping $columns", (0 until 137).toList(), shown)
            for (media in 0 until 137) assertEquals(media, placed.mediaAt(placed.displayOf(days.entryOf(media))))
            val keys = (0 until placed.size).filter { placed.mediaAt(it) < 0 }.map(placed::keyOf)
            assertEquals("the grid ends with two equal keys", keys.size, keys.toSet().size)
            assertEquals(137, days.starts.indices.sumOf { days.mediaOf(it).count() }.let { if (grouping == PhotosGrouping.None) 137 else it })
        }
    }

    @Test
    fun aDayThatComesBackHasAnotherKey() {
        // While a folder arrives its photos are not in order yet.
        val dates = listOf(5L, 4L, 5L, 3L, 4L)
        val days = GridDays.of(5, PhotosGrouping.Day, java.time.ZoneOffset.UTC) { dates[it] * 86_400_000L }!!
        assertEquals(5, days.titleKeys.toSet().size)
    }

    @Test
    fun theYearsAreWhereTheirFirstPhotoIs() {
        val dates = listOf(java.time.LocalDate.of(2026, 1, 2), java.time.LocalDate.of(2025, 12, 31), java.time.LocalDate.of(2025, 1, 1), java.time.LocalDate.of(2020, 5, 5))
        val days = GridDays.of(4, PhotosGrouping.None, java.time.ZoneOffset.UTC) { dates[it].toEpochDay() * 86_400_000L }!!
        assertEquals(listOf(0 to 2026, 1 to 2025, 3 to 2020), days.years)
        assertEquals(0, days.starts.size)
        // Two were just deleted and the dates are not read again yet.
        assertEquals(listOf(0 to 2026, 1 to 2025), days.sizedTo(2)!!.years)
        assertEquals(null, days.sizedTo(0))
    }

    @Test
    fun aHundredThousandPhotosArePlacedInAnInstant() {
        val days = days(100_000, perDay = 7)
        PlacedDays(days, 4)
        val start = System.nanoTime()
        repeat(5) { PlacedDays(days, 3 + it) }
        val millis = (System.nanoTime() - start) / 5_000_000
        assertTrue("$millis ms", millis < 400)
        println("placing 100,000: $millis ms")
    }

    @Test
    fun aNameIsKnownByItsNumberOrItsFirstLetters() {
        assertEquals("2024", scrollLabelOf("2024-05 Trip"))
        assertEquals("Im", scrollLabelOf("img_001.jpg"))
        assertEquals("É", scrollLabelOf(" é t\u00e9"))
        assertEquals("\uD83D\uDE00a", scrollLabelOf("\uD83D\uDE00abc"))
        assertEquals("", scrollLabelOf(" "))
    }
}
