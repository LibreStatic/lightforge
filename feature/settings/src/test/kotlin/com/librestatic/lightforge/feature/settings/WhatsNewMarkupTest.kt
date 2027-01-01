package com.librestatic.lightforge.feature.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class WhatsNewMarkupTest {
    private val locales = listOf("", "-es", "-fr", "-de", "-it", "-pt")
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    private fun Element.children(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> List(nodes.length) { nodes.item(it) as Element } }

    private fun resources(file: File): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement

    private fun Element.value(): String =
        textContent.trim().removeSurrounding("\"").replace("\\'", "'").replace("\\\"", "\"")

    private fun newsFile(locale: String) = File(root, "feature/settings/src/main/res/values$locale/whats_new.xml")

    /** Lead and rows of every page, by page name. */
    private fun pages(locale: String): Map<String, Pair<String, List<String>>> {
        val resources = resources(newsFile(locale))
        val rows = resources.children("string-array").associate { array ->
            array.getAttribute("name") to array.children("item").map { it.value() }
        }
        return resources.children("string").filter { it.getAttribute("name").endsWith("_lead") }.associate { lead ->
            val page = lead.getAttribute("name").removeSuffix("_lead")
            page to (lead.value() to rows.getValue("${page}_rows"))
        }
    }

    private fun sourceLabel(source: String, locale: String): String {
        val (module, name) = source.split(':')
        return File(root, "$module/src/main/res/values$locale").listFiles { file -> file.extension == "xml" }.orEmpty()
            .flatMap { resources(it).children("string") }
            .single { it.getAttribute("name") == name }.value()
    }

    private fun controls(text: String) = parseNewsMarkup(text).filterIsInstance<NewsSpan.Control>()

    @Test fun parsesBoldAndControls() {
        assertEquals(
            listOf(
                NewsSpan.Words("Tap", bold = true),
                NewsSpan.Words(" ", bold = false),
                NewsSpan.Control("search", "Search"),
                NewsSpan.Words(" or ", bold = false),
                NewsSpan.Control("panel", null),
            ),
            parseNewsMarkup("**Tap** {search:Search} or {panel}"),
        )
        listOf("**Tap", "{search", "Tap}", "{Search}", "**{search}**").forEach { broken ->
            assertThrows(broken, IllegalArgumentException::class.java) { parseNewsMarkup(broken) }
        }
    }

    @Test fun everyPageFollowsTheFormatInEveryLanguage() {
        val english = pages("")
        assertEquals(Highlight.entries.size, english.size)
        locales.forEach { locale ->
            val pages = pages(locale)
            assertEquals("pages of values$locale", english.keys, pages.keys)
            pages.forEach { (page, text) ->
                val (lead, rows) = text
                val where = "$page in values$locale"
                assertTrue("one to three rows: $where", rows.size in 1..3)
                assertEquals("rows: $where", english.getValue(page).second.size, rows.size)
                (listOf(lead) + rows).forEachIndexed { index, line ->
                    parseNewsMarkup(line)
                    assertEquals(
                        "controls: $where, line $index",
                        controls((listOf(english.getValue(page).first) + english.getValue(page).second)[index]).map { it.key }.sorted(),
                        controls(line).map { it.key }.sorted(),
                    )
                }
                rows.forEach { assertTrue("starts with an action: $where", it.startsWith("**") || it.startsWith("{")) }
            }
        }
    }

    @Test fun controlsUseTheNamesTheAppShows() {
        locales.forEach { locale ->
            pages(locale).values.flatMap { (lead, rows) -> rows + lead }.flatMap(::controls).forEach { used ->
                val control = NewsControl.byKey[used.key] ?: error("unknown control {${used.key}} in values$locale")
                assertEquals("{${used.key}} in values$locale", control.source?.let { sourceLabel(it, locale) }, used.label)
            }
        }
    }

    @Test fun theOldSinglePagesAreGone() {
        locales.forEach { locale ->
            assertTrue(resources(newsFile(locale)).children("string").none { it.getAttribute("name").endsWith("_body") })
        }
    }
}
