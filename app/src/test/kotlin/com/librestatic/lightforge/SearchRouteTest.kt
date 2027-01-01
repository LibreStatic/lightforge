package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.feature.search.SearchedPet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRouteTest {
    @Test
    fun onlyAPureDogOrCatSearchGetsThePetMessage() {
        assertEquals(SearchedPet.Dog, searchedPetOf(" Perro ", "es"))
        assertEquals(SearchedPet.Cat, searchedPetOf("cats", "es"))
        assertNull(searchedPetOf("perro en la playa", "es"))
        assertNull(searchedPetOf("unicorn", "en"))
        assertNull(searchedPetOf("", "en"))
        // A conversation in English, a cat in French and in the Cats collection of any language.
        assertNull(searchedPetOf("chat", "en"))
        assertEquals(SearchedPet.Cat, searchedPetOf("chat", "fr"))
        assertEquals(SearchedPet.Cat, searchedPetOf("chats", null))
    }

    @Test
    fun onlyAnotherSearchDropsTheSelection() {
        val shown = GallerySearchUiState(query = "playa ")
        assertEquals(false, shown.isAnotherSearch("playa", petCollectionOnly = false))
        assertEquals(true, shown.isAnotherSearch("perro", petCollectionOnly = false))
        assertEquals(true, GallerySearchUiState(query = "Dogs").isAnotherSearch("Dogs", petCollectionOnly = true))
    }

    @Test
    fun aSelectedResultKeepsItsNameAndIdentity() {
        val hit = MediaSearchHit(
            key = MediaKey("external_primary", 7), kind = MediaKind.Video, displayName = "clip.mp4",
            timelineSortMillis = 5, generationModified = 3, favorite = true,
            debug = SearchRankingDebug("clip", "test", 1.0, emptyList()), durationMillis = 9, width = 4, height = 2,
        )
        val media = hit.toTimelineMedia()
        assertEquals(hit.key, media.key)
        assertEquals(MediaKind.Video, media.kind)
        assertEquals("clip.mp4", media.displayName)
        assertEquals(9L, media.durationMillis)
        assertEquals(3L, media.generationModified)
    }

    @Test
    fun editingTheQueryLeavesThePetCollection() {
        val collection = GallerySearchUiState(query = "Dogs", petCollectionOnly = true)
        assertEquals(false, collection.withEditedQuery("dogs beach").petCollectionOnly)
    }
}
