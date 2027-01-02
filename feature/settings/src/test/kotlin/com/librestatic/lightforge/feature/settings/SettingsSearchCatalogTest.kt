package com.librestatic.lightforge.feature.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchCatalogTest {
    private fun labels(folder: String): (Int) -> String {
        val byName = File("src/main/res/$folder").listFiles().orEmpty().filter { it.extension == "xml" }.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until nodes.length).map { nodes.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }.toMap()
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        return { id -> byName.getValue(names.getValue(id)) }
    }

    private val english = labels("values")
    private val spanish = labels("values-es")

    private fun titles(query: String, label: (Int) -> String = english, unavailable: Set<Int> = emptySet()) =
        SettingsSearchCatalog.search(query, unavailable, label).values.flatten().map { it.title }

    @Test
    fun blankQueryFindsNothing() {
        assertTrue(titles("").isEmpty())
        assertTrue(titles("   ").isEmpty())
    }

    @Test
    fun findsByNameKeywordAndPageIgnoringCaseAndAccents() {
        assertTrue(R.string.settings_loop_videos in titles("LOOP"))
        assertTrue(R.string.settings_app_lock in titles("fingerprint"))
        assertTrue(R.string.settings_skip_seconds in titles("video"))
        assertTrue(R.string.settings_grid_columns in titles(english(R.string.settings_thumbnails)))
        assertEquals(titles("cuadrícula", spanish), titles("CUADRICULA", spanish))
        assertTrue(R.string.settings_grid_columns in titles("cuadricula", spanish))
    }

    @Test
    fun everyWordHasToMatch() {
        assertTrue(R.string.settings_video_double_tap_left in titles("double left"))
        assertFalse(R.string.settings_video_double_tap_right in titles("double left"))
        assertTrue(titles("zznonexistentzz").isEmpty())
    }

    @Test
    fun punctuationInTheQueryIsIgnored() {
        assertEquals(titles("sftp smb"), titles("(SFTP / SMB)"))
        assertTrue(titles("/").isEmpty())
    }

    @Test
    fun pagesWithAMatchingNameComeFirst() {
        // "battery" only names a setting under AI analysis; Appearance, listed earlier, has it as a keyword.
        val pages = SettingsSearchCatalog.search("battery", emptySet(), english).keys.toList()
        assertEquals(SettingsPage.AiAnalysis, pages.first())
        assertTrue(SettingsPage.Appearance in pages)
    }

    @Test
    fun unavailableSettingsAreNotFound() {
        val title = R.string.local_analysis_qr
        assertTrue(title in titles("qr"))
        assertFalse(title in titles("qr", unavailable = setOf(title)))
    }

    @Test
    fun everyEntryIsUniqueAndNamedInEveryLanguage() {
        assertEquals(SettingsSearchCatalog.entries.size, SettingsSearchCatalog.entries.map { it.title }.toSet().size)
        listOf("values", "values-es", "values-fr", "values-pt", "values-it", "values-de").forEach { folder ->
            val label = labels(folder)
            SettingsSearchCatalog.entries.forEach { entry ->
                assertTrue(label(entry.title).isNotBlank())
                assertTrue(entry.title in titles(label(entry.title), label))
            }
        }
    }

    /** A new switch or value row has to be added to the catalog, or the search would not find it. */
    @Test
    fun everySettingsRowIsInTheCatalog() {
        val sources = File("src/main/kotlin").walk().filter { it.name == "RecognitionSettingsContent.kt" }
        val row = Regex("Settings(?:Switch|Value)Row\\(\\s*(?:label = )?stringResource\\(R\\.string\\.(\\w+)\\)")
        val shown = sources.flatMap { row.findAll(it.readText()) }.map { it.groupValues[1] }.toSet()
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        val known = SettingsSearchCatalog.entries.map { names[it.title] }.toSet()
        assertTrue(shown.size > 50)
        assertEquals(emptySet<String>(), shown - known)
    }
}
