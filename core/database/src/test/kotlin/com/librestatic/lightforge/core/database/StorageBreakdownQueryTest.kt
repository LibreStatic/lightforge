package com.librestatic.lightforge.core.database

import com.librestatic.lightforge.core.model.RawFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageBreakdownQueryTest {
    private val rawMimes = StorageRawMimeTypes.split(',').map { it.trim().trim('\'') }.toSet()
    private val rawExtensions = StorageRawExtensions.trim(',').split(',')

    @Test
    fun rawPredicateMatchesTheSharedRule() {
        assertEquals(RawFormats.mimeTypes, rawMimes)
        assertEquals(RawFormats.extensions, rawExtensions.toSet())
        assertEquals(rawExtensions.size, rawExtensions.toSet().size)
        assertTrue(StorageRawExtensions.startsWith(",") && StorageRawExtensions.endsWith(","))
        assertTrue("LIKE '%raw%'" in StorageRawPredicate)
    }

    @Test
    fun everyCategoryIsEmittedByTheAggregate() {
        StorageCategory.entries.forEach { assertTrue(it.key, "'${it.key}'" in StorageBreakdownSql) }
        assertEquals(1, Regex("GROUP BY category").findAll(StorageBreakdownSql).count())
    }

    @Test
    fun categoriesArePrioritisedInTheDocumentedOrder() {
        val order = listOf("'Trash'", "'Screenshots'", "'Documents'", "'Raw'", "'Videos'", "'Photos'")
            .map { StorageBreakdownSql.indexOf(it) }
        assertEquals(order.sorted(), order)
    }
}
