package com.librestatic.lightforge.feature.importer

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportKeyTest {
    private fun file(name: String, date: Long, folder: String? = null, size: Long = 10) =
        SourceItem(name, size, date, "image/jpeg", "h-$folder-$name-$date", folder)

    private fun ledgerOf(vararg items: SourceItem) = items.fold(ImportLedger()) { l, i -> l.markImported("usb", i) }

    @Test fun keysRoundTripAndOldOnesStillRead() {
        val old = "usb\u0000a.jpg\u000010\u00005000"
        assertEquals(ImportKey("usb", "a.jpg", 10, 5_000, null), ImportKey.parse(old))
        assertEquals(old, ImportLedger.keyOf("usb", file("a.jpg", 5_000)))
        val inFolder = ImportKey("usb", "a.jpg", 10, 5_000, "/DCIM/100")
        assertEquals(inFolder, ImportKey.parse(inFolder.encode()))
        assertNull(ImportKey.parse("nonsense"))
        assertNull(ImportKey.parse("usb\u0000a.jpg\u0000big\u00005000"))
    }

    @Test fun acceptsTheRoundingOfAFatDriveAndNoMore() {
        val ledger = ledgerOf(file("a.jpg", 5_000, "/"))
        for (date in listOf(3_000L, 4_000L, 5_000L, 6_000L, 7_000L)) {
            assertTrue("$date", ledger.isImported("usb", file("a.jpg", date, "/")))
        }
        assertFalse(ledger.isImported("usb", file("a.jpg", 2_999, "/")))
        assertFalse(ledger.isImported("usb", file("a.jpg", 7_001, "/")))
        assertFalse(ledger.isImported("usb", file("a.jpg", 5_000 + 3_600_000, "/")))
        assertFalse(ledger.isImported("usb", file("a.jpg", 5_000, "/", size = 11)))
        assertFalse(ledger.isImported("usb", file("b.jpg", 5_000, "/")))
        assertFalse(ledger.isImported("other", file("a.jpg", 5_000, "/")))
    }

    @Test fun equalNamesInDifferentFoldersAreDifferentFiles() {
        val first = file("a.jpg", 5_000, "/DCIM/100")
        val second = file("a.jpg", 5_000, "/DCIM/101")
        assertEquals(setOf(first), ledgerOf(first).imported("usb", listOf(first, second)))
    }

    @Test fun aKeyWithoutFolderPrefersTheEqualDateAndCoversOneNearFile() {
        val copied = file("a.jpg", 5_000)
        val exact = file("a.jpg", 5_000, "/DCIM/101")
        val near = file("a.jpg", 6_000, "/DCIM/100")
        assertEquals(setOf(exact), ledgerOf(copied).imported("usb", listOf(near, exact)))
        val nearer = file("a.jpg", 4_500, "/DCIM/102")
        assertEquals(setOf(nearer), ledgerOf(copied).imported("usb", listOf(near, nearer)))
    }

    @Test fun aKeyWithoutFolderCoversEveryFileWithItsExactDate() {
        val copies = listOf(file("a.jpg", 5_000, "/DCIM/100"), file("a.jpg", 5_000, "/DCIM/101"))
        assertEquals(copies.toSet(), ledgerOf(file("a.jpg", 5_000)).imported("usb", copies))
    }

    @Test fun theEngineTellsLookalikesApartWithTheWholeListing() = runTest {
        // An old ledger without folders holds [copied]; the person now asks for the other file only.
        val copied = file("a.jpg", 5_000, "/DCIM/100")
        val other = file("a.jpg", 6_000, "/DCIM/101")
        val ledger = ledgerOf(file("a.jpg", 5_000))
        assertEquals(setOf(copied), ledger.imported("usb", listOf(copied, other)))
        assertEquals(listOf(other), ImportSelection.preselect("usb", listOf(copied, other), ledger))
    }

    @Test fun theDriveWalkRecordsFolders() {
        val tree = Node("", listOf(Node("top.jpg"), Node("DCIM", listOf(Node("100", listOf(Node("a.jpg")))))))
        assertEquals(
            listOf("/DCIM/100" to "a.jpg", "/" to "top.jpg"),
            SafTreeWalker.collect(tree).map { it.folder to it.name },
        )
    }

    @Test fun theCameraListingRecordsFoldersOnlyWhenTheyAreComplete() = runTest {
        val api = object : MtpApi {
            override fun objects() = listOf(
                MtpObject(1, "DCIM", 0, 0, true, parent = -1),
                MtpObject(2, "100", 0, 0, true, parent = 1),
                MtpObject(3, "a.jpg", 10, 5, false, parent = 2),
                MtpObject(4, "b.jpg", 10, 5, false, parent = 99),
                MtpObject(5, "c.jpg", 10, 5, false),
            )
            override fun thumbnail(handle: Int): ByteArray? = null
            override fun importTo(handle: Int, dest: java.io.File) = false
            override fun delete(handle: Int) = false
        }
        assertEquals(
            listOf("/DCIM/100", null, null),
            MtpImportSource(api, java.io.File("unused"), "cam", "Cam").list().map { it.folder },
        )
    }

    private class Node(override val name: String, private val inside: List<Node>? = null) : SafNode {
        override val isDirectory get() = inside != null
        override val sizeBytes = 10L
        override val lastModified = 5L
        override val mimeType: String? = null
        override val handle get() = "h-$name"
        override fun children() = inside.orEmpty()
    }
}
