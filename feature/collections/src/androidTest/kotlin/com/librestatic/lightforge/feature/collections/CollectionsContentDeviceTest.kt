package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import androidx.paging.LoadState
import androidx.paging.LoadStates
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import kotlinx.coroutines.flow.MutableStateFlow
import com.librestatic.lightforge.core.model.AlbumSummary
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionsContentDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactCoverScreenUsesTwoCollectionColumns() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val privateAlbum = "Private album"
        var openedPetQuery: String? = null

        compose.setContent {
            val physicalAlbums = flowOf(PagingData.empty<AlbumSummary>()).collectAsLazyPagingItems()
            val virtualAlbums = flowOf(PagingData.empty<AlbumSummary>()).collectAsLazyPagingItems()
            LightforgeTheme(darkTheme = false) {
                CollectionsContent(
                    physicalAlbums = physicalAlbums,
                    virtualAlbums = virtualAlbums,
                    trashCount = 0,
                    archiveCount = 0,
                    onArchiveClick = {},
                    momentSummaries = emptyList(),
                    onMomentClick = {},
                    onAlbumClick = {},
                    onCreateAlbum = {},
                    onTrashClick = {},
                    onLocalAnalysisClick = {},
                    peopleEnabled = true,
                    peopleCount = 0,
                    onPeopleClick = {},
                    petCollectionsEnabled = true,
                    dogCount = 19,
                    catCount = 15,
                    onPetCollectionClick = { openedPetQuery = it },
                    privateAlbumLabel = privateAlbum,
                    onPrivateAlbumClick = {},
                    modifier = Modifier.width(360.dp).height(1_200.dp),
                )
            }
        }

        // Two even rows of shortcuts; the rest wait in the full list.
        fun tile(id: Int) = compose.onNode(hasText(context.getString(id))).getUnclippedBoundsInRoot()
        val people = tile(R.string.collections_people)
        val archive = tile(R.string.collections_archive)
        val trash = tile(R.string.collections_trash)
        assertTrue("Shortcuts should form a grid of two columns", kotlin.math.abs(people.top.value - archive.top.value) < 1f && trash.top > people.bottom)
        assertEquals((people.right - people.left).value, (archive.right - archive.left).value, 1f)
        compose.onNodeWithTag("collections-shortcuts-all").performClick()
        compose.onNodeWithTag("collections-shortcuts-list").performScrollToNode(hasText(context.getString(R.string.collections_local_analysis)))
        compose.onNodeWithTag("collections-shortcuts-list").performScrollToNode(hasText(privateAlbum))
        compose.onNode(hasText(privateAlbum)).assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.people_back)).performClick()

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText(context.getString(R.string.collections_dogs)))
        val dogs = compose.onNode(hasText(context.getString(R.string.collections_dogs))).getUnclippedBoundsInRoot()
        val cats = compose.onNode(hasText(context.getString(R.string.collections_cats))).getUnclippedBoundsInRoot()
        assertTrue(
            "Automatic collections should share a row on a 360dp cover screen",
            kotlin.math.abs(dogs.top.value - cats.top.value) < 1f,
        )
        assertTrue("Second automatic collection should be placed beside the first", cats.left > dogs.left)
        assertTrue(
            "Collection tiles should be square like the Photos grid",
            kotlin.math.abs((dogs.bottom.value - dogs.top.value) - (dogs.right.value - dogs.left.value)) < 2f,
        )

        compose.onNode(hasText(context.getString(R.string.collections_dogs))).performClick()
        assertEquals(
            "Automatic collections should open Search with their localized visible title",
            context.getString(R.string.collections_dogs),
            openedPetQuery,
        )
    }

    /** Moving an album into a folder shortens the row while its old tiles are still being measured. */
    @Test
    fun albumRowSurvivesTheLastAlbumsLeavingIt() {
        fun album(id: Long) = AlbumSummary(AlbumKey.Virtual(id), "Album $id", 1, null, null, AlbumAvailability.Available)
        val settled = LoadStates(LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true))
        fun page(vararg ids: Long) = PagingData.from(ids.map(::album), settled)
        val pages = MutableStateFlow(page(1, 2, 3))
        compose.setContent {
            LightforgeTheme(darkTheme = false) {
                CollectionsContent(
                    physicalAlbums = flowOf(PagingData.empty<AlbumSummary>()).collectAsLazyPagingItems(),
                    virtualAlbums = pages.collectAsLazyPagingItems(),
                    trashCount = 0, archiveCount = 0, onArchiveClick = {}, momentSummaries = emptyList(),
                    onMomentClick = {}, onAlbumClick = {}, onCreateAlbum = {}, onTrashClick = {}, onLocalAnalysisClick = {},
                    peopleEnabled = false, peopleCount = 0, onPeopleClick = {}, petCollectionsEnabled = true,
                    dogCount = 1, catCount = 1, onPetCollectionClick = {}, privateAlbumLabel = null, onPrivateAlbumClick = {},
                    modifier = Modifier.width(360.dp).height(1_200.dp),
                )
            }
        }
        listOf(page(1, 2), page(1), page(), page(4, 5), page(5)).forEach { next ->
            compose.runOnIdle { pages.value = next }
            compose.waitForIdle()
        }
        compose.onNode(hasText("Album 5")).assertExists()
        compose.onNode(hasText("Album 4")).assertDoesNotExist()
    }
}
