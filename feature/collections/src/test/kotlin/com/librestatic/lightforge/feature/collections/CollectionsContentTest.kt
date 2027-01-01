package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.data.DocumentCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionsContentTest {
    @Test
    fun tileColumnsFollowWidthWithATwoColumnFloor() {
        assertEquals(2, collectionGridColumns(200.dp))
        assertEquals(2, collectionGridColumns(328.dp))
        assertEquals(2, collectionGridColumns(495.dp))
        assertEquals(3, collectionGridColumns(496.dp))
        assertEquals(5, collectionGridColumns(840.dp))
        assertEquals(6, collectionGridColumns(1_600.dp))
    }

    @Test
    fun collectionRowsOnlyAllocateTheRowsRequiredByLoadedItems() {
        assertEquals(0, collectionRowCount(itemCount = 0, columns = 4))
        assertEquals(1, collectionRowCount(itemCount = 1, columns = 4))
        assertEquals(1, collectionRowCount(itemCount = 4, columns = 4))
        assertEquals(2, collectionRowCount(itemCount = 5, columns = 4))
    }

    @Test
    fun libraryEmptyOnlyWhenEveryLibrarySourceIsEmptyAndSettled() {
        fun empty(
            virtual: Int = 0, physical: Int = 0, settled: Boolean = true, moments: Int = 0,
            documents: Long = 0, people: Long = 0, archive: Long = 0, trash: Long = 0, pets: Long = 0,
        ) = collectionsLibraryEmpty(virtual, physical, settled, moments, documents, people, archive, trash, pets)
        assertEquals(true, empty())
        assertEquals(false, empty(settled = false))
        assertEquals(false, empty(virtual = 1))
        assertEquals(false, empty(physical = 1))
        assertEquals(false, empty(moments = 1))
        assertEquals(false, empty(documents = 1))
        assertEquals(false, empty(people = 1))
        assertEquals(false, empty(archive = 1))
        assertEquals(false, empty(trash = 1))
        assertEquals(false, empty(pets = 1))
    }

    @Test
    fun documentsEmptyStatusOffersOneActionOnlyWhenUseful() {
        assertEquals(R.string.documents_none_start, documentsEmptyStatusText(DocumentsAnalysisStatus.NotStarted).actionLabel)
        assertEquals(R.string.documents_none_resume, documentsEmptyStatusText(DocumentsAnalysisStatus.Paused).actionLabel)
        assertEquals(null, documentsEmptyStatusText(DocumentsAnalysisStatus.Running).actionLabel)
        assertEquals(R.string.documents_none_running, documentsEmptyStatusText(DocumentsAnalysisStatus.Running).body)
    }

    @Test
    fun documentFiltersStayReachableUntilBothListsAreEmpty() {
        val all = DocumentCategory.All
        assertEquals(false, showDocumentsAnalysisPrompt(all, "", true, true))
        assertEquals(false, showDocumentsAnalysisPrompt(all, "", true, null))
        assertEquals(false, showDocumentsAnalysisPrompt(all, "", false, false))
        assertEquals(false, showDocumentsAnalysisPrompt(all, "scan", true, false))
        assertEquals(false, showDocumentsAnalysisPrompt(DocumentCategory.Excluded, "", true, false))
        assertEquals(true, showDocumentsAnalysisPrompt(all, "", true, false))
    }
}
