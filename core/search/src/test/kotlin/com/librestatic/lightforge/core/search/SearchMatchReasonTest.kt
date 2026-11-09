package com.librestatic.lightforge.core.search

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class SearchMatchReasonTest {
    private fun r(kind: SearchMatchReason.Kind, snippet: String? = null) = SearchMatchReason(kind, snippet)

    @Test
    fun mergeDedupesByKindAndOrdersByPriority() {
        val merged = SearchMatchReason.merge(
            listOf(r(SearchMatchReason.Kind.Semantic), r(SearchMatchReason.Kind.Name)),
            listOf(r(SearchMatchReason.Kind.Person), r(SearchMatchReason.Kind.Semantic)),
        )
        assertEquals(
            listOf(SearchMatchReason.Kind.Person, SearchMatchReason.Kind.Name, SearchMatchReason.Kind.Semantic),
            merged.map { it.kind },
        )
        assertEquals(SearchMatchReason.Kind.Person, merged.primary?.kind)
    }

    @Test
    fun mergeKeepsTheReasonThatCarriesASnippet() {
        val merged = SearchMatchReason.merge(
            listOf(r(SearchMatchReason.Kind.Ocr)),
            listOf(r(SearchMatchReason.Kind.Ocr, "total 40")),
        )
        assertEquals("total 40", merged.single().snippet)
    }

    @Test
    fun ocrOutranksNameAndSemantic() {
        val merged = SearchMatchReason.merge(
            listOf(r(SearchMatchReason.Kind.Semantic), r(SearchMatchReason.Kind.Name), r(SearchMatchReason.Kind.Ocr)),
        )
        assertEquals(SearchMatchReason.Kind.Ocr, merged.first().kind)
    }

    @Test
    fun highlightIgnoresCaseAndAccents() {
        val text = "Factura de Camión: CAMIONES y camion"
        assertEquals(listOf(11..16, 19..26, 30..35), SearchMatchReason.highlightRanges(text, listOf("camion")))
    }

    @Test
    fun highlightOnlyMatchesWordStarts() {
        assertEquals(emptyList<IntRange>(), SearchMatchReason.highlightRanges("scamion", listOf("camion")))
    }

    @Test
    fun highlightMergesOverlapsFromSeveralTerms() {
        assertEquals(listOf(0..6), SearchMatchReason.highlightRanges("invoice", listOf("inv", "invoice")))
    }

    @Test
    fun propertiesMapToReasonsAndIgnoreNormalizedText() {
        val reasons = SearchMatchReason.fromProperties(
            listOf("normalizedText", "displayName", "ocrText", "personIds"),
            listOf("recibo"),
        ) { if (it == "ocrText") "Un Recibo de pago" else null }
        assertEquals(
            listOf(SearchMatchReason.Kind.Person, SearchMatchReason.Kind.Ocr, SearchMatchReason.Kind.Name),
            reasons.map { it.kind },
        )
        val ocr = reasons.first { it.kind == SearchMatchReason.Kind.Ocr }
        assertEquals("Un Recibo de pago", ocr.snippet)
        assertEquals(listOf(3..8), ocr.highlights)
    }

    @Test
    fun ocrWithoutSnippetStillReports() {
        val ocr = SearchMatchReason.fromProperties(listOf("ocrText"), listOf("a")).single()
        assertNull(ocr.snippet)
    }
}
