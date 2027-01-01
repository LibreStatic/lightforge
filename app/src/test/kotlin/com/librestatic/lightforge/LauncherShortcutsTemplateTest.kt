package com.librestatic.lightforge

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

/** The system reads intents in shortcuts.xml without the app's resources, so they must hold plain text. */
class LauncherShortcutsTemplateTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val shortcuts = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File("templates/shortcuts.xml"))
        .getElementsByTagName("shortcut").let { list -> List(list.length) { list.item(it) as Element } }

    private fun Element.child(tag: String) = getElementsByTagName(tag).item(0) as Element

    @Test fun idsOfPinnedShortcutsStayTheSame() {
        assertEquals(listOf("search", "trash"), shortcuts.map { it.getAttributeNS(android, "shortcutId") })
    }

    @Test fun intentsNameTheBuiltPackageAndNoResource() = shortcuts.forEach { shortcut ->
        val intent = shortcut.child("intent")
        assertEquals("\${applicationId}", intent.getAttributeNS(android, "targetPackage"))
        assertEquals("com.librestatic.lightforge.MainActivity", intent.getAttributeNS(android, "targetClass"))
        listOf("action", "targetPackage", "targetClass").forEach { name ->
            assertFalse(name, intent.getAttributeNS(android, name).startsWith("@"))
        }
    }

    @Test fun everyShortcutOpensItsScreen() {
        val opened = shortcuts.map { shortcut ->
            val extra = shortcut.child("extra")
            assertEquals(EXTRA_DESTINATION, extra.getAttributeNS(android, "name"))
            systemDestinationFromIntent(
                action = shortcut.child("intent").getAttributeNS(android, "action"),
                destination = extra.getAttributeNS(android, "value"),
                date = null,
                personId = null,
            )
        }
        assertEquals(listOf(SystemDestination.Search, SystemDestination.Trash), opened)
    }

    @Test fun noFixedCopyShadowsTheGeneratedFile() {
        assertFalse(File("src/main/res/xml/shortcuts.xml").exists())
    }
}
