package com.librestatic.lightforge.core.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCardsSettingsTest {
    private fun run(block: suspend (GallerySettingsRepository) -> Unit) {
        val directory = Files.createTempDirectory("memories").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            runBlocking { block(GallerySettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(directory, "t.preferences_pb") })) }
        } finally {
            scope.cancel()
            directory.deleteRecursively()
        }
    }

    private suspend fun GallerySettingsRepository.shown() = settings.first().thumbnails.showMemories

    @Test fun shownByDefaultSavedAndRestoredFromABackup() = run { repository ->
        assertTrue(repository.shown())
        repository.update { it.copy(thumbnails = it.thumbnails.copy(showMemories = false)) }
        assertFalse(repository.shown())
        val backup = ByteArrayOutputStream().also { repository.exportTo(it) }.toByteArray()

        repository.update { it.copy(thumbnails = it.thumbnails.copy(showMemories = true)) }
        repository.importFrom(backup.inputStream())

        assertFalse(repository.shown())
    }

    @Test fun aBackupFromBeforeKeepsThemShown() = run { repository ->
        val old = JSONObject(repository.exportJson().toString())
        old.getJSONObject("thumbnails").remove("showMemories")

        repository.importJson(old)

        assertTrue(repository.shown())
    }

    @Test fun hiddenCardsStayAndCanComeBack() = run { repository ->
        repository.setMemoryCardHidden("day:1000", true, today = 1365)
        repository.setMemoryCardHidden("selfies", true, today = 1365)
        assertEquals(setOf("day:1000", "selfies"), repository.hiddenMemoryCards.first())

        repository.setMemoryCardHidden("day:1000", false, today = 1365)
        assertEquals(setOf("selfies"), repository.hiddenMemoryCards.first())
    }

    @Test fun allHiddenCardsCanBeShownAgainAndThatCanBeUndone() = run { repository ->
        repository.setMemoryCardHidden("day:1000", true, today = 1365)
        repository.setMemoryCardHidden("selfies", true, today = 1365)

        val cleared = repository.clearHiddenMemoryCards()
        assertTrue(repository.hiddenMemoryCards.first().isEmpty())

        repository.hideMemoryCards(cleared, today = 1365)
        assertEquals(setOf("day:1000", "selfies"), repository.hiddenMemoryCards.first())
    }

    @Test fun daysTooOldForACardAreDroppedAndTheListIsBounded() {
        val today = 20_000L
        assertEquals(
            setOf("selfies", "day:19635"),
            HiddenMemoryCards.prune(setOf("selfies", "day:19635", "day:10000", "day:x"), today),
        )
        val many = (0 until 500).map { "day:${today - it}" }.toSet() + "selfies"
        val kept = HiddenMemoryCards.prune(many, today)
        assertEquals(HiddenMemoryCards.Maximum, kept.size)
        assertTrue("selfies" in kept && "day:$today" in kept)
        assertFalse("day:${today - 400}" in kept)
    }
}
