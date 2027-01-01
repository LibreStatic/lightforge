package com.librestatic.lightforge

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.preferences.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.swipe
import com.librestatic.lightforge.feature.collections.CollectionLayoutScreen
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Isolated preference files only; never uses the application's singleton DataStore. */
@RunWith(AndroidJUnit4::class)
class CollectionLayoutDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val order = listOf("documents", "virtual-albums", "memories")
    private val hidden = setOf("memories")

    @Test fun layoutUpdateExportImportAndResetSurviveDataStoreReopen() = runBlocking {
        fixture { file ->
            val json = opened(file) { repo ->
                repo.update { it.copy(playback = it.playback.copy(loopVideos = true),
                    library = it.library.copy(sort = LibrarySort.Size, collectionOrder = order, hiddenCollections = hidden)) }
                val before = repo.settings.first()
                assertEquals(order, before.library.collectionOrder)
                assertEquals(hidden, before.library.hiddenCollections)
                repo.exportJson().also {
                    assertEquals(order.joinToString(","), it.getJSONObject("library").getString("collectionOrder"))
                    assertEquals("memories", it.getJSONObject("library").getString("hiddenCollections"))
                }
            }
            opened(file) { repo ->
                assertEquals(order, repo.settings.first().library.collectionOrder)
                assertEquals(hidden, repo.settings.first().library.hiddenCollections)
                val before = repo.settings.first()
                repo.update { it.copy(library = it.library.copy(collectionOrder = emptyList(), hiddenCollections = emptySet())) }
                assertEquals(before.copy(library = before.library.copy(collectionOrder = emptyList(), hiddenCollections = emptySet())), repo.settings.first())
            }
            opened(file) { repo ->
                assertTrue(repo.settings.first().library.collectionOrder.isEmpty())
                assertTrue(repo.settings.first().library.hiddenCollections.isEmpty())
                repo.importJson(JSONObject(json.toString()))
            }
            opened(file) { repo ->
                val restored = repo.settings.first()
                assertEquals(order, restored.library.collectionOrder)
                assertEquals(hidden, restored.library.hiddenCollections)
                assertEquals(LibrarySort.Size, restored.library.sort)
                assertTrue(restored.playback.loopVideos)
            }
            println("COLLECTION_LAYOUT update/export/reset/import/reopen persisted order and hidden global keys; other settings retained")
        }
    }

    @Test fun selectivePortablePresentationRestoresLayoutWithoutChangingOtherGroups() = runBlocking {
        fixture { file ->
            opened(file) { repo ->
                repo.update { it.copy(playback = it.playback.copy(loopVideos = true),
                    security = SecuritySettings(true, true, 15), gestures = it.gestures.copy(videoSkipSeconds = 30),
                    library = it.library.copy(folderSelectionMode = FolderSelectionMode.OnlyIncluded,
                        folderRules = mapOf(FolderSelectionTarget.Bucket("fixture-volume", 55) to true))) }
                val before = repo.settings.first()
                val bytes = """{"schemaVersion":5,"library":{"collectionOrder":"documents,virtual-albums,memories","hiddenCollections":"memories"}}""".toByteArray()
                val review = repo.review(bytes, UUID.randomUUID().toString())
                assertEquals(setOf(PortablePreferenceGroup.Presentation), review.availableGroups)
                repo.apply(bytes, review, setOf(PortablePreferenceGroup.Presentation))
                assertEquals(before.copy(library = before.library.copy(collectionOrder = order, hiddenCollections = hidden)), repo.settings.first())
            }
            opened(file) { repo ->
                assertEquals(order, repo.settings.first().library.collectionOrder)
                assertEquals(hidden, repo.settings.first().library.hiddenCollections)
                assertTrue(repo.settings.first().playback.loopVideos)
                for (invalid in listOf("albums,albums", "Albums", "albums,", "a ", (1..65).joinToString(",") { "item-$it" })) {
                    val before = repo.settings.first()
                    val bytes = JSONObject().put("schemaVersion", 5).put("library", JSONObject().put("collectionOrder", invalid)).toString().toByteArray()
                    assertTrue("Malformed portable order accepted: $invalid", runCatching { repo.review(bytes, UUID.randomUUID().toString()) }.isFailure)
                    assertEquals(before, repo.settings.first())
                }
            }
            println("COLLECTION_LAYOUT portable Presentation reviewed/applied/reopened; unrelated groups unchanged; invalid order rejected without mutation")
        }
    }
    @Test fun screenDragsHidesShowsAndResetsSavingEachChange() {
        val labels = listOf("documents", "qr-codes", "people", "places", "favorites", "archive", "trash", "cleanup", "virtual-albums", "physical-albums",
            "pets", "memories", "all-memories", "create-album", "private-album", "memory-controls", "smart-albums", "photo-stacks",
            "pdf-studio", "collage", "import-device", "local-analysis", "remote-albums", "server-albums").associateWith { it }
        val saves = mutableListOf<Pair<List<String>, Set<String>>>()
        var closed = 0
        compose.setContent {
            LightforgeTheme(darkTheme = false, dynamicColor = false) {
                CollectionLayoutScreen(order = emptyList(), hidden = emptySet(), labels = labels, available = labels.keys, failed = false,
                    onSave = { order, hidden -> saves += order to hidden }, onBack = { closed++ },
                    modifier = Modifier.width(400.dp).height(700.dp))
            }
        }
        fun tap(tag: String) = compose.onNodeWithTag(tag).performTouchInput { click() }
        val row = compose.onNodeWithTag("collection-layout-people").fetchSemanticsNode().size.height.toFloat()
        // Drag the first handle two rows down: one save, when the finger lifts.
        compose.onNodeWithTag("collection-layout-handle-favorites", useUnmergedTree = true).performTouchInput {
            down(center); repeat(20) { moveBy(Offset(0f, row * 2 / 20f)); advanceEventTime(16) }
        }
        compose.runOnIdle { assertTrue(saves.isEmpty()) }
        compose.onNodeWithTag("collection-layout-handle-favorites", useUnmergedTree = true).performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("people", "archive", "favorites"), saves.single().first.take(3)) }
        // The same order change without dragging, for screen readers.
        val actions = compose.onNodeWithTag("collection-layout-favorites").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { assertEquals(2, actions.size); actions.first().action() }
        compose.runOnIdle { assertEquals(listOf("people", "favorites", "archive"), saves.last().first.take(3)) }
        // Dragging the row itself scrolls the list and moves nothing.
        val count = saves.size
        compose.onNodeWithTag("collection-layout-trash").performTouchInput { swipe(center, center - Offset(0f, row * 3)) }
        compose.runOnIdle { assertEquals(count, saves.size) }
        tap("collection-layout-tab-sections")
        tap("collection-layout-toggle-pets")
        compose.onNodeWithTag("collection-layout-toggle-pets").assertIsOff()
        compose.runOnIdle { assertEquals(setOf("dogs", "cats"), saves.last().second) }
        tap("collection-layout-more"); tap("collection-layout-show-all")
        compose.onNodeWithTag("collection-layout-toggle-pets").assertIsOn()
        compose.runOnIdle { assertTrue(saves.last().second.isEmpty()) }
        tap("collection-layout-more"); tap("collection-layout-reset")
        compose.runOnIdle { assertEquals(count + 2, saves.size) }
        tap("collection-layout-reset-confirm")
        compose.runOnIdle { assertEquals(emptyList<String>() to emptySet<String>(), saves.last()); assertEquals(0, closed) }
    }

    private suspend fun <T> opened(file: File, block: suspend (GallerySettingsRepository) -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // Exercise the real runtime factory without promoting an implementation dependency
            // into the test APK (the target app already packages DataStore).
            val factory = Class.forName("androidx.datastore.preferences.core.PreferenceDataStoreFactory")
            val create = factory.methods.single { it.name == "create" && it.parameterCount == 4 &&
                it.parameterTypes.last().name == "kotlin.jvm.functions.Function0" }
            val store = create.invoke(factory.getField("INSTANCE").get(null), null, emptyList<Any>(), scope, { file })
            val constructor = GallerySettingsRepository::class.java.constructors.single {
                it.parameterCount == 1 && it.parameterTypes.single().name == "androidx.datastore.core.DataStore"
            }
            return block(constructor.newInstance(store) as GallerySettingsRepository)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    private suspend fun fixture(block: suspend (File) -> Unit) {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "collection-layout-" + UUID.randomUUID())
        check(root.mkdir())
        try { block(File(root, "fixture.preferences_pb")) }
        finally { check(root.deleteRecursively()); check(!root.exists()) }
    }
}
