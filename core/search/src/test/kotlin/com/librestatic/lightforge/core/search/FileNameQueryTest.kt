package com.librestatic.lightforge.core.search

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.FileNameQuery.Match
import org.junit.Assert.assertEquals
import org.junit.Test

class FileNameQueryTest {
    @Test fun `the whole name counts with or without its extension and in any case`() {
        for (typed in listOf("IMG_2024.jpg", "img_2024", "Img_2024.JPG", "\"IMG_2024\"", "  img_2024 ")) {
            assertEquals(typed, Match.Exact, FileNameQuery(typed).match("IMG_2024.jpg"))
        }
        assertEquals(Match.Exact, FileNameQuery("cámara (1)").match("Camara (1).png"))
        assertEquals(Match.Exact, FileNameQuery("🐶").match("🐶.png"))
    }

    @Test fun `names that start with the text are prefixes and others are neither`() {
        val query = FileNameQuery("img_2024")
        assertEquals(Match.Prefix, query.match("IMG_20240501.jpg"))
        assertEquals(Match.None, query.match("copy of IMG_2024.jpg"))
        assertEquals(Match.None, query.match(null))
        assertEquals(Match.None, FileNameQuery("").match("IMG.jpg"))
        assertEquals(Match.None, FileNameQuery("🐶").match("IMG.jpg"))
    }

    @Test fun `the words left without filters are compared too`() {
        val query = FileNameQuery("beach 2023", withoutFilters = "beach")
        assertEquals(Match.Exact, query.match("Beach 2023.jpg"))
        assertEquals(Match.Exact, query.match("beach.jpg"))
        assertEquals(Match.Prefix, query.match("beach_2.jpg"))
    }

    @Test fun `a search without words of its own only takes the whole name`() {
        val query = FileNameQuery("photos", prefixes = false)
        assertEquals(Match.Exact, query.match("Photos.jpg"))
        assertEquals(Match.None, query.match("photos_2024.jpg"))
    }

    @Test fun `a pet search takes whole words`() {
        val query = FileNameQuery("dog", wholeWords = true)
        assertEquals(Match.Exact, query.match("Dog.jpg"))
        assertEquals(Match.Prefix, query.match("dog_park.jpg"))
        assertEquals(Match.Prefix, query.match("dog1.jpg"))
        assertEquals(Match.None, query.match("dogma.jpg"))
    }

    @Test fun `exact first then prefixes then the rest in their order`() {
        val hits = listOf(hit(1, "sea.jpg"), hit(2, "beach_2.jpg"), hit(3, "sand.jpg"), hit(4, "Beach.jpg"), hit(5, "beach_1.jpg"))
        assertEquals(listOf(4L, 2L, 5L, 1L, 3L), hits.putFileNamesFirst(FileNameQuery("beach")).ids())
    }

    @Test fun `a named file missing from the first page is added once with its reason`() {
        val name = listOf(SearchMatchReason(SearchMatchReason.Kind.Name))
        val looks = listOf(SearchMatchReason(SearchMatchReason.Kind.Semantic))
        val hits = listOf(hit(1, "sea.jpg", looks), hit(2, "beach_2.jpg", looks))
        val result = hits.putFileNamesFirst(
            FileNameQuery("beach"), listOf(hit(9, "BEACH.png", name), hit(2, "beach_2.jpg", name)),
        )
        assertEquals(listOf(9L, 2L, 1L), result.ids())
        assertEquals(name + looks, result[1].reasons)
    }

    private fun List<MediaSearchHit>.ids() = map { it.key.mediaStoreId }

    private fun hit(id: Long, name: String, reasons: List<SearchMatchReason> = emptyList()) = MediaSearchHit(
        MediaKey("external_primary", id), MediaKind.Image, name, id, 1, false,
        SearchRankingDebug("beach", "test", 1.0, emptyList()), reasons = reasons,
    )
}
