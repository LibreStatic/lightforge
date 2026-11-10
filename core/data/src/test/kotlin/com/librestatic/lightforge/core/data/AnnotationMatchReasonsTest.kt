package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchMatchReason.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnotationMatchReasonsTest {
    private fun kinds(filter: LibraryAnnotationFilter, tags: List<String> = emptyList(), text: String? = null) =
        annotationMatchReasons(filter, tags, text).map { it.kind }

    @Test fun `a tag filter gives the Tag reason`() =
        assertEquals(listOf(Kind.Tag), kinds(LibraryAnnotationFilter(tags = listOf("trip")), listOf("trip")))

    @Test fun `a rating filter gives the Rating reason`() =
        assertEquals(listOf(Kind.Rating), kinds(LibraryAnnotationFilter(ratingMin = 4)))

    @Test fun `a free-text term found in a tag gives Tag`() =
        assertEquals(listOf(Kind.Tag), kinds(LibraryAnnotationFilter(textTerms = listOf("york")), listOf("new york"), "sunset"))

    @Test fun `a free-text term found in the description gives Description`() =
        assertEquals(listOf(Kind.Description), kinds(LibraryAnnotationFilter(textTerms = listOf("sunset")), listOf("trip"), "sunset walk"))

    @Test fun `a term in both gives both reasons in display order`() =
        assertEquals(listOf(Kind.Tag, Kind.Description), kinds(LibraryAnnotationFilter(textTerms = listOf("beach")), listOf("beach"), "beach day"))

    @Test fun `no annotation filter and a term that matches nothing give no reason`() {
        assertEquals(emptyList<Kind>(), kinds(LibraryAnnotationFilter.None, listOf("trip"), "text"))
        assertEquals(emptyList<Kind>(), kinds(LibraryAnnotationFilter(textTerms = listOf("zzz")), listOf("trip"), "text"))
    }

    @Test fun `reasons merge with the ones a hit already has`() {
        val existing = listOf(SearchMatchReason(Kind.Ocr, "hello", listOf(0..4)), SearchMatchReason(Kind.Tag))
        val merged = SearchMatchReason.merge(existing, annotationMatchReasons(LibraryAnnotationFilter(tags = listOf("a"), ratingMin = 3), listOf("a"), null))
        assertEquals(listOf(Kind.Tag, Kind.Rating, Kind.Ocr), merged.map { it.kind })
        assertEquals("hello", merged.last().snippet)
    }
}
